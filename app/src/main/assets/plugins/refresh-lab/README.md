# Refresh Lab

Atur target refresh rate dan uji waktu frame secara visual di Web UI.

Plugin original bawaan **Otozuku** (Tampilan). Dibuat oleh Fikri · TikTok @gtfelaina · GitHub Clover-cmd.
Lisensi: GPL-3.0. Syarat: Android 11+, Otozuku dengan Shizuku untuk
Action shell/pengaturan.

## Izin (minimal, default ditolak)

| Izin | Alasan |
|---|---|
| `FILES` | Lihat deskripsi izin di Plugin SDK |
| `SETTINGS` | Lihat deskripsi izin di Plugin SDK |

`FILES` wajib untuk Web UI terisolasi. Izin lain hanya untuk Action di
bawah; tidak ada izin jaringan pada plugin ini kecuali tercantum.

## Action

| Action | Tipe | Nilai/perintah persis |
|---|---|---|
| Target 60 Hz | `SETTINGS` | `settings put system peak_refresh_rate 60; settings put system min_refresh_rate 60` |
| Target 90 Hz | `SETTINGS` | `settings put system peak_refresh_rate 90; settings put system min_refresh_rate 90` |
| Target 120 Hz | `SETTINGS` | `settings put system peak_refresh_rate 120; settings put system min_refresh_rate 120` |
| Reset refresh rate | `SETTINGS` | `settings delete system peak_refresh_rate; settings delete system min_refresh_rate` |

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
refresh-lab.zip
├── manifest.json
├── icon.svg
├── banner.svg
├── README.md
└── web/
    └── index.html
```

Naikkan `versionCode` pada setiap update dan publikasikan SHA-256 ZIP
yang sama dengan file unduhan.
