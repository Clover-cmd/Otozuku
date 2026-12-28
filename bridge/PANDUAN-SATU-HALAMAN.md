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
