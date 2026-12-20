package dev.chromiell.qshidefix;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;

/**
 * Cleans the hidden QS tile list at boot, after app updates, on user-present,
 * and on a 12-hour repeating alarm. Also schedules a short follow-up alarm
 * after boot to catch tile entries added by SystemUI shortly after boot.
 */
public class CleanupReceiver extends BroadcastReceiver {

    public static final String ACTION_CLEAN = "dev.chromiell.qshidefix.action.CLEAN";
    private static final int REQ_REPEAT = 100;
    private static final int REQ_FOLLOWUP = 101;
    private static final long REPEAT_INTERVAL_MS = 12L * 60L * 60L * 1000L;
    private static final long FOLLOWUP_DELAY_MS = 90L * 1000L;

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent == null ? null : intent.getAction();
        Cleanup.run(context);

        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            scheduleRepeat(context);
            scheduleFollowup(context);
        } else if (ACTION_CLEAN.equals(action)) {
            scheduleRepeat(context);
        }
    }

    private static PendingIntent pendingIntent(Context context, String action, int requestCode) {
        Intent intent = new Intent(context, CleanupReceiver.class).setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(context, requestCode, intent, flags);
    }

    public static void scheduleRepeat(Context context) {
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) {
                return;
            }
            PendingIntent pi = pendingIntent(context, ACTION_CLEAN, REQ_REPEAT);
            am.setInexactRepeating(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + REPEAT_INTERVAL_MS,
                    REPEAT_INTERVAL_MS,
                    pi);
        } catch (Throwable ignored) {
        }
    }

    public static void scheduleFollowup(Context context) {
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) {
                return;
            }
            PendingIntent pi = pendingIntent(context, ACTION_CLEAN, REQ_FOLLOWUP);
            am.set(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + FOLLOWUP_DELAY_MS,
                    pi);
        } catch (Throwable ignored) {
        }
    }
}
