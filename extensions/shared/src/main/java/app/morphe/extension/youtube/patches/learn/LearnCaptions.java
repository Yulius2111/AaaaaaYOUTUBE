package app.morphe.extension.youtube.patches.learn;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import app.morphe.extension.shared.innertube.utils.AuthUtils;
import app.morphe.extension.shared.utils.Logger;
import app.morphe.extension.shared.utils.Utils;

/**
 * Mengambil caption Inggris video beserta waktunya (json3), tanpa menggantung pada
 * tampilan caption YouTube. Dipanggil di thread latar belakang.
 */
public final class LearnCaptions {
    public static final class Cue {
        public final long startMs;
        public final long endMs;
        public final String text;

        Cue(long startMs, long endMs, String text) {
            this.startMs = startMs;
            this.endMs = endMs;
            this.text = text;
        }
    }

    /** Hasil mentah. Disusun jadi subtitle oleh {@link LearnSegmenter} sesuai pengaturan. */
    public static final class Transcript {
        /** true = auto-sub kata per kata; false = baris utuh (subtitle asli / terjemahan). */
        public final boolean wordLevel;
        public final List<LearnSegmenter.Word> words;
        public final List<Cue> lines;

        Transcript(boolean wordLevel, List<LearnSegmenter.Word> words, List<Cue> lines) {
            this.wordLevel = wordLevel;
            this.words = words;
            this.lines = lines;
        }

        boolean isEmpty() {
            return wordLevel ? words.isEmpty() : lines.isEmpty();
        }

        public List<Cue> build(int maxChars, long holdMs) {
            return wordLevel
                    ? LearnSegmenter.fromWords(words, maxChars, holdMs)
                    : LearnSegmenter.fromLines(lines, holdMs);
        }
    }

    private static final int TIMEOUT_MS = 15_000;
    private static final String PLAYER_URL = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false";
    private static final String USER_AGENT_WEB =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36";

    private LearnCaptions() {}

    private static final class Pick {
        final String url;
        final boolean auto;
        final boolean translated;

        Pick(String url, boolean auto, boolean translated) {
            this.url = url;
            this.auto = auto;
            this.translated = translated;
        }
    }

    /** Kosong kalau video tidak punya caption atau gagal diambil. */
    public static Transcript fetch(String videoId) {
        Utils.verifyOffMainThread();
        try {
            String json = post(videoId);
            Pick pick = pickTrack(json);
            if (pick != null) {
                String full = pick.url.replaceAll("&fmt=[^&]*", "") + "&fmt=json3";
                String pot = between(json, "\"poToken\":\"", "\"");
                if (pot != null) full += "&pot=" + pot;
                Transcript t = parseJson3(get(full), pick.auto && !pick.translated);
                if (!t.isEmpty()) return t;
            }
        } catch (Exception ex) {
            Logger.printDebug(() -> "Learn: caption lewat innertube gagal", ex);
        }
        // Cadangan: langsung ke timedtext, hanya Inggris (asli dulu, lalu auto-sub).
        for (String lang : new String[]{"en", "en-US", "en-GB"}) {
            for (boolean asr : new boolean[]{false, true}) {
                try {
                    Transcript t = parseJson3(get("https://www.youtube.com/api/timedtext?v=" + videoId
                            + "&lang=" + lang + (asr ? "&kind=asr" : "") + "&fmt=json3"), asr);
                    if (!t.isEmpty()) return t;
                } catch (Exception ex) {
                    Logger.printDebug(() -> "Learn: caption langsung gagal", ex);
                }
            }
        }
        return new Transcript(false, new ArrayList<>(), new ArrayList<>());
    }

    private static String post(String videoId) throws Exception {
        String body = "{\"context\":{\"client\":{\"clientName\":\"ANDROID\",\"clientVersion\":\"20.10.38\"}},"
                + "\"videoId\":\"" + videoId + "\"}";
        HttpURLConnection c = (HttpURLConnection) new URL(PLAYER_URL).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(TIMEOUT_MS);
        c.setReadTimeout(TIMEOUT_MS);
        c.setRequestProperty("Content-Type", "application/json");
        c.setRequestProperty("User-Agent", "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip");
        c.setRequestProperty("X-YouTube-Client-Name", "3");
        c.setRequestProperty("X-YouTube-Client-Version", "20.10.38");
        c.setDoOutput(true);
        try (OutputStream os = c.getOutputStream()) {
            os.write(body.getBytes(StandardCharsets.UTF_8));
        }
        if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
        return read(c);
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(TIMEOUT_MS);
        c.setReadTimeout(TIMEOUT_MS);
        c.setRequestProperty("User-Agent", USER_AGENT_WEB);
        try {
            for (Map.Entry<String, String> h : AuthUtils.getRequestHeader().entrySet()) {
                if (h.getValue() != null && !h.getValue().isEmpty()) c.setRequestProperty(h.getKey(), h.getValue());
            }
        } catch (Exception ignored) {
        }
        if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
        return read(c);
    }

    private static String read(HttpURLConnection c) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
            char[] buf = new char[8192];
            int n;
            while ((n = r.read(buf)) > 0) sb.append(buf, 0, n);
        }
        return sb.toString();
    }

    @Nullable
    private static String between(String s, String start, String end) {
        int i = s.indexOf(start);
        if (i < 0) return null;
        i += start.length();
        int j = s.indexOf(end, i);
        return j < 0 ? null : s.substring(i, j);
    }

    /**
     * Paksa Inggris: 1) subtitle Inggris asli, 2) auto-sub (ASR) Inggris,
     * 3) track bahasa lain diterjemahkan otomatis ke Inggris (&tlang=en).
     * Bahasa lain (misalnya Arab) tidak pernah dipakai apa adanya.
     */
    @Nullable
    private static Pick pickTrack(String json) {
        try {
            JSONObject caps = new JSONObject(json).optJSONObject("captions");
            if (caps == null) return null;
            JSONObject r = caps.optJSONObject("playerCaptionsTracklistRenderer");
            if (r == null) return null;
            JSONArray tracks = r.optJSONArray("captionTracks");
            if (tracks == null) return null;
            String manual = null, asr = null, any = null;
            for (int i = 0; i < tracks.length(); i++) {
                JSONObject t = tracks.getJSONObject(i);
                String base = t.optString("baseUrl");
                if (base.isEmpty() || base.contains("variant=gemini")) continue;
                String lang = t.optString("languageCode");
                boolean auto = "asr".equals(t.optString("kind")) || t.optString("vssId").startsWith("a.");
                boolean en = lang.startsWith("en");
                if (en && !auto && manual == null) manual = base;
                else if (en && auto && asr == null) asr = base;
                if (any == null) any = base;
            }
            if (manual != null) return new Pick(manual, false, false);
            if (asr != null) return new Pick(asr, true, false);
            return any != null ? new Pick(any + "&tlang=en", false, true) : null;
        } catch (Exception ex) {
            return null;
        }
    }

    private static Transcript parseJson3(String json, boolean asr) throws Exception {
        JSONArray events = new JSONObject(json).optJSONArray("events");
        List<LearnSegmenter.Word> words = new ArrayList<>();
        List<Cue> lines = new ArrayList<>();
        if (events == null) return new Transcript(asr, words, lines);
        long lastStart = -1;
        String lastText = "";
        for (int i = 0; i < events.length(); i++) {
            JSONObject e = events.getJSONObject(i);
            if (e.optInt("aAppend", 0) == 1) continue;
            JSONArray segs = e.optJSONArray("segs");
            if (segs == null) continue;
            long start = e.optLong("tStartMs", -1);
            if (start < 0) continue;
            long dur = e.optLong("dDurationMs", 2000);
            if (asr) {
                for (int j = 0; j < segs.length(); j++) {
                    JSONObject sg = segs.getJSONObject(j);
                    String t = sg.optString("utf8", "").replace('\n', ' ').trim();
                    if (t.isEmpty()) continue;
                    long ws = start + sg.optLong("tOffsetMs", 0);
                    if (ws == lastStart && t.equals(lastText)) continue; // buang duplikat
                    lastStart = ws;
                    lastText = t;
                    words.add(new LearnSegmenter.Word(ws, t));
                }
            } else {
                StringBuilder sb = new StringBuilder();
                for (int j = 0; j < segs.length(); j++) sb.append(segs.getJSONObject(j).optString("utf8", ""));
                String text = sb.toString().replace('\n', ' ').replace(">>", "")
                        .replaceAll("\\[[^]]*]", "").replaceAll("[\u266a\u266b\u2669]", "")
                        .replaceAll("\\s+", " ").trim();
                if (!text.isEmpty()) lines.add(new Cue(start, start + dur, text));
            }
        }
        if (asr) {
            Collections.sort(words, new Comparator<LearnSegmenter.Word>() {
                @Override
                public int compare(LearnSegmenter.Word a, LearnSegmenter.Word b) {
                    return Long.compare(a.startMs, b.startMs);
                }
            });
        }
        return new Transcript(asr, words, lines);
    }
}
