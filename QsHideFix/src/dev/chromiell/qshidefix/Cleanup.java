package dev.chromiell.qshidefix;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

import java.text.DateFormat;
import java.util.Date;

/**
 * Shared cleanup logic for the QS Hide Fix app.
 *
 * OxygenOS/ColorOS SystemUI appends duplicate entries to
 * Settings.Secure.op_sysui_qs_tiles_hide at boot. Once the value exceeds 65535
 * bytes, SettingsProvider can no longer persist settings_secure.xml, so every
 * secure setting (Quick Settings layout, default keyboard, etc.) reverts on
 * reboot. This class trims the value back to the single legitimate entry.
 */
public final class Cleanup {

    public static final String KEY = "op_sysui_qs_tiles_hide";
    public static final String SINGLE_TILE =
            "custom(com.android.phone/com.android.oplus.wificalling.OplusWifiCallingTile)";
    public static final String PREFS = "qs_hide_fix";
    public static final String PREF_LAST = "last_summary";

    private Cleanup() {
    }

    public static String readCurrent(Context context) {
        try {
            ContentResolver cr = context.getContentResolver();
            return Settings.Secure.getString(cr, KEY);
        } catch (Throwable t) {
            return null;
        }
    }

    public static int countEntries(String value) {
        if (value == null || value.isEmpty()) {
            return 0;
        }
        return value.split(",", -1).length;
    }

    /**
     * Runs the cleanup. Returns a human-readable result and records it in
     * SharedPreferences for the activity UI.
     */
    public static String run(Context context) {
        String stamp = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM)
                .format(new Date());
        String before = readCurrent(context);
        int beforeLen = before == null ? 0 : before.length();
        int beforeCount = countEntries(before);
        String result;

        if (before == null || before.isEmpty()) {
            result = "key absent - nothing to do";
        } else if (before.equals(SINGLE_TILE)) {
            result = "already clean (1 entry, " + beforeLen + " chars)";
        } else {
            try {
                boolean ok = Settings.Secure.putString(
                        context.getContentResolver(), KEY, SINGLE_TILE);
                if (ok) {
                    result = "trimmed " + beforeCount + " entries / " + beforeLen
                            + " chars -> 1 entry (" + SINGLE_TILE.length() + " chars)";
                } else {
                    result = "write returned false (permission missing?)";
                }
            } catch (SecurityException e) {
                result = "SecurityException: WRITE_SECURE_SETTINGS not granted";
            } catch (Throwable t) {
                result = "error: " + t.getClass().getSimpleName();
            }
        }

        try {
            SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            prefs.edit().putString(PREF_LAST, stamp + " - " + result).apply();
        } catch (Throwable ignored) {
        }
        return result;
    }
}
