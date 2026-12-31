# Otozuku

**Android bergerak sendiri, lewat Shizuku atau ADB nirkabel.**

![Otozuku v2.0](docs/assets/otozuku-v2-preview.png)

Otozuku adalah pusat kendali Android open source berbasis
[Shizuku](https://shizuku.rikka.app/) dan ADB nirkabel mandiri. Kelola
plugin, tweak Labs, aplikasi, WarnetKu, otomasi **Saat–Jika–Lakukan**, diagnostik,
terminal, Library, dan tema tanpa root.

Dibuat oleh **Fikri** — TikTok [@gtfelaina](https://www.tiktok.com/@gtfelaina) ·
GitHub [Clover-cmd](https://github.com/Clover-cmd)

## Unduh

APK tersedia di [GitHub Releases](https://github.com/Clover-cmd/otozuku/releases).

> Catatan signing: APK ditandatangani dengan debug key untuk
> sideload/testing, belum release-signed dan belum siap Play Store.
> Android mungkin meminta izin "Install unknown apps". Bila signing key
> berubah di versi berikutnya, kamu mungkin perlu uninstall versi lama
> sebelum update.

## v2.4 — Pemasukan dan kembalian bergambar

Tab Pemasukan baru (pemasukan saja, tanpa pengeluaran): total pemasukan hari
ini satu angka besar, perbandingan kemarin, total 7 hari dan bulan ini,
rincian sumber (PC, sewa HP, voucher Wi-Fi, makanan/minuman, print), produk
terlaris, dan history transaksi yang bisa dicari/difilter per periode.
Setiap transaksi pemasukan baru memicu notifikasi berisi nominal dan total
hari ini. Kasir satu layar kini menampilkan total dan kembalian besar,
tombol uang cepat, dan saran pecahan kembalian dengan ilustrasi uang generik
berwarna per nominal (bukan salinan desain uang asli).

## v2.3 — Laporan, internet, asisten, kembalian

Laporan keuangan lengkap (grafik harian 7 hari, mingguan 8 minggu, bulanan
6 bulan, PC terlaris, jam ramai, voucher terlaris, operator terbaik selama
shift, ekspor CSV untuk Excel dan cetak/PDF), pantau internet warnet dari
Bridge (ping TCP, DNS, unduh/unggah HTTP kecil tiap 10 menit, deteksi
putus/lemot, notifikasi HP, riwayat 50 pengukuran), asisten operator dengan
ringkasan pagi otomatis (pendapatan kemarin, PC bermasalah, stok voucher,
perkiraan jam ramai, saran promo), dan kalkulator kembalian di kasir satu
layar (uang diterima, nominal cepat, kembalian, saran pecahan). Pengukuran
internet adalah perkiraan dari PC kasir, bukan jaminan kecepatan paket ISP;
laporan memakai data lokal/manual sampai Smart Billing live terverifikasi.

## v2.2 — Operasi warnet 1-9

Peta PC langsung 7 PC, notifikasi pintar 10/5 menit/habis/tambah dengan jam
tenang, kontrol PC mulai/tambah/stop/pindah/kunci dengan gerbang keamanan
(live terkunci sampai skema Smart Billing terverifikasi di PC kasir; manual
dan simulasi tetap jalan dan ditandai jujur), antrean/booking PC favorit +
panggil WhatsApp, kasir satu layar PC/sewa HP/voucher/makanan/minuman/print
dengan struk WhatsApp/bagikan/cetak, peringatan stok voucher, shift operator
dengan serah terima dan selisih kas, kesehatan PC dari Bridge (suhu/RAM/
storage ditandai belum terbaca, bukan karangan), dan mode pelanggan lewat
kode QR per PC. Preset tetap: 7 PC dan sewa HP Rp3.000/jam, Rp5.000/2 jam;
voucher Rp2.000/4 jam, Rp5.000/hari, Rp10.000/3 hari, Rp18.000/minggu.

## v2.1 — WarnetKu Bridge Smart Billing

WarnetKu Bridge menghubungkan Smart Billing di PC counter Windows ke Otozuku
dengan alur satu klik + scan QR:

1. Jalankan `WarnetKuBridge.exe` di PC counter.
2. Klik **Mulai**.
3. Bridge mencari Smart Billing/SQL Server lokal dan menampilkan QR.
4. Buka Otozuku > WarnetKu > **Smart Billing** > **Scan QR**.
5. Status PC 1–7, sesi, sisa waktu, paket, transaksi, dan pendapatan Smart
   Billing tampil real-time read-only.

Bridge tidak mengubah database Smart Billing. Sewa HP dan voucher tetap manual
dan pendapatannya dipisah agar tidak dobel. Panduan lengkap:
[`docs/SMART_BILLING_BRIDGE.md`](docs/SMART_BILLING_BRIDGE.md).

## Syarat

- Android 11 atau lebih baru.
- Salah satu jalur akses: [Shizuku](https://shizuku.rikka.app/download/)
  berjalan dan memberi izin, atau Wireless Debugging aktif untuk pairing
  ADB nirkabel langsung dari Otozuku.

## v2.0 — pembangunan ulang besar

v1.0 terasa terlalu dangkal untuk label Ultimate. v2.0 memperdalam produk
secara nyata, bukan menggelembungkan APK dengan padding:

- **WarnetKu bawaan** — modul native di dalam Otozuku, bukan tautan:
  dashboard pendapatan/PC/HP/voucher/jam ramai, billing 7 PC default
  (PC 1–PC 7) 1 jam Rp3.000 / 2 jam Rp5.000, sewa HP 1 jam Rp3.000 /
  2 jam Rp5.000 dengan unit yang dapat ditambah, kasir voucher Wi-Fi
  4 jam Rp2.000, 1 hari Rp5.000, 3 hari Rp10.000, 1 minggu Rp18.000,
  stok/kode manual/generate/impor CSV, jual/tandai terpakai/masa berlaku,
  pembayaran tunai/QRIS/manual, struk salin/bagikan, timer dan notifikasi
  billing selesai, riwayat, harga/jumlah PC dapat diubah, backup/impor
  JSON termasuk format WarnetKu lama, Quick Settings tile, widget, dan
  ringkasan di Beranda. Data lokal; sinkronisasi live belum terhubung.
  Panduan: [`docs/WARNETKU.md`](docs/WARNETKU.md).
- **Onboarding + Pusat Akses** — kompatibilitas, izin, pilihan Shizuku atau
  ADB nirkabel, diagnosis Shizuku, deteksi Wireless Debugging, penemuan
  endpoint mDNS, pairing kode 6 digit, input kode lewat notifikasi,
  koneksi TLS, UID/uptime, putus/mulai ulang/hapus identitas, deteksi root
  baca-saja, dan audit log yang dapat dicari.
- **ADB nirkabel nyata** — memakai [Kadb](https://github.com/flyfishxu/Kadb)
  (Apache-2.0) untuk pairing SPAKE2/TLS dan shell Android 11+. Identitas
  host disimpan privat. Semua alat shell Otozuku dapat berjalan lewat
  Shizuku atau koneksi ADB nirkabel aktif.
- **Beranda dan Labs lebih dalam** — dashboard kesehatan, banner preset,
  profil Gaming/Harian/Hemat Daya/Streaming/Kamera/Belajar/Tidur, 14
  kategori Labs, tweak reversibel dengan nilai terbaca/risiko/perintah/
  reset/rollback, katalog preset dan database tweak dalam APK.
- **Plugin Manager + Studio** — galeri banner, pencarian/filter/sortir,
  preview fitur/izin/risiko/hash, swipe install/update, log instalasi,
  Action/Web UI/Update/Hapus, izin granular default-deny, urutan, data/log
  plugin, jadwal, backup/ekspor, rollback versi sebelumnya, template,
  validator, dan packager ZIP.
- **8 plugin bawaan** — Battery Guardian, DNS Switcher, Refresh Lab,
  App Freezer Helper, Logcat Lens, Network Pulse, Theme Studio, dan
  Automation Recipes. Masing-masing memiliki manifest, ikon/banner, Action,
  Web UI, dan README.
- **Library + Developer Console** — katalog plugin/preset/tema, favorit,
  repository resmi GitHub dengan ZIP plugin dan SHA-256, repository kustom,
  cache/fondasi offline, konsol developer lokal, draf metadata, dan klien
  Supabase-ready untuk akun/profil/plugin/postingan. Backend live memerlukan
  project Supabase pemilik; schema/RLS/storage ada di
  [`docs/SUPABASE_SETUP.md`](docs/SUPABASE_SETUP.md).
- **Apps, otomasi, alat** — App Manager multi-select/batch, detail,
  Permission/AppOps, analisis tracker/izin/storage, debloat/restore,
  ekstraksi APK/split; otomasi plugin/profil/tweak/script; diagnostik,
  grafik, logcat, terminal, script, file editor, benchmark, screenshot/
  screen record, input Developer, widget, dan Quick Settings tile.
- **Tema dan aset original** — Graphite, Mocha, Sakura, Lavender, Zamrud,
  Ocean, Sunset, Mono, Dynamic, mode terang/gelap, blur, kelengkungan,
  navigasi samping, banner/wallpaper dan preview tema dalam APK, bantuan
  Indonesia/Inggris, katalog offline, database debloat, dan contoh script.

Matriks gap terhadap aplikasi referensi ada di
[`docs/GAP_MATRIX.md`](docs/GAP_MATRIX.md). Supabase live, rating/komentar,
firewall penuh, kontrol GPU/thermal OEM, dan FPS overlay tidak diklaim
tanpa backend/dukungan nyata.

## v1.0 Ultimate

Otozuku Ultimate mengubah aplikasi otomasi menjadi pusat kontrol Android
non-root yang tetap jujur soal batas Shizuku/ADB:

- **Beranda Ultimate** — skor kesehatan perangkat, mode
  Pemula/Lanjutan/Developer/Gaming, informasi perangkat/kernel/SELinux,
  RAM/storage/baterai/suhu/jaringan, update checker GitHub Releases,
  audit terakhir, banner galeri, dan profil Gaming, Harian, Hemat Daya,
  Streaming, Belajar, serta Tidur dengan preview dan rollback.
- **Labs** — kategori Refresh, Rendering, DNS, Jaringan, Baterai,
  Tampilan, Sentuh, Audio, Database, Thermal, Performa, dan Shell.
  Setiap tweak menampilkan nilai terbaca, penjelasan, risiko, perintah,
  reset, dan error OEM apa adanya.
- **Plugin Manager** — plugin ZIP original dengan manifest tervalidasi,
  preview izin/risiko/hash SHA-256, log instalasi, enable/disable,
  urutan, update, hapus, izin granular default-deny, Action yang
  ditampilkan sebelum jalan, Web UI terisolasi, plugin contoh, dan
  repository katalog JSON HTTPS dengan verifikasi hash. Panduan ada di
  [`docs/plugin-sdk`](docs/plugin-sdk/README.md).
- **Alat** — diagnostik, screenshot/screen record shell, input Developer
  terkonfirmasi, terminal dengan command palette dan blokir perintah
  destruktif, script manager, logcat, Permission/AppOps, analisis
  aplikasi, ekstraksi APK/split, file browser/editor, dan benchmark.
- **Otomasi lanjutan** — trigger Bluetooth, aksi plugin, profil Labs,
  tweak, script tersimpan, variabel `{battery}`, `{charging}`, `{wifi}`,
  dan `{time}`, serta Quick Settings tile.
- **Personalisasi dan backup** — aksen Liquid Glass, navigasi bawah atau
  samping, kepadatan UI, bahasa Indonesia/Inggris untuk navigasi utama,
  banner, dan backup/impor pengaturan Ultimate JSON.

Akun developer, marketplace Supabase, rating/komentar, firewall penuh,
kontrol GPU/thermal OEM, dan FPS overlay belum diklaim live. Repository
JSON publik adalah fondasi Library yang sudah berfungsi; rencana fase
berikutnya ada di [`docs/ROADMAP.md`](docs/ROADMAP.md).

## Fitur v0.1

- **Beranda** — status Shizuku (belum terpasang / belum berjalan / belum
  izin / aktif mode ADB / aktif mode root), rangkaian aktif, profil cepat,
  eksekusi terakhir.
- **Rangkaian** — aturan Saat–Jika–Lakukan dengan CRUD, aktif/nonaktif,
  jalankan manual.
  - Pemicu: manual, jam tertentu, baterai turun/naik ke ambang, charger
    terhubung/terputus, layar menyala/mati, Wi-Fi terhubung/terputus,
    aplikasi dibuka (butuh izin Akses Penggunaan), selesai booting.
  - Kondisi: selalu, mengisi/tidak mengisi daya, layar menyala/mati,
    Wi-Fi terhubung/tidak.
  - Aksi: bekukan aplikasi, aktifkan kembali, paksa berhenti, refresh
    rate, hemat baterai, Private DNS, buka aplikasi, notifikasi,
    jalankan profil, shell command (Mode Ahli).
- **Profil bawaan** — Hemat Baterai, Mode Game, Mode Malam, Fokus.
  Profil bisa dijalankan manual dan menjadi target rangkaian.
- **Jejak** — riwayat eksekusi lokal: waktu, pemicu, aksi, hasil/error,
  dan tombol Pulihkan untuk aksi yang bisa dibatalkan.
- **Keamanan** — label risiko Aman/Hati-hati/Ahli, konfirmasi aksi
  berisiko pertama, shell bebas hanya di Mode Ahli, aplikasi sistem
  penting dilindungi dari pembekuan, data lokal tanpa akun/server,
  ekspor/impor JSON.
- **Tentang** — versi, lisensi, GitHub, dan kredit pembuat.

Belum masuk: firewall penuh per aplikasi, marketplace terpusat, editor
blok visual, sinkronisasi cloud, Android TV/Wear OS.

## UI Liquid Glass (v0.2.1)

Seluruh antarmuka memakai bahasa visual Liquid Glass di atas identitas
Graphite Circuit: permukaan kaca translucent berlapis, highlight
specular di tepi atas kartu, border kaca tipis, bayangan lembut, dan
gradasi graphite dengan pendaran electric lime/cyan. Lapisan pendaran
diblur di Android 12+ sehingga kartu terbaca seperti kaca buram;
perangkat lebih lama memakai translucency yang sama tanpa blur.
Alpha permukaan dijaga tinggi agar teks tetap kontras dan terbaca,
termasuk dialog yang hampir opak.

## Fitur v0.2 — App Manager + Debloat Aman

- **Tab Aplikasi** — daftar aplikasi pengguna, sistem, nonaktif/dibekukan,
  ditangguhkan, dan yang ter-uninstall untuk user ini; ikon, versi,
  ukuran APK/data/cache (data/cache butuh izin Akses Penggunaan),
  pemasang, SDK, dan izin ringkas. Cari, filter, urutkan nama/ukuran/
  terbaru, dan multi-select untuk aksi batch.
- **Aksi aplikasi** — bekukan, aktifkan, paksa berhenti, hapus cache,
  hapus data, uninstall untuk user ini, pulihkan (install-existing),
  buka aplikasi, dan buka Info aplikasi. Semua aksi destruktif memakai
  konfirmasi yang menjelaskan dampak dan bisa/tidaknya dibatalkan, dan
  tercatat di Jejak. Aksi yang sama juga tersedia sebagai aksi rangkaian
  otomasi (hapus cache/data, uninstall, pulihkan).
- **Klasifikasi risiko debloat** — Aman / Hati-hati / Berbahaya-dilindungi /
  Tidak dikenal, dengan alasan yang ditampilkan. "Aman" hanya untuk
  aplikasi pengguna dan daftar kurasi konservatif aplikasi
  konsumen/preload opsional; aplikasi layanan OEM/Google berlabel
  Hati-hati; komponen kritis dan pemegang peran bawaan saat ini
  (launcher, keyboard, telepon, SMS, browser) dilindungi dan tidak bisa
  masuk batch debloat. Label adalah panduan konservatif, bukan jaminan.
- **Preset konservatif + pratinjau** — satu ketuk memilih aplikasi sistem
  berlabel Aman, lalu pratinjau menampilkan daftar, pilihan bekukan vs
  uninstall-user, dan aplikasi dilindungi yang dilewati sebelum eksekusi.
- **Restore point otomatis** — sebelum batch bekukan/uninstall, Otozuku
  menyimpan snapshot package/status/aksi/waktu. Restore point bisa
  dipulihkan semua dari tab Aplikasi; data yang sudah terhapus tidak
  kembali.
- **Ekspor/impor preset JSON** — preset berisi package, aksi, label
  risiko, dan catatan; impor divalidasi ketat (package tidak valid,
  duplikat, atau aplikasi kritis ditolak) dan tidak langsung
  mengeksekusi apa pun. Label risiko di file dihitung ulang dari kondisi
  perangkat saat pratinjau.

### Keamanan debloat

Bekukan dulu, amati beberapa hari, baru uninstall bila perlu. Uninstall
untuk user ini pada aplikasi sistem tidak menghapus APK dari partisi
sistem, sehingga umumnya bisa dipulihkan dengan install-existing, tetapi
data aplikasi hilang dan sebagian OEM membatasi aksi ini. Hapus data
tidak bisa dibatalkan. Bila perangkat bermasalah setelah debloat,
pulihkan restore point terakhir dari tab Aplikasi; bila Otozuku tidak
bisa dibuka, gunakan ADB: `adb shell cmd package install-existing
<package>` atau `adb shell pm enable <package>`.

Otozuku meminta izin `QUERY_ALL_PACKAGES` agar App Manager bisa melihat
semua package termasuk yang nonaktif/ter-uninstall untuk user ini.
Distribusi saat ini lewat sideload GitHub Releases.

## Batas akses ADB vs root

Shizuku memberi aplikasi identitas shell (UID 2000) lewat ADB, atau root
(UID 0) bila Shizuku dijalankan sebagai root. Mode ADB **bukan root
penuh**: Android, SELinux, versi Android, dan kebijakan OEM tetap
membatasi sebagian aksi (misalnya refresh rate atau Private DNS di
beberapa perangkat). Otozuku mencatat kegagalan apa adanya di Jejak,
bukan berpura-pura berhasil.

Setelah reboot, Shizuku di perangkat non-root biasanya harus dimulai
ulang manual, sehingga pemicu booting mungkin tercatat gagal sampai
Shizuku aktif lagi.

## Contoh rangkaian

> **Saat** baterai turun ke 20%
> **Jika** tidak sedang mengisi daya
> **Lakukan** jalankan profil Hemat Baterai, tampilkan notifikasi

## Membangun dari source

Butuh JDK 17 dan Android SDK (platform 35, build-tools 35).

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

APK debug ada di `app/build/outputs/apk/debug/`.

## Teknologi

Kotlin, Jetpack Compose, Material 3, Room, Kadb, Shizuku API resmi
(`dev.rikka.shizuku` 13.1.5) dengan UserService untuk eksekusi shell
terprivilege. Package ID: `io.github.clovercmd.otozuku`.

## Lisensi

[GPL-3.0](LICENSE). Shizuku adalah proyek terpisah oleh RikkaApps;
Otozuku bukan aplikasi resmi Shizuku dan tidak berafiliasi dengannya.
