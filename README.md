# Launcher Gaya iOS (MVP)
1. Buka folder ini di Android Studio (Ladybug atau lebih baru), tunggu Gradle sync.
2. Run ke emulator/HP. Lalu: Pengaturan > Aplikasi > Aplikasi default > Aplikasi layar utama > pilih "Launcher Gaya iOS".
3. Kembali ke launcher bawaan: pilih ulang launcher lama di menu yang sama.
Fitur: halaman home 4x6, dock, ikon rounded-square, Pustaka Aplikasi per kategori, pencarian, tekan lama (info/copot).

## Membuat APK
- Android Studio: menu Build > Build Bundle(s) / APK(s) > Build APK(s). Hasil: app/build/outputs/apk/debug/app-debug.apk
- Tanpa PC: unggah proyek ke repo GitHub, buka tab Actions > "Build APK" > Run workflow, lalu unduh artifact "app-debug-apk".
