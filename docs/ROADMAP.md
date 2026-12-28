# Roadmap Otozuku

## v2.0

- Onboarding, Pusat Akses Shizuku, pairing/connect ADB nirkabel Android 11+
  dengan mDNS dan notifikasi kode, diagnosis, audit log.
- Dashboard, Labs 14 kategori, tujuh profil, katalog tweak/preset/debloat/
  script/bantuan dalam APK.
- Plugin Manager dan Studio, delapan plugin bawaan, galeri banner,
  swipe install/update, rollback, validator dan packager.
- Library resmi GitHub, repository kustom, favorit, Developer Console
  lokal dan klien Supabase-ready.
- Apps Manager, Permission/AppOps, otomasi, diagnostik, terminal, file,
  benchmark, widget, Quick Settings tile, sembilan tema dan banner original.

## Fase berikutnya

- Aktifkan backend Supabase pemilik: Auth, database, Storage, RLS,
  moderasi, review plugin, rating, dan komentar. Schema dan panduan ada di
  `docs/SUPABASE_SETUP.md`; tidak ada service-role key di aplikasi.
- Uji pairing ADB, plugin/Web UI, tweak OEM, screenshot/screen record,
  input Developer, widget, dan tile di perangkat nyata.
- Overlay performa hanya bila datanya dapat dibaca jujur tanpa root atau
  layanan aksesibilitas invasif.
- Kontrol GPU/thermal/firewall penuh tidak dijanjikan melalui shell ADB;
  fitur hanya ditambahkan bila Android/OEM menyediakan jalur aman dan
  reversibel.

## Prinsip

- Tidak ada tombol palsu: kemampuan yang ditolak Android/OEM ditampilkan
  sebagai error atau tidak didukung.
- Plugin dan perintah shell tidak berjalan diam-diam.
- Aksi destruktif memakai konfirmasi, label risiko, audit, dan rollback
  bila memungkinkan.
- Ukuran APK naik hanya karena fitur, library, plugin, tema, katalog, dan
  dokumentasi nyata—bukan padding.
