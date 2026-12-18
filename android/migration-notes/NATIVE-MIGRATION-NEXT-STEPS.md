# Next steps

1. Verify this scaffold builds with Android Gradle Plugin 8.7.3, Kotlin 2.0.21, JDK 17, SDK 35.
2. Confirm Supabase Kotlin SDK version and API compatibility before adding dependencies.
3. Implement Auth using the existing Supabase project, preserving user UUIDs.
4. Map exact RLS, RPC, Storage paths and realtime publications from the current SQL migrations.
5. Port features incrementally. Never reset or recreate production data.
6. Port Game Zone reducer rules and legacy event replay before implementing multiplayer UI.
7. Profile Compose performance before considering Rust. Use Rust only for measured CPU-heavy engine code via JNI/NDK; keep UI/navigation/platform APIs in Kotlin.
8. The source's selfie camera is an optional Cosmic Scanner feature, not part of the auth form. Native login must not request camera permission or require a selfie. Keep camera out of onboarding; if scanner selfie remains, make it explicitly opt-in in that feature only.
