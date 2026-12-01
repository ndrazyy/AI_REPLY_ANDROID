# AI REPLY — Android Notification Answer Assistant

Aplikasi Android native berbasis Kotlin. AI Reply membaca teks notifikasi yang terlihat, mendeteksi pertanyaan, mengirim pertanyaan ke OpenRouter, lalu menampilkan hasilnya sebagai notifikasi jawaban di HP.

## Fitur

- Input API key OpenRouter langsung dari aplikasi.
- API key disimpan terenkripsi memakai Android Keystore (AES/GCM), bukan ditulis di source code.
- Model default: `openrouter/auto`.
- Mode jawaban:
  - **AUTO** — soal pilihan ganda mengeluarkan huruf `A/B/C/D/E` saja; pertanyaan lain dijawab singkat.
  - **HURUF SAJA** — hanya satu huruf `A/B/C/D/E`.
  - **JAWABAN SINGKAT** — satu kalimat pendek.
- Memindai teks notifikasi yang terlihat dan mendeteksi pertanyaan.
- Hasil AI muncul sebagai notifikasi baru dengan tombol **SALIN**.
- Opsi **Balas pengirim otomatis** memakai Android `RemoteInput`. Fitur ini nonaktif secara default dan hanya bisa bekerja saat aplikasi sumber menyediakan tombol balas cepat.
- Melewati pesan yang terdeteksi berisi OTP, kode verifikasi, password, atau PIN.
- Isi pesan tidak disimpan sebagai riwayat di aplikasi. Status aktivitas terakhir saja yang disimpan.
- Nama pengirim tidak dikirim ke OpenRouter; hanya teks pertanyaannya.

## Batasan penting

1. Akses notifikasi harus diaktifkan sendiri oleh pengguna melalui Pengaturan Android.
2. Jika aplikasi sumber tidak menyediakan aksi `RemoteInput`/Quick Reply, AI Reply tetap dapat menampilkan notifikasi jawaban, tetapi tidak bisa mengirim balasan keluar.
3. Pertanyaan harus tersedia sebagai teks notifikasi yang dapat dibaca. Isi pertanyaan yang hanya ada di gambar, voice note, atau preview yang disembunyikan tidak dapat diproses versi ini.
4. Preview pesan harus diizinkan oleh Android dan aplikasi sumber.
5. Teks pertanyaan dikirim ke OpenRouter/model provider yang dipilih untuk menghasilkan jawaban. Jangan gunakan untuk pesan rahasia atau sensitif.
6. Balas otomatis nonaktif saat pertama dipasang. Aktifkan hanya untuk chat yang memang kamu izinkan menerima balasan AI.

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
7. Nyalakan **Aktifkan AI otomatis**.
8. Biarkan **Balas pengirim otomatis** mati sampai kamu memang ingin jawaban AI dikirim sebagai chat ke pengirim.

## Info teknis

- Package: `id.ndrazy.aireply`
- Minimum Android: 8.0 (API 26)
- Compile/target SDK: 35
- Tidak memakai Accessibility Service, overlay permission, SMS permission, atau screen-reading.
