# AGENTS.md

## Project
- Small public workaround repo for an OxygenOS/ColorOS 12 bug on OnePlus Nord (AC2003): `Settings.Secure.op_sysui_qs_tiles_hide` grows past Android's 65,535-byte `writeUTF` limit, so `settings_secure.xml` never persists. Symptoms: default keyboard, Quick Settings layout (incl. NFC tile) and other secure settings revert on reboot.
- Auto-rotate (`Settings.System.accelerometer_rotation`, `settings_system.xml`) is a separate OxygenOS 12 bug. Don't claim the secure-settings fix resolves it without verifying.
- `QsHideFix/` is the only code (Android app); `termux/cleanup-qshide.sh` is an alternative boot script; `docs/` holds the long inspection report. Root `README.md` is the authoritative user runbook — keep it in sync with behavior/commands.
- The key `op_sysui_qs_tiles_hide` and single-tile value `custom(com.android.phone/com.android.oplus.wificalling.OplusWifiCallingTile)` are duplicated in `Cleanup.java`, both READMEs, and the Termux script. Update all occurrences together.

## Build / verify
- No Gradle, AndroidX, resources, tests, or CI. Plain Java 8 framework APIs, programmatic UI, manifest-only build (`aapt2 link` produces a stub `resources.arsc`; expected).
- Build: `cd QsHideFix && JAVA_HOME=/path/to/jdk17 ANDROID_HOME=/path/to/android-sdk ./build.sh`. Needs JDK 17+ (`javac`), `python3`, and an SDK with exactly `platforms;android-33` and `build-tools;34.0.0`.
- Build overwrites tracked `QsHideFix/QsHideFix.apk` and creates gitignored `QsHideFix/build/` and `QsHideFix/qshidefix.keystore`. If app source changes, rebuild and commit the updated APK so the deliverable matches source.
- The keystore is not committed and is generated locally. Rebuilding with a different key changes the APK signature; Android then requires uninstall/reinstall (and re-granting `WRITE_SECURE_SETTINGS`). `build.sh` ends with `apksigner verify`; there are no unit tests.
- This machine has no Android SDK/JDK build tools by default; don't install system-wide packages/dependencies without asking first.

## App constraints
- Package id `dev.chromiell.qshidefix` (and action `dev.chromiell.qshidefix.action.CLEAN`) are hardcoded in the manifest, sources and docs. Don't rename package/source path casually — it changes app identity and requires reinstall/regrant on device.
- `Cleanup.run()` leaves a null/empty key untouched, skips when the value equals `SINGLE_TILE`, otherwise overwrites it with `SINGLE_TILE`. `CleanupReceiver` handles boot/package-replaced/user-present plus a one-shot follow-up (~90 s after boot) and a 12-hour repeating alarm.
- Keep `minSdk 26`, `targetSdk 31`, and only `WRITE_SECURE_SETTINGS` + `RECEIVE_BOOT_COMPLETED` permissions (no INTERNET/telemetry).
- `WRITE_SECURE_SETTINGS` can only be granted via `adb shell pm grant ...`; the app must be launched once after install (stopped-package rule) for its boot receiver to fire. Doze whitelist / standby exemption affects reliable alarm delivery.

## Device / ADB cautions
- Treat any connected device as a user's live phone: read-only inspection is fine; ask before install/grant/reboot/`settings put|delete`/changing developer options.
- OxygenOS blocks shell writes and `pm grant` with `SecurityException` while permission monitoring is active (`persist.sys.permission.enable=true`), even when `dumpsys package` shows permissions granted. The fix flow requires Developer options → "Disable permission monitoring" (OOS 12 label) + reboot, then grant/apply; verify with read-only `settings get`/`dumpsys`.
- Reboot verification must allow boot cleanup + the ~90 s follow-up alarm: check `op_sysui_qs_tiles_hide` length, `sysui_qs_tiles` (e.g. `nfc`), `dumpsys alarm | grep qshidefix`, `dumpsys deviceidle whitelist | grep qshidefix`, and zero `Failed to write settings` logcat lines.

## Public repo hygiene
- Never commit keystores/private keys, `.idsig`, `build/`, home-directory paths, device serials, Android IDs, emails, or account data. `.gitignore` covers signing/build artifacts; keep docs sanitized. `chromiell` remains only as part of the public app package id/source path.
