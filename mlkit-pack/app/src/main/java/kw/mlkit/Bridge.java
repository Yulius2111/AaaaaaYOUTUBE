package kw.mlkit;

import android.app.DownloadManager;
import android.content.Context;
import android.database.Cursor;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.common.model.RemoteModelManager;
import com.google.mlkit.common.sdkinternal.MlKitContext;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.TranslateRemoteModel;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;

import java.util.concurrent.TimeUnit;

/**
 * Jembatan ke ML Kit. Dimuat lewat class loader terpisah di dalam YouTube; parameter dan hasil
 * hanya tipe Android/Java biasa supaya aman melewati batas class loader. Semua method memblokir
 * (panggil dari thread latar) dan melempar exception apa adanya.
 */
public final class Bridge {
    private static Translator translator;

    private Bridge() {}

    public static void init(Context ctx) {
        MlKitContext.initializeIfNeeded(ctx.getApplicationContext());
    }

    private static synchronized Translator tr() {
        if (translator == null) {
            translator = Translation.getClient(new TranslatorOptions.Builder()
                    .setSourceLanguage(TranslateLanguage.ENGLISH)
                    .setTargetLanguage(TranslateLanguage.INDONESIAN)
                    .build());
        }
        return translator;
    }

    private static TranslateRemoteModel model(String lang) {
        return new TranslateRemoteModel.Builder(lang).build();
    }

    /** Sudah diunduh? lang = "en" atau "id". */
    public static boolean isDownloaded(String lang) throws Exception {
        return Boolean.TRUE.equals(Tasks.await(
                RemoteModelManager.getInstance().isModelDownloaded(model(lang)), 30, TimeUnit.SECONDS));
    }

    public static void download(String lang, boolean wifiOnly) throws Exception {
        DownloadConditions.Builder b = new DownloadConditions.Builder();
        if (wifiOnly) b.requireWifi();
        Tasks.await(RemoteModelManager.getInstance().download(model(lang), b.build()), 15, TimeUnit.MINUTES);
    }

    /** Jalur unduh lain: lewat Translator (unduh pasangan en+id sekaligus). */
    public static void downloadViaTranslator(boolean wifiOnly) throws Exception {
        DownloadConditions.Builder b = new DownloadConditions.Builder();
        if (wifiOnly) b.requireWifi();
        Tasks.await(tr().downloadModelIfNeeded(b.build()), 15, TimeUnit.MINUTES);
    }

    public static void delete(String lang) throws Exception {
        Tasks.await(RemoteModelManager.getInstance().deleteDownloadedModel(model(lang)), 30, TimeUnit.SECONDS);
    }

    /** Status unduhan sistem (DownloadManager) milik app ini, untuk diagnosis kalau unduh model gagal. */
    public static String diag(Context ctx) {
        try {
            DownloadManager dm = (DownloadManager) ctx.getSystemService(Context.DOWNLOAD_SERVICE);
            StringBuilder sb = new StringBuilder();
            for (String perm : new String[]{"android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE",
                    "android.permission.DOWNLOAD_WITHOUT_NOTIFICATION"}) {
                sb.append(perm.substring(perm.lastIndexOf('.') + 1)).append('=')
                        .append(ctx.checkSelfPermission(perm) == 0 ? "ya" : "TIDAK").append('\n');
            }
            try (Cursor c = dm.query(new DownloadManager.Query())) {
                int n = 0;
                while (c != null && c.moveToNext() && n++ < 4) {
                    sb.append("dl status=").append(c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)))
                            .append(" reason=").append(c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)))
                            .append(" bytes=").append(c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)))
                            .append('/').append(c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)))
                            .append('\n');
                }
                if (n == 0) sb.append("DownloadManager: tidak ada unduhan tercatat\n");
            }
            sb.append(probe());
            return sb.toString().trim();
        } catch (Throwable t) {
            return "diag gagal: " + t;
        }
    }

    /** Cek apakah server model terjangkau dari app ini (HEAD saja, tidak mengunduh). Pola URL dari model Google Translate offline. */
    private static String probe() {
        StringBuilder sb = new StringBuilder("\nCek server model:\n");
        for (String u : new String[]{
                "https://dl.google.com/translate/offline/v5/high/r29/en_id.zip",
                "https://dl.google.com/translate/offline/v5/high/r28/en_id.zip",
                "https://redirector.gvt1.com/edgedl/translate/offline/v5/high/r29/en_id.zip"}) {
            try {
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(u).openConnection();
                c.setRequestMethod("HEAD");
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                sb.append(u.substring(u.indexOf("/offline/") + 9)).append(" -> HTTP ").append(c.getResponseCode())
                        .append(" ").append(c.getContentLength()).append('\n');
                c.disconnect();
            } catch (Throwable t) {
                sb.append(u.substring(u.indexOf("/offline/") + 9)).append(" -> ").append(t.getClass().getSimpleName())
                        .append(": ").append(t.getMessage()).append('\n');
            }
        }
        return sb.toString();
    }

    public static String translate(String q) throws Exception {
        return Tasks.await(tr().translate(q), 20, TimeUnit.SECONDS);
    }
}
