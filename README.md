# Pocket App Manager

Android app inventory, storage analyzer, and VirusTotal APK scanner built with Kotlin and Jetpack Compose (`minSdk 26`, `targetSdk 35`, `v2.1.0`).

## Features
- **App Inventory & Filtering:** Filter by Profile, Source (Play Store, GitHub, manual URLs), Purpose, and Size/Install/Usage sort.
- **Storage Analytics:** Visual breakdown of app, data, and cache usage across profiles.
- **VirusTotal Malware Scanner:** Keystore-encrypted API key (`AES-GCM`), SHA-256 hashing for base + split APKs, batch scanning with 4 req/min rate-limit spacing, manual APK upload with privacy confirmation, and optional `JobScheduler` background checks.
- **Liquid Glass UI:** Translucent glass surfaces, round liquid glass icon shells, animated space/aurora backgrounds, and edge-to-edge layout.

## Build
```bash
./gradlew assembleDebug
```
