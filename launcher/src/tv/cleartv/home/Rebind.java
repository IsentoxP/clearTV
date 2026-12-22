package tv.cleartv.home;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

/**
 * Gives the HOME button back to {@link Guard} after an update that did not come through install.sh
 * (Obtainium, a file manager, plain {@code adb install -r}): Fire OS keeps the service in its
 * settings then but no longer runs it. Taking it out of the list and putting it back starts it
 * again, which needs the same WRITE_SECURE_SETTINGS grant as {@link Adb}; without it, nothing
 * happens here and install.sh has to be run. A service the user switched off stays off.
 */
final class Rebind {
    static final String ACTION = "tv.cleartv.home.REBIND";
    /** Long enough for Android, or install.sh, to bind the service first. */
    private static final long AFTER_MS = 10_000L;

    private Rebind() {}

    static void afterUpdate(Context c) {
        if (!Adb.allowed(c)) return;
        PendingIntent pi = PendingIntent.getBroadcast(c, 3,
                new Intent(ACTION).setClass(c, AlarmReceiver.class), PendingIntent.FLAG_UPDATE_CURRENT);
        AlarmManager alarms = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        alarms.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + AFTER_MS, pi);
    }

    static void fromReceiver(Context c, BroadcastReceiver receiver) {
        if (!Adb.allowed(c)) return;
        Context app = c.getApplicationContext();
        BroadcastReceiver.PendingResult pending = receiver.goAsync();
        new Thread(() -> {
            try {
                run(app);
            } catch (RuntimeException e) {
                Log.w("cleartv", "rebind", e);
            } finally {
                pending.finish();
            }
        }, "rebind").start();
    }

    private static void run(Context c) {
        String all = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        String others = without(all, c.getPackageName());
        if (all == null || others.equals(all) || Guard.bound(c)) return;
        Settings.Secure.putString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, others);
        SystemClock.sleep(1000);
        Settings.Secure.putString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, all);
        Settings.Secure.putInt(c.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 1);
        Log.i("cleartv", "rebind: HOME guard switched off and on after the update");
    }

    /** The colon-separated services without those of {@code pkg}. */
    static String without(String all, String pkg) {
        if (all == null) return "";
        StringBuilder out = new StringBuilder();
        for (String s : all.split(":")) {
            if (s.isEmpty() || s.startsWith(pkg + "/")) continue;
            if (out.length() > 0) out.append(':');
            out.append(s);
        }
        return out.toString();
    }
}
