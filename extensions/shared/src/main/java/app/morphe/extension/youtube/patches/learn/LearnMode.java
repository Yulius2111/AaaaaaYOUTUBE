package app.morphe.extension.youtube.patches.learn;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.CharacterStyle;
import android.text.style.ClickableSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.morphe.extension.shared.utils.Logger;
import app.morphe.extension.shared.utils.Utils;
import app.morphe.extension.youtube.shared.VideoInformation;

/**
 * Mode belajar KataKlik di dalam YouTube.
 * ON + landscape: caption Inggris digambar ulang di overlay, tiap kata bisa diketuk.
 * Ketuk kata = kata jadi hijau, video pause, gelembung arti runcing di atas kata.
 * Ketuk di luar = lanjut. Tampilan diatur lewat LearnSettings (tahan tombol ":").
 */
@SuppressWarnings("unused")
public final class LearnMode {
    private static final String PREFS = "morphe_learn_mode";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_HINT_SHOWN = "hintShown";
    private static final Pattern WORD = Pattern.compile("[A-Za-z]+(?:['\u2019][A-Za-z]+)*");
    private static final int TICK_MS = 120;
    /** Caption muncul sedikit lebih awal (sama seperti sinkron +0,2 dtk di KataKlik v3). */
    private static final long SHIFT_MS = 200;
    private static final int GREEN = Color.parseColor("#4DB88A");
    private static final String SAMPLE = "You're out of your league.";

    private static final Handler UI = new Handler(Looper.getMainLooper());

    private static boolean ticking = false;
    private static String loadedVideoId = null;
    private static volatile List<LearnCaptions.Cue> cues = null;

    // Estimasi waktu: VideoInformation.getVideoTime() hanya diperbarui sekitar 1x/detik.
    private static long lastReportedTime = -1;
    private static long lastReportedAt = 0;

    private static FrameLayout overlay;
    private static CaptionText captionView;
    private static Bubble bubble;
    private static boolean popupOpen = false;
    private static boolean settingsOpen = false;
    private static String shownText = "";
    private static int selStart = -1, selEnd = -1;

    private LearnMode() {}

    // ------------------------------------------------------------ status

    private static SharedPreferences prefs() {
        return Utils.getContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Juga dipanggil dari hook caption YouTube: mode ON = caption bawaan YouTube dimatikan. */
    public static boolean isEnabled() {
        try {
            return prefs().getBoolean(KEY_ENABLED, false);
        } catch (Exception ex) {
            return false;
        }
    }

    /** @return status baru. */
    public static boolean toggle() {
        boolean on = !isEnabled();
        prefs().edit().putBoolean(KEY_ENABLED, on).apply();
        if (on) {
            LearnDictionary.loadAsync();
            startTicking();
            if (!prefs().getBoolean(KEY_HINT_SHOWN, false)) {
                prefs().edit().putBoolean(KEY_HINT_SHOWN, true).apply();
                Toast.makeText(Utils.getContext(),
                        "Mode belajar ON. Tahan tombol : untuk pengaturan.", Toast.LENGTH_LONG).show();
            }
        } else {
            clearSelection();
            closePopup(true);
            hideCaption();
        }
        return on;
    }

    /** Dipanggil sekali saat tombol dibuat (pemutar siap). */
    public static void onPlayerReady() {
        if (isEnabled()) {
            LearnDictionary.loadAsync();
            startTicking();
        }
    }

    // ------------------------------------------------------------ pengaturan

    /** Dialog pengaturan terbuka: tahan caption supaya perubahan langsung terlihat. */
    static void setSettingsOpen(boolean open) {
        settingsOpen = open;
        if (open) {
            if (shownText.isEmpty()) showCaption(SAMPLE);
            else applyStyle();
        } else {
            clearSelection();
            hideCaption();
        }
    }

    /** Terapkan font, latar, garis tepi, dan bayangan terbaru ke overlay. */
    static void applyStyle() {
        if (captionView == null) return;
        Context c = captionView.getContext();
        captionView.setTextSize(TypedValue.COMPLEX_UNIT_SP, LearnSettings.fontSp());
        int a = Math.round(255f * LearnSettings.bgPercent() / 100f);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(a, 0, 0, 0));
        bg.setCornerRadius(dp(c, 6));
        captionView.setBackground(bg);
        int pad = Math.round(LearnSettings.outlinePx() + LearnSettings.shadowPx());
        captionView.setPadding(dp(c, 10) + pad, dp(c, 4) + pad, dp(c, 10) + pad, dp(c, 4) + pad);
        renderCaption();
        captionView.invalidate();
    }

    // ------------------------------------------------------------ ticker

    private static void startTicking() {
        if (ticking) return;
        ticking = true;
        UI.post(new Runnable() {
            @Override
            public void run() {
                if (!isEnabled()) {
                    ticking = false;
                    return;
                }
                try {
                    tick();
                } catch (Exception ex) {
                    Logger.printException(() -> "Learn tick gagal", ex);
                }
                UI.postDelayed(this, TICK_MS);
            }
        });
    }

    private static boolean isLandscape() {
        Activity a = Utils.getActivity();
        return a != null
                && a.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    private static void tick() {
        if (popupOpen || settingsOpen) return; // caption sedang ditahan

        String id = VideoInformation.getVideoId();
        if (id != null && !id.isEmpty() && !id.equals(loadedVideoId)) {
            loadedVideoId = id;
            cues = null;
            lastReportedTime = -1;
            final String fetchId = id;
            Utils.runOnBackgroundThread(() -> {
                List<LearnCaptions.Cue> result = LearnCaptions.fetch(fetchId);
                if (fetchId.equals(loadedVideoId)) cues = result;
            });
        }

        List<LearnCaptions.Cue> list = cues;
        if (list == null || list.isEmpty() || !isLandscape()) {
            hideCaption();
            return;
        }

        long t = estimateTimeMs();
        if (t < 0) return;
        t += SHIFT_MS;

        String text = "";
        for (LearnCaptions.Cue c : list) {
            if (t >= c.startMs && t <= c.endMs) {
                text = c.text;
                break;
            }
            if (c.startMs > t) break;
        }
        if (text.isEmpty()) {
            hideCaption();
        } else if (!text.equals(shownText)) {
            showCaption(text);
        }
    }

    private static long estimateTimeMs() {
        long reported = VideoInformation.getVideoTime();
        if (reported < 0) return -1;
        long now = SystemClock.uptimeMillis();
        if (reported != lastReportedTime) {
            lastReportedTime = reported;
            lastReportedAt = now;
        }
        long elapsed = Math.min(1000, now - lastReportedAt);
        boolean playing;
        try {
            playing = VideoInformation.isPlayerPlaying();
        } catch (Exception ex) {
            playing = true;
        }
        float speed = VideoInformation.getPlaybackSpeed();
        return reported + (playing ? (long) (elapsed * (speed > 0 ? speed : 1f)) : 0);
    }

    // ------------------------------------------------------------ overlay

    private static void ensureOverlay() {
        Activity a = Utils.getActivity();
        if (a == null) return;
        if (overlay != null && overlay.getParent() != null && overlay.getContext() == a) return;

        overlay = new FrameLayout(a);

        captionView = new CaptionText(a);
        captionView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        captionView.setGravity(Gravity.CENTER);
        captionView.setMovementMethod(LinkMovementMethod.getInstance());
        captionView.setHighlightColor(Color.TRANSPARENT);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        cp.bottomMargin = dp(a, 64);
        cp.leftMargin = cp.rightMargin = dp(a, 48);
        overlay.addView(captionView, cp);

        bubble = new Bubble(a);
        bubble.setTextColor(Color.WHITE);
        bubble.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        bubble.setGravity(Gravity.CENTER);
        bubble.setMaxWidth(dp(a, 380));
        bubble.setVisibility(View.GONE);
        overlay.addView(bubble, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Sentuhan yang tidak kena kata/gelembung: kalau popup terbuka -> tutup & lanjut putar.
        // Kalau tidak, dilewatkan (return false) ke pemutar YouTube.
        overlay.setOnTouchListener((v, e) -> {
            if (popupOpen && e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                closePopup(true);
                return true;
            }
            return false;
        });

        ViewGroup content = a.findViewById(android.R.id.content);
        content.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        applyStyle();
    }

    private static void showCaption(String text) {
        ensureOverlay();
        if (captionView == null) return;
        shownText = text;
        clearSelection();
        applyStyle();
        captionView.setVisibility(View.VISIBLE);
    }

    private static void hideCaption() {
        shownText = "";
        if (captionView != null) captionView.setVisibility(View.GONE);
        if (bubble != null) bubble.setVisibility(View.GONE);
    }

    private static void clearSelection() {
        selStart = selEnd = -1;
    }

    /** Susun ulang teks: gaya dasar + kata terpilih hijau + span klik per kata. */
    private static void renderCaption() {
        if (captionView == null || shownText.isEmpty()) return;
        final String text = shownText;
        final int len = text.length();
        SpannableString sp = new SpannableString(text);
        if (selStart >= 0 && selEnd <= len && selStart < selEnd) {
            if (selStart > 0) sp.setSpan(new PassSpan(captionView, false), 0, selStart, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sp.setSpan(new PassSpan(captionView, true), selStart, selEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (selEnd < len) sp.setSpan(new PassSpan(captionView, false), selEnd, len, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        } else {
            sp.setSpan(new PassSpan(captionView, false), 0, len, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        Matcher m = WORD.matcher(text);
        while (m.find()) {
            final String word = m.group();
            final int start = m.start();
            final int end = m.end();
            sp.setSpan(new ClickableSpan() {
                @Override
                public void onClick(View v) {
                    onWordTapped(word, start, end);
                }

                @Override
                public void updateDrawState(TextPaint ds) {
                    // warna & garis diatur PassSpan
                }
            }, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        captionView.setText(sp);
    }

    // ------------------------------------------------------------ popup

    private static void onWordTapped(String word, int start, int end) {
        if (captionView == null || bubble == null) return;
        if (!settingsOpen) VideoInformation.setPlayerPlaying(false);
        popupOpen = true;
        selStart = start;
        selEnd = end;
        renderCaption();

        String meaning = LearnDictionary.lookup(word);
        if (meaning != null) {
            LearnHistory.add(word.toLowerCase(), meaning);
        } else {
            meaning = LearnDictionary.isReady() ? "\u2013" : "Kamus masih dimuat\u2026";
        }
        bubble.setText(meaning);
        bubble.setVisibility(View.VISIBLE);

        final int s = start, e = end;
        bubble.post(() -> positionBubble(s, e));
    }

    private static void positionBubble(int start, int end) {
        Layout layout = captionView.getLayout();
        if (layout == null || bubble == null || overlay == null) return;
        final int line = layout.getLineForOffset(start);
        final float cx = (layout.getPrimaryHorizontal(start) + layout.getPrimaryHorizontal(end)) / 2f;
        final int[] cloc = new int[2];
        final int[] oloc = new int[2];
        captionView.getLocationInWindow(cloc);
        overlay.getLocationInWindow(oloc);
        final float anchorX = cloc[0] - oloc[0] + captionView.getTotalPaddingLeft() + cx;
        final float wordTop = cloc[1] - oloc[1] + captionView.getTotalPaddingTop() + layout.getLineTop(line);
        final int margin = dp(captionView.getContext(), 8);
        float x = Math.max(margin, Math.min(anchorX - bubble.getWidth() / 2f,
                overlay.getWidth() - bubble.getWidth() - margin));
        float y = Math.max(margin, wordTop - bubble.getHeight() - dp(captionView.getContext(), 2));
        bubble.setX(x);
        bubble.setY(y);
        bubble.setArrowX(anchorX - x);
    }

    private static void closePopup(boolean resume) {
        boolean wasOpen = popupOpen;
        popupOpen = false;
        if (bubble != null) bubble.setVisibility(View.GONE);
        if (wasOpen) {
            clearSelection();
            renderCaption();
            if (resume && !settingsOpen) VideoInformation.setPlayerPlaying(true);
        }
    }

    private static int dp(Context c, int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    // ------------------------------------------------------------ view khusus

    /** TextView dengan garis tepi (outline): digambar dua kali, garis lalu isi. */
    static final class CaptionText extends TextView {
        volatile boolean strokePass = false;

        CaptionText(Context c) {
            super(c);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (LearnSettings.outlinePx() > 0f) {
                strokePass = true;
                super.onDraw(canvas);
                strokePass = false;
            }
            super.onDraw(canvas);
        }
    }

    /** Mengatur warna/garis/bayangan per putaran gambar. */
    static final class PassSpan extends CharacterStyle {
        private final CaptionText view;
        private final boolean selected;

        PassSpan(CaptionText view, boolean selected) {
            this.view = view;
            this.selected = selected;
        }

        @Override
        public void updateDrawState(TextPaint ds) {
            final float outline = LearnSettings.outlinePx();
            final float shadow = LearnSettings.shadowPx();
            if (view.strokePass) {
                ds.setStyle(Paint.Style.STROKE);
                ds.setStrokeWidth(outline * 2f);
                ds.setStrokeJoin(Paint.Join.ROUND);
                ds.setColor(Color.BLACK);
                if (shadow > 0f) ds.setShadowLayer(shadow, shadow / 3f, shadow / 3f, Color.BLACK);
            } else {
                ds.setStyle(Paint.Style.FILL);
                ds.setColor(selected ? GREEN : Color.WHITE);
                if (outline <= 0f && shadow > 0f) {
                    ds.setShadowLayer(shadow, shadow / 3f, shadow / 3f, Color.BLACK);
                } else {
                    ds.clearShadowLayer();
                }
            }
        }
    }

    /** Gelembung arti dengan ujung runcing ke bawah (menunjuk kata yang diketuk). */
    static final class Bubble extends TextView {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rect = new RectF();
        private final int arrowH;
        private final int arrowW;
        private final int radius;
        private float arrowX = -1f;

        Bubble(Context c) {
            super(c);
            setWillNotDraw(false);
            paint.setColor(Color.parseColor("#3B4658"));
            arrowH = dp(c, 9);
            arrowW = dp(c, 9);
            radius = dp(c, 14);
            setPadding(dp(c, 22), dp(c, 8), dp(c, 22), dp(c, 8) + arrowH);
        }

        void setArrowX(float x) {
            arrowX = x;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final float w = getWidth();
            final float h = getHeight() - arrowH;
            rect.set(0, 0, w, h);
            path.reset();
            path.addRoundRect(rect, radius, radius, Path.Direction.CW);
            float ax = arrowX < 0 ? w / 2f
                    : Math.max(radius + arrowW, Math.min(w - radius - arrowW, arrowX));
            path.moveTo(ax - arrowW, h - 1);
            path.lineTo(ax, h + arrowH);
            path.lineTo(ax + arrowW, h - 1);
            path.close();
            canvas.drawPath(path, paint);
            super.onDraw(canvas);
        }
    }
}
