# Kaathoram Radio

Accessible live internet radio Android app designed for TalkBack and Jieshuo screen reader users.

**Kaathoram Radio is an initiative of the Rewad Foundation Visually Impaired Wing.**

## Features
- Live radio streaming powered by AndroidX Media3 (ExoPlayer)
- Background playback via foreground service with Play / Stop media notification controls
- Accessible UI with top header, polite live region status updates, and bottom-anchored Play / Stop buttons
- Primary HTTPS stream with automatic backup fallback and auto-reconnect on network loss/recovery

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
