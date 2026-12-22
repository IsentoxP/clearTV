package tv.cleartv.home;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The watch against Amazon's updates: once a day and a few minutes after each boot it looks,
 * quietly, whether the apps that were switched off are still off, whether the DNS filter's
 * tunnel is up and whether ADB is on. It changes nothing itself (disabling stays with
 * debloat.sh); it only remembers what it found, and the home screen shows a small hint
 * ({@link Home}) and the shield chip's colour.
 *
 * <p>Which apps should be off: the first check takes every app that is disabled then, and each
 * later one adds the ones disabled since. "Leave it" in the shield's sheet forgets an app that
 * was switched on again on purpose. No permission is needed: the package states are readable to
 * every app below target 30, the tunnel is a network interface, and adb_enabled a global setting.
 */
final class Watch {
    static final String ACTION = "tv.cleartv.home.WATCH";
    static final String RECHECK = "tv.cleartv.home.WATCH_RECHECK";
    private static final String FILTER = "dnsfilter.android";
    private static final int ANY = PackageManager.MATCH_DISABLED_COMPONENTS;
    private static final long DAY_MS = 24 * 3600_000L;
    /** After a boot: Amazon's services settle for about 80 s, Adb.java looks again at 180 s. */
    private static final long AFTER_BOOT_MS = 4 * 60_000L;
    /** A filter that is down gets woken and this long to come up before it counts as down. */
    private static final long VPN_GRACE_MS = 90_000L;

    /** What a check found. */
    static final class State {
        final List<String> back; // apps that should be off and are on, as labels
        final List<String> backPkgs;
        final int off;           // apps that should be off and are
        final boolean vpn, filter, adb;
        final long at;

        State(List<String> back, List<String> backPkgs, int off, boolean filter, boolean vpn, boolean adb, long at) {
            this.back = back;
            this.backPkgs = backPkgs;
            this.off = off;
            this.filter = filter;
            this.vpn = vpn;
            this.adb = adb;
            this.at = at;
        }

        boolean fine() {
            return back.isEmpty() && (!filter || vpn) && adb;
        }
    }

    private static final Object LOCK = new Object();
    private static volatile boolean running;
    private static volatile boolean exporting;
    private static volatile long exportFailedAt;
    private static final long EXPORT_RETRY_MS = 60 * 60_000L;

    private Watch() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("watch", Context.MODE_PRIVATE);
    }

    /** The last result, or null before the first check. */
    static State last(Context c) {
        SharedPreferences p = prefs(c);
        long at = p.getLong("at", 0);
        if (at == 0) return null;
        return new State(split(p.getString("back", "")), split(p.getString("backPkgs", "")),
                p.getInt("off", 0), p.getBoolean("filter", false), p.getBoolean("vpn", true),
                p.getBoolean("adb", true), at);
    }

    private static List<String> split(String s) {
        List<String> out = new ArrayList<>();
        for (String x : s.split("\n")) if (!x.isEmpty()) out.add(x);
        return out;
    }

    /** After a boot: one check a few minutes later, when Amazon's services and ADB have settled. */
    static void afterBoot(Context c) {
        PendingIntent pi = PendingIntent.getBroadcast(c, 1,
                new Intent(ACTION).setClass(c, AlarmReceiver.class), PendingIntent.FLAG_UPDATE_CURRENT);
        AlarmManager alarms = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        alarms.set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + AFTER_BOOT_MS, pi);
    }

    /**
     * From the filter's 15-minute alarm and the home screen coming to the front: a check when the
     * last one is a day old, or {@link #AGAIN_MS} old while it found something wrong, so the
     * hint goes away soon after the problem was fixed (debloat.sh, a reboot).
     */
    static void daily(Context c) {
        if (checkDue(c)) run(c);
        if (exportDue(c)) runExport(c, null);
    }

    /** Receiver entry point: holds {@code goAsync()} only while quick background work runs. */
    static void dailyFromReceiver(Context c, BroadcastReceiver receiver) {
        boolean doCheck = checkDue(c) && !running;
        boolean doExport = exportDue(c) && !exporting;
        if (!doCheck && !doExport) return;
        if (doCheck) running = true;
        if (doExport) exporting = true;
        final BroadcastReceiver.PendingResult pending = receiver.goAsync();
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                if (doCheck) {
                    try {
                        doCheck(app, true);
                    } finally {
                        running = false;
                    }
                }
                if (doExport) {
                    try {
                        doExport(app);
                    } finally {
                        exporting = false;
                    }
                }
            } finally {
                pending.finish();
            }
        }, "watch-alarm").start();
    }

    static void runFromReceiver(Context c, boolean allowGrace, BroadcastReceiver receiver) {
        if (running) return;
        running = true;
        final BroadcastReceiver.PendingResult pending = receiver.goAsync();
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                doCheck(app, allowGrace);
            } finally {
                running = false;
                pending.finish();
            }
        }, "watch").start();
    }

    private static boolean checkDue(Context c) {
        SharedPreferences p = prefs(c);
        long at = p.getLong("at", 0), now = System.currentTimeMillis();
        State last = last(c);
        long every = last != null && !last.fine() ? AGAIN_MS : DAY_MS;
        return at == 0 || now - at >= every || at > now;
    }

    private static final long WEEK_MS = 7 * DAY_MS;

    private static boolean exportDue(Context c) {
        SharedPreferences p = prefs(c);
        long now = System.currentTimeMillis();
        long at = p.getLong("export.at", 0);
        if (at != 0 && now - at < WEEK_MS && at <= now) return false;
        return exportFailedAt == 0 || now - exportFailedAt >= EXPORT_RETRY_MS || exportFailedAt > now;
    }

    /**
     * Once a week the settings go into home-export.conf in the media folder by themselves, with
     * the date in its first lines, for scripts/backup.sh to fetch: a backup never misses more
     * than a week of changes, even when nobody pressed Options › Export settings.
     */
    private static void runExport(Context c, BroadcastReceiver.PendingResult pending) {
        if (exporting) {
            if (pending != null) pending.finish();
            return;
        }
        exporting = true;
        Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                doExport(app);
            } finally {
                exporting = false;
                if (pending != null) pending.finish();
            }
        }, "watch-export").start();
    }

    private static void doExport(Context app) {
        long now = System.currentTimeMillis();
        try {
            Config cfg = Config.get(app);
            cfg.refresh();
            java.io.File copy = cfg.export();
            Log.i("cleartv", "watch: weekly export " + (copy == null ? "failed" : copy.getPath()));
            if (copy != null) {
                exportFailedAt = 0;
                prefs(app).edit().putLong("export.at", now).apply();
            } else {
                exportFailedAt = System.currentTimeMillis();
            }
        } catch (RuntimeException e) {
            exportFailedAt = System.currentTimeMillis();
            Log.w("cleartv", "watch: weekly export", e);
        }
    }

    private static final long AGAIN_MS = 5 * 60_000L;

    /** Checks off the UI thread; the home screen hears about it when it is done. */
    static void run(Context c) {
        Context app = c.getApplicationContext();
        if (running) return;
        running = true;
        new Thread(() -> {
            try {
                doCheck(app, true);
            } finally {
                running = false;
            }
        }, "watch").start();
    }

    private static void doCheck(Context app, boolean allowGrace) {
        try {
            State s = check(app, allowGrace);
            if (s == null) return; // VPN grace alarm scheduled; recheck will finish
            Log.i("cleartv", "watch: back=" + s.backPkgs + " off=" + s.off + " vpn=" + s.vpn
                    + " filter=" + s.filter + " adb=" + s.adb);
            new Handler(Looper.getMainLooper()).post(Home::watched);
        } catch (RuntimeException e) {
            Log.w("cleartv", "watch", e);
        }
    }

    private static void scheduleRecheck(Context c) {
        PendingIntent pi = PendingIntent.getBroadcast(c, 2,
                new Intent(RECHECK).setClass(c, AlarmReceiver.class), PendingIntent.FLAG_UPDATE_CURRENT);
        AlarmManager alarms = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        alarms.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + VPN_GRACE_MS, pi);
    }

    /** Off the UI thread. When {@code wait} is true and the filter is down, schedules {@link #RECHECK}. */
    static State check(Context c, boolean wait) {
        PackageManager pm = c.getPackageManager();
        List<ApplicationInfo> apps = pm.getInstalledApplications(ANY);
        Set<String> installed = new HashSet<>();
        Set<String> disabledNow = new HashSet<>();
        for (ApplicationInfo a : apps) {
            installed.add(a.packageName);
            if (disabled(pm, a.packageName)) disabledNow.add(a.packageName);
        }
        boolean filter = installed.contains(FILTER) && !disabledNow.contains(FILTER);
        boolean vpn = !filter || tunnel();
        if (filter && !vpn && wait) {
            Filter.wake(c);
            scheduleRecheck(c);
            return null;
        }
        if (Adb.allowed(c)) Adb.keep(c);
        // ADB that is off is only worth a hint to someone who relies on it: the full setup, or the
        // grant that keeps it on. With just the launcher installed, switching it off is sensible.
        boolean adb = !filter && !Adb.allowed(c) || Adb.on(c);
        // Which system apps are off is Amazon's business only; other TVs ship with some disabled.
        if (!Stock.fire(c)) disabledNow.clear();
        // Re-read expected under LOCK only for the fast merge/save so accept() on the UI thread
        // never blocks behind the 90-second VPN grace sleep or package queries.
        Set<String> backSet = new HashSet<>();
        int off = 0;
        Set<String> expected;
        synchronized (LOCK) {
            SharedPreferences p = prefs(c);
            expected = new HashSet<>(p.getStringSet("expected", Collections.<String>emptySet()));
            expected.addAll(disabledNow);
            expected.retainAll(installed);
            for (String pkg : expected) {
                if (disabledNow.contains(pkg)) off++;
                else backSet.add(pkg);
            }
        }
        List<String> backPkgs = new ArrayList<>(backSet);
        List<String> back = new ArrayList<>(backPkgs.size());
        for (String pkg : backPkgs) back.add(label(pm, pkg));
        Collections.sort(back, String.CASE_INSENSITIVE_ORDER);
        long at = System.currentTimeMillis();
        synchronized (LOCK) {
            SharedPreferences p = prefs(c);
            // Re-merge in case accept() ran while we resolved labels.
            Set<String> cur = new HashSet<>(p.getStringSet("expected", Collections.<String>emptySet()));
            cur.addAll(disabledNow);
            cur.retainAll(installed);
            backPkgs.retainAll(cur);
            if (backPkgs.size() != back.size()) {
                back.clear();
                for (String pkg : backPkgs) back.add(label(pm, pkg));
                Collections.sort(back, String.CASE_INSENSITIVE_ORDER);
            }
            p.edit().putStringSet("expected", cur)
                    .putString("back", android.text.TextUtils.join("\n", back))
                    .putString("backPkgs", android.text.TextUtils.join("\n", backPkgs))
                    .putInt("off", off).putBoolean("filter", filter).putBoolean("vpn", vpn)
                    .putBoolean("adb", adb).putLong("at", at).apply();
        }
        return new State(back, backPkgs, off, filter, vpn, adb, at);
    }

    /** "Leave it": the apps switched on again stay on and are no longer reported. */
    static void accept(Context c) {
        synchronized (LOCK) {
            SharedPreferences p = prefs(c);
            Set<String> expected = new HashSet<>(p.getStringSet("expected", Collections.<String>emptySet()));
            expected.removeAll(split(p.getString("backPkgs", "")));
            p.edit().putStringSet("expected", expected).putString("back", "").putString("backPkgs", "").apply();
        }
    }

    private static boolean disabled(PackageManager pm, String pkg) {
        try {
            int s = pm.getApplicationEnabledSetting(pkg);
            return s == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    || s == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String label(PackageManager pm, String pkg) {
        try {
            CharSequence l = pm.getApplicationLabel(pm.getApplicationInfo(pkg, ANY));
            return l == null || l.length() == 0 ? pkg : l.toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    /**
     * Whether the filter's tunnel is up: a tunN interface that is up. personalDNSfilter is the
     * only VPN app on this TV; another VPN app would count as well (verify.sh tells them apart).
     * Cheap (no network traffic), but still not for the UI thread.
     */
    static boolean tunnel() {
        try {
            Enumeration<NetworkInterface> all = NetworkInterface.getNetworkInterfaces();
            while (all != null && all.hasMoreElements()) {
                NetworkInterface n = all.nextElement();
                if (n.getName().startsWith("tun") && n.isUp()) return true;
            }
        } catch (java.net.SocketException | RuntimeException e) {
            Log.w("cleartv", "watch: interfaces", e);
        }
        return false;
    }

    /** Whether the filter is installed and on, without waiting: for the shield's colour. */
    static boolean filterInstalled(Context c) {
        try {
            return c.getPackageManager().getApplicationInfo(FILTER, 0).enabled;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }
}
