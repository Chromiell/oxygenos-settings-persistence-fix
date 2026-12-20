# QS Hide Fix

A tiny Android app (no dependencies, ~13 KB) for OxygenOS/ColorOS 12 devices such as the
OnePlus Nord (AC2003). It prevents the hidden Quick Settings tile list
(`Settings.Secure.op_sysui_qs_tiles_hide`) from growing past Android's 65,535-byte string
serialization limit, which otherwise breaks persistence of all secure settings (Quick Settings
layout, default keyboard, etc.).

See the [root README](../README.md) for the full setup guide and background.

## What it does

- On **boot** (`BOOT_COMPLETED`), **app update** (`MY_PACKAGE_REPLACED`), **user unlock**
  (`USER_PRESENT`, if delivered by the OS), and a **12-hour repeating alarm**, it checks
  `Settings.Secure.op_sysui_qs_tiles_hide`.
- If the key is missing/null, it does nothing.
- If the value is not exactly one copy of
  `custom(com.android.phone/com.android.oplus.wificalling.OplusWifiCallingTile)`, it overwrites
  it with that single entry.
- It also schedules a one-shot follow-up cleanup 90 seconds after boot to catch entries
  appended by SystemUI shortly after boot.
- A small UI shows the current value/length, permission state and last cleanup result, with a
  **Clean now** button.

Package: `dev.chromiell.qshidefix`  
Permissions requested:

- `WRITE_SECURE_SETTINGS` — install-time/development permission, granted once via ADB
- `RECEIVE_BOOT_COMPLETED` — to run cleanup at boot

`minSdk 26`, `targetSdk 31`. No `INTERNET` permission, no analytics.

## Installation (no root)

Prerequisite: **Developer options → Disable permission monitoring** must be ON while granting
the permission. Keep it ON for reliable operation; if you turn it back off and the app reports a
`SecurityException`, turn it back on again.

From the repository root:

```bash
# 1. Install the APK
adb install -r QsHideFix/QsHideFix.apk

# 2. Grant the one-time secure-settings permission
adb shell pm grant dev.chromiell.qshidefix android.permission.WRITE_SECURE_SETTINGS

# 3. Verify the grant (should show granted=true)
adb shell dumpsys package dev.chromiell.qshidefix | grep WRITE_SECURE_SETTINGS

# 4. Launch the app once (required so Android allows its boot receiver)
adb shell am start -n dev.chromiell.qshidefix/.MainActivity

# 5. Optional/recommended: exempt from Doze and app standby
adb shell cmd deviceidle whitelist +dev.chromiell.qshidefix
```

On the phone:

1. Tap **Clean now** once to test (status should show `already clean` or
   `trimmed ... -> 1 entry`).
2. For extra reliability, allow background activity/auto-launch:
   **Settings → Apps → App management → QS Hide Fix → Battery usage** → enable **Allow background
   activity** and **Allow auto-launch**. Optionally also **Settings → Battery → Advanced settings
   → Optimize battery use → QS Hide Fix → Don't optimize**.

## Verification

```bash
# Current key: should be small (single entry = 76 chars), never 65,535+
adb shell settings get secure op_sysui_qs_tiles_hide
adb shell settings get secure op_sysui_qs_tiles_hide | wc -c

# Repeating alarm registered
adb shell dumpsys alarm | grep -i qshidefix

# Doze whitelist entry present
adb shell dumpsys deviceidle whitelist | grep -i qshidefix

# No settings write failures in logcat
adb logcat -d -b all | grep -c "Failed to write settings"   # expect 0
```

After a reboot, wait a couple of minutes and confirm the value is still small (76 chars, or at
most a few hundred if SystemUI added a couple of duplicates after the boot cleanup — the
follow-up alarm or next cleanup trims them again).

## Uninstall

```bash
adb uninstall dev.chromiell.qshidefix
```

Uninstalling the app does not touch the fixed setting; OxygenOS will resume accumulating
duplicates at the usual slow rate.

## Build

Requires JDK 17+ and an Android SDK with `platforms;android-33` and `build-tools;34.0.0`.
No Gradle is needed.

```bash
cd QsHideFix
JAVA_HOME=/path/to/jdk17 ANDROID_HOME=/path/to/android-sdk ./build.sh
```

`build.sh` generates a local `qshidefix.keystore` if one does not exist. That file is ignored by
`.gitignore` and **must not be committed**. The prebuilt `QsHideFix.apk` in this repository was
signed with a local debug key; if you rebuild with a different key, uninstall the old app before
installing the new build.

## Source layout

- `AndroidManifest.xml` — permissions, launcher activity, boot/alarm receiver
- `src/dev/chromiell/qshidefix/Cleanup.java` — read/trim logic
- `src/dev/chromiell/qshidefix/CleanupReceiver.java` — boot/update/unlock receiver + alarms
- `src/dev/chromiell/qshidefix/MainActivity.java` — status UI + Clean now button
- `build.sh` — Gradle-free build script (aapt2 + javac + d8 + zipalign + apksigner)
