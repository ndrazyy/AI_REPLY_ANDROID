# AI Reply 1.2.0 — Perbaikan

## 1. Notifikasi yang kadang tidak muncul
- Saat Notification Listener tersambung, aplikasi memeriksa notifikasi yang masih aktif agar pesan yang datang sebelum listener tersambung tidak terlewat.
- Saat pemantauan diaktifkan dari aplikasi, notifikasi aktif dipindai ulang.
- Jika posting notifikasi gagal, fingerprint tidak ditandai sebagai sudah diproses sehingga percobaan berikutnya bisa mencoba lagi.
- Listener meminta Android menyambungkan ulang setelah terputus.
- Filter `FLAG_ONGOING_EVENT` dihapus karena terlalu luas untuk aplikasi yang memperbarui notifikasi pesan yang sama.
- Ekstraksi teks memperluas field yang diperiksa dan tetap membatasi pesan ke 2.500 karakter.

## 2. AI-NOTIF terpisah dari rekam layar
- `MATIKAN AI-NOTIF` menghentikan OCR/analisis dan jawaban AI, tetapi MediaProjection, virtual display, dan sesi rekam layar tetap berjalan.
- `HIDUPKAN AI-NOTIF` melanjutkan analisis tanpa dialog izin layar baru.
- `STOP REKAM LAYAR` adalah tindakan terpisah untuk benar-benar mengakhiri sesi MediaProjection.

## 3. Bersihkan permintaan setelah dijawab
- Setelah jawaban berhasil tampil, notifikasi permintaan AI Reply diubah agar Android menghapusnya otomatis setelah 30 detik.
- Alarm fallback dipasang jika notifikasi aktif tidak bisa diperbarui.
- Hash notifikasi yang sudah berhasil dijawab disimpan (tanpa menyimpan isi pesan) maksimal 24 jam agar notifikasi aktif yang sama tidak dibuat ulang setelah listener tersambung kembali.

## Validasi
- AndroidManifest.xml lolos parsing XML.
- APK belum dibangun di lingkungan ini karena Android SDK dan Gradle tidak tersedia. Gunakan workflow GitHub Actions yang sudah disertakan untuk `assembleDebug` dan unduh artifact APK.
