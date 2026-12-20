# OnePlus Nord (AC2003) — Settings Not Persisting Across Reboots

Inspection date: 2026-12-20
Device: OnePlus Nord (AC2003), Android 12 / SDK 31, OxygenOS 12.1
Build: `AC2003_11_F.24` (AC2003_11_F.24, fingerprint `OnePlus/Nord_EEA/Nord:12/RKQ1.211119.001/Q.GDPR.202510131819:user/release-keys`)
Security patch: 2023-12-05
Connection: `adb` (uid 2000 shell, not rooted; production build)

## Symptoms

1. **GboardWU** (`dev.jason.com.google.android.inputmethod.latin`) is selected as the default keyboard, but after every reboot the default/keyboard selection is lost and must be set again.
2. **NFC Quick Settings tile** is removed from the Quick Settings panel after every reboot when added.
3. **Auto-rotate** is enabled, but after every reboot it is off again.

## Summary / Verdict

- **Keyboard + NFC tile (and all other `Settings.Secure` values):** **Permanently fixable** with ADB. Root cause is a documented OxygenOS/ColorOS bug: the secure setting `op_sysui_qs_tiles_hide` has grown to **65,603 characters** (852 repeated copies of `custom(com.android.phone/com.android.oplus.wificalling.OplusWifiCallingTile)`). It exceeds the 65,535-byte limit of Android's `FastDataOutput.writeUTF()` / Binary XML serializer used by `SettingsProvider`. Every write of `/data/system/users/0/settings_secure.xml` fails with `Modified UTF-8 length too large: -65603`, and SettingsProvider restores the old backup file. Changes to secure settings therefore live only in RAM and disappear on reboot.
- **Auto-rotate:** Stored in `Settings.System` (`accelerometer_rotation`), in `settings_system.xml`, which is **not** failing to write on this device. This is a separately documented **OxygenOS 12 regression** (auto-rotate turns off on every reboot on OnePlus devices running OOS 12). Fixing the secure-settings overflow will not necessarily fix this by itself. Verify after the secure fix; if it still resets, use a boot-time automation/root workaround (details below).
- **ADB blocker:** On this OxygenOS build the ADB shell is blocked from changing settings and granting permissions while Developer Options → **Disable permission monitoring** is off (`persist.sys.permission.enable=true`). That toggle must be enabled and the phone restarted before the ADB fix commands will work.

---

## Evidence

### 1. Oversized secure setting (`settings_secure.xml` write failure)

Current value:

```text
$ adb shell settings get secure op_sysui_qs_tiles_hide | wc -c
65604          # includes trailing newline => 65,603 characters
```

Value structure:

- 852 comma-separated entries
- All 852 entries are identical: `custom(com.android.phone/com.android.oplus.wificalling.OplusWifiCallingTile)`
- Unique entries: 1

Logcat (repeated throughout the session, 49 occurrences captured):

```text
E SettingsState: Failed to write settings, restoring backup :Modified UTF-8 length too large: -65603
I am_wtf : [0,1525,system_server,-1,SettingsState,Failed to write settings, restoring backup :Modified UTF-8 length too large: -65603]
I SettingsState: directory info for directory/file /data/system/users/0/settings_secure.xml with stacktrace ...
```

Why it breaks persistence:

- `SettingsProvider` serializes each settings namespace to its own XML file via `BinaryXmlSerializer` / `FastDataOutput.writeUTF()`.
- Java's `writeUTF` encodes string length as unsigned 16-bit; max 65,535 bytes.
- One single value in `settings_secure.xml` (`op_sysui_qs_tiles_hide`, 65,603 chars) overflows this limit.
- `SettingsState.doWriteState()` catches the exception, calls `AtomicFile.failWrite()` (restores the old backup), and continues with the old file on disk.
- In-memory values (keyboard, `sysui_qs_tiles`, etc.) look changed until reboot; after reboot the stale `settings_secure.xml` is loaded.

SystemUI on the device confirms where the value comes from (decompiled SystemUI APK):

- Class `com.android.systemui.qs.QSTileHost$OperatorCustom$HideTileBroadcastReceiver`
- Action `com.oplus.systemui.qs.hide_tile`
- On receive, appends the tile into the hide list and calls `Settings.Secure.putStringForUser(..., "op_sysui_qs_tiles_hide", ...)` without deduplication.
- This happens at boot (and some tile-change broadcasts); reported growth is about 9–10 extra duplicate entries per reboot.

Affected in practice:

- `default_input_method` / `enabled_input_methods` (keyboard resets) — currently `default_input_method=dev.jason.com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME`.
- `sysui_qs_tiles` (Quick Settings tile order / NFC tile) — currently does **not** include `nfc`; adding it through the UI edits this secure setting, so the change is lost on reboot.
- In general, any other `Settings.Secure` preference changed since the overflow began.

### 2. Auto-rotate is a separate OxygenOS 12 reboot bug

Relevant values (current):

```text
system accelerometer_rotation=1   (1 = auto-rotate on)
system user_rotation=0
```

Checks performed:

- These keys belong to `Settings.System` → `/data/system/users/0/settings_system.xml`, not the failing `settings_secure.xml`.
- Logcat showed write failures only for `settings_secure.xml`; no `settings_system.xml` write failure was recorded.
- Controlled write test via the framework's own rotation path (`adb shell wm user-rotation lock 0` then `wm user-rotation free`, then `lock 0`/`free` to restore `accelerometer_rotation=1`, `user_rotation=0`): values changed successfully and logcat showed **0** `Failed to write settings` entries after clearing the buffer. `settings_system.xml` writes are healthy.
- The Settings toggle uses `RotationPolicy.setRotationLock()` → framework `DisplayRotation.setUserRotation()`, which writes `Settings.System.accelerometer_rotation` / `user_rotation`.

Multiple OnePlus Community bug reports show OxygenOS 12 turning auto-rotate off after every reboot on several devices (OnePlus 9 Pro, OnePlus Nord, Nord CE, etc.):

- <https://community.oneplus.com/thread/1548205>
- <https://community.oneplus.com/thread/1540171>
- <https://community.oneplus.com/thread/1531351>
- <https://community.oneplus.com/thread/1168013848700518404>

So:

- The keyboard and NFC tile issues **are** caused by the secure-settings serialization overflow (fixed by the steps below).
- The auto-rotate reset is a **separate documented OxygenOS 12 bug** on this build family. Check `accelerometer_rotation` after a reboot following the cleanup. If it is still 0, the secure fix did not address it and it needs the workaround described below.

### 3. ADB shell is restricted by OxygenOS permission monitoring

Current property:

```text
persist.sys.permission.enable=true
```

Observed failures while this is true:

```text
$ adb shell settings put system accelerometer_rotation 0
SecurityException: com.android.shell was not granted this permission: android.permission.WRITE_SETTINGS.

$ adb shell settings delete secure op_sysui_qs_tiles_hide
SecurityException: Permission denial: writing to settings requires:android.permission.WRITE_SECURE_SETTINGS

$ adb shell pm grant com.termux android.permission.WRITE_SECURE_SETTINGS
SecurityException: grantRuntimePermission: Neither user 2000 nor current process has android.permission.GRANT_RUNTIME_PERMISSIONS.

$ adb shell appops set com.android.shell WRITE_SETTINGS allow
SecurityException: uid 2000 does not have android.permission.MANAGE_APP_OPS_MODES.
```

Even though `dumpsys package com.android.shell` lists `WRITE_SETTINGS`, `WRITE_SECURE_SETTINGS`, `GRANT_RUNTIME_PERMISSIONS`, etc. as granted, OxygenOS's permission monitoring blocks the shell at runtime. The "Disable permission monitoring" toggle lives in `com.oplus.securitypermission` (`SecurityPermission.apk`), which reads/writes `persist.sys.permission.enable`, and the label is present in this build's Settings resources (`Disable permission monitoring`). Known OnePlus behavior: enable the toggle, **restart the phone**, then reconnect USB/ADB.

References:

- <https://community.oneplus.com/thread/1581789> (OnePlus 9 Pro Android 12)
- <https://stackoverflow.com/questions/70990131/requiresandroid-permission-write-secure-settings-while-running-adb-shell-comman>
- <https://droidwin.com/joneplus-tools-not-working-on-oneplus-oxygenos-12-android-12-fixed>

### 4. Documented OxygenOS/ColorOS overflow bug references

- <https://dev.to/josemartinez/a-fix-for-a-bug-in-oneplus-oxygenos-13-and-14-quick-settings-tiles-resetting-after-every-reboot-5mi> — same key, same root cause; fix is trimming/deleting `op_sysui_qs_tiles_hide`.
- <https://gist.github.com/H3XDaemon/47b44057c0d70721380fbf33f2c4d496> — technical advisory on 64 KB Modified UTF-8 serialization overflow in OxygenOS/ColorOS `SettingsState`.
- <https://github.com/HeliBorg/HeliBoard/issues/801> — keyboard reset after reboot on OnePlus devices; users on OnePlus Nord 2 (OOS 13) and OnePlus 7 Pro (Android 12) confirm deleting `op_sysui_qs_tiles_hide` fixed it. Notes the key refills ~9–10 entries per boot, overflowing again after roughly 85–90 restarts.

---

## Fix Runbook (ADB, no root required)

### Step 1 — On the phone: allow ADB writes

1. Open **Settings → System settings → Developer options** (Developer options is already enabled; USB debugging is already on).
2. Find **Disable permission monitoring** (under the Apps section / bottom of the list) and turn it **on**. Confirm the warning if prompted.
3. **Restart the phone.**
4. Reconnect USB and confirm the PC is still authorized: `adb devices -l` (if unauthorized, accept the RSA prompt on the phone).

After reboot, verify that shell writes are allowed:

```bash
adb shell settings put system accelerometer_rotation 1   # should print nothing / no SecurityException
```

If it still fails, toggle USB debugging off/on, reboot again and retry.

### Step 2 — Re-assert desired values first (they go into RAM; overflow may still exist)

```bash
# Default keyboard = GboardWU (dev.jason...)
adb shell ime enable dev.jason.com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME
adb shell ime set dev.jason.com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME

# Auto-rotate on, portrait fallback
adb shell settings put system accelerometer_rotation 1
adb shell settings put system user_rotation 0

# Verify current in-memory values
adb shell settings get secure default_input_method
adb shell settings get system accelerometer_rotation
adb shell settings get system user_rotation
```

`default_input_method` must read:

```text
dev.jason.com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME
```

### Step 3 — Delete the oversized secure setting

Optional backup of the bad value first:

```bash
adb exec-out settings get secure op_sysui_qs_tiles_hide > qs_tiles_hide.bak
```

Then clear logcat, delete, and check for write failures:

```bash
adb logcat -b all -c
adb shell settings delete secure op_sysui_qs_tiles_hide
sleep 3
adb shell settings get secure op_sysui_qs_tiles_hide        # expect: null
adb logcat -d -b all | grep -E "Failed to write settings|SettingsState"   # expect: no output
```

If delete fails with `Permission denial`, the permission-monitoring toggle is still active — go back to Step 1. If it fails with an `INTERACT_ACROSS_USERS` error, use:

```bash
adb shell settings delete --user 0 secure op_sysui_qs_tiles_hide
```

Alternative (leave one instance instead of deleting):

```bash
adb shell "settings put secure op_sysui_qs_tiles_hide 'custom(com.android.phone/com.android.oplus.wificalling.OplusWifiCallingTile)'"
```

The delete (or put) triggers a full successful write of `settings_secure.xml`, which now includes GboardWU as default keyboard.

### Step 4 — Reboot and verify

```bash
adb reboot
adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done

# Keyboard must still be GboardWU
adb shell settings get secure default_input_method

# Key must be gone/small again (not 65k). A few duplicate entries are re-added at boot.
adb shell settings get secure op_sysui_qs_tiles_hide | wc -c
adb shell settings get secure op_sysui_qs_tiles_hide

# Auto-rotate check
adb shell settings get system accelerometer_rotation
adb logcat -d -b all | grep -c "Failed to write settings"   # expect 0
```

Expected after reboot:

- `default_input_method` is still `dev.jason.../com.android.inputmethod.latin.LatinIME`.
- `op_sysui_qs_tiles_hide` is `null` or only ~9–10 duplicates (roughly 700–800 chars), not 65,603.
- No `Failed to write settings` log entries.

### Step 5 — Add the NFC Quick Settings tile

1. Pull down Quick Settings → edit/pencil → drag the **NFC** tile into the panel.
2. Reboot.
3. Verify the tile is still present (and/or `adb shell settings get secure sysui_qs_tiles | grep -o nfc`).

This persists now because `sysui_qs_tiles` is written successfully to `settings_secure.xml`.

### Step 6 — Re-enable permission monitoring (recommended after applying)

Once the fix and verification are done, turn **Disable permission monitoring** back off in Developer options and reboot if you want the normal OxygenOS protection back. (Re-enabling it blocks future ADB `settings` writes, but does not undo the already-persisted fix.)

---

## Auto-rotate if it still resets after Step 4

If `settings get system accelerometer_rotation` returns `0` after reboot even after the secure-settings fix:

1. Write it again after boot and reboot once more to confirm:

   ```bash
   adb shell settings put system accelerometer_rotation 1
   adb shell settings put system user_rotation 0
   adb reboot
   ```

2. If it still resets, it is the standalone OxygenOS 12 reboot regression. There is no known official one-shot fix on stock OxygenOS 12 / OnePlus Nord. Options:
   - **Rootless boot automation:** after "Disable permission monitoring" is on, grant an automation app `WRITE_SECURE_SETTINGS` and re-apply on every boot:
     ```bash
     # Example using Termux (Termux already declares WRITE_SECURE_SETTINGS)
     adb shell pm grant com.termux android.permission.WRITE_SECURE_SETTINGS
     ```
     Add a boot trigger (Termux:Boot, Tasker, or MacroDroid) that runs:
     ```bash
     settings put system accelerometer_rotation 1
     settings put system user_rotation 0
     ```
     (For MacroDroid: `adb shell pm grant com.arlosoft.macrodroid android.permission.WRITE_SECURE_SETTINGS`, then a boot macro using the System Setting action/command above.)
   - **Rooted device:** run the same `settings put system accelerometer_rotation 1` from a boot script (Magisk `service.d`/`post-fs-data.d`).
   - **OxygenOS update / custom ROM:** OnePlus never fixed this on several OOS 12 devices; an update beyond OOS 12 or a custom ROM is the only other permanent route.

---

## Recurrence / maintenance of the Quick Settings overflow

After the cleanup, OxygenOS SystemUI continues adding ~9–10 duplicate `custom(com.android.phone/com.android.oplus.wificalling.OplusWifiCallingTile)` entries on every boot. Starting from 0/1 entry, it will take roughly **85–90 reboots** to approach the 65,535-byte limit again.

Monitor the size occasionally:

```bash
adb shell settings get secure op_sysui_qs_tiles_hide | wc -c   # keep well under 65536
```

When it grows large again (or if any secure setting starts reverting), repeat Step 3:

```bash
adb shell settings delete --user 0 secure op_sysui_qs_tiles_hide
```

Optional automation: with `WRITE_SECURE_SETTINGS` granted to MacroDroid/Termux, schedule the one-instance cleanup at boot:

```bash
settings put secure op_sysui_qs_tiles_hide 'custom(com.android.phone/com.android.oplus.wificalling.OplusWifiCallingTile)'
```

(Doing this every boot keeps the value at ~76 characters; per the dev.to write-up it works.)

---

## State of the device at end of inspection

- No persistent changes were made during inspection.
- Current values (unchanged):
  - `system accelerometer_rotation = 1`
  - `system user_rotation = 0`
  - `secure default_input_method = dev.jason.com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME`
  - `secure enabled_input_methods = com.touchtype.swiftkey/... : dev.jason... : com.google.android.inputmethod.latin/...`
  - `secure op_sysui_qs_tiles_hide = 65,603 chars` (852 duplicates)
  - `persist.sys.permission.enable = true` (ADB shell writes currently blocked)
  - `secure sysui_qs_tiles` does not contain `nfc`
