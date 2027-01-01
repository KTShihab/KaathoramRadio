# Kaathoram Radio

Accessible live internet radio Android app designed for TalkBack and Jieshuo screen reader users.

## Features
- Live radio streaming powered by AndroidX Media3 (ExoPlayer)
- Background playback via foreground service with media notification controls (Play / Pause / Stop)
- Accessible UI with heading semantics, polite live region status updates, and large touch targets
- Primary HTTPS stream with automatic single-attempt fallback to backup stream

## Build
Build a signed release APK locally:

1. Create your own release keystore (kept private, never committed to Git).
2. Add a local `keystore.properties` file in the project root:
   ```properties
   storeFile=your-release-key.jks
   storePassword=your-store-password
   keyAlias=your-key-alias
   keyPassword=your-key-password
   ```
3. Run:
   ```powershell
   .\gradlew.bat assembleRelease
   ```

> **Note:** Signing keys (`*.jks`, `*.keystore`) and `keystore.properties` are intentionally excluded via `.gitignore`.
