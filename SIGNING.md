# Release signing

The app is already published with the key that was originally the Android debug key.
That key is now promoted to the permanent release key, so existing installs keep
receiving updates. Do not create a new key unless you are ready to break updates
for everyone who already installed the app.

## Where the key lives

- Keystore: `~/.keys/pocket-release.jks`
- Password + alias: `~/.keys/pocket-keystore.properties`

Both are outside the repository and are ignored by Git (`*.jks`, `*.keystore`,
`keystore.properties`).

`app/build.gradle.kts` reads `~/.keys/pocket-keystore.properties` for release
builds. If the file is missing (another machine, CI), release builds fall back to
the debug key so local builds still work.

## Back it up now

Copy both files to two safe places, for example an encrypted cloud folder and an
offline USB drive:

- `pocket-release.jks`
- `pocket-keystore.properties` (it contains the password)

Store the password in a password manager as well. Losing the keystore means you
can never publish an update to `dev.antigem.appmanager` again.

## Restore on another machine

1. Copy both files into `~/.keys/` on that machine.
2. Keep the same file names, or edit `storeFile` in the properties file.
3. Build: `./gradlew :app:assembleRelease`
4. Verify the signature:

```
apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
```

The SHA-256 certificate fingerprint must be:

```
C7:34:75:F4:2A:E5:58:18:67:AB:23:17:8F:22:4B:6F:D5:18:ED:8D:8E:3B:6C:B7:62:85:4C:12:7B:CD:AF:20
```

Any other fingerprint means the APK will not install over the published app.

## Rules

- Never commit the keystore or the properties file.
- Never regenerate the debug keystore and expect it to sign updates; only the
  copy in `~/.keys` is authoritative.
- Keep the package name `dev.antigem.appmanager` forever.
- If the app ever moves to Google Play, use Play App Signing and keep this
  keystore as the upload key.
