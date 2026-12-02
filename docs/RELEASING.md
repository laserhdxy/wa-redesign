# Releasing

The in-app updater reads the **latest GitHub release**, so tag and asset names must follow this scheme exactly.

1. Bump `versionName`/`versionCode` in `app/android/build.gradle.kts` (versionName = `alphaX.Y`, versionCode must increase).
2. Build and sign: `cd app && python -I tools/pack.py && ./gradlew assembleRelease`. Always sign with the **same keystore** (otherwise updates fail to install).
3. Rename the APK to `wa-redesign-<version>.apk`, e.g. `wa-redesign-alpha2.3.apk`.
4. Add the entry to `CHANGELOG.md` and write `docs/releases/<version>.md` (release text).
5. Tag the commit `alphaX.Y` (e.g. `alpha2.3`) and push the tag.
6. On GitHub: *Releases → Draft a new release*, choose the tag, tick **Pre-release** while in alpha, paste `docs/releases/<version>.md` as the text, attach the APK as an asset, publish.
7. Check: https://github.com/laserhdxy/whatsapp-redesign/releases/latest shows the new release and the asset name matches; open the old app version and run *Check for updates*.

Notes: never attach `auth`, logs or databases. Keep exactly one APK asset per release. Tag = version string the updater compares.
