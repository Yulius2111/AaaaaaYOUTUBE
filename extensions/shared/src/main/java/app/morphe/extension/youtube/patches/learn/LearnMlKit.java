package app.morphe.extension.youtube.patches.learn;

import android.content.Context;
import android.content.res.Resources;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import dalvik.system.DexClassLoader;

import app.morphe.extension.shared.utils.Utils;

/**
 * Google ML Kit On-Device Translation (Inggris -> Indonesia), ditanam di dalam APK sebagai dex + library native
 * di res/raw (morphe_ml_pack.jar, morphe_ml_libs.zip) dan dimuat lewat class loader TERPISAH yang induknya hanya
 * framework Android. Jadi kelas ML Kit tidak bisa bentrok dengan kelas Google yang sudah ada di YouTube.
 * Semua method memblokir: panggil dari thread latar. Error dikembalikan apa adanya supaya tombol Tes bisa menampilkannya.
 */
public final class LearnMlKit {
    private static final String BRIDGE = "kw.mlkit.Bridge";

    private static Class<?> bridge;
    private static boolean initDone;

    private LearnMlKit() {}

    private static int rawId(String name) {
        Context c = Utils.getContext();
        return c.getResources().getIdentifier(name, "raw", c.getPackageName());
    }

    /** True kalau build ini membawa ML Kit (pack berhasil dibuild saat patch). */
    public static boolean embedded() {
        try {
            int id = rawId("morphe_ml_pack");
            if (id == 0) return false;
            try (InputStream in = Utils.getContext().getResources().openRawResource(id)) {
                return in.read() >= 0;
            }
        } catch (Throwable t) {
            return false;
        }
    }

    private static void copyRaw(Resources res, int id, File out) throws Exception {
        try (InputStream in = res.openRawResource(id); FileOutputStream o = new FileOutputStream(out)) {
            byte[] b = new byte[64 * 1024];
            int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
        }
    }

    private static synchronized Class<?> bridge() throws Exception {
        if (bridge != null) return bridge;
        Context ctx = Utils.getContext();
        Resources res = ctx.getResources();
        int packId = rawId("morphe_ml_pack");
        if (packId == 0) throw new IllegalStateException("ML Kit tidak ikut tertanam di APK ini");

        File root = new File(ctx.getFilesDir(), "kw_ml");
        File libDir = new File(root, "lib");
        File jar = new File(root, "pack.jar");
        File odex = new File(ctx.getCodeCacheDir(), "kw_ml_odex");
        libDir.mkdirs();
        odex.mkdirs();

        // Salin ulang tiap proses mulai (murah) supaya selalu cocok dengan APK terpasang.
        if (jar.exists()) {
            jar.setWritable(true);
            jar.delete();
        }
        copyRaw(res, packId, jar);
        jar.setReadOnly(); // Android 14+: dex tidak boleh bisa ditulis

        int libId = rawId("morphe_ml_libs");
        if (libId != 0) {
            try (ZipInputStream z = new ZipInputStream(res.openRawResource(libId))) {
                ZipEntry e;
                byte[] b = new byte[64 * 1024];
                while ((e = z.getNextEntry()) != null) {
                    File f = new File(libDir, new File(e.getName()).getName());
                    try (FileOutputStream o = new FileOutputStream(f)) {
                        int n;
                        while ((n = z.read(b)) > 0) o.write(b, 0, n);
                    }
                }
            }
        }

        // Induk = BootClassLoader (hanya android.* / java.*): kelas ML Kit dan semua dependensinya dimuat dari pack.
        ClassLoader parent = Context.class.getClassLoader();
        DexClassLoader loader = new DexClassLoader(jar.getAbsolutePath(), odex.getAbsolutePath(),
                libDir.getAbsolutePath(), parent);
        bridge = loader.loadClass(BRIDGE);
        return bridge;
    }

    private static Object call(String name, Class<?>[] types, Object... args) throws Exception {
        Class<?> b = bridge();
        synchronized (LearnMlKit.class) {
            if (!initDone) {
                try {
                    b.getMethod("init", Context.class).invoke(null, Utils.getContext());
                } catch (InvocationTargetException e) {
                    throw unwrap(e);
                }
                initDone = true;
            }
        }
        Method m = b.getMethod(name, types);
        try {
            return m.invoke(null, args);
        } catch (InvocationTargetException e) {
            throw unwrap(e);
        }
    }

    private static Exception unwrap(InvocationTargetException e) {
        Throwable c = e.getCause() != null ? e.getCause() : e;
        return c instanceof Exception ? (Exception) c : new Exception(c);
    }

    public static String translate(String q) throws Exception {
        return (String) call("translate", new Class<?>[]{String.class}, q);
    }

    public static boolean isDownloaded(String lang) throws Exception {
        return (Boolean) call("isDownloaded", new Class<?>[]{String.class}, lang);
    }

    public static void download(String lang, boolean wifiOnly) throws Exception {
        call("download", new Class<?>[]{String.class, boolean.class}, lang, wifiOnly);
    }

    /** Model Indonesia wajib ada. Model Inggris biasanya sudah bawaan ML Kit, jadi tidak diwajibkan. */
    public static boolean modelsReady() throws Exception {
        return isDownloaded("id");
    }

    public static String diag() {
        try {
            return (String) call("diag", new Class<?>[]{Context.class}, Utils.getContext());
        } catch (Throwable t) {
            return "diag gagal: " + t;
        }
    }

    /** Ringkasan satu error: jenis + pesan + beberapa baris tumpukan pertama (untuk tombol Tes). */
    public static String describe(Throwable t) {
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        String s = sw.toString().replace("\t", " ");
        String[] lines = s.split("\n");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length && i < 6; i++) sb.append(lines[i].trim()).append('\n');
        // Rantai penyebab asli (pesan ML Kit sering cuma "No existing model file").
        for (Throwable c = t.getCause(); c != null; c = c.getCause()) {
            sb.append("sebab: ").append(c.getClass().getSimpleName()).append(": ").append(c.getMessage()).append('\n');
        }
        return sb.toString().trim();
    }

    /** Tes lengkap: pack termuat, ML Kit hidup, model ada, terjemahan "apple" -> "apel". */
    public static String selfTest() {
        if (!embedded()) return "ML Kit TIDAK tertanam di APK ini (pack gagal dibuild saat patch).";
        StringBuilder sb = new StringBuilder();
        try {
            bridge();
            sb.append("Pack termuat: OK\n");
            boolean ready = modelsReady();
            sb.append("Model id: ").append(ready ? "sudah diunduh" : "BELUM diunduh (tekan Unduh model)").append('\n');
            if (!ready) return sb.toString().trim();
            sb.append("apple -> ").append(translate("apple"));
            return sb.toString().trim();
        } catch (Throwable t) {
            return sb + "GAGAL:\n" + describe(t);
        }
    }

    private static void downloadViaTranslator() throws Exception {
        call("downloadViaTranslator", new Class<?>[]{boolean.class}, false);
    }

    private static void deleteModel(String lang) throws Exception {
        call("delete", new Class<?>[]{String.class}, lang);
    }

    private static String shortErr(Throwable t) {
        Throwable c = t;
        while (c.getCause() != null) c = c.getCause();
        return t.getClass().getSimpleName() + (c != t ? " <- " + c.getClass().getSimpleName() : "") + ": " + c.getMessage();
    }

    /**
     * Unduh model Inggris dan Indonesia (sekitar 30 MB masing-masing, sekali saja). Semuanya tetap di dalam ML Kit,
     * berlapis: metode 1 unduh langsung per bahasa; kalau gagal metode 2 unduh lewat Translator;
     * kalau gagal metode 3 bersihkan model setengah jadi lalu ulangi metode 1.
     */
    public static String downloadModels() {
        if (!embedded()) return "ML Kit TIDAK tertanam di APK ini.";
        StringBuilder log = new StringBuilder();
        for (int m = 1; m <= 3; m++) {
            try {
                if (m == 2) {
                    downloadViaTranslator();
                } else {
                    if (m == 3) {
                        try { deleteModel("id"); } catch (Throwable ignored) { }
                        try { deleteModel("en"); } catch (Throwable ignored) { }
                    }
                    download("en", false);
                    download("id", false);
                }
                if (modelsReady()) {
                    return "Model selesai diunduh (metode " + m + ")." + (log.length() > 0 ? "\n" + log : "");
                }
                log.append("metode ").append(m).append(": selesai tapi model belum terdeteksi\n");
            } catch (Throwable t) {
                log.append("metode ").append(m).append(" gagal: ").append(shortErr(t)).append('\n');
            }
        }
        return "Unduh model GAGAL di semua metode:\n" + log + diag();
    }

    // ------------------------------------------------------------ pengelola model (ukuran, hapus, cache)

    private static List<File> modelFiles() {
        Context c = Utils.getContext();
        List<File> out = new ArrayList<>();
        for (File root : new File[]{c.getNoBackupFilesDir(), c.getFilesDir()}) {
            collect(root, out);
        }
        return out;
    }

    private static void collect(File f, List<File> out) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] k = f.listFiles();
            if (k != null) for (File x : k) collect(x, out);
        } else {
            String p = f.getPath().toLowerCase();
            if (p.contains("/kw_ml/")) return; // pack kita sendiri, bukan model
            if (p.contains("translate") || p.contains("mlkit")) out.add(f);
        }
    }

    private static boolean matchesLang(File f, String lang) {
        for (String seg : f.getPath().toLowerCase().split("/")) {
            if (seg.equals(lang) || seg.startsWith(lang + "-") || seg.startsWith(lang + "_") || seg.endsWith("_" + lang)) return true;
            if (seg.startsWith("translate")) {
                String rest = seg.replaceFirst("^translate_?", "");
                if (!rest.isEmpty() && rest.contains(lang)) return true;
            }
        }
        return false;
    }

    /** Ukuran model satu bahasa (byte); 0 kalau tidak ada. */
    public static long sizeOf(String lang) {
        long n = 0;
        for (File f : modelFiles()) if (matchesLang(f, lang)) n += f.length();
        return n;
    }

    public static long totalSize() {
        long n = 0;
        for (File f : modelFiles()) n += f.length();
        return n;
    }

    private static long dirSize(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        long n = 0;
        File[] k = f.listFiles();
        if (k != null) for (File x : k) n += dirSize(x);
        return n;
    }

    private static void wipe(File f, boolean keepRoot) {
        if (f == null || !f.exists()) return;
        File[] k = f.isDirectory() ? f.listFiles() : null;
        if (k != null) for (File x : k) wipe(x, false);
        if (!keepRoot) f.delete();
    }

    /** Cache app (cacheDir dan cache eksternal). Berkas model tidak ada di sini. */
    public static long cacheSize() {
        Context c = Utils.getContext();
        return dirSize(c.getCacheDir()) + dirSize(c.getExternalCacheDir());
    }

    public static void clearCache() {
        Context c = Utils.getContext();
        wipe(c.getCacheDir(), true);
        wipe(c.getExternalCacheDir(), true);
    }

    /** Unduh satu bahasa. null = sukses, selain itu pesan galat. Memblokir. */
    public static String downloadLang(String lang, boolean wifiOnly) {
        if (!embedded()) return "ML Kit TIDAK tertanam di APK ini.";
        try {
            download(lang, wifiOnly);
            return null;
        } catch (Throwable t) {
            return shortErr(t) + "\n" + diag();
        }
    }

    /** Hapus satu bahasa. null = sukses. Memblokir. */
    public static String deleteLang(String lang) {
        try {
            deleteModel(lang);
            return null;
        } catch (Throwable t) {
            return shortErr(t);
        }
    }
}
