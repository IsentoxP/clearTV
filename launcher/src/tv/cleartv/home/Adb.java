package tv.cleartv.home;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

/**
 * Keeps network ADB on across reboots on Fire OS 8 devices that reset it on boot.
 *
 * <p>Why it goes off: Amazon's vendor init (init.common.usb.rc) keeps its own switch,
 * {@code persist.sys.adb.enable}. While that is {@code n}, every boot sets
 * {@code persist.sys.usb.config=mtp}, and Android's AdbService then writes
 * {@code adb_enabled=0} because the USB config has no adb. Turning ADB debugging on in
 * Settings only brings adbd back for that boot.
 *
 * <p>The fix: after the boot, put {@code adb_enabled} back to 1. That needs
 * WRITE_SECURE_SETTINGS, which only adb can grant ({@code pm grant tv.cleartv.home
 * android.permission.WRITE_SECURE_SETTINGS}). Without the grant nothing happens; revoking it
 * turns this off. Enabling it from a USB config of {@code mtp} makes Android persist
 * {@code mtp,adb}, which Amazon's rule turns into {@code persist.sys.adb.enable=y}, so later boots
 * keep ADB on by themselves.
 */
final class Adb {
    static final String PERMISSION = "android.permission.WRITE_SECURE_SETTINGS";
    static final String ACTION = "tv.cleartv.home.KEEP_ADB";
    /** AdbService sets the switch during the boot; look again a little later as well. */
    private static final long[] AGAIN_MS = {20_000L, 60_000L, 180_000L};

    private Adb() {}

    static boolean allowed(Context c) {
        return c.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean on(Context c) {
        return Settings.Global.getInt(c.getContentResolver(), Settings.Global.ADB_ENABLED, 0) == 1;
    }

    /** Called once after each boot; uses AlarmManager so retries survive process freeze/kill. */
    static void afterBoot(Context c) {
        Context app = c.getApplicationContext();
        if (!allowed(app)) return;
        keep(app);
        AlarmManager alarms = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        long now = SystemClock.elapsedRealtime();
        for (int i = 0; i < AGAIN_MS.length; i++) {
            PendingIntent pi = PendingIntent.getBroadcast(app, 10 + i,
                    new Intent(ACTION).setClass(app, AlarmReceiver.class), PendingIntent.FLAG_UPDATE_CURRENT);
            alarms.set(AlarmManager.ELAPSED_REALTIME, now + AGAIN_MS[i], pi);
        }
    }

    static void keep(Context c) {
        try {
            if (on(c)) return;
            boolean ok = Settings.Global.putInt(c.getContentResolver(), Settings.Global.ADB_ENABLED, 1);
            Log.i("cleartv", "adb: was off after boot, switched on again: " + ok);
        } catch (RuntimeException e) {
            Log.w("cleartv", "adb: could not switch on", e);
        }
    }
}
