# WarnetKu Bridge

Bridge Windows satu klik yang menghubungkan Smart Billing di PC counter ke
modul WarnetKu di Otozuku lewat jaringan lokal.

Dibuat oleh **Fikri** · TikTok [@gtfelaina](https://www.tiktok.com/@gtfelaina) ·
GitHub [Clover-cmd](https://github.com/Clover-cmd) · GPL-3.0.

## Cara pakai

1. Jalankan `WarnetKuBridge.exe` di PC counter Windows.
2. Klik **Mulai**.
3. Bridge mencari Smart Billing/SQL Server lokal dan menampilkan QR.
4. Di HP operator, buka Otozuku > WarnetKu > Smart Billing > **Scan QR**.
5. Status PC muncul. Pairing berikutnya ditemukan otomatis di LAN yang sama.

Jika Windows Firewall bertanya, izinkan hanya jaringan **Private**.
Tombol **Izin Windows Firewall** di halaman bridge dapat membuka permintaan
izin untuk port 8765.

## Keamanan

- Read-only: bridge tidak menjalankan perintah mulai/stop/tambah waktu dan
  tidak mengubah database Smart Billing.
- QR berisi kode pairing sekali pakai yang kedaluwarsa dalam 10 menit.
- Token HP disimpan sebagai hash di PC counter dan dapat dicabut dari halaman
  bridge.
- API hanya menerima jaringan lokal/private.
- Kredensial SQL opsional disimpan terenkripsi DPAPI di PC counter, tidak
  dikirim ke HP atau cloud.
- Diagnostik hanya berisi metadata tabel/kolom, bukan isi data pelanggan.

## Jika skema belum dikenali

Versi dan skema Smart Billing dapat berbeda. Bridge mendeteksi database dan
memetakan tabel PC/sesi/transaksi berdasarkan nama tabel/kolom. Jika belum
dikenali, klik **Unduh diagnostik metadata** dan gunakan file itu untuk
memperbaiki pemetaan. Data simulasi tidak pernah dicampur sebagai data nyata;
mode simulasi harus diaktifkan eksplisit dan selalu diberi label.

## Build

```bash
cd bridge
go test ./...
GOOS=windows GOARCH=amd64 CGO_ENABLED=0 go build \
  -ldflags="-s -w -H=windowsgui" \
  -o WarnetKuBridge.exe ./cmd/warnetku-bridge
```

Mode simulasi untuk pengujian:

```powershell
.\WarnetKuBridge.exe -simulate
```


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
