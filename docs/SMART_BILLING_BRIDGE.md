# WarnetKu Bridge untuk Smart Billing

WarnetKu Bridge menghubungkan Smart Billing di PC counter Windows ke modul
WarnetKu di Otozuku. Koneksi awal bersifat **read-only**.

Dibuat oleh **Fikri** · TikTok @gtfelaina · GitHub Clover-cmd · GPL-3.0.

## Cara pakai lima langkah

1. Unduh `WarnetKuBridge.exe` dari GitHub Release Otozuku dan jalankan di PC
   counter Windows.
2. Klik **Mulai**.
3. Bridge mencari Smart Billing/SQL Server lokal dan menampilkan QR besar.
4. Di HP operator, buka Otozuku > WarnetKu > **Smart Billing** > **Scan QR**.
5. Status PC 1–7 muncul dan diperbarui otomatis. Pairing berikutnya ditemukan
   otomatis di LAN yang sama.

HP dan PC counter harus berada di jaringan lokal yang sama. Jika Windows
Firewall bertanya, izinkan hanya jaringan **Private**. Tombol **Izin Windows
Firewall** di bridge membuka permintaan izin port 8765.

## Yang dibaca

- Status PC, nama, dan IP bila tersedia.
- Sesi aktif, paket, waktu mulai/selesai, sisa waktu, dan biaya.
- Jumlah transaksi dan pendapatan Smart Billing hari ini.
- Notifikasi Otozuku saat billing hampir atau sudah selesai.

Pendapatan Smart Billing ditampilkan terpisah dari transaksi manual WarnetKu
agar tidak dobel. Sewa HP dan voucher Wi-Fi tetap manual karena Smart Billing
berfokus pada PC.

## Keamanan dan batas

- Bridge tidak menjalankan mulai/stop/tambah waktu dan tidak mengubah database
  Smart Billing.
- QR berisi kode pairing sekali pakai yang kedaluwarsa dalam 10 menit.
- Token HP disimpan sebagai hash di PC counter dan dapat dicabut.
- API hanya menerima jaringan lokal/private.
- Kredensial SQL opsional disimpan terenkripsi DPAPI di PC counter dan tidak
  dikirim ke HP/cloud.
- Diagnostik hanya metadata tabel/kolom, bukan isi data pelanggan.

## Jika database atau skema belum dikenali

Versi dan skema Smart Billing dapat berbeda antarwarnet. Bridge mencari
instance SQL Server lokal, database yang namanya berkaitan dengan Smart
Billing/billing/warnet, lalu memetakan tabel PC/sesi/transaksi dari nama
tabel/kolom.

Jika status menunjukkan database ditemukan tetapi skema belum dikenali:

1. Klik **Unduh diagnostik metadata** di bridge.
2. Periksa nama tabel/kolom PC, sesi, dan transaksi.
3. Isi pemetaan/kredensial read-only di bridge bila diperlukan, atau laporkan
   file diagnostik melalui GitHub Issues tanpa data pelanggan.

Pemetaan skema Smart Billing Warnet Jemi tetap perlu diverifikasi di PC counter
asli karena versi/skema persisnya belum diketahui.

## Mode simulasi

Mode simulasi hanya untuk menguji pairing dan tampilan tanpa Smart Billing.
Mode ini harus diaktifkan eksplisit dari bridge dan selalu diberi label
**Data simulasi bridge** di Otozuku.
