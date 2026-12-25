package app.morphe.extension.youtube.patches.learn;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

import app.morphe.extension.shared.utils.Logger;
import app.morphe.extension.shared.utils.Utils;

/** Dialog pengaturan mode belajar: tampilan subtitle, riwayat kata, export Excel. */
public final class LearnSettingsDialog {
    private static final int PANEL = Color.parseColor("#F2202530");
    private static final int ACCENT = Color.parseColor("#4DB88A");

    private LearnSettingsDialog() {}

    private interface IntChange {
        void on(int value);
    }

    private interface Fmt {
        String of(int value);
    }

    /**
     * Dibuka dengan menahan tombol ":". Paling atas: tombol Scrape + Refresh subtitle, lalu status (2 baris),
     * lalu pengaturan inti: Layer 2, tampilan subtitle, model terjemahan, riwayat kata.
     */
    public static void show() {
        final Activity a = Utils.getActivity();
        if (a == null) return;
        try {
            final Dialog d = newDialog(a, false);
            final LinearLayout root = column(a);
            root.addView(title(a, "Pengaturan Mode Belajar"));

            // ---- PALING ATAS: Scrape ulang + Refresh subtitle
            Button scrapeTop = button(a, "Scrape subtitle", v -> {
                LearnMode.scrapeNow();
                d.dismiss();
            });
            Button refreshTop = button(a, "Refresh subtitle", v -> {
                LearnMode.refreshCaptions();
                d.dismiss();
            });
            tintAccent(scrapeTop);
            tintAccent(refreshTop);
            root.addView(pair(a, scrapeTop, refreshTop));

            // ---- status: cukup 2 baris (subtitle, terjemahan)
            final TextView statusView = text(a, "", 14);
            statusView.setPadding(0, dp(a, 8), 0, dp(a, 2));
            root.addView(statusView);
            final Runnable paintStatus = () -> statusView.setText(
                    LearnMode.shortStatus() + "\n" + LearnTranslate.statusLine());
            paintStatus.run();

            buildSettings(a, d, root);

            // satu pewaktu untuk teks status
            final Runnable[] tick = new Runnable[1];
            tick[0] = () -> {
                paintStatus.run();
                root.postDelayed(tick[0], 700);
            };
            root.postDelayed(tick[0], 700);

            ScrollView sv = new ScrollView(a);
            sv.addView(root);
            d.setContentView(sv);
            d.setOnDismissListener(x -> {
                root.removeCallbacks(tick[0]);
                LearnMode.setSettingsOpen(false);
            });
            LearnMode.setSettingsOpen(true);
            d.show();
            sizeWindow(a, d, 0.42f);
        } catch (Exception ex) {
            Logger.printException(() -> "Dialog pengaturan gagal", ex);
        }
    }

    /** Dua tombol sebaris dengan lebar sama. */
    private static LinearLayout pair(Context c, Button l, Button r) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lpL = new LinearLayout.LayoutParams(0, dp(c, 44), 1f);
        lpL.topMargin = dp(c, 8);
        lpL.rightMargin = dp(c, 4);
        LinearLayout.LayoutParams lpR = new LinearLayout.LayoutParams(0, dp(c, 44), 1f);
        lpR.topMargin = dp(c, 8);
        lpR.leftMargin = dp(c, 4);
        row.addView(l, lpL);
        row.addView(r, lpR);
        return row;
    }

    private static void tint(Button b, boolean selected) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(selected ? ACCENT : Color.parseColor("#3B4658"));
        bg.setCornerRadius(dpPx(b, 10));
        b.setBackground(bg);
    }

    private static void tintAccent(Button b) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#2E7D5B"));
        bg.setCornerRadius(dpPx(b, 10));
        b.setBackground(bg);
    }

    private static int dpPx(View v, int dp) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp,
                v.getResources().getDisplayMetrics()));
    }

    // ------------------------------------------------------------ pengaturan inti

    private static void buildSettings(final Activity a, final Dialog d, LinearLayout root) {
        // ---- Layer 2
        root.addView(title(a, "Subtitle"));
        final Button[] scrapeBtn = new Button[1];
        scrapeBtn[0] = button(a, scrapeLabel(), v -> {
            LearnSettings.setScrapeEnabled(!LearnSettings.scrapeEnabled());
            scrapeBtn[0].setText(scrapeLabel());
        });
        root.addView(scrapeBtn[0]);
        final Button[] modeBtn = new Button[1];
        modeBtn[0] = button(a, layer2ModeLabel(), v -> {
            LearnSettings.setLayer2Mode(LearnSettings.layer2Mode() == LearnSettings.L2_ENGINE
                    ? LearnSettings.L2_NORMAL : LearnSettings.L2_ENGINE);
            modeBtn[0].setText(layer2ModeLabel());
            LearnMode.onLayer2ModeChanged(); // langsung diterapkan, tanpa restart
        });
        root.addView(modeBtn[0]);

        // ---- tampilan
        root.addView(title(a, "Tampilan (v26)"));
        addSlider(root, a, "Ukuran font", LearnSettings.FONT_MIN, LearnSettings.FONT_MAX,
                LearnSettings.fontSp(), v -> v + " sp", v -> {
                    LearnSettings.setFontSp(v);
                    LearnMode.applyStyle();
                });
        addSlider(root, a, "Latar subtitle (hitam)", LearnSettings.BG_MIN, LearnSettings.BG_MAX,
                LearnSettings.bgPercent(), v -> v + "%", v -> {
                    LearnSettings.setBgPercent(v);
                    LearnMode.applyStyle();
                });
        addSlider(root, a, "Posisi subtitle (tinggi dari bawah)", LearnSettings.POS_MIN, LearnSettings.POS_MAX,
                LearnSettings.bottomDp(), v -> v + " dp", v -> {
                    LearnSettings.setBottomDp(v);
                    LearnMode.applyStyle();
                });
        addSlider(root, a, "Panjang subtitle (kecil = pendek, besar = kalimat utuh)",
                LearnSettings.MAXCHARS_MIN, LearnSettings.MAXCHARS_MAX,
                LearnSettings.maxChars(), v -> v + " huruf", v -> {
                    LearnSettings.setMaxChars(v);
                    LearnMode.rebuildCues();
                });
        addSlider(root, a, "Kalimat per tampilan (1 = satu kalimat, 2-3 = gabung)",
                LearnSettings.SENT_MIN, LearnSettings.SENT_MAX,
                LearnSettings.sentenceCount(), v -> v + " kalimat", v -> {
                    LearnSettings.setSentenceCount(v);
                    LearnMode.rebuildCues();
                });
        addSlider(root, a, "Tahan subtitle setelah kalimat selesai", LearnSettings.HOLD_MIN, LearnSettings.HOLD_MAX,
                LearnSettings.holdUnits(), v -> String.valueOf(v / 10f).replace('.', ',') + " dtk", v -> {
                    LearnSettings.setHoldUnits(v);
                    LearnMode.rebuildCues();
                });

        // ---- sumber terjemahan: Gidic offline (utama) / DeepL online / Google ML Kit offline
        root.addView(title(a, "Terjemahan kata"));
        final Button[] srcBtn = new Button[1];
        final LinearLayout extra = column(a);
        final TextView result = text(a, "", 13);
        result.setPadding(0, dp(a, 6), 0, 0);
        srcBtn[0] = button(a, sourceLabel(), v -> {
            int cur = LearnSettings.translateSource();
            LearnSettings.setTranslateSource(cur == LearnSettings.SRC_GIDIC ? LearnSettings.SRC_DEEPL
                    : cur == LearnSettings.SRC_DEEPL ? LearnSettings.SRC_MLKIT : LearnSettings.SRC_GIDIC);
            srcBtn[0].setText(sourceLabel());
            result.setText("");
            fillSourceExtras(a, extra, result);
            LearnTranslate.onSourceChanged();
        });
        root.addView(srcBtn[0]);
        root.addView(extra);
        root.addView(result);
        fillSourceExtras(a, extra, result);

        // ---- riwayat + sisa
        root.addView(pair(a,
                button(a, "Riwayat kata", v -> showHistory()),
                button(a, "Export Excel", v -> export(a))));
        root.addView(pair(a,
                button(a, "Tampilan standar", v -> {
                    LearnSettings.resetStyle();
                    d.dismiss();
                    LearnMode.applyStyle();
                    LearnMode.rebuildCues();
                    show();
                }),
                button(a, "Tutup", v -> d.dismiss())));
    }

    private static String sourceLabel() {
        switch (LearnSettings.translateSource()) {
            case LearnSettings.SRC_DEEPL:
                return "Sumber terjemahan: DEEPL online (ketuk untuk ganti)";
            case LearnSettings.SRC_MLKIT:
                return "Sumber terjemahan: GOOGLE ML KIT offline (ketuk untuk ganti)";
            default:
                return "Sumber terjemahan: GIDIC offline (ketuk untuk ganti)";
        }
    }

    /** Tombol Tes / Unduh sesuai sumber yang dipilih. Hasil tes tampil di bawah tombol. */
    private static void fillSourceExtras(final Activity a, LinearLayout extra, final TextView result) {
        extra.removeAllViews();
        int src = LearnSettings.translateSource();
        if (src == LearnSettings.SRC_DEEPL) {
            extra.addView(button(a, "Tes DeepL", v -> {
                result.setText("Menguji...");
                Utils.runOnBackgroundThread(() -> {
                    final String r = LearnTranslate.testDeepl();
                    Utils.runOnMainThread(() -> result.setText(r));
                });
            }));
        } else if (src == LearnSettings.SRC_MLKIT) {
            extra.addView(pair(a,
                    button(a, "Unduh model", v -> {
                        result.setText("Mengunduh model Indonesia (~30 MB)... butuh internet, sekali saja");
                        Utils.runOnBackgroundThread(() -> {
                            final String r = LearnMlKit.downloadModels();
                            Utils.runOnMainThread(() -> result.setText(r));
                        });
                    }),
                    button(a, "Tes ML Kit", v -> {
                        result.setText("Menguji...");
                        Utils.runOnBackgroundThread(() -> {
                            final String r = LearnMlKit.selfTest();
                            Utils.runOnMainThread(() -> result.setText(r));
                        });
                    })));
            addMlManager(a, extra, result);
        }
    }

    // ------------------------------------------------------------ pengelola model ML Kit

    private static String mb(long bytes) {
        return String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0);
    }

    /** Pengelola model seperti di app Kamus: status + Unduh/Hapus per bahasa, Wi-Fi saja, ukuran, cache, Cek. */
    private static void addMlManager(final Activity a, LinearLayout extra, final TextView result) {
        final String[] langs = {"en", "id"};
        final String[] names = {"Inggris", "Indonesia"};
        final TextView[] info = new TextView[2];
        final Button[] btn = new Button[2];
        final boolean[] have = new boolean[2];
        final TextView totals = text(a, "Model: ...", 14);
        totals.setPadding(0, dp(a, 8), 0, 0);

        final Button[] wifi = new Button[1];
        wifi[0] = button(a, "", v -> {
            LearnSettings.setMlWifiOnly(!LearnSettings.mlWifiOnly());
            wifi[0].setText("Unduh hanya lewat Wi-Fi: " + (LearnSettings.mlWifiOnly() ? "ON" : "OFF"));
        });
        wifi[0].setText("Unduh hanya lewat Wi-Fi: " + (LearnSettings.mlWifiOnly() ? "ON" : "OFF"));
        extra.addView(wifi[0]);

        final Runnable[] refresh = new Runnable[1];
        for (int i = 0; i < 2; i++) {
            final int idx = i;
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            info[i] = text(a, names[i] + "\nmemeriksa...", 14);
            row.addView(info[i], new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            btn[i] = button(a, "...", v -> {
                btn[idx].setEnabled(false);
                final boolean del = have[idx];
                info[idx].setText(names[idx] + (del ? "\nmenghapus..." : "\nmengunduh..."));
                final boolean wifiOnly = LearnSettings.mlWifiOnly();
                Utils.runOnBackgroundThread(() -> {
                    final String err = del ? LearnMlKit.deleteLang(langs[idx])
                            : LearnMlKit.downloadLang(langs[idx], wifiOnly);
                    Utils.runOnMainThread(() -> {
                        result.setText(err == null ? "" : "Gagal (" + names[idx] + "): " + err);
                        refresh[0].run();
                    });
                });
            });
            btn[i].setLayoutParams(new LinearLayout.LayoutParams(dp(a, 110), dp(a, 44)));
            row.addView(btn[i]);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(a, 8);
            extra.addView(row, lp);
        }
        extra.addView(totals);

        refresh[0] = () -> Utils.runOnBackgroundThread(() -> {
            final boolean[] ok = new boolean[2];
            final long[] sz = new long[2];
            for (int i = 0; i < 2; i++) {
                try {
                    ok[i] = LearnMlKit.isDownloaded(langs[i]);
                } catch (Throwable ignored) {
                }
                sz[i] = LearnMlKit.sizeOf(langs[i]);
            }
            final long total = LearnMlKit.totalSize(), cache = LearnMlKit.cacheSize();
            Utils.runOnMainThread(() -> {
                for (int i = 0; i < 2; i++) {
                    have[i] = ok[i];
                    info[i].setText(names[i] + "\n" + (ok[i] ? "\u2713 " + mb(sz[i]) : "belum diunduh"));
                    btn[i].setText(ok[i] ? "Hapus" : "Unduh");
                    btn[i].setEnabled(true);
                }
                totals.setText("Model: " + mb(total) + "\nCache: " + mb(cache));
            });
        });

        extra.addView(pair(a,
                button(a, "Bersihkan cache", v -> Utils.runOnBackgroundThread(() -> {
                    LearnMlKit.clearCache();
                    Utils.runOnMainThread(() -> refresh[0].run());
                })),
                button(a, "Cek", v -> refresh[0].run())));
        refresh[0].run();
    }

    // ------------------------------------------------------------ riwayat

    private static void showHistory() {
        final Activity a = Utils.getActivity();
        if (a == null) return;
        final Dialog d = newDialog(a, true);
        final LinearLayout root = column(a);
        ScrollView sv = new ScrollView(a);
        sv.addView(root);
        d.setContentView(sv);
        fillHistory(d, root, a);
        d.show();
        sizeWindow(a, d, 0.55f);
    }

    private static void fillHistory(final Dialog d, final LinearLayout root, final Activity a) {
        root.removeAllViews();
        final List<LearnHistory.Entry> items = LearnHistory.all();
        root.addView(title(a, "Riwayat kata (" + items.size() + ")"));
        if (items.isEmpty()) {
            TextView t = text(a, "Belum ada kata. Ketuk kata di subtitle saat mode belajar ON.", 15);
            t.setPadding(0, dp(a, 8), 0, dp(a, 8));
            root.addView(t);
        }
        for (final LearnHistory.Entry e : items) {
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(a, 4), 0, dp(a, 4));

            TextView t = text(a, e.word + "  \u2192  " + e.meaning, 16);
            row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView del = text(a, "\u2715", 18);
            del.setPadding(dp(a, 14), dp(a, 6), dp(a, 14), dp(a, 6));
            del.setOnClickListener(v -> {
                LearnHistory.remove(e.word);
                fillHistory(d, root, a);
            });
            row.addView(del);
            root.addView(row);
        }
        root.addView(button(a, "Export Excel", v -> export(a)));
        root.addView(button(a, "Hapus semua", v -> {
            if (LearnHistory.all().isEmpty()) return;
            new AlertDialog.Builder(a)
                    .setMessage("Hapus semua kata di riwayat?")
                    .setPositiveButton("Hapus", (dlg, w) -> {
                        LearnHistory.clear();
                        fillHistory(d, root, a);
                    })
                    .setNegativeButton("Batal", null)
                    .show();
        }));
        root.addView(button(a, "Tutup", v -> d.dismiss()));
    }

    private static void export(Activity a) {
        try {
            if (LearnHistory.all().isEmpty()) {
                Toast.makeText(a, "Riwayat masih kosong.", Toast.LENGTH_SHORT).show();
                return;
            }
            String where = LearnHistory.exportXlsx(a);
            Toast.makeText(a, "Tersimpan: " + where, Toast.LENGTH_LONG).show();
        } catch (Exception ex) {
            Logger.printException(() -> "Export gagal", ex);
            Toast.makeText(a, "Export gagal: " + ex.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private static String middleLabel() {
        return "Posisi subtitle: " + (LearnSettings.captionMiddle() ? "TENGAH" : "BAWAH");
    }

    private static String scrapeLabel() {
        return "Layer 2 (auto-sub latar belakang): " + (LearnSettings.scrapeEnabled() ? "ON" : "OFF");
    }

    private static String layer2ModeLabel() {
        return LearnSettings.layer2Mode() == LearnSettings.L2_ENGINE
                ? "Mode Layer 2: ENGINE (Clean-Auto-Subs asli, Python)"
                : "Mode Layer 2: NORMAL (tap biasa, tanpa engine)";
    }

    private static String compareLabel() {
        return "Bandingkan ENGINE (\u25B2 atas) dan NORMAL (\u25BC bawah): "
                + (LearnSettings.compareMode() ? "ON" : "OFF");
    }

    private static String layer2HoldLabel() {
        return "Tahan subtitle sampai teks berikutnya (Layer 2): "
                + (LearnSettings.layer2HoldUntilNext() ? "ON" : "OFF");
    }

    private static String showWindowLabel() {
        return "Tampilkan jendela Layer 2: " + (LearnSettings.scrapeShowWindow() ? "ON" : "OFF")
                + " (berlaku scrape berikutnya)";
    }

    // ------------------------------------------------------------ pembantu UI

    private static Dialog newDialog(Activity a, boolean dim) {
        Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        Window w = d.getWindow();
        if (w != null) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(PANEL);
            bg.setCornerRadius(dp(a, 16));
            w.setBackgroundDrawable(bg);
            if (!dim) w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        return d;
    }

    private static void sizeWindow(Activity a, Dialog d, float widthFraction) {
        Window w = d.getWindow();
        if (w == null) return;
        int sw = a.getResources().getDisplayMetrics().widthPixels;
        int sh = a.getResources().getDisplayMetrics().heightPixels;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams();
        lp.copyFrom(w.getAttributes());
        lp.width = Math.round(sw * widthFraction);
        lp.height = Math.round(sh * 0.92f);
        lp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        w.setAttributes(lp);
    }

    private static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(c, 18), dp(c, 14), dp(c, 18), dp(c, 14));
        return l;
    }

    private static TextView text(Context c, String s, int sp) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        return t;
    }

    private static TextView title(Context c, String s) {
        TextView t = text(c, s, 18);
        t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setPadding(0, 0, 0, dp(c, 8));
        return t;
    }

    private static Button button(Context c, String label, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#3B4658"));
        bg.setCornerRadius(dp(c, 10));
        b.setBackground(bg);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 44));
        lp.topMargin = dp(c, 8);
        b.setLayoutParams(lp);
        return b;
    }

    private static void addSlider(LinearLayout parent, Context c, String label, final int min, final int max,
                                  int value, final Fmt fmt, final IntChange change) {
        final TextView head = text(c, label + ": " + fmt.of(value), 15);
        head.setPadding(0, dp(c, 10), 0, 0);
        parent.addView(head);
        SeekBar sb = new SeekBar(c);
        sb.setMax(max - min);
        sb.setProgress(value - min);
        sb.getProgressDrawable().setTint(ACCENT);
        sb.getThumb().setTint(ACCENT);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                int v = progress + min;
                head.setText(label + ": " + fmt.of(v));
                if (fromUser) change.on(v);
            }

            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        parent.addView(sb);
    }

    private static int dp(Context c, int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }
}
