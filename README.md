<img src="assets/whisper-icon.svg" alt="Ikon Whisper" width="72" height="72" />

# Whisper

Klien Android pendamping WhatsApp yang memakai core Rust dari [oxidezap/whatsapp-rust](https://github.com/oxidezap/whatsapp-rust). Seluruh proses build APK dilakukan di GitHub Actions (tidak ada build lokal).

## Struktur Proyek

- `rust/`: crate `whisper_core` (`cdylib` JNI) yang membungkus `whatsapp-rust` untuk penautan QR / kode nomor telepon, koneksi WebSocket persisten (SQLite bundled), kirim/terima pesan teks, read receipt, indikator mengetik, dan logout.
- `android/`: aplikasi Android Kotlin + Jetpack Compose (`app.whisper.messenger`) dengan Room database lokal, DataStore tema (Ikuti Sistem, Terang, Gelap), foreground service (`WhisperService`), dan ZXing QR renderer.
- `assets/whisper-icon.svg`: pratinjau ikon huruf `W` geometris kustom 3 warna (`#0F1F1E`, `#F4F7F5`, `#16A37A`), sumber Android vector berada di `android/app/src/main/res/drawable/ic_launcher_*.xml`.
- `.github/workflows/build-whisper-apk.yml`: workflow GitHub Actions yang dioptimalkan untuk build berulang.
- `DESIGN.md`: arah desain, palet warna, kontras, dan alasan keputusan visual.

## Optimasi Build Berulang di GitHub Actions

1. **Cache `libwhisper_core.so` per hash sumber Rust**: jika Anda hanya mengubah UI Kotlin/Compose atau ikon, seluruh tahap Rust dan `cargo-ndk` dilewati.
2. **Reused NDK runner (`ANDROID_NDK_ROOT`)**: langsung memakai NDK bawaan runner GitHub Actions tanpa mengunduh ulang NDK ~1 GB.
3. **`Swatinem/rust-cache@v2` + `taiki-e/install-action@v2`**: menyimpan cache crate Rust (`diesel`, `libsqlite3-sys`, `ring`, `rustls`, `tokio`, `waproto`) dan memasang biner `cargo-ndk` tanpa kompilasi ulang.
4. **Profil Cargo `ci` untuk build `debug`**: memakai `opt-level = 2`, `lto = false`, dan `codegen-units = 16` agar kompilasi lebih cepat daripada `release` (`lto = "thin"`).
5. **Default ABI `arm64-v8a`**: memangkas waktu kompilasi pada build harian; `arm64-v8a,armeabi-v7a` tetap tersedia via `workflow_dispatch`.
6. **Gradle build cache + parallel**: mempercepat kompilasi Kotlin/Compose lewat `gradle/actions/setup-gradle@v4`.
7. **Concurrency cancellation & `paths` filter**: membatalkan build lama saat ada push baru dan melewati build untuk perubahan dokumentasi.

## Cara Build APK

1. Commit dan push perubahan ini ke branch `main` di repositori GitHub Anda.
2. Buka tab **Actions** lalu pilih **Build Whisper APK**.
3. Workflow berjalan otomatis saat ada perubahan di `android/` atau `rust/`, atau jalankan manual lewat **Run workflow** untuk memilih `debug`/`release` dan target ABI.
4. Unduh file APK dari bagian **Artifacts** (`Whisper-debug-<nomor>` atau `Whisper-release-<nomor>`).

### Opsional: Signing Release

Tanpa secrets, APK `release` ditandatangani dengan debug keystore agar tetap dapat dipasang untuk uji coba. Untuk signing produksi, tambahkan secrets repositori berikut:

- `WHISPER_KEYSTORE_BASE64`
- `WHISPER_KEYSTORE_PASSWORD`
- `WHISPER_KEY_ALIAS`
- `WHISPER_KEY_PASSWORD`

## Kontribusi & Keamanan

- Panduan kontribusi: [CONTRIBUTING.md](CONTRIBUTING.md)
- Kode etik komunitas: [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md)
- Pelaporan kerentanan keamanan: [SECURITY.md](SECURITY.md)

## Lisensi & Catatan

Proyek ini dirilis di bawah [Lisensi MIT](LICENSE).

Whisper adalah klien tidak resmi yang berjalan di atas [oxidezap/whatsapp-rust](https://github.com/oxidezap/whatsapp-rust) dan tidak berafiliasi dengan WhatsApp atau Meta. Penggunaannya dapat melanggar Ketentuan Layanan Meta dan berisiko menyebabkan pembatasan atau penangguhan akun.
