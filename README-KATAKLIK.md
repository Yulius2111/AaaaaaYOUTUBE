# KataKlik learn mode v2 untuk RVX (anddea/revanced-patches)

## Pakai
- Landscape, ketuk layar -> tombol ":" di barisan tombol atas. Ketuk = ON (kotak biru) / OFF (transparan).
- TAHAN tombol ":" = Pengaturan (font, latar, garis tepi, bayangan, riwayat kata, export Excel).
- ON: caption YouTube bawaan tidak dinyalakan otomatis; subtitle KataKlik tampil, selalu Inggris
  (subtitle asli Inggris -> auto-sub Inggris -> terjemahan otomatis ke Inggris; tidak pernah Arab dll).
- Ketuk kata: kata hijau, video pause, gelembung arti runcing. Ketuk di luar: lanjut.

## Isi pengaturan (disimpan permanen)
Ukuran font, latar hitam subtitle (0-100%), garis tepi kata, bayangan, Riwayat kata (hapus satu / hapus semua),
Export Excel (-> Download/KataKlik_YouTube.xlsx), Kembalikan tampilan standar.

## File baru
patches/.../learnmode/LearnModePatch.kt, extensions/.../patches/learn/*, extensions/.../videoplayer/LearnModeButton.java,
resources di patches/src/main/resources/youtube/learnmode/ (ikon, layout tombol, kamus ~3 MB).
## File RVX yang diubah (1 baris logika)
extensions/shared/.../patches/AutoCaptionsPatch.java : caption otomatis YouTube mati saat mode belajar ON.

Belum dikompilasi/diuji di perangkat.
