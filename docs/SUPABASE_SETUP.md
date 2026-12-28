# Supabase Setup — Library Otozuku (BELUM LIVE)

> Status jujur: dokumen dan skema ini adalah fondasi. **Tidak ada
> proyek Supabase Otozuku yang live dari tugas ini**, tidak ada URL,
> anon key, atau service-role key di repo/aplikasi. Library yang
> berfungsi hari ini adalah repository JSON HTTPS tanpa akun.
>
> Kredit: Fikri · TikTok @gtfelaina · GitHub Clover-cmd. Lisensi GPL-3.0. Android 11+.

## Arsitektur

```text
Aplikasi Otozuku (anon/publishable key saja, RLS aktif)
        |
        v
Supabase Auth + Postgres (RLS) + Storage (bucket + policy)
        |
        +-- Edge Function (opsional, server-side): signed download,
            moderasi, pemindaian hash, rate limit
```

Aturan keras:

- **Jangan pernah** menaruh service-role key di aplikasi/repo publik.
- Anon/publishable key hanya aman karena RLS aktif di semua tabel
  dan bucket; uji RLS sebelum go-live.
- Plugin yang diunggah adalah kode/perintah shell: wajib antre
  moderasi (`pending`) dan verifikasi SHA-256 sebelum `approved`.
- Unduhan paket plugin dari bucket privat lewat signed URL berumur
  pendek; ikon/banner/avatar boleh publik.

## Langkah deploy (pemilik proyek)

1. Buat proyek Supabase baru (region terdekat pengguna).
2. Di SQL Editor, jalankan `docs/supabase/schema.sql` sekali. Skema
   membuat ekstensi, tabel, indeks, fungsi, trigger, RLS + policy,
   bucket storage, dan policy storage.
3. Auth: aktifkan email/password dan/atau OAuth (GitHub/Google).
   Aktifkan konfirmasi email dan perlindungan kata sandi bocor bila
   tersedia di paketmu.
4. Periksa bucket: `avatars`, `plugin-icons`, `plugin-banners`,
   `post-media` (publik, baca saja untuk umum), `plugin-packages`
   dan `release-artifacts` (privat).
5. Jadikan akunmu admin pertama secara manual di SQL Editor:
   `update public.profiles set role = 'admin' where username = '...';`
   (jalankan sebagai pemilik proyek, bukan dari aplikasi).
6. Konfigurasi aplikasi v2 dengan Project URL + anon/publishable key
   lewat konfigurasi build yang tidak meng-commit rahasia server.
   Tanpa konfigurasi ini aplikasi harus tetap berfungsi penuh secara
   lokal (repository JSON + plugin bawaan).
7. Uji RLS dengan dua akun biasa + satu moderator (checklist di
   bawah) sebelum mengumumkan fitur live.
8. Siapkan proses moderasi: siapa meninjau plugin/posting, SLA,
   banding, dan penghapusan konten. Siapkan backup database berkala.

## Model data

| Tabel | Isi |
|---|---|
| `profiles` | Profil publik terhubung `auth.users`, peran user/developer/moderator/admin |
| `plugin_categories` | Kategori Library |
| `plugins` | Metadata plugin, status moderasi, izin, agregat rating |
| `plugin_versions` | Versi plugin: file privat, SHA-256, ukuran, changelog |
| `releases` | Rilis aplikasi Otozuku (versi, artefak, SHA-256, catatan) |
| `posts` | Posting komunitas (draft/published/removed) |
| `comments` | Komentar untuk plugin atau posting |
| `ratings` | Rating 1–5, satu per pengguna per plugin |
| `reports` | Laporan moderasi untuk plugin/posting/komentar |

## Keamanan & RLS (ringkasan)

- Publik hanya membaca plugin `approved`, posting `published`,
  komentar `visible`, rating, profil, dan rilis `published`.
- Pemilik mengelola draft miliknya; perubahan status ke `approved`
  hanya moderator/admin (policy + trigger penjaga kolom status).
- Rating/komentar/posting hanya dapat dibuat pengguna terautentikasi
  atas namanya sendiri (`auth.uid()`).
- Storage: pengguna hanya menulis di folder `{auth.uid()}/...`;
  paket plugin privat hanya dibaca pemilik/moderator atau lewat
  signed URL dari Edge Function setelah plugin `approved`.
- Fungsi `is_moderator()` memakai `security definer` dengan
  `search_path` tetap untuk menghindari rekursi RLS.

## Checklist uji RLS sebelum live

- [ ] Anon tidak dapat membaca plugin `draft/pending/rejected`.
- [ ] Pengguna A tidak dapat mengubah/menghapus plugin/posting B.
- [ ] Pengguna biasa tidak dapat mengubah `role` atau status plugin
      menjadi `approved` (termasuk lewat update kolom langsung).
- [ ] Rating ganda untuk plugin yang sama ditolak (unique).
- [ ] Komentar pada plugin belum `approved` ditolak.
- [ ] Upload ke folder pengguna lain di Storage ditolak.
- [ ] Paket plugin privat tidak dapat diunduh anon tanpa signed URL.
- [ ] Penghapusan akun menghapus/menganonimkan data sesuai kebijakan
      privasi yang diterbitkan.

## Operasional

- Rate limit: gunakan Edge Function/API gateway untuk upload,
  komentar, dan rating; RLS saja bukan rate limiter.
- Pemindaian: verifikasi SHA-256, batas ukuran ZIP, dan validasi
  manifest di server sebelum `approved` (cerminkan aturan
  `PluginCodec`: ZIP ≤ 20 MB, manifest ≤ 256 KB, Web UI ≤ 2 MB).
- Privasi: terbitkan kebijakan privasi + jalur hapus akun sebelum
  membuka pendaftaran publik.
- Biaya: pantau storage/egress; paket plugin adalah beban terbesar.

## Yang belum termasuk

Edge Function signed-download/moderasi, UI akun di aplikasi, push
notification, dan pencarian full-text lanjutan adalah fase berikutnya.
Jangan mengklaim marketplace live sebelum checklist di atas lolos.
