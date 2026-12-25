# Kebijakan Keamanan

## Melaporkan Kerentanan

Jangan membuka issue publik untuk kerentanan keamanan, kebocoran kredensial, atau masalah enkripsi sesi.

Laporkan secara privat melalui fitur **Security Advisories** di tab **Security** pada repositori GitHub ini (`Report a vulnerability`). Sertakan deskripsi masalah, langkah reproduksi, versi commit atau run Actions, serta dampaknya jika diketahui.

## Hal yang Perlu Diperhatikan Pengguna

- Whisper adalah klien pendamping tidak resmi yang dibangun di atas `oxidezap/whatsapp-rust`, bukan aplikasi resmi WhatsApp atau Meta.
- File `whatsapp.db` di penyimpanan internal aplikasi berisi kunci dan sesi akun Anda. Jangan pernah membagikannya atau memasukkannya ke dalam commit.
- Jika membangun APK rilis dengan keystore sendiri, simpan keystore dan kata sandinya di **GitHub Actions Secrets** (`WHISPER_KEYSTORE_BASE64`, `WHISPER_KEYSTORE_PASSWORD`, `WHISPER_KEY_ALIAS`, `WHISPER_KEY_PASSWORD`), bukan di dalam repositori.
- Jika mengunggah log untuk debugging (`WhisperRust` tag di logcat), hapus nomor telepon, JID, atau isi pesan pribadi terlebih dahulu.
