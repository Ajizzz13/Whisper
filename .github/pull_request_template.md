## Ringkasan Perubahan

Jelaskan secara singkat apa yang diubah dan mengapa.

## Area Terdampak

- [ ] `android/` (UI Compose, Room, Service)
- [ ] `rust/` (bridge JNI `whisper_core`)
- [ ] `.github/workflows/` (CI build APK)
- [ ] Dokumentasi

## Checklist

- [ ] Tidak ada keystore, APK, database sesi (`*.db`), atau data pribadi di dalam commit.
- [ ] Simbol JNI di `rust/src/lib.rs` dan `WhisperNative.kt` tetap sinkron jika berubah.
- [ ] Perubahan UI tetap terbaca pada mode terang dan gelap (jika menyentuh UI).
- [ ] Build GitHub Actions lolos (atau sertakan alasan jika belum dijalankan).
