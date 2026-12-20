#!/data/data/com.termux/files/usr/bin/sh
# Termux:Boot script that keeps OxygenOS's hidden Quick Settings tile list bounded.
#
# Install:
#   1. Grant Termux the secure-settings permission while "Disable permission monitoring" is ON:
#        adb shell pm grant com.termux android.permission.WRITE_SECURE_SETTINGS
#   2. Install Termux:Boot (F-Droid) and open it once.
#   3. Copy this file to ~/.termux/boot/cleanup-qshide.sh and make it executable:
#        mkdir -p ~/.termux/boot
#        cp cleanup-qshide.sh ~/.termux/boot/
#        chmod +x ~/.termux/boot/cleanup-qshide.sh
#
# The script runs at boot. The correct value is a single occurrence of the
# unsupported Wi-Fi Calling tile; if duplicates have accumulated, it resets
# the value to that single entry. No root required.

TILE='custom(com.android.phone/com.android.oplus.wificalling.OplusWifiCallingTile)'
SETTINGS=/system/bin/settings

cur=$($SETTINGS get secure op_sysui_qs_tiles_hide 2>/dev/null)

# Nothing stored or already clean.
case "$cur" in
    ""|"null"|"$TILE")
        exit 0
        ;;
esac

# Duplicates (or some other oversized list) are present: replace with one entry.
$SETTINGS put secure op_sysui_qs_tiles_hide "$TILE"
