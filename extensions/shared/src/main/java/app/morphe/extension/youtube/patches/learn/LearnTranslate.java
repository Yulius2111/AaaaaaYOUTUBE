package app.morphe.extension.youtube.patches.learn;

import android.app.Activity;
import android.app.ActivityManager;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import app.morphe.extension.shared.utils.Logger;
import app.morphe.extension.shared.utils.Utils;
import okhttp3.ConnectionPool;
import okhttp3.FormBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Terjemahan kata Inggris -> Indonesia.
 * Online: DeepL API (hanya EN -> ID, satu kata per ketukan). Sambungan (DNS + TLS + HTTP/2) dijaga hangat
 * selama mode belajar ON (landscape) dengan ping ringan tiap beberapa detik, jadi ketukan kata langsung dijawab
 * tanpa menunggu menyambung. Opsi: Gidic (kamus offline bawaan, {@link LearnDictionary}).
 * Semua panggilan jaringan memblokir, jadi hanya dari thread latar.
 */
public final class LearnTranslate {

    public interface Callback {
        /** Thread utama. Salah satu dari dua parameter berisi, yang lain null. */
        void on(@Nullable String meaning, @Nullable String error);
    }

    // Key akun DeepL API gratis (akhiran ":fx" wajib memakai host api-free).
    private static final String DEEPL_KEY = "ba06320f-96c6-4d2e-806c-f06f43778ec6:fx";
    private static final String DEEPL_URL = "https://api-free.deepl.com/v2/translate";
    private static final String USAGE_URL = "https://api-free.deepl.com/v2/usage";
    private static final long PING_MS = 20_000;

    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .connectionPool(new ConnectionPool(2, 5, TimeUnit.MINUTES))
            .retryOnConnectionFailure(true)
            .build();

    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final LinkedHashMap<String, String> CACHE = new LinkedHashMap<String, String>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> e) {
            return size() > 400;
        }
    };

    /** "menyambung", "terhubung", atau "offline". */
    private static volatile String net = "menyambung";
    private static volatile boolean warm = false;
    private static volatile boolean pinging = false;
    private static volatile String mlStatus = "belum dimuat";

    private static final Runnable PING = new Runnable() {
        @Override
        public void run() {
            if (!warm || LearnSettings.translateSource() != LearnSettings.SRC_DEEPL) {
                warm = false;
                return;
            }
            if (inForeground()) pingNow(); // di latar belakang tidak ping (hemat baterai)
            UI.postDelayed(this, PING_MS);
        }
    };

    private LearnTranslate() {}

    // ------------------------------------------------------------ siklus mode belajar

    /** Mode belajar ON (landscape): sambungkan dan jaga hangat; muat Gidic kalau itu yang dipilih. */
    public static void onModeOn() {
        if (LearnSettings.translateSource() == LearnSettings.SRC_GIDIC) {
            LearnDictionary.loadAsync();
            return;
        }
        if (LearnSettings.translateSource() == LearnSettings.SRC_MLKIT) {
            // Muat ML Kit dan modelnya ke memori di latar supaya ketukan pertama tidak lambat.
            Utils.runOnBackgroundThread(() -> {
                try {
                    LearnMlKit.translate("hi");
                    mlStatus = "siap";
                } catch (Throwable t) {
                    mlStatus = "error: " + t.getClass().getSimpleName();
                }
            });
            return;
        }
        startPing();
    }

    /** Mode belajar OFF (potret): penjaga koneksi tetap jalan selama aplikasi terbuka. */
    public static void onModeOff() {
    }

    /** Dipasang patch di onCreate aktivitas utama: ping langsung jalan begitu aplikasi dibuka. */
    public static void onAppStart(Activity activity) {
        // post: jalan setelah onCreate selesai, saat context aplikasi sudah siap.
        UI.post(() -> {
            try {
                startPing();
            } catch (Throwable t) {
                Logger.printDebug(() -> "Ping awal gagal: " + t);
            }
        });
    }

    private static void startPing() {
        if (warm || LearnSettings.translateSource() != LearnSettings.SRC_DEEPL) return;
        warm = true;
        net = "menyambung";
        pingNow();
        UI.postDelayed(PING, PING_MS);
    }

    private static void stopPing() {
        warm = false;
        UI.removeCallbacks(PING);
    }

    private static boolean inForeground() {
        ActivityManager.RunningAppProcessInfo info = new ActivityManager.RunningAppProcessInfo();
        ActivityManager.getMyMemoryState(info);
        return info.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND;
    }

    /** Dipanggil setelah sumber diganti di pengaturan. */
    public static void onSourceChanged() {
        mlSkipUntil = 0;
        synchronized (CACHE) {
            CACHE.clear();
        }
        stopPing();
        startPing();
        if (LearnMode.isOn()) onModeOn();
    }

    /** Cek kuota (tidak memakai karakter) supaya sambungan tetap terbuka dan status jaringan terbarui. */
    private static void pingNow() {
        if (pinging) return;
        pinging = true;
        Utils.runOnBackgroundThread(() -> {
            try {
                deeplUsage();
                net = "terhubung";
            } catch (Throwable t) {
                net = "offline";
            } finally {
                pinging = false;
            }
        });
    }

    // ------------------------------------------------------------ terjemah

    @Nullable
    public static String cached(String key) {
        synchronized (CACHE) {
            return CACHE.get(key);
        }
    }

    private static volatile long mlSkipUntil = 0;
    private static volatile String lastVia = "";

    /** Setiap sumber berdiri sendiri (tidak dicampur): hanya sumber yang dipilih yang dipakai. */
    private static int[] chain(int chosen) {
        return new int[]{chosen};
    }

    private static String viaName(int s) {
        switch (s) {
            case LearnSettings.SRC_MLKIT: return "ML Kit";
            case LearnSettings.SRC_DEEPL: return "DeepL online";
            default: return "Gidic";
        }
    }

    /** Terjemahkan satu kata Inggris ke Indonesia. {@code cb} dipanggil di thread utama. */
    public static void lookup(final String word, final Callback cb) {
        Utils.runOnBackgroundThread(() -> {
            String meaning = null;
            String error = null;
            for (int s : chain(LearnSettings.translateSource())) {
                String m = null;
                try {
                    if (s == LearnSettings.SRC_GIDIC) {
                        if (!LearnDictionary.isReady()) {
                            LearnDictionary.loadAsync();
                            if (error == null) error = "Kamus Gidic sedang dimuat, coba lagi sebentar.";
                            continue;
                        }
                        m = LearnDictionary.lookup(word);
                    } else if (s == LearnSettings.SRC_MLKIT) {
                        try {
                            m = LearnMlKit.translate(word);
                            mlStatus = "siap";
                        } catch (Throwable t) {
                            mlStatus = "error: " + t.getClass().getSimpleName();
                            mlSkipUntil = System.currentTimeMillis() + 60_000;
                            if (error == null) error = "ML Kit gagal (cek Tes di pengaturan).";
                            Logger.printDebug(() -> "ML Kit gagal: " + LearnMlKit.describe(t));
                            continue;
                        }
                    } else {
                        try {
                            m = deepl(word);
                            net = "terhubung";
                        } catch (java.io.IOException e) {
                            net = "offline";
                            if (error == null) error = "Tidak ada koneksi internet.";
                            continue;
                        } catch (Exception e) {
                            if (error == null) error = e.getMessage();
                            Logger.printDebug(() -> "DeepL gagal: " + word);
                            continue;
                        }
                    }
                } catch (Throwable t) {
                    continue;
                }
                if (m != null && !m.trim().isEmpty()) {
                    meaning = m.trim();
                    lastVia = viaName(s);
                    error = null;
                    break;
                }
            }
            if (meaning != null) {
                synchronized (CACHE) {
                    CACHE.put(word, meaning);
                }
            } else if (error == null) {
                error = "\u2013";
            }
            final String m = meaning, e = error;
            UI.post(() -> cb.on(m, e));
        });
    }

    private static Request.Builder authorized(String url) {
        return new Request.Builder().url(url).header("Authorization", "DeepL-Auth-Key " + DEEPL_KEY);
    }

    private static String httpError(int code) {
        if (code == 403) return "Key DeepL ditolak.";
        if (code == 456) return "Kuota DeepL habis.";
        if (code == 429) return "Terlalu cepat, coba lagi.";
        return "DeepL gagal (HTTP " + code + ").";
    }

    private static String bodyOf(Request req) throws Exception {
        try (Response r = CLIENT.newCall(req).execute()) {
            if (!r.isSuccessful() || r.body() == null) throw new Exception(httpError(r.code()));
            return r.body().string();
        }
    }

    /** DeepL: satu kata, Inggris -> Indonesia saja. */
    private static String deepl(String word) throws Exception {
        FormBody form = new FormBody.Builder()
                .add("text", word)
                .add("source_lang", "EN")
                .add("target_lang", "ID")
                .build();
        String body = bodyOf(authorized(DEEPL_URL).post(form).build());
        return new JSONObject(body).getJSONArray("translations").getJSONObject(0).getString("text").trim();
    }

    private static String deeplUsage() throws Exception {
        JSONObject u = new JSONObject(bodyOf(authorized(USAGE_URL).build()));
        return u.optLong("character_count") + " / " + u.optLong("character_limit") + " karakter";
    }

    /** Tombol Tes DeepL: hasil nyata dan pemakaian kuota, atau pesan error. Memblokir (thread latar). */
    public static String testDeepl() {
        try {
            return "DeepL OK: apple -> " + deepl("apple") + "\nTerpakai: " + deeplUsage();
        } catch (Throwable t) {
            return "DeepL GAGAL:\n" + LearnMlKit.describe(t);
        }
    }

    // ------------------------------------------------------------ status

    /** Satu baris status terjemahan untuk pengaturan. */
    public static String statusLine() {
        if (LearnSettings.translateSource() == LearnSettings.SRC_GIDIC) {
            return "Terjemahan: Gidic offline (" + (LearnDictionary.isReady() ? "siap" : "memuat...") + ")";
        }
        if (LearnSettings.translateSource() == LearnSettings.SRC_MLKIT) {
            return "Terjemahan: Google ML Kit offline (" + mlStatus + ")" + (lastVia.isEmpty() ? "" : " (terakhir via " + lastVia + ")");
        }
        switch (net) {
            case "terhubung":
                return "Terjemahan: DeepL online (terhubung)";
            case "offline":
                return "Terjemahan: DeepL online (tidak ada koneksi)";
            default:
                return "Terjemahan: DeepL online (menyambung...)";
        }
    }
}
