# Berkontribusi ke Otozuku

Terima kasih sudah mau membantu. Otozuku dibuat oleh Fikri
(TikTok [@gtfelaina](https://www.tiktok.com/@gtfelaina),
GitHub [Clover-cmd](https://github.com/Clover-cmd)).

## Cara mulai

1. Fork repository ini.
2. Buat branch fitur: `git checkout -b fitur/nama-fitur`.
3. Bangun dan tes: `./gradlew testDebugUnitTest lintDebug assembleDebug`
   (butuh JDK 17 dan Android SDK platform 35).
4. Buka pull request dengan penjelasan perubahan dan cara mengujinya.

## Pedoman

- Bahasa UI dan dokumentasi: Bahasa Indonesia.
- Tanpa emoji sebagai dekorasi UI; gunakan ikon garis yang konsisten.
- Aksi baru wajib punya label risiko (Aman/Hati-hati/Ahli) dan validasi
  input. Aksi yang bisa dibatalkan sebaiknya menyediakan aksi pemulihan.
- Jangan pernah commit keystore, password, token, atau secret lain.
- Shell command bebas hanya boleh di balik Mode Ahli.
- Jujur soal batas ADB vs root: bila aksi bisa gagal di sebagian
  perangkat/OEM, catat kegagalannya, jangan diam-diam mengabaikan error.

## Lisensi

Kontribusi dilisensikan di bawah GPL-3.0, sama seperti proyek ini.
