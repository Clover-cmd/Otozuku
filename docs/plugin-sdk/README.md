# Otozuku Plugin SDK

Plugin Otozuku adalah file ZIP original dengan `manifest.json` di akar ZIP.
Plugin tidak membawa kode native dan tidak berjalan diam-diam: pengguna
melihat metadata, izin, hash SHA-256, dan setiap Action sebelum instalasi,
lalu memberikan izin satu per satu setelah plugin terpasang.

## Struktur

```text
plugin.zip
├── manifest.json
└── web/
    └── index.html
```

Batas v1: ZIP maksimum 20 MB, isi terbuka maksimum 40 MB, maksimum 512
file, manifest maksimum 256 KB, dan Web UI maksimum 2 MB. Path absolut,
`..`, file duplikat, dan path yang keluar dari folder plugin ditolak.

## Manifest

```json
{
  "schema": 1,
  "id": "hello-otozuku",
  "name": "Hello Otozuku",
  "version": "1.0.0",
  "versionCode": 1,
  "author": "Nama kamu",
  "description": "Plugin contoh.",
  "minOtozukuVersionCode": 4,
  "permissions": ["NOTIFICATIONS", "FILES"],
  "actions": [
    {
      "id": "hello",
      "title": "Kirim sapaan",
      "description": "Menampilkan notifikasi.",
      "type": "NOTIFY",
      "value": "Halo dari plugin.",
      "permissions": ["NOTIFICATIONS"]
    }
  ],
  "webUi": "web/index.html",
  "updateUrl": "https://example.com/plugin-index.json"
}
```

Field wajib: `id`, `name`, `version`, `author`, dan `description`.
`id` dan ID Action memakai huruf kecil, angka, `-`, atau `_`.

## Izin

- `SHELL` — menjalankan perintah shell melalui Shizuku.
- `APPS` — membuka atau mengelola aplikasi.
- `FILES` — Web UI dan file di folder plugin.
- `NETWORK` — deklarasi akses jaringan plugin.
- `NOTIFICATIONS` — menampilkan notifikasi.
- `SETTINGS` — mengubah pengaturan sistem melalui perintah yang ditampilkan.
- `AUTOMATION` — deklarasi plugin dapat dipanggil dari rangkaian otomasi.

Izin Action harus merupakan subset izin manifest. Semua izin default
ditolak. Action shell wajib mendeklarasikan `SHELL`, Action notifikasi
wajib `NOTIFICATIONS`, Action buka aplikasi wajib `APPS`, dan Action
pengaturan wajib `SETTINGS`.

## Tipe Action

- `NOTIFY`: `value` adalah isi notifikasi.
- `OPEN_APP`: `value` adalah package Android.
- `SHELL`: `value` adalah perintah shell yang ditampilkan persis sebelum jalan.
- `SETTINGS`: `value` adalah perintah pengaturan yang ditampilkan persis.

Perintah destruktif tertentu diblokir. Semua eksekusi dicatat di Jejak.

## Web UI

Web UI adalah satu file HTML lokal yang dimuat dalam WebView terisolasi.
Akses file, content provider, DOM storage, dan navigasi keluar dimatikan.
Bridge JavaScript yang tersedia:

```js
Otozuku.notify("Halo");
Otozuku.pluginInfo(); // id|nama|versi
```

`notify` hanya bekerja bila plugin aktif dan izin `NOTIFICATIONS`
diberikan. Web UI tidak memiliki akses shell langsung.

## Repository katalog

Pengguna dapat menambahkan URL indeks JSON publik HTTPS:

```json
{
  "schema": 1,
  "name": "Repository Contoh",
  "plugins": [
    {
      "id": "hello-otozuku",
      "name": "Hello Otozuku",
      "version": "1.0.0",
      "author": "Fikri",
      "description": "Plugin contoh.",
      "downloadUrl": "https://example.com/hello-otozuku.zip",
      "sha256": "64-karakter-hex-sha256",
      "permissions": ["NOTIFICATIONS", "FILES"]
    }
  ]
}
```

Otozuku mengunduh ZIP, memverifikasi SHA-256, memeriksa manifest, lalu
menampilkan preview instalasi. Akun developer, rating, komentar, dan
marketplace Supabase adalah fase berikutnya dan belum diklaim live.

## Keamanan untuk penulis plugin

- Minta izin sesedikit mungkin.
- Jelaskan setiap perintah shell dalam deskripsi Action.
- Jangan meminta pengguna mematikan perlindungan sistem.
- Naikkan `versionCode` pada setiap update.
- Publikasikan hash ZIP yang sama dengan file unduhan.
- Plugin shell pada dasarnya setara perintah yang dijalankan pengguna;
  perlakukan seperti kode yang harus diaudit.
