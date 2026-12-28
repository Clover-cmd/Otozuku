# GAP_MATRIX — Audit v1 vs referensi dan status v2

> Audit jujur untuk Otozuku v2.0.0. Kredit: Fikri · TikTok @gtfelaina · GitHub Clover-cmd. Lisensi GPL-3.0.
> Syarat: Android 11+ (minSdk 30), Shizuku untuk aksi shell/pengaturan.
>
> Catatan metode: referensi "Vexiro Manager" dinilai dari brief Fikri
> (video yang ia tunjukkan dan keluhannya bahwa v1 2,8 MB terasa
> dangkal), bukan ditonton ulang dalam tugas aset ini. Semua fitur v2
> di bawah adalah implementasi original Otozuku, bukan salinan aset,
> nama, atau kode aplikasi referensi.

## Kenapa v1 terasa dangkal

v1.0.0 sebenarnya punya fondasi nyata (Shizuku, otomasi, App Manager,
Labs, Plugin Manager ZIP, repository JSON, terminal/logcat, profil),
tetapi kedalaman kontennya tipis:

- APK sekitar 2,8 MB (angka dari Fikri) dengan hampir tanpa aset media
  bawaan: tidak ada wallpaper/banner/tema/preview di dalam aplikasi.
- Katalog hardcoded di Kotlin: Labs sekitar 21 tweak, 6 profil,
  daftar debloat kurasi kecil, palet terminal 10 perintah.
- Plugin contoh hanya satu ("Hello Otozuku") di dokumentasi SDK;
  tidak ada plugin bawaan yang berguna sejak instalasi pertama.
- Tidak ada bantuan in-app dwibahasa, database debloat terstruktur,
  atau katalog tema/skrip yang dapat diperbarui sebagai data.
- Library terpusat (akun developer, upload, rating, komentar) belum
  ada; yang berfungsi adalah repository JSON HTTPS tanpa akun.

## Matriks gap

Status: **Aset v2 selesai** = file/data dalam tugas ini selesai dan
tervalidasi JSON; **Perlu wiring** = UI/engine v2 harus membaca aset
ini (tugas agent lain); **Belum live** = butuh deploy/konfigurasi
pemilik proyek; **Tidak dijanjikan** = tidak aman/tidak tersedia lewat
shell ADB biasa.

| Area | v1 (bukti) | Gap vs referensi | Status v2 (tugas aset ini) | Sisa pekerjaan jujur |
|---|---|---|---|---|
| Ukuran & kedalaman konten | APK ±2,8 MB, minim aset | Terasa seperti kerangka, bukan produk lengkap | Aset v2 selesai: 21 gambar prosedural original (0.70 MB), katalog JSON, 8 plugin | Ukuran APK final tergantung wiring + kompresi; jangan padding |
| Dashboard & kesehatan perangkat | Skor kesehatan, mode pengguna, info perangkat | Perlu konten/banner yang hidup | Banner hero + wallpaper + preview tema tersedia | Perlu wiring UI v2 |
| Tema & personalisasi | Aksen Liquid Glass, banner galeri | Tidak ada katalog tema lengkap | Aset v2 selesai: 9 tema (warna kaca, gradasi, fallback Android 11) + 9 preview + 9 wallpaper | Perlu wiring theme engine |
| Labs / tweak | ±21 tweak hardcoded, 6 profil | Katalog tipis, sulit diperluas | Aset v2 selesai: 36 definisi tweak + 14 preset dengan perintah & rollback | Perlu wiring loader katalog; uji OEM nyata |
| App Manager & debloat | Klasifikasi risiko + kurasi kecil di kode | Database package dangkal | Aset v2 selesai: 118 entri terstruktur (aman/hati-hati/dilindungi) + pola + peran dilindungi | Perlu wiring classifier membaca database; label bukan jaminan |
| Plugin bawaan | 1 plugin contoh di docs | Tidak ada nilai sejak instalasi pertama | Aset v2 selesai: 8 plugin original (manifest, ikon, banner, Web UI berguna, README) | Perlu wiring instalasi bawaan dari assets |
| Plugin Manager | ZIP, manifest, izin granular, Web UI, SHA-256 | Sudah kuat di v1 | Format manifest dipertahankan persis (schema 1) | Uji instalasi 8 plugin bawaan di perangkat |
| Library / marketplace | Repository JSON HTTPS berfungsi | Belum ada akun/upload/rating/komentar | Skema Supabase + panduan deploy selesai; indeks library bawaan tersedia | **Belum live**: butuh proyek Supabase, RLS diuji, moderasi |
| Akun developer | Tidak ada | Referensi punya akun/upload | Tabel profiles + peran developer/moderator/admin di skema | Belum live; UI akun belum ada di tugas ini |
| Rating & komentar | Tidak ada | Referensi punya rating/komentar | Tabel ratings/comments + trigger agregat di skema | Belum live |
| Posting komunitas | Tidak ada | Referensi punya feed/posting | Tabel posts + komentar di skema | Belum live; moderasi wajib |
| Rilis & update | Update checker GitHub Releases | Perlu katalog rilis terstruktur | Tabel releases + plugin_versions di skema | Belum live; GitHub Releases tetap jalur resmi saat ini |
| Otomasi | Saat–Jika–Lakukan, variabel, tile | Resep bawaan minim | Plugin Automation Recipes + resep di Web UI | Perlu wiring impor resep ke engine |
| Terminal & skrip | Terminal + palet 10 perintah | Perpustakaan skrip tipis | Aset v2 selesai: 26 skrip read-only terstruktur | Perlu wiring script library |
| Logcat & diagnostik | Logcat, diagnostik, benchmark | Analisis log manual | Plugin Logcat Lens (analisis lokal) + skrip diagnostik | Uji di perangkat nyata |
| Bantuan & i18n | README + SDK di repo | Tidak ada bantuan in-app | Aset v2 selesai: 24 artikel bantuan ID + EN berpasangan | Perlu wiring layar bantuan |
| Widget & tile | Quick Settings tile | Widget layar utama belum ada | Di luar tugas aset ini | Tugas UI v2; jangan klaim sebelum ada |
| Firewall penuh | Tidak ada | Sering diharapkan dari manajer sistem | Tidak dijanjikan lewat shell ADB | Butuh VPN/root/API khusus; jangan tombol palsu |
| Kontrol GPU/thermal OEM | Baca status thermal saja | Referensi mungkin menampilkan kontrol | Tetap baca status; tidak memaksa batas OEM | Hanya bila ada jalur aman & reversibel |
| FPS overlay | Tidak ada | Referensi mungkin punya overlay | Tidak dijanjikan tanpa akses invasif | Riset jalur jujur dulu |
| Signing & distribusi | Debug-signed sideload | Belum siap Play Store | Tidak berubah oleh tugas aset | Butuh release keystore + kebijakan Play |

## Inventaris aset v2 (tugas ini)

- `app/src/main/assets/otozuku/`: themes.json (9 tema), banners.json,
  tweak-presets.json, debloat-database.json, scripts.json,
  help-id.json, help-en.json, library-index.json, previews/*.webp.
- `app/src/main/assets/banners/`: wallpaper per tema + banner lebar
  (WebP prosedural original, bukan padding; lihat ukuran per file di
  banners.json termasuk SHA-256).
- `app/src/main/assets/plugins/`: battery-guardian, dns-switcher,
  refresh-lab, app-freezer, logcat-lens, network-pulse, theme-studio,
  automation-recipes.
- `docs/supabase/schema.sql` + `docs/SUPABASE_SETUP.md`: backend
  **belum live**, tidak ada klaim layanan berjalan.
- `V2AssetsTest.kt`: validasi katalog/plugin/aset dari filesystem.

## Yang belum boleh diklaim

1. Marketplace/akun/rating/komentar/posting **belum live** sampai
   Supabase di-deploy pemilik proyek dan RLS diuji dua akun.
2. Aset katalog belum tentu terbaca UI sampai wiring v2 selesai dan
   diuji; file JSON yang valid bukan bukti fitur tampil.
3. Plugin bawaan belum teruji di perangkat nyata dalam tugas ini.
4. Tweak/refresh rate/DNS dapat ditolak OEM; error harus tampil apa
   adanya.
5. APK tetap debug-signed sampai release keystore disediakan.
