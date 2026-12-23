# Releasing AEmulator Neo

Rules that keep in-app updates working and let a new APK install **over** the
previous one (no uninstall, no data loss):

1. **Always sign with the same key.** Android refuses to update an app signed
   with a different key — the user must uninstall first and loses app data.
   Release signing uses the private, untracked `keystore.properties` in the
   project root (see `.gitignore`; never commit the keystore or passwords).
   `app/build.gradle.kts` already signs both `release` and `debug` builds with
   that key when `keystore.properties` is present, so test builds install over
   releases too. A build made **without** `keystore.properties` (for example a
   debug APK built on another machine) is signed with that machine's debug key
   and will require an uninstall before/after installing it.
2. **Bump `versionCode` on every release** in `app/build.gradle.kts`
   (`defaultConfig`), and set `versionName` to the release version. Android
   rejects an update whose `versionCode` is not higher than the installed one,
   even if `versionName` looks newer. Current: `versionCode = 36`,
   `versionName = "0.2"` (the 0.2 release APK was built with versionCode 35).
3. **Name the release asset** `AEmulator-Neo-<version>.apk`
   (e.g. `AEmulator-Neo-0.2.apk`). The in-app updater
   (`app.aemu.update.UpdateAssetPolicy`) accepts that name and the older
   `...-io.carbusterrs.aeneo.apk` suffix. Tag the release with the version
   (`0.2`, `v0.3`, …) — the updater compares the tag with the installed
   `versionName`.
4. Keep `applicationId = "io.carbusterrs.aeneo"` unchanged.

Checklist for a release:

- [ ] `versionCode` increased, `versionName` updated
- [ ] built with the usual `keystore.properties` present
- [ ] asset named `AEmulator-Neo-<version>.apk`, tag `<version>`
- [ ] installed over the previous release on a test phone without uninstalling
