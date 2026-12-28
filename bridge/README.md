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
