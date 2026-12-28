# DNS Switcher

Ganti Private DNS (DNS over TLS) ke penyedia tepercaya atau kembali otomatis.

Plugin original bawaan **Otozuku** (Jaringan). Dibuat oleh Fikri · TikTok @gtfelaina · GitHub Clover-cmd.
Lisensi: GPL-3.0. Syarat: Android 11+, Otozuku dengan Shizuku untuk
Action shell/pengaturan.

## Izin (minimal, default ditolak)

| Izin | Alasan |
|---|---|
| `FILES` | Lihat deskripsi izin di Plugin SDK |
| `SETTINGS` | Lihat deskripsi izin di Plugin SDK |
| `NOTIFICATIONS` | Lihat deskripsi izin di Plugin SDK |

`FILES` wajib untuk Web UI terisolasi. Izin lain hanya untuk Action di
bawah; tidak ada izin jaringan pada plugin ini kecuali tercantum.

## Action

| Action | Tipe | Nilai/perintah persis |
|---|---|---|
| Private DNS otomatis | `SETTINGS` | `settings put global private_dns_mode opportunistic` |
| Cloudflare 1.1.1.1 | `SETTINGS` | `settings put global private_dns_mode hostname; settings put global private_dns_specifier one.one.one.one` |
| Google DNS | `SETTINGS` | `settings put global private_dns_mode hostname; settings put global private_dns_specifier dns.google` |
| Quad9 | `SETTINGS` | `settings put global private_dns_mode hostname; settings put global private_dns_specifier dns.quad9.net` |
| Matikan Private DNS | `SETTINGS` | `settings put global private_dns_mode off` |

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
dns-switcher.zip
├── manifest.json
├── icon.svg
├── banner.svg
├── README.md
└── web/
    └── index.html
```

Naikkan `versionCode` pada setiap update dan publikasikan SHA-256 ZIP
yang sama dengan file unduhan.
