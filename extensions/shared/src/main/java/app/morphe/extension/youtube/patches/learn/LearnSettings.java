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
                .putInt("outlineHalfDp", OUTLINE_DEFAULT).putInt("shadow", SHADOW_DEFAULT).apply();
    }
}
