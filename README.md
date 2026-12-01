# AI REPLY — Android Notification Answer Assistant

Aplikasi Android native berbasis Kotlin. AI Reply membaca teks notifikasi yang diizinkan, lalu menampilkan notifikasi permintaan dengan tombol **TANYA JAWABAN**. Pertanyaan baru dikirim ke OpenRouter setelah tombol tersebut ditekan. Hasilnya muncul sebagai notifikasi jawaban.

## Fitur

- Input API key OpenRouter langsung dari aplikasi.
- API key disimpan terenkripsi memakai Android Keystore (AES/GCM), bukan ditulis di source code.
- Model default: `openrouter/auto`.
- Mode jawaban:
  - **AUTO** — soal pilihan ganda mengeluarkan huruf `A/B/C/D/E` saja; pertanyaan lain dijawab singkat.
  - **HURUF SAJA** — hanya satu huruf `A/B/C/D/E`.
  - **JAWABAN SINGKAT** — satu kalimat pendek.
- Memantau teks notifikasi yang terlihat dan mencari pertanyaan atau pesan dengan aksi Quick Reply.
- Notifikasi pertama berisi tombol **TANYA JAWABAN**. OpenRouter tidak dipanggil sebelum tombol ditekan.
- Notifikasi hasil berisi tombol **SALIN** dan, bila aplikasi sumber menyediakan Android `RemoteInput`, **KIRIM KE CHAT**.
- Data pertanyaan dan aksi Quick Reply dibawa dalam `PendingIntent`, sehingga tidak bergantung pada penyimpanan objek sementara di memori proses.
- Melewati pesan yang terdeteksi berisi OTP, kode verifikasi, password, atau PIN.
- Isi pesan tidak disimpan sebagai riwayat di aplikasi. Status aktivitas terakhir saja yang disimpan.
- Nama pengirim tidak dikirim ke OpenRouter; hanya teks pertanyaannya.

## Batasan penting

1. Akses notifikasi harus diaktifkan sendiri oleh pengguna melalui Pengaturan Android.
2. Jika aplikasi sumber tidak menyediakan aksi `RemoteInput`/Quick Reply, AI Reply tetap dapat menampilkan notifikasi jawaban, tetapi tidak bisa mengirim balasan keluar.
3. Pertanyaan harus tersedia sebagai teks notifikasi yang dapat dibaca. Isi pertanyaan yang hanya ada di gambar, voice note, atau preview yang disembunyikan tidak dapat diproses versi ini.
4. Preview pesan harus diizinkan oleh Android dan aplikasi sumber.
5. Teks pertanyaan dikirim ke OpenRouter/model provider yang dipilih untuk menghasilkan jawaban. Jangan gunakan untuk pesan rahasia atau sensitif.
6. AI tidak membalas otomatis. Pengiriman hanya terjadi setelah pengguna menekan tombol **KIRIM KE CHAT** pada notifikasi hasil.

## Cara membuat APK lewat Android Studio

1. Buka folder ini sebagai project Android.
2. Gunakan JDK 17, Gradle 8.9, dan Android Gradle Plugin 8.7.3.
3. Tunggu Gradle Sync selesai.
4. Pilih **Build > Build Bundle(s) / APK(s) > Build APK(s)**.
5. APK debug akan berada di `app/build/outputs/apk/debug/app-debug.apk`.

## Cara membuat APK lewat GitHub Actions

Project ini sudah menyertakan workflow `.github/workflows/build-apk.yml`.

1. Upload semua isi folder project ini ke repository GitHub.
2. Buka tab **Actions**.
3. Jalankan workflow **Build AI Reply APK** (atau push ke branch `main`).
4. Setelah workflow selesai, download artifact bernama **AI-Reply-debug-apk**.
5. Di dalam artifact ada `app-debug.apk` yang dapat dipasang di Android.

## Setup pertama kali

1. Install lalu buka AI Reply.
2. Tempel API key OpenRouter.
3. Biarkan model `openrouter/auto` atau isi slug model OpenRouter lain.
4. Tekan **SIMPAN PENGATURAN**.
5. Tekan **AKTIFKAN AKSES NOTIFIKASI**, lalu aktifkan AI Reply di halaman Pengaturan Android.
6. Tekan **IZINKAN NOTIFIKASI JAWABAN** dan berikan izin.
7. Nyalakan **Aktifkan pemantauan notifikasi**.
8. Saat pesan masuk, perluas notifikasi AI Reply lalu tekan **TANYA JAWABAN**. Setelah jawaban muncul, perluas notifikasi hasil untuk melihat aksi **SALIN** atau **KIRIM KE CHAT**.
9. **KIRIM KE CHAT** hanya tersedia pada notifikasi sumber yang benar-benar menyediakan aksi Android `RemoteInput` dengan input teks bebas.

## Info teknis

- Package: `id.ndrazy.aireply`
- Minimum Android: 8.0 (API 26)
- Compile/target SDK: 35
- Tidak memakai Accessibility Service, overlay permission, SMS permission, atau screen-reading.


## Tanya AI lewat notifikasi

Setelah API key tersimpan dan aplikasi pernah dibuka, AI Reply menampilkan notifikasi tetap **AI Reply siap**. Tekan **TANYA AI**, ketik pertanyaan di kolom balas cepat Android, lalu kirim. Jawaban muncul sebagai notifikasi dengan tombol **SALIN** dan **TANYA LAGI**.

Pada notifikasi pesan masuk, tersedia **TANYA JAWABAN** untuk menjawab isi pesan dan **TANYA AI** untuk mengetik pertanyaan lain. Untuk soal pilihan ganda dalam mode AUTO, jawaban ditampilkan sebagai huruf beserta teks opsi, misalnya `C. Bakar`.

**Catatan:** fitur input langsung mengandalkan Android RemoteInput. KIRIM KE CHAT hanya ditampilkan jika aplikasi sumber menyediakan aksi Quick Reply.


## Dua mode operasi

### Mode 1 — Tanya Jawab Notifikasi
- Notifikasi tetap **AI Reply siap** menyediakan kolom `TANYA AI`.
- Pertanyaan dapat diketik langsung dari notification shade tanpa membuka aplikasi.
- Jawaban tampil sebagai notifikasi dengan tombol `SALIN` dan `TANYA LAGI`.
- Pemantauan pesan masuk dari aplikasi lain bersifat opsional dan memerlukan Notification Listener.

### Mode 2 — Deteksi Layar APK
- Pilih `MODE 2 · DETEKSI LAYAR APK` di aplikasi. Notifikasi kontrol `AI Reply · Mode Deteksi Layar` akan muncul; tekan `MULAI DETEKSI` di notifikasi atau tombol mulai di aplikasi.
- AI Reply akan membuka dialog sistem **Mulai merekam atau mentransmisikan layar**. Persetujuan ini wajib; Android tidak mengizinkan perekaman layar diam-diam.
- Setelah izin diberikan, layanan foreground membaca layar yang sedang tampil dengan ML Kit OCR setiap sekitar 2,2 detik.
- Hanya teks yang dikenali sebagai pertanyaan/soal dan lolos filter sensitif yang dikirim ke OpenRouter. Jawaban muncul sebagai notifikasi dan dapat disalin.
- Notifikasi layanan menyediakan `RESET` untuk menghapus deteksi sebelumnya saat pindah aplikasi/soal, serta `STOP` untuk mengakhiri perekaman.
- Aplikasi yang memakai proteksi layar (`FLAG_SECURE`) dapat menampilkan layar hitam/kosong saat ditangkap.

**Privasi:** Mode 2 menangkap seluruh tampilan layar yang terlihat selama sesi yang kamu setujui. OCR dilakukan di perangkat; teks pertanyaan yang terdeteksi dikirim ke OpenRouter untuk dijawab. Jangan aktifkan saat layar menampilkan informasi rahasia.


## Perbaikan pembacaan layar penuh
- Mode layar menangkap seluruh tampilan Android melalui MediaProjection, tidak bergantung pada nama aplikasi sumber.
- OCR menjalankan model Latin, Chinese, Devanagari, Japanese, dan Korean; teks gabungan seluruh layar dikirim sebagai satu konteks ke OpenRouter.
- Tidak lagi menyaring layar berdasarkan kata tanya atau format pilihan ganda.
- Notifikasi aktif memiliki satu tombol MATIKAN DETEKSI; saat mati, notifikasi launcher memiliki satu tombol HIDUPKAN DETEKSI. Android tetap meminta persetujuan rekam layar saat dihidupkan kembali.
- Batasan: secure window/DRM dapat menghasilkan layar hitam; OCR tidak menjamin pembacaan tulisan tangan, gambar/diagram tanpa teks, rumus kompleks, atau semua font/bahasa. Teks layar yang terbaca dikirim ke OpenRouter untuk dianalisis. OTP/PIN/password ditahan agar tidak terkirim.


## NDRAZY AI 2.0.0 update

- App display name changed to NDRAZY AI; existing app icon/drawable is retained.
- Added device-local sign-up/login. This is not cloud authentication and does not sync between devices.
- OpenRouter API key remains encrypted using Android Keystore.
- Added free-model discovery, automatic model fallback for rate/quota/temporary errors, and a rolling model activity log.
- Answer notifications reuse one notification ID and remove older answer-channel notifications before showing the newest answer.
- Screen-mode notification action now toggles AI processing only. Pausing AI keeps the active MediaProjection session alive; resuming does not request screen-capture permission again. The separate end-session control stops screen capture.

Build verification note: source changes have been statically checked in this workspace, but a full Android Gradle build and on-device test have not been run here.


## NDRAZY AI 2.1.0 — stabilitas dan navigasi

- Dashboard native dengan tab Beranda, Otomatis, Model, dan Pengaturan.
- Slogan dan tampilan ringkasan status aplikasi di Beranda.
- ID notifikasi dipisahkan agar launcher Tanya AI, permintaan, jawaban, dan status proses tidak saling menimpa.
- Permintaan AI dari notifikasi diproses oleh foreground service, bukan pekerjaan jaringan panjang di dalam BroadcastReceiver.
- Ada notifikasi progres layanan, penanganan error yang terlihat, dan wake lock sementara saat request berjalan agar CPU tidak tidur di tengah request.
- Permintaan pesan masuk menggunakan satu slot notifikasi terbaru untuk mencegah tumpukan; hasil jawaban menggunakan slot tersendiri.
- Permintaan lama dibersihkan ketika aplikasi dibuka, tanpa menghapus notifikasi foreground service yang sedang aktif.
- NotificationListener meminta Android menyambungkan ulang layanan ketika terjadi disconnect.
- Pesan hanya ditandai sebagai sudah terlihat setelah Android menerima notifikasi permintaan. Jika notifikasi gagal diposting, pesan dapat dicoba lagi.
- OCR layar tidak lagi menandai layar sebagai selesai sebelum notifikasi jawaban berhasil dikirim. Kegagalan koneksi/model dicoba ulang dengan jeda 20 detik.
- Teks notifikasi NDRAZY AI sendiri dikecualikan dari konteks OCR berikutnya untuk mencegah jawaban membaca dan menjawab notifikasinya sendiri.

Catatan batasan: NotificationListener hanya bisa membaca teks yang disediakan oleh aplikasi sumber dan Android. Notifikasi yang disembunyikan, dienkripsi, atau hanya menampilkan placeholder tidak dapat dipulihkan oleh aplikasi ini. Perilaku tetap perlu diuji di perangkat Android target karena pengelolaan baterai tiap vendor dapat memutus layanan latar belakang.


## NDRAZY AI 2.2.0 — UI profesional dan perbaikan notifikasi

- UI dipisah menjadi halaman Beranda, Otomatis, Model & Koneksi, dan Pengaturan dengan navigasi bawah yang konsisten. Beranda memiliki slogan, ringkasan status, dan akses cepat ke mode.
- ID notifikasi untuk launcher, permintaan, jawaban, progres, dan foreground request dibuat unik supaya konten tidak saling menimpa.
- Request dari aksi notifikasi dipindahkan ke `AiRequestService` foreground. Proses jaringan tidak lagi bergantung pada waktu hidup singkat `BroadcastReceiver`; tersedia progres, pelaporan error, dan wake lock sementara selama request.
- Listener menangani notifikasi group summary, memperluas ekstraksi teks, meminta Android melakukan rebind saat disconnect, dan memulihkan notifikasi aktif yang masih baru ketika listener tersambung kembali.
- Deduplikasi tidak dilakukan sebelum notifikasi berhasil diposting. Ringkasan dan child notification dengan pesan sama menggunakan fingerprint berbasis sumber, pengirim, teks, dan bucket waktu.
- Request masuk dan jawaban memakai slot notifikasi terpisah; notifikasi jawaban lama diperbarui pada slot yang sama agar tidak menumpuk.
- Mode layar menyimpan fingerprint hanya setelah jawaban benar-benar tampil dan mencoba ulang layar yang sama jika request atau posting jawaban gagal. OCR mengabaikan overlay notifikasi NDRAZY AI sendiri untuk menghindari loop.

Verifikasi lokal: XML resource/manifest valid, ID notifikasi unik, manifest service/permission konsisten, dan pemindaian parser Kotlin tidak menemukan error sintaks. Android SDK/Gradle tidak tersedia di lingkungan ini, jadi `assembleDebug` dan uji perangkat belum dapat dijalankan. Build GitHub Actions serta pengujian di HP tetap diperlukan untuk memverifikasi kompatibilitas dan perilaku notifikasi pada ROM perangkat.
