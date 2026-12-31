# WarnetKu di dalam Otozuku

WarnetKu adalah modul manajemen warnet yang dibangun native di dalam Otozuku
(package `io.github.clovercmd.otozuku.warnetku`). Modul ini bukan WebView dan
bukan aplikasi terpisah: layar, logika harga, timer, kasir, dan penyimpanan
datanya berjalan langsung di aplikasi Android Otozuku, sehingga bisa dipakai
offline di HP operator warnet.

Logika inti modul ada di `WarnetKu.kt` sebagai fungsi murni
(`WarnetKuLogic`) yang terpisah dari UI, dan diuji oleh unit test
`WarnetKuTest.kt`.

## Preset harga

Preset bawaan mengikuti harga yang dipakai Fikri. Semua harga bisa diubah di
pengaturan modul, tetapi nilai awalnya persis seperti berikut:

| Layanan | Durasi | Harga |
| --- | --- | --- |
| PC | 1 jam | Rp3.000 |
| PC | 2 jam | Rp5.000 |
| HP (sewa HP) | 1 jam | Rp3.000 |
| HP (sewa HP) | 2 jam | Rp5.000 |
| Voucher Wi-Fi | 4 jam | Rp2.000 |
| Voucher Wi-Fi | 1 hari | Rp5.000 |
| Voucher Wi-Fi | 3 hari | Rp10.000 |
| Voucher Wi-Fi | 7 hari | Rp18.000 |

Jumlah PC bawaan adalah 7 unit (PC 1 sampai PC 7) dan unit HP bawaan adalah
1 unit (HP 1). Keduanya bisa ditambah atau dikurangi dari pengaturan.

## Fitur

### PC dan HP

- Daftar unit PC (PC 1..PC 7 secara bawaan) dan unit HP.
- Mulai sesi rental per unit: nama pelanggan, durasi 1 jam atau 2 jam, harga
  otomatis dari preset, dan metode pembayaran.
- Timer sesi berjalan dengan sisa waktu yang terlihat, dan sesi yang habis
  waktunya ditandai kedaluwarsa.
- Sesi bisa diakhiri dari kasir; pembayaran dan total tercatat sebagai
  transaksi.

### Voucher Wi-Fi

- Stok voucher per durasi (4 jam, 1 hari, 3 hari, 7 hari) dengan harga preset
  di atas.
- Penjualan voucher mencatat kode, pelanggan, metode pembayaran, waktu jual,
  dan masa berlaku.
- Stok tersisa bisa dilihat per durasi maupun total, hanya menghitung voucher
  berstatus stok.

### Kasir

- Setiap pembayaran rental dan voucher tercatat sebagai transaksi dengan
  kategori, jumlah, metode (misalnya tunai atau QRIS), catatan, dan referensi
  sesi/voucher terkait.
- Pengeluaran juga bisa dicatat sebagai transaksi kategori expense.
- Struk teks bisa dibuat untuk setiap pembayaran, berisi judul warnet, rincian
  layanan, total dalam format Rupiah (misalnya Rp5.000), dan metode
  pembayaran.

### Dashboard

- Pendapatan hari ini dihitung dari transaksi masuk pada hari lokal berjalan.
- Prediksi jam ramai sederhana: jam lokal yang paling sering muncul dari
  riwayat sesi dan transaksi. Jika belum ada data, dashboard menampilkan
  keadaan kosong, bukan angka tebakan.
- Ringkasan unit yang sedang dipakai dan stok voucher tersisa.

### Notifikasi

- Notifikasi Android saat sesi rental hampir habis dan saat waktu sesi habis,
  supaya operator tidak perlu terus menatap timer.
- Sesi yang sudah dinotifikasi ditandai agar notifikasi tidak berulang.

### Backup dan impor

- Ekspor seluruh state WarnetKu (pengaturan, unit HP, sesi, voucher,
  transaksi) ke satu file JSON, dan impor kembali file tersebut. Hasil
  ekspor-impor harus identik dengan state asal.
- Impor juga menerima backup lama dari aplikasi WarnetKu versi web/PWA
  (state dengan `pcs`, `packages`, `sessions`, `transactions`, dan
  `settings`): jumlah PC diambil dari daftar `pcs`, sesi lama dipetakan ke
  sesi rental, dan transaksi lama dipetakan ke transaksi kasir.
- Impor voucher dari CSV (lihat bagian berikutnya).

## Impor voucher dari CSV

Stok voucher bisa diimpor massal dari file CSV. Satu baris adalah satu
voucher, dengan format:

```csv
code,durationMinutes,price
ABCD-1234,240,2000
EFGH-5678,1440,5000
IJKL-9012,10080,18000
QRST-7890,4320
MNOP-3456
```

Aturan format:

- Baris header (`code,durationMinutes,price`) boleh ada dan akan dilewati.
- Baris kosong dilewati.
- Kode yang duplikat di dalam file yang sama hanya diimpor sekali.
- Kolom `durationMinutes` dan `price` opsional: baris boleh hanya berisi kode,
  atau kode plus durasi. Jika harga tidak ditulis, harga mengikuti preset
  durasi tersebut.
- Durasi preset: 240 menit (4 jam), 1440 menit (1 hari), 4320 menit (3 hari),
  10080 menit (7 hari).
- Voucher hasil impor masuk sebagai stok dan siap dijual.

## Batas sinkronisasi

Modul WarnetKu di Otozuku saat ini bekerja lokal di satu perangkat.
Sinkronisasi live antarperangkat (misalnya Supabase seperti pada WarnetKu
versi web) belum terhubung di modul native ini: data tidak otomatis
tersinkron ke HP operator lain atau ke versi web. Untuk memindahkan data,
gunakan ekspor/impor JSON. Backup berkala tetap disarankan sebelum mengganti
perangkat atau menghapus aplikasi.

## Kredit dan lisensi

- Dibuat oleh Fikri.
- TikTok: @gtfelaina
- GitHub: Clover-cmd (https://github.com/Clover-cmd)
- Lisensi: GPL-3.0, sama dengan lisensi Otozuku. Lihat file `LICENSE` di root
  repositori.

## Fitur operasi warnet (v2.2)

1. **Peta PC langsung** — denah 7 PC hijau kosong, merah dipakai, kuning sisa
   di bawah 10 menit, lengkap paket, sisa waktu, dan total bayar. Sumber data
   ditandai jujur: manual lokal, simulasi Bridge, atau live Smart Billing.
2. **Notifikasi pintar** — sisa 10 menit, 5 menit, billing habis, dan tambah
   waktu, dengan jam tenang (quiet hours) yang dapat diatur.
3. **Kontrol PC dari HP** — mulai, tambah, stop, pindah, kunci. Mode manual
   mengubah data lokal; mode simulasi mengubah data simulasi Bridge; kontrol
   live **terkunci** sampai koneksi dan skema Smart Billing terverifikasi di
   PC kasir (`commandsVerified` di konfigurasi Bridge). Bridge menolak
   perintah live belum terverifikasi dengan HTTP 423 dan tidak menulis ke
   database Smart Billing.
4. **Antrean dan booking** — PC favorit, penanda PC kosong, panggil pelanggan
   lewat WhatsApp.
5. **Kasir satu layar** — PC, sewa HP, voucher, makanan, minuman, print dalam
   satu transaksi; struk dapat dikirim WhatsApp, dibagikan, atau dicetak.
6. **Stok voucher otomatis** — preset Warnet Jemi dengan peringatan dan
   notifikasi bila stok per durasi mencapai ambang.
7. **Shift operator** — login operator, uang awal, rekap pendapatan, serah
   terima kas, dan selisih kas.
8. **Kesehatan PC** — status online dari Bridge; suhu, RAM, storage, dan
   uptime PC pelanggan ditandai "belum terbaca" sampai ada agent per PC,
   bukan diarang. Catatan mouse/keyboard/perangkat disimpan manual.
9. **Mode pelanggan** — kode QR per PC (`warnetku://customer?pc=PC%201`)
   untuk melihat sisa waktu, minta tambah, pesan makanan/minuman, dan
   memanggil operator; permintaan masuk ke daftar operator dan notifikasi.

## Laporan, internet, asisten, kembalian (v2.3)

- **Laporan keuangan** — tab Laporan: grafik pendapatan harian/mingguan/
  bulanan, PC terlaris, histogram jam ramai, voucher terlaris, operator
  terbaik (pendapatan selama jendela shift, atribusi berbasis waktu),
  ekspor CSV (Excel/Sheets) dan cetak/PDF lewat dialog print Android.
  Sumber data lokal/manual WarnetKu; ditandai jujur di layar dan file ekspor.
- **Pantau internet** — Bridge mengukur dari PC kasir tiap menit: ping waktu
  sambung TCP ke resolver publik, cek DNS, dan speed test HTTP kecil
  (unduh/unggah sekitar 100-200 KB ke endpoint Cloudflare) tiap 10 menit.
  Status online/lemot/putus masuk snapshot, HP menyimpan riwayat 50
  pengukuran dan memberi notifikasi saat status memburuk. Hasil perkiraan,
  bukan jaminan kecepatan paket ISP. Bridge lama tanpa field internet
  ditampilkan sebagai belum ada data.
- **Asisten operator** — tab Asisten: pendapatan kemarin dan hari ini, PC
  bermasalah (catatan perangkat, offline, billing hampir habis), stok
  voucher menipis, perkiraan jam ramai hari ini dari pola hari yang sama,
  status internet, dan saran promo. Notifikasi ringkasan pagi dapat diatur
  jam 06.00/07.00/08.00 atau dimatikan.
- **Kalkulator kembalian** — di kasir satu layar: total, uang diterima,
  tombol nominal cepat (pas dan pembulatan ke atas), kembalian, saran
  pecahan uang, peringatan kurang bayar untuk tunai, dan diterima/kembalian
  ikut tercetak di struk.
