# Berkontribusi ke Whisper

Terima kasih telah membantu mengembangkan Whisper.

## Ruang Lingkup

- `rust/`: bridge JNI (`whisper_core`) di atas `oxidezap/whatsapp-rust`.
- `android/`: aplikasi Android Kotlin + Jetpack Compose (`app.whisper.messenger`).
- `.github/workflows/build-whisper-apk.yml`: pipeline build APK di GitHub Actions.
- `DESIGN.md`: arah visual, palet warna, dan spesifikasi ikon 3 warna.

## Alur Kerja

1. Fork repositori ini dan buat branch baru dari `main`.
2. Lakukan perubahan yang fokus pada satu bug atau satu fitur.
3. Jangan menyertakan keystore (`*.jks`, `*.keystore`), file APK, atau database sesi (`*.db`, `whatsapp.db*`) di dalam commit.
4. Pastikan simbol JNI di `rust/src/lib.rs` dan `android/app/src/main/java/app/whisper/messenger/bridge/WhisperNative.kt` tetap cocok jika Anda mengubah antarmuka native.
5. Push branch ke fork Anda dan buka Pull Request ke `main`. Workflow GitHub Actions akan menjalankan build APK untuk memvalidasi perubahan pada `android/` atau `rust/`.

## Konvensi

- Untuk perubahan UI, ikuti arah desain dan batas kontras di `DESIGN.md` serta pastikan mode terang dan gelap tetap terbaca.
- Tulis komentar kode seperlunya saja untuk menjelaskan alasan teknis atau batasan platform, bukan mengulang isi kode.
- Periksa agar tidak ada token, kata sandi, nomor telepon pribadi, atau log percakapan nyata di issue maupun PR.

## Lisensi

Dengan mengirim Pull Request, Anda menyetujui bahwa kontribusi Anda dilisensikan di bawah lisensi MIT yang sama dengan proyek ini.
