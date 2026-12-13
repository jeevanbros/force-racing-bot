# Force Racing Bot — Android Install, Update & Release Guide

## 1. Install on Android (7.0+)
1. Download `app-release.apk` from the latest GitHub Release.
2. Tap the downloaded APK. If prompted, tap **Settings** and enable **Allow from this source** (*Install unknown apps*).
3. Tap **Install** and open **Force Racing Bot**.

## 2. In-App Updates
- On launch (and every 12 hours), the app checks `https://api.github.com/repos/jeevanbros/force-racing-bot/releases/latest`.
- When a newer version is available, an **Update available** dialog and notification appear.
- Tapping **Update** downloads the APK via HTTPS, verifies its SHA-256 against `app-release.apk.sha256`, and opens Android's installer (Android requires one user tap on **Install**; sideloaded apps cannot install silently).
- Every release **must** be signed with the exact same keystore.

## 3. GitHub Secrets Required
Add these 4 repository secrets under **Settings → Secrets and variables → Actions**:
- `KEYSTORE_B64` — Base64 of your `.jks` signing keystore (`base64 -w 0 release.jks`)
- `KEYSTORE_PASSWORD` — Keystore password
- `KEY_ALIAS` — Key alias
- `KEY_PASSWORD` — Key password

## 4. How to Publish a New Version
1. Create your keystore once (keep a secure offline backup):
   `keytool -genkey -v -keystore signing/release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias forceracing`
2. Push this folder to GitHub (`jeevanbros/force-racing` or your dedicated bot repo).
3. Tag and push a release:
   `git tag v1.0.1 && git push origin v1.0.1`
4. GitHub Actions builds, verifies (`zipalign -c`, `apksigner verify`), checksums, and publishes `app-release.apk` + `app-release.apk.sha256`.
