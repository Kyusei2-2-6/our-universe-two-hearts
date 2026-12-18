# Our Universe — Android Native

Fondasi awal aplikasi Android native tanpa WebView.

## Isi saat ini
- Kotlin + Jetpack Compose + Material 3.
- UI dark cosmic dan navigasi native.
- Home, Game Zone, dialog kartu Quantum Focus yang responsif, placeholder Couple Connect dan Our Bond.
- Tidak meminta izin kamera, tidak ada alur selfie saat masuk.
- Package ID: `com.ouruniverse.twohearts`.

## Belum diimplementasikan
- Supabase Auth / PostgREST / Realtime / Storage.
- Migrasi semua fitur website.
- Sinkronisasi data dan riwayat.
- Engine permainan multiplayer.
- Push notifications.

Tidak ada SQL migration dan tidak ada akses database pada starter ini.

## Build
Buka folder ini di Android Studio dengan JDK 17 dan Android SDK 35, lalu jalankan:
`./gradlew :app:assembleDebug`

Gradle Wrapper belum disertakan. Android Studio dapat membuat wrapper atau gunakan instalasi Gradle lokal yang kompatibel.

## Catatan
Starter ini adalah fondasi UI, bukan APK produksi. Jangan mengganti package ID setelah rilis pertama tanpa rencana migrasi aplikasi.
