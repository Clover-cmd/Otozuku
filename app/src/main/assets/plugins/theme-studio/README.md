# Theme Studio

Buat palet warna, cek kontras WCAG, dan ekspor tema JSON secara lokal.

Plugin original bawaan **Otozuku** (Personalisasi). Dibuat oleh Fikri · TikTok @gtfelaina · GitHub Clover-cmd.
Lisensi: GPL-3.0. Syarat: Android 11+, Otozuku dengan Shizuku untuk
Action shell/pengaturan.

## Izin (minimal, default ditolak)

| Izin | Alasan |
|---|---|
| `FILES` | Lihat deskripsi izin di Plugin SDK |
| `NOTIFICATIONS` | Lihat deskripsi izin di Plugin SDK |
| `APPS` | Lihat deskripsi izin di Plugin SDK |

`FILES` wajib untuk Web UI terisolasi. Izin lain hanya untuk Action di
bawah; tidak ada izin jaringan pada plugin ini kecuali tercantum.

## Action

| Action | Tipe | Nilai/perintah persis |
|---|---|---|
| Buka Pengaturan tampilan | `OPEN_APP` | `com.android.settings` |
| Tandai tema siap | `NOTIFY` | `Palet tema siap. Terapkan dari menu Personalisasi Otozuku.` |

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
theme-studio.zip
├── manifest.json
├── icon.svg
├── banner.svg
├── README.md
└── web/
    └── index.html
```

Naikkan `versionCode` pada setiap update dan publikasikan SHA-256 ZIP
yang sama dengan file unduhan.
