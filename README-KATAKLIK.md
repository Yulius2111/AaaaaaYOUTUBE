# KlikTube learn mode (update v3) untuk RVX

Aplikasi hasil patch bernama **KlikTube** dengan ikon hijau (preset "kliktube" di Custom branding).

## Perilaku
- Layar POTRET: tombol ":" OFF, caption YouTube normal.
- Layar LANDSCAPE/fullscreen: tombol ":" otomatis ON (kotak biru), caption YouTube tidak dinyalakan otomatis,
  subtitle KlikTube tampil (selalu Inggris: asli -> auto-sub Inggris -> terjemahan otomatis ke Inggris).
- Subtitle disusun per KALIMAT (titik/tanda tanya/seru dari auto-sub), kalimat pendek tampil apa adanya,
  cerita panjang tampil panjang. Latar hitam per baris seperti CC YouTube.
- Ketuk kata: hijau + video pause + gelembung arti runcing. Ketuk di luar: lanjut.
- Tombol « N dtk / N dtk » (tap to seek) muncul bersama kontrol pemutar.
- Tombol Download YouTube dialihkan ke YTDLnis (popup unduhan muncul dari YTDLnis).
- TAHAN tombol ":" = Pengaturan.

## Pengaturan (tersimpan permanen)
Font, latar subtitle, garis tepi, bayangan, posisi subtitle (naik/turun), tap to seek (1-5 dtk, per 0,5),
panjang subtitle (maks. huruf), tahan setelah kalimat selesai, Refresh subtitle, Download (YTDLnis),
Riwayat kata, Export Excel, Kembalikan tampilan standar.

## Update ZIP ini
Berisi hanya file yang berubah, akar folder `rvx-learn/`. Taruh di repo bersama ZIP lama; workflow mengekstrak
semua ZIP dari yang terlama ke terbaru (yang baru menimpa), lalu build.
Belum dikompilasi/diuji di perangkat.
