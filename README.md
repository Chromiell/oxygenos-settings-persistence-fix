# OnePlus Nord (OxygenOS 12) — Fix Settings Resetting on Reboot

A documented workaround and small companion app for a family of OxygenOS/ColorOS 12 bugs on the
OnePlus Nord (AC2003) and similar devices:

- **Default keyboard resets** after every reboot (e.g. GboardWU / Gboard / any third-party IME).
- **Quick Settings layout resets** after every reboot, so added tiles like **NFC** disappear.
- **Auto-rotate turns off** after every reboot.
- Other `Settings.Secure` preferences also stop persisting.

Tested on: **OnePlus Nord (AC2003), Android 12 / SDK 31, OxygenOS 12.1, build `AC2003_11_F.24`**
(security patch 2023-12-05), unrooted. The app and script require **no root**.

---

## Table of contents

1. [The root cause](#the-root-cause)
2. [Repository contents](#repository-contents)
3. [Step-by-step fix (ADB)](#step-by-step-fix-adb)
4. [Automatic prevention with QS Hide Fix](#automatic-prevention-with-qs-hide-fix)
5. [Alternative: Termux + Termux:Boot script](#alternative-termux--termuxboot-script)
6. [Auto-rotate if it still resets](#auto-rotate-if-it-still-resets)
7. [Verification checklist](#verification-checklist)
8. [Maintenance and recurrence](#maintenance-and-recurrence)
9. [Building from source](#building-from-source)
10. [Privacy, security and signing](#privacy-security-and-signing)
11. [References](#references)

---

## The root cause

On affected OxygenOS/ColorOS builds, `Settings.Secure.op_sysui_qs_tiles_hide` grows without bound.
It is supposed to contain a comma-separated list of hidden Quick Settings tiles, but the OEM
SystemUI (`QSTileHost$OperatorCustom$HideTileBroadcastReceiver`) appends duplicate entries on
each boot and state change without deduplication.

On the tested Nord it contained **65,603 characters** — the same 76-character tile ID repeated
852 times:

```text
custom(com.android.phone/com.android.oplus.wificalling.OplusWifiCallingTile)
```

Android's `SettingsProvider` serializes each namespace to `/data/system/users/0/settings_*.xml`
using `FastDataOutput.writeUTF()` / the binary XML serializer, which has a **65,535-byte limit
per string**. Once this single value exceeds it, every write of `settings_secure.xml` fails:

```text
E SettingsState: Failed to write settings, restoring backup :Modified UTF-8 length too large: -65603
```

`SettingsProvider` rolls back to the last successfully written `settings_secure.xml`. Changes to
`Settings.Secure` values still take effect in RAM for the current boot, but are silently lost at
reboot — so the Quick Settings layout (including the NFC tile), the default keyboard and other
secure settings revert to an older snapshot.

**Auto-rotate is a separate OxygenOS 12 regression.** Its state lives in
`Settings.System.accelerometer_rotation` (`settings_system.xml`), which is not affected by the
secure-file overflow. See [Auto-rotate if it still resets](#auto-rotate-if-it-still-resets).

More detail, evidence and log excerpts: [`docs/oneplus-nord-settings-persistence-report.md`](docs/oneplus-nord-settings-persistence-report.md).

---

## Repository contents

| Path | Description |
|---|---|
| `QsHideFix/` | Tiny Android app (no dependencies, ~13 KB) that trims `op_sysui_qs_tiles_hide` on boot, on package update, on user unlock, and on a 12-hour alarm. Includes prebuilt `QsHideFix.apk`. |
| `QsHideFix/src/` | App source (`Cleanup`, `CleanupReceiver`, `MainActivity`). |
| `QsHideFix/build.sh` | Gradle-free build script (aapt2 + javac + d8 + zipalign + apksigner). |
| `termux/cleanup-qshide.sh` | Alternative Termux:Boot script (no app needed). |
| `docs/oneplus-nord-settings-persistence-report.md` | Full inspection report, root-cause analysis, commands, evidence and references. |

---

## Step-by-step fix (ADB)

You need a PC with `adb` (Android SDK Platform Tools) and a USB cable.

### 1. Enable Developer options and USB debugging

1. **Settings → About device → Version** → tap **Build number** 7 times.
2. **Settings → System settings → Developer options** → enable **USB debugging**.
3. Connect USB and accept the RSA fingerprint prompt on the phone.

### 2. Enable "Disable permission monitoring" (temporary, required for ADB writes)

On OxygenOS/ColorOS, adb shell is blocked from changing settings or granting permissions while
permission monitoring is active (`persist.sys.permission.enable=true`). Without this step you get
errors such as `com.android.shell was not granted WRITE_SETTINGS` or
`Permission denial: writing to settings requires WRITE_SECURE_SETTINGS`.

1. In **Developer options → Apps**, enable **Disable permission monitoring** (newer builds may
   call it **Disable system optimisation**; on the tested OxygenOS 12 build the label is
   **Disable permission monitoring**). Confirm any warning.
2. **Restart the phone.**
3. Reconnect USB and confirm authorization (`adb devices -l`).

Verify shell writes now work:

```bash
adb shell settings put system accelerometer_rotation 1
```

No `SecurityException` means you are ready.

### 3. Re-apply your desired settings

Changes to secure settings go into RAM even while the overflow is still present; the next step
writes them to disk successfully.

```bash
# Keyboard: replace with your own IME id from `adb shell ime list -s`
# Example: GboardWU
adb shell ime enable dev.jason.com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME
adb shell ime set    dev.jason.com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME

# Auto-rotate on, portrait fallback
adb shell settings put system accelerometer_rotation 1
adb shell settings put system user_rotation 0
```

### 4. Remove the oversized secure setting

```bash
# Optional backup of the offending value
adb exec-out settings get secure op_sysui_qs_tiles_hide > qs_tiles_hide.bak

# Clear logcat, then delete the key
adb logcat -b all -c
adb shell settings delete --user 0 secure op_sysui_qs_tiles_hide

# Alternative: keep one valid entry instead of deleting
# adb shell "settings put secure op_sysui_qs_tiles_hide 'custom(com.android.phone/com.android.oplus.wificalling.OplusWifiCallingTile)'"

# Verify
adb shell settings get secure op_sysui_qs_tiles_hide          # expect: null (or one entry)
adb logcat -d -b all | grep -E "Failed to write settings|SettingsState"   # expect: no output
```

This triggers a successful write of `settings_secure.xml`, persisting the keyboard and other
secure values currently in memory.

### 5. Reboot and verify

```bash
adb reboot
adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done

adb shell settings get secure default_input_method            # your keyboard
adb shell settings get secure op_sysui_qs_tiles_hide | wc -c  # small (76 or a few hundred), never ~65,603
adb shell settings get system accelerometer_rotation          # should be 1
adb logcat -d -b all | grep -c "Failed to write settings"     # expect 0
```

### 6. Re-add the NFC Quick Settings tile

Quick Settings edit UIs differ by OxygenOS version. Pull down the panel, tap **Edit** (pencil),
drag the **NFC** tile into the active tiles, and tap **Done/Back**. (NFC itself can be off; the
tile is still available as long as the device has NFC hardware.)

Verify it persisted:

```bash
adb shell settings get secure sysui_qs_tiles | grep -o nfc    # expect: nfc
```

Reboot once more and check the tile is still present.

---

## Automatic prevention with QS Hide Fix

The duplicate entries refill at boot (about 1–10 per boot depending on the device/state). Left
alone, the value reaches the 65,535-byte limit again after roughly 85–425 reboots. **QS Hide
Fix** trims it back to a single entry automatically — on boot, on package update, on user unlock
(if delivered), 90 seconds after boot, and every 12 hours via an inexact repeating alarm.

It requests only `WRITE_SECURE_SETTINGS` and `RECEIVE_BOOT_COMPLETED`, has no internet permission
and no telemetry. Package: `dev.chromiell.qshidefix`.

### Install and grant (while "Disable permission monitoring" is still ON)

From the repository root:

```bash
# 1. Install the prebuilt APK
adb install -r QsHideFix/QsHideFix.apk

# 2. Grant the one-time secure-settings permission
adb shell pm grant dev.chromiell.qshidefix android.permission.WRITE_SECURE_SETTINGS

# 3. Verify both permissions are granted
adb shell dumpsys package dev.chromiell.qshidefix | grep -E "WRITE_SECURE_SETTINGS|RECEIVE_BOOT_COMPLETED"

# 4. Launch the app once so Android enables its boot receiver and schedules the alarms
adb shell am start -n dev.chromiell.qshidefix/.MainActivity

# 5. (Recommended) exempt it from Doze/app standby
adb shell cmd deviceidle whitelist +dev.chromiell.qshidefix
```

On the phone:

1. In **QS Hide Fix**, tap **Clean now** once. The status line should say `already clean` or
   `trimmed ... -> 1 entry`.
2. For extra reliability on OxygenOS, allow background activity/auto-launch for the app:
   **Settings → Apps → App management → QS Hide Fix → Battery usage** → enable **Allow background
   activity** and **Allow auto-launch**. Optionally also **Settings → Battery → Advanced settings
   → Optimize battery use → QS Hide Fix → Don't optimize**. (The ADB `deviceidle whitelist`
   command above already puts the app in the `EXEMPTED` standby bucket.)

### Verify the automation

```bash
# Repeating 12-hour alarm should be listed
adb shell dumpsys alarm | grep -i qshidefix

# App should be Doze-whitelisted
adb shell dumpsys deviceidle whitelist | grep -i qshidefix

# After a reboot (wait ~1–3 minutes), value should stay small and the alarm should have run
adb shell settings get secure op_sysui_qs_tiles_hide | wc -c
adb logcat -d -b all | grep -c "Failed to write settings"   # expect 0
```

### Finishing setup: USB debugging and permission monitoring

- You can disconnect USB and turn **USB debugging OFF**; the app does not need ADB, USB or a PC.
- For **Disable permission monitoring**: first test with it still ON, then turn it OFF and open QS
  Hide Fix → **Clean now**:
  - If it still reports `already clean`/`trimmed`, normal permission monitoring can stay enabled.
  - If it reports `SecurityException: WRITE_SECURE_SETTINGS not granted` (or
    `write returned false`), turn **Disable permission monitoring back ON** (reboot if needed)
    and leave it on. USB debugging can still be off.
- Do not uninstall/reinstall the app casually: the `WRITE_SECURE_SETTINGS` grant is tied to the
  package and a reinstall needs ADB + permission monitoring enabled again to re-grant it.
- After the next normal reboot, open QS Hide Fix and confirm **Last cleanup** shows that boot's
  timestamp.

---

## Alternative: Termux + Termux:Boot script

If you prefer a script instead of installing the app (Termux must already be installed):

1. Grant Termux the secure-settings permission while Disable permission monitoring is ON:
   ```bash
   adb shell pm grant com.termux android.permission.WRITE_SECURE_SETTINGS
   ```
2. Install **Termux:Boot** (F-Droid) and open it once.
3. Copy [`termux/cleanup-qshide.sh`](termux/cleanup-qshide.sh) to `~/.termux/boot/` and make it
   executable:
   ```sh
   mkdir -p ~/.termux/boot
   # copy cleanup-qshide.sh there
   chmod +x ~/.termux/boot/cleanup-qshide.sh
   sh ~/.termux/boot/cleanup-qshide.sh   # test it now
   ```
4. Set Termux and Termux:Boot to **Unrestricted** battery usage / allow background activity.

The script runs once at boot and resets the value to a single tile entry if it is not already
clean. The app is more robust (native API, boot + follow-up + 12-hour alarm, no dependency on
`/system/bin/settings` from an app UID).

---

## Auto-rotate if it still resets

`accelerometer_rotation` lives in `Settings.System`, which is separate from the failing secure
file. Auto-rotate turning off on every reboot is a documented OxygenOS 12 regression on several
OnePlus devices. After the secure-settings fix and a reboot:

1. Check `adb shell settings get system accelerometer_rotation`.
2. If it is `0`, re-apply and reboot once more:
   ```bash
   adb shell settings put system accelerometer_rotation 1
   adb shell settings put system user_rotation 0
   adb reboot
   ```
3. If it still resets, no official one-shot fix exists on stock OxygenOS 12. Options:
   - Rootless boot automation: grant `WRITE_SECURE_SETTINGS` to Termux/Tasker/MacroDroid and run
     the two `settings put system` commands at boot (e.g. Termux:Boot script or MacroDroid boot
     macro).
   - Rooted devices: run the same commands from a Magisk boot script.
   - A newer ROM/Android version (see the report for unofficial LineageOS support for `avicii`).

---

## Verification checklist

- [ ] `settings get secure default_input_method` returns your keyboard after a reboot.
- [ ] `settings get secure sysui_qs_tiles` contains `nfc` and the NFC tile stays in Quick Settings.
- [ ] `settings get secure op_sysui_qs_tiles_hide` stays small (well under 65,535 chars).
- [ ] `settings get system accelerometer_rotation` is `1` after reboot.
- [ ] `logcat` has no `Failed to write settings` / `Modified UTF-8 length too large` entries.
- [ ] `dumpsys alarm` lists the QS Hide Fix 12-hour alarm and `dumpsys deviceidle whitelist`
      includes the app.

---

## Maintenance and recurrence

- The duplicate entries are still added by OxygenOS at boot; the app simply trims them back to
  one entry. It is a workaround for the OEM bug, not a replacement ROM.
- Without the app, monitor the key occasionally:
  ```bash
  adb shell settings get secure op_sysui_qs_tiles_hide | wc -c   # keep well under 65,536
  ```
  If it approaches ~60,000 chars (or secure settings start reverting again), repeat the delete
  command from step 4 (requires Disable permission monitoring ON and USB debugging).
- Uninstalling QS Hide Fix leaves the cleaned value in place; OxygenOS will slowly accumulate
  duplicates again.

---

## Building from source

The prebuilt APK is included. To rebuild, you need JDK 17+ and an Android SDK containing
`platforms;android-33` and `build-tools;34.0.0` (no Gradle needed):

```bash
cd QsHideFix
JAVA_HOME=/path/to/jdk17 ANDROID_HOME=/path/to/android-sdk ./build.sh
```

`build.sh` compiles the Java sources against `android.jar`, links the manifest with `aapt2`,
dexes with `d8`, aligns with `zipalign` and signs with `apksigner`.

The keystore `QsHideFix/qshidefix.keystore` is generated locally by `build.sh` if missing and is
listed in `.gitignore` — **never commit it**. The prebuilt APK in this repository was signed with
a local debug key; if you rebuild it with a different key, Android will refuse to update over the
existing install, so uninstall and reinstall (and re-grant the permission) after switching keys.

---

## Privacy, security and signing

- The repository contains **no personal data, device serial numbers, account details, tokens or
  private signing keys**.
- The app requests only:
  - `android.permission.WRITE_SECURE_SETTINGS` — to trim `op_sysui_qs_tiles_hide`
  - `android.permission.RECEIVE_BOOT_COMPLETED` — to run the cleanup after boot
- It has no `INTERNET` permission, no analytics and no background network activity.
- Before publishing, make sure **Disable permission monitoring** guidance is understood: enabling
  that developer option lowers OxygenOS permission monitoring and should only be left on if
  needed for ADB grants/app writes.
- `WRITE_SECURE_SETTINGS` is a powerful privilege. Only grant it to apps/scripts you trust.

---

## References

- [OxygenOS/ColorOS `op_sysui_qs_tiles_hide` overflow fix (dev.to)](https://dev.to/josemartinez/a-fix-for-a-bug-in-oneplus-oxygenos-13-and-14-quick-settings-tiles-resetting-after-every-reboot-5mi)
- [Technical advisory: 64 KB UTF-8 serialization overflow in OxygenOS/ColorOS SettingsState (gist)](https://gist.github.com/H3XDaemon/47b44057c0d70721380fbf33f2c4d496)
- [HeliBoard issue #801 — keyboard resets on reboot on OnePlus devices](https://github.com/HeliBorg/HeliBoard/issues/801)
- [OnePlus Community — auto-rotate turns off after reboot (OxygenOS 12)](https://community.oneplus.com/thread/1548205)
- [OnePlus Community — auto-rotate turns off after restart](https://community.oneplus.com/thread/1540171)
- [OnePlus Community — OxygenOS 12 auto-rotate regression](https://community.oneplus.com/thread/1531351)
- [OnePlus Community — OnePlus 9 Pro Android 12 ADB permission monitoring restriction](https://community.oneplus.com/thread/1581789)
- [Stack Overflow — WRITE_SECURE_SETTINGS denial on OnePlus OxygenOS 12](https://stackoverflow.com/questions/70990131/requiresandroid-permission-write-secure-settings-while-running-adb-shell-comman)
- [LineageOS wiki — OnePlus Nord (avicii)](https://wiki.lineageos.org/devices/avicii)
