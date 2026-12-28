# Panduan WarnetKu Bridge

1. Jalankan `WarnetKuBridge.exe` di PC counter.
2. Klik **Mulai**.
3. Buka Otozuku > WarnetKu > Smart Billing > **Scan QR**.
4. Scan QR di PC counter.
5. Status PC muncul di HP.

HP dan PC counter harus memakai Wi-Fi/LAN yang sama. Izinkan Windows Firewall
untuk jaringan Private bila diminta.

Bridge hanya membaca Smart Billing. Bridge tidak memulai, menghentikan, atau
menambah waktu billing dan tidak mengubah database.

Jika database belum ditemukan, pastikan Smart Billing dan SQL Server berjalan
di PC counter. Jika skema belum dikenali, unduh diagnostik metadata dari
halaman bridge. File itu hanya berisi nama tabel/kolom, bukan data pelanggan.

Dibuat oleh Fikri · TikTok @gtfelaina · GitHub Clover-cmd · GPL-3.0.


## Perbaikan v2.1.1 (tes nyata Warnet Jemi)

- QR berisi semua alamat IPv4 PC counter; Otozuku mencoba semuanya otomatis setelah scan, tanpa input manual, bila HP dan PC satu LAN.
- Jaringan warnet statis non-privat seperti `22.22.22.0/24` diterima bila HP satu subnet dengan PC counter.
- Klik **Izin Windows Firewall** sekali bila Windows memblokir; aturan mencakup profil private dan public karena LAN warnet sering terdeteksi public.
- Bridge membaca instance SQL Server, service, status TCP/IP, serta port statis/dinamis dari registry Windows, termasuk named instance. Log menampilkan setiap percobaan koneksi SQL.
- Jika pairing nyambung tetapi database belum terbaca, Otozuku menampilkan diagnostik bridge; unduh diagnostik metadata dari bridge untuk pemetaan, tanpa data pelanggan dan tanpa mengubah database Smart Billing.

## Akses dari luar jaringan (relay internet)

LAN tetap jalur utama: scan QR langsung nyambung tanpa internet. Relay hanya
fallback saat HP memakai data seluler/Wi-Fi lain, selama PC counter online.
Bridge mengirim snapshot read-only keluar lewat HTTPS (outbound-only, tanpa
port forwarding/IP publik), dengan secret per bridge dan token per HP yang
dapat dicabut dari bridge. Kredensial SQL tidak dikirim.

Aktivasi sekali (Supabase gratis):
1. Buat project Supabase, buka **SQL Editor**, jalankan isi
   `docs/supabase/warnetku-relay.sql` dari repo.
2. Di bridge PC counter, isi **Supabase Project URL** dan **anon/publishable
   key** (bukan service-role key), klik **Simpan dan cari lagi**.
3. Scan QR terbaru dari Otozuku sekali di LAN. Setelah itu Otozuku otomatis
   memakai relay bila LAN tidak terjangkau, dan status menampilkan
   "Terhubung internet/relay".

Relay belum live sebelum langkah 1–2 dilakukan dengan project Supabase Fikri.
