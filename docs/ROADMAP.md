# Roadmap Otozuku

## v1.0 Ultimate

- Dashboard perangkat, mode Pemula/Lanjutan/Developer/Gaming, profil Labs
  dengan preview dan rollback, update checker GitHub Releases.
- Plugin ZIP lokal dengan manifest, izin granular, Action, Web UI
  terisolasi, hash SHA-256, audit, dan contoh plugin.
- Repository plugin JSON publik HTTPS dengan verifikasi hash.
- Labs Refresh, Rendering, DNS, Jaringan, Baterai, Tampilan, Sentuh,
  Audio, Database, Thermal, Performa, dan Shell.
- Alat diagnostik, terminal, script, logcat, Permission/AppOps, analisis
  aplikasi, ekstraksi APK/split, file browser/editor, benchmark, backup.
- Otomasi plugin, profil Labs, tweak, script, Bluetooth, variabel, dan
  Quick Settings tile.

## Fase berikutnya

- Library terpusat dengan akun developer, upload, review, rating, dan
  komentar. Fondasi repository JSON v1 tidak membutuhkan akun dan tetap
  dapat dipakai komunitas tanpa server pusat.
- Backend Supabase hanya setelah skema, RLS, moderasi, penyimpanan file,
  dan proses review plugin dirancang serta diuji. Tidak ada service-role
  key di aplikasi.
- Widget layar utama dan tile per profil.
- Overlay performa hanya bila dapat membaca data secara jujur tanpa root
  atau layanan aksesibilitas yang invasif.
- Kontrol GPU/thermal/firewall penuh tidak dijanjikan melalui shell ADB;
  fitur hanya ditambahkan bila Android/OEM menyediakan jalur yang aman dan
  reversibel.

## Prinsip

- Tidak ada tombol palsu: kemampuan yang ditolak Android/OEM ditampilkan
  sebagai error atau tidak didukung.
- Plugin dan perintah shell tidak berjalan diam-diam.
- Aksi destruktif memakai konfirmasi, label risiko, audit, dan rollback
  bila memungkinkan.
