# App Freezer Helper

Lihat aplikasi nonaktif dan siapkan daftar bekukan dengan aman lewat App Manager.

Plugin original bawaan **Otozuku** (Aplikasi). Dibuat oleh Fikri · TikTok @gtfelaina · GitHub Clover-cmd.
Lisensi: GPL-3.0. Syarat: Android 11+, Otozuku dengan Shizuku untuk
Action shell/pengaturan.

## Izin (minimal, default ditolak)

| Izin | Alasan |
|---|---|
| `FILES` | Lihat deskripsi izin di Plugin SDK |
| `SHELL` | Lihat deskripsi izin di Plugin SDK |
| `APPS` | Lihat deskripsi izin di Plugin SDK |
| `NOTIFICATIONS` | Lihat deskripsi izin di Plugin SDK |

`FILES` wajib untuk Web UI terisolasi. Izin lain hanya untuk Action di
bawah; tidak ada izin jaringan pada plugin ini kecuali tercantum.

## Action

| Action | Tipe | Nilai/perintah persis |
|---|---|---|
| Daftar aplikasi nonaktif | `SHELL` | `pm list packages -d` |
| Buka Pengaturan | `OPEN_APP` | `com.android.settings` |
| Pengingat observasi | `NOTIFY` | `Bekukan dulu, amati beberapa hari, baru uninstall bila perlu.` |

Semua Action ditampilkan sebelum jalan dan dicatat di Jejak. Action
baca bersifat read-only; Action pengaturan reversibel lewat Action
pasangannya/reset di Labs.

## Web UI

`web/index.html` berjalan lokal dan terisolasi: tanpa akses file,
content provider, DOM storage, navigasi keluar, atau shell langsung.
Fitur interaktifnya menghitung/menganalisis data yang kamu masukkan
secara lokal.

## Struktur ZIP

```text
app-freezer.zip
├── manifest.json
├── icon.svg
├── banner.svg
├── README.md
└── web/
    └── index.html
```

Naikkan `versionCode` pada setiap update dan publikasikan SHA-256 ZIP
yang sama dengan file unduhan.
