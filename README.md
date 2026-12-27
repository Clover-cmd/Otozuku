# Otozuku

**Android bergerak sendiri, lewat Shizuku.**

Otozuku adalah aplikasi otomasi Android open source berbasis
[Shizuku](https://shizuku.rikka.app/). Buat rangkaian **Saat–Jika–Lakukan**
untuk mengubah pengaturan sistem, membekukan aplikasi, mengaktifkan profil,
dan menjalankan aksi perangkat tanpa root.

Dibuat oleh **Fikri** — TikTok [@gtfelaina](https://www.tiktok.com/@gtfelaina) ·
GitHub [Clover-cmd](https://github.com/Clover-cmd)

## Unduh

APK tersedia di [GitHub Releases](https://github.com/Clover-cmd/otozuku/releases).

> Catatan signing: APK v0.1.0 ditandatangani dengan debug key untuk
> sideload/testing, belum release-signed dan belum siap Play Store.
> Android mungkin meminta izin "Install unknown apps". Bila signing key
> berubah di versi berikutnya, kamu mungkin perlu uninstall versi lama
> sebelum update.

## Syarat

- Android 11 atau lebih baru.
- [Shizuku](https://shizuku.rikka.app/download/) terpasang dan layanannya
  berjalan (Wireless debugging, ADB, atau root).
- Izin Shizuku diberikan ke Otozuku.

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

Belum masuk v0.1: firewall per aplikasi, module store, debloat massal,
editor blok visual, sinkronisasi cloud, Android TV/Wear OS.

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

Kotlin, Jetpack Compose, Material 3, Room, Shizuku API resmi
(`dev.rikka.shizuku` 13.1.5) dengan UserService untuk eksekusi shell
terprivilege. Package ID: `io.github.clovercmd.otozuku`.

## Lisensi

[GPL-3.0](LICENSE). Shizuku adalah proyek terpisah oleh RikkaApps;
Otozuku bukan aplikasi resmi Shizuku dan tidak berafiliasi dengannya.
