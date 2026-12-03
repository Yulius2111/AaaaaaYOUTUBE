package app.morphe.extension.youtube.patches.learn;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.TypedValue;

import app.morphe.extension.shared.utils.Utils;

/** Pengaturan mode belajar. Disimpan permanen di SharedPreferences. */
public final class LearnSettings {
    private static final String PREFS = "morphe_learn_mode";

    public static final int FONT_MIN = 12, FONT_MAX = 40, FONT_DEFAULT = 20;
    public static final int BG_MIN = 0, BG_MAX = 100, BG_DEFAULT = 45;
    /** Garis tepi dalam satuan 0,5 dp. */
    public static final int OUTLINE_MIN = 0, OUTLINE_MAX = 12, OUTLINE_DEFAULT = 2;
    public static final int SHADOW_MIN = 0, SHADOW_MAX = 20, SHADOW_DEFAULT = 4;
    /** Panjang maksimum satu subtitle (karakter). Kecil = potongan pendek, besar = satu kalimat utuh. */
    public static final int MAXCHARS_MIN = 40, MAXCHARS_MAX = 220, MAXCHARS_DEFAULT = 120;
    /** Posisi subtitle: jarak dari tepi bawah layar (dp). Besar = lebih ke atas. */
    public static final int POS_MIN = 0, POS_MAX = 240, POS_DEFAULT = 64;
    /** Tap to seek: lompat maju/mundur, satuan 0,5 detik (2 = 1 dtk ... 10 = 5 dtk). */
    public static final int SEEK_MIN = 2, SEEK_MAX = 10, SEEK_DEFAULT = 4;
    /** Tahan subtitle setelah kalimat selesai, satuan 100 ms. */
    public static final int HOLD_MIN = 0, HOLD_MAX = 20, HOLD_DEFAULT = 5;

    private LearnSettings() {}

    private static SharedPreferences p() {
        return Utils.getContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static int fontSp() { return p().getInt("fontSp", FONT_DEFAULT); }
    public static void setFontSp(int v) { p().edit().putInt("fontSp", v).apply(); }

    /** Opasitas latar subtitle 0..100 (%). */
    public static int bgPercent() { return p().getInt("bgPercent", BG_DEFAULT); }
    public static void setBgPercent(int v) { p().edit().putInt("bgPercent", v).apply(); }

    public static int outlineHalfDp() { return p().getInt("outlineHalfDp", OUTLINE_DEFAULT); }
    public static void setOutlineHalfDp(int v) { p().edit().putInt("outlineHalfDp", v).apply(); }

    public static int shadow() { return p().getInt("shadow", SHADOW_DEFAULT); }
    public static void setShadow(int v) { p().edit().putInt("shadow", v).apply(); }

    public static int bottomDp() { return p().getInt("bottomDp", POS_DEFAULT); }
    public static void setBottomDp(int v) { p().edit().putInt("bottomDp", v).apply(); }

    public static int seekHalfSec() { return p().getInt("seekHalfSec", SEEK_DEFAULT); }
    public static void setSeekHalfSec(int v) { p().edit().putInt("seekHalfSec", v).apply(); }
    public static long seekMs() { return seekHalfSec() * 500L; }

    public static int maxChars() { return p().getInt("maxChars", MAXCHARS_DEFAULT); }
    public static void setMaxChars(int v) { p().edit().putInt("maxChars", v).apply(); }

    public static int holdUnits() { return p().getInt("holdUnits", HOLD_DEFAULT); }
    public static void setHoldUnits(int v) { p().edit().putInt("holdUnits", v).apply(); }
    public static long holdMs() { return holdUnits() * 100L; }

    public static float outlinePx() {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, outlineHalfDp() / 2f,
                Utils.getContext().getResources().getDisplayMetrics());
    }

    public static float shadowPx() {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, shadow() / 2f,
                Utils.getContext().getResources().getDisplayMetrics());
    }

    public static void resetStyle() {
        p().edit().putInt("fontSp", FONT_DEFAULT).putInt("bgPercent", BG_DEFAULT)
                .putInt("outlineHalfDp", OUTLINE_DEFAULT).putInt("shadow", SHADOW_DEFAULT)
                .putInt("maxChars", MAXCHARS_DEFAULT).putInt("holdUnits", HOLD_DEFAULT)
                .putInt("bottomDp", POS_DEFAULT).putInt("seekHalfSec", SEEK_DEFAULT).apply();
    }
}
