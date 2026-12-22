package tv.cleartv.home;

import android.accessibilityservice.AccessibilityService;
import android.app.ActivityOptions;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.PixelFormat;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;
import java.util.Map;

/**
 * Fire OS keeps HOME bound to Amazon's protected launcher and handles the HOME key before any
 * accessibility filter sees it, so this service waits for Amazon's home window and replaces it.
 *
 * A plain startActivity right after a HOME press is held back by Android's five-second
 * app-switch delay. An alarm-fired PendingIntent is sent by system_server, which is exempt,
 * so {@link #home} launches through an alarm. That alarm only fires at once with
 * {@code min_futurity=0}, which install.sh sets: in the global {@code alarm_manager_constants}
 * up to Android 11, in DeviceConfig {@code alarm_manager} from Android 12.
 *
 * Amazon's home is covered with an overlay until ours has drawn, so it never shows. The overlay
 * carries a small copy of our background: when Android has ended our process to free memory,
 * starting it again takes seconds, and those should not be black.
 *
 * Android 11 refuses an activity start from an app with no visible window, even one sent
 * through system_server by an alarm ("Background activity start ... callingUidHasAnyVisibleWindow:
 * false"). The cover is such a window, so the launch waits until the cover has reached the
 * window manager: {@link #launchWhenCovered} fires it from the cover's first draw pass.
 * Android 14 counts the cover only once the window manager has shown its surface, a frame or
 * more after that draw, so there the alarm is set {@link #SHOWN_DELAY_MS} later (issue #57).
 *
 * Going to standby, Fire OS 7 brings Amazon's home to the front with the screen already off.
 * The launch alarm is a wakeup alarm because Android holds back other alarms for minutes while
 * the screen is off, so ours came back up to three minutes into standby, or not before the wake.
 * Waking resumes whatever was on screen without a new window event. If the last window was
 * Amazon's home screen, ours is brought up at once. Amazon's other launcher screens, such as
 * its settings grid, are left alone, as is a wake before any window was seen.
 *
 * After a long idle standby Fire OS 7 can raise its home behind the dark panel with no window
 * event at all (#251): the last window Guard saw is then ours, yet ours is not in front at the
 * wake. Ours is brought up if it has still not resumed {@link #UNSEEN_WAKE_MS} later. A wake into
 * an app is left alone: its window was the last one seen.
 *
 * A second HOME press right after ours came up puts Amazon's home back in front, and its window,
 * not gone yet, raises no new event. So each time ours leaves the front, {@link #unseenHome} asks
 * Android's usage events which screen came up last. That needs usage access, which install.sh
 * grants; without it nothing changes.
 *
 * "Amazon's home" stands for the TV's own home screen throughout: on an Android TV that is no
 * Fire TV, {@link Stock} finds the one that came with it.
 */
public final class Guard extends AccessibilityService {
    /** Long enough for a start from nothing on a TV short of memory (up to 3.7 s measured). */
    private static final long COVER_MAX_MS = 4000;
    private static final long LAUNCH_FALLBACK_MS = 150;
    private static final long SHOWN_DELAY_MS = Build.VERSION.SDK_INT >= 34 ? 300 : 0;
    /** Ours normally resumes before the screen-on broadcast; this only waits for a late resume. */
    private static final long UNSEEN_WAKE_MS = 1000;
    /** When to look for a home screen that took over without a window event, after ours left. */
    private static final long[] UNSEEN_HOME_MS = {300, 1000, 2500};
    private static final long UNSEEN_LOOK_BACK_MS = 10_000;
    /** Started this soon after an update of this app, the service was ended by it. */
    private static final long UPDATED_MS = 60_000;
    private static final int TRACE_SIZE = 40;

    private static volatile boolean paused;
    private static volatile boolean homeInFront;
    private static volatile int coverBg = 0xFF000000;
    private static volatile Guard running;
    /**
     * elapsedRealtime of the last screen-on, 0 once {@link Home} has acted on it. Home reads it
     * via {@link GuardBridge} to go on to the {@code wake_input} from home.conf; the resume and
     * the broadcast arrive in either order, so both sides check.
     */
    private static volatile long wokeAt;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable uncover = this::uncover;
    private final Runnable launch = () -> {
        clearPreDraw();
        if (running != this || paused) return;
        home(this);
    };
    private final HomeRetry homeRetry = new HomeRetry();
    private final Runnable retry = this::retryHome;
    private final Runnable unseenWake = this::unseenWake;
    private final Runnable unseenHome = this::unseenHome;
    private final String[] trace = new String[TRACE_SIZE];
    private int traceNext;
    private View cover;
    /** The picture on the cover and the file it came from; null for a plain cover. */
    private BitmapDrawable coverPicture;
    private String coverFile;
    private ViewTreeObserver.OnPreDrawListener pendingDraw;
    /** Uptime when the cover surface is visible to WindowManager; 0 until it draws. */
    private long coverReadyAt;
    /** Package -> home class of the launcher to replace, see {@link Stock#homes}. */
    private Map<String, String> stock = Collections.emptyMap();
    private boolean onAmazonHome;
    /** The last window seen was our home screen; false until one is seen. */
    private boolean lastSawHome;
    private final BroadcastReceiver screenOn = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            handler.removeCallbacks(unseenWake);
            log("screen on");
            if (homeInFront) {
                // Home itself receives ACTION_SCREEN_ON while resumed.
                wokeAt = 0;
            } else if (!paused && onAmazonHome) {
                wokeAt = SystemClock.elapsedRealtime();
                launchWhenCovered();
            } else if (!paused && lastSawHome) {
                wokeAt = SystemClock.elapsedRealtime();
                handler.postDelayed(unseenWake, UNSEEN_WAKE_MS);
            } else {
                wokeAt = 0;
            }
        }
    };

    /** Lets Amazon's home stay on screen until the user leaves it. */
    static void pause(Context c) {
        cancelAlarm(c);
        GuardBridge.call(c, GuardBridge.PAUSE, null);
    }

    static void pauseLocal() {
        paused = true;
        Guard g = running;
        if (g != null) {
            g.handler.post(() -> {
                if (running != g) return;
                g.cancelRetry();
                g.uncover();
                cancelAlarm(g);
            });
        }
    }

    static void unpause(Context c) {
        GuardBridge.call(c, GuardBridge.UNPAUSE, null);
    }

    static void unpauseLocal() {
        paused = false;
    }

    static void home(Context c) {
        home(c, 0);
    }

    private static void home(Context c, long delayMs) {
        AlarmManager alarms = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        alarms.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + delayMs,
                launch(c));
    }

    private static void cancelAlarm(Context c) {
        AlarmManager alarms = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        alarms.cancel(launch(c));
    }

    /** Drops a queued launch and marks Home in front; returns the last screen-on time. */
    static long arrived(Context c, int bg) {
        cancelAlarm(c);
        Bundle b = new Bundle();
        b.putInt(GuardBridge.EXTRA_BG, bg);
        Bundle res = GuardBridge.call(c, GuardBridge.ARRIVED, b);
        return res == null ? 0 : res.getLong(GuardBridge.EXTRA_WOKE_AT, 0);
    }

    static long arrivedLocal(int bg) {
        homeInFront = true;
        if (bg != 0) coverBg = bg;
        long w = wokeAt;
        wokeAt = 0;
        Guard g = running;
        if (g != null) {
            g.handler.post(() -> {
                if (running != g || !homeInFront) return;
                g.lastSawHome = true;
                g.handler.removeCallbacks(g.unseenHome);
                g.cancelRetry();
                g.remember(true);
            });
        }
        return w;
    }

    /** Called when our home activity pauses. */
    static void left(Context c) {
        GuardBridge.call(c, GuardBridge.LEFT, null);
    }

    static void leftLocal() {
        homeInFront = false;
        Guard g = running;
        if (g != null) {
            g.handler.post(() -> {
                if (running == g && !homeInFront) g.remember(false);
                if (running == g) g.loadCover();
                if (running != g || paused || homeInFront) return;
                g.handler.removeCallbacks(g.unseenHome);
                for (long ms : UNSEEN_HOME_MS) g.handler.postDelayed(g.unseenHome, ms);
                if (!g.onAmazonHome) return;
                g.homeRetry.request();
                g.retryHome();
            });
        }
    }

    /** Called once our home window is on screen. */
    static void shown(Context c) {
        GuardBridge.call(c, GuardBridge.SHOWN, null);
    }

    static void shownLocal() {
        Guard g = running;
        if (g != null) {
            g.handler.post(() -> {
                if (running != g || !homeInFront) return;
                g.handler.removeCallbacks(g.unseenWake);
                g.uncover();
            });
        }
    }

    /** Whether Android runs the service now; false also when :guard cannot be reached. */
    static boolean bound(Context c) {
        Bundle b = GuardBridge.call(c, GuardBridge.BOUND, null);
        return b != null && b.getBoolean(GuardBridge.BOUND);
    }

    static boolean boundLocal() {
        return running != null;
    }

    static void clearWoke(Context c) {
        GuardBridge.call(c, GuardBridge.CLEAR_WOKE, null);
    }

    static void clearWokeLocal() {
        wokeAt = 0;
    }

    private static PendingIntent launch(Context c) {
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .setClass(c, Home.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        return PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT,
                ActivityOptions.makeCustomAnimation(c, 0, 0).toBundle());
    }

    /** Opens the TV's own home screen and leaves it there; false when there is none. */
    static boolean stockHome(Context c) {
        Map<String, String> homes = Stock.homes(c);
        if (homes.isEmpty()) return false;
        pause(c);
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .setPackage(homes.keySet().iterator().next()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(i);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            unpause(c);
            return false;
        }
    }

    @Override
    protected void onServiceConnected() {
        running = this;
        stock = Stock.homes(this);
        if (!Stock.fire(this)) Log.i("cleartv", "guard: replaces " + stock);
        coverReadyAt = 0;
        View view = new View(this);
        view.setVisibility(View.GONE);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.OPAQUE);
        lp.windowAnimations = 0;
        try {
            ((WindowManager) getSystemService(WINDOW_SERVICE)).addView(view, lp);
            cover = view;
        } catch (RuntimeException e) {
            Log.w("cleartv", "guard cover", e);
        }
        registerReceiver(screenOn, new IntentFilter(Intent.ACTION_SCREEN_ON));
        Filter.watch(this);
        loadCover();
        if (updatedInFront()) {
            log("updated while in front");
            launchWhenCovered();
        }
    }

    /** Whether our home was in front, kept over the end of both processes. */
    private File frontMark() {
        return new File(getNoBackupFilesDir(), "home-in-front");
    }

    private void remember(boolean front) {
        try {
            if (front) frontMark().createNewFile();
            else frontMark().delete();
        } catch (IOException e) {
            Log.w("cleartv", "guard mark", e);
        }
    }

    /**
     * An update ends our home without a pause, and Amazon's takes its place before this service is
     * back: no event names it, nor does a HOME press while it stays in front.
     */
    private boolean updatedInFront() {
        if (homeInFront || !frontMark().exists()) return false;
        try {
            long age = System.currentTimeMillis()
                    - getPackageManager().getPackageInfo(getPackageName(), 0).lastUpdateTime;
            return age >= 0 && age < UPDATED_MS;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    @Override
    public void onDestroy() {
        cancelRetry();
        handler.removeCallbacks(unseenHome);
        clearPreDraw();
        handler.removeCallbacks(uncover);
        handler.removeCallbacks(launch);
        try {
            unregisterReceiver(screenOn);
        } catch (IllegalArgumentException ignored) {
        }
        if (cover != null) {
            try {
                ((WindowManager) getSystemService(WINDOW_SERVICE)).removeView(cover);
            } catch (IllegalArgumentException ignored) {
            }
            cover = null;
        }
        coverReadyAt = 0;
        if (running == this) running = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence pkg = e.getPackageName(), cls = e.getClassName();
        if (pkg == null) return;
        log("window " + pkg + "/" + cls);
        String home = stock.get(pkg.toString());
        if (home == null) {
            if ("com.android.systemui".contentEquals(pkg) || "android".contentEquals(pkg)) return;
            boolean own = getPackageName().contentEquals(pkg);
            if (own && !OwnWindow.showsWhatIsInFront(cls, View.class.getName(),
                    Home.class.getName(), getPackageName(), homeInFront)) return;
            cancelRetry();
            onAmazonHome = false;
            paused = false;
            lastSawHome = own && Home.class.getName().contentEquals(cls);
            if (!own) {
                uncover();
                cancelAlarm(this);
            }
            return;
        }
        lastSawHome = false;
        onAmazonHome = cls != null && home.contentEquals(cls);
        if (paused || !onAmazonHome) {
            cancelRetry();
            return;
        }
        homeRetry.request();
        retryHome();
    }

    /** Retain a throttled HOME event: Fire OS may leave Amazon Home on top after a burst. */
    private void retryHome() {
        handler.removeCallbacks(retry);
        if (running != this || paused || !onAmazonHome || homeInFront) {
            homeRetry.cancel();
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (homeRetry.take(now)) launchWhenCovered();
        long delay = homeRetry.delay(now);
        if (delay >= 0) handler.postAtTime(retry, now + delay);
    }

    /** Ours lost the front to a window Guard never saw (#251); bring it back if still not up. */
    private void unseenWake() {
        if (running != this || paused || !lastSawHome || onAmazonHome || homeInFront) return;
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null && !pm.isInteractive()) return;
        log("woke behind a window never seen");
        launchWhenCovered();
    }

    /** Amazon's home took the front from ours without a window event; replace it all the same. */
    private void unseenHome() {
        if (running != this || paused || onAmazonHome || homeInFront || !amazonHomeActive()) return;
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null && !pm.isInteractive()) return;
        onAmazonHome = true;
        lastSawHome = false;
        log("home screen without a window event");
        homeRetry.request();
        retryHome();
    }

    /** Whether the last screen that came to the front is Amazon's home; false without the grant. */
    private boolean amazonHomeActive() {
        UsageStatsManager usage = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
        if (usage == null) return false;
        String pkg = null, cls = null;
        try {
            long now = System.currentTimeMillis();
            UsageEvents events = usage.queryEvents(now - UNSEEN_LOOK_BACK_MS, now + 1000);
            UsageEvents.Event e = new UsageEvents.Event();
            while (events != null && events.getNextEvent(e)) {
                if (e.getEventType() != UsageEvents.Event.MOVE_TO_FOREGROUND) continue;
                pkg = e.getPackageName();
                cls = e.getClassName();
            }
        } catch (RuntimeException e) {
            Log.w("cleartv", "guard usage", e);
        }
        return pkg != null && cls != null && cls.equals(stock.get(pkg));
    }

    private void cancelRetry() {
        handler.removeCallbacks(retry);
        handler.removeCallbacks(unseenWake);
        handler.removeCallbacks(launch);
        clearPreDraw();
        homeRetry.cancel();
    }

    private void clearPreDraw() {
        if (pendingDraw != null && cover != null) {
            cover.getViewTreeObserver().removeOnPreDrawListener(pendingDraw);
        }
        pendingDraw = null;
    }

    /**
     * Shows the cover, then starts the launch once that window is visible to the window manager.
     * A cover that is already on screen (a repeat within {@link #COVER_MAX_MS}) gets no new draw
     * pass, so the launch goes out at once; otherwise it waits for the first pre-draw, which runs
     * after the window's relayout. A short fallback covers a window that never draws.
     */
    private void launchWhenCovered() {
        log("bringing clearTV home up");
        clearPreDraw();
        handler.removeCallbacks(launch);
        if (cover == null) {
            home(this);
            return;
        }
        boolean ready = cover.getVisibility() == View.VISIBLE && coverReadyAt != 0;
        cover();
        if (ready) {
            home(this, Math.max(0, coverReadyAt - SystemClock.uptimeMillis()));
            return;
        }
        final ViewTreeObserver observer = cover.getViewTreeObserver();
        pendingDraw = new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                clearPreDraw();
                handler.removeCallbacks(launch);
                if (running != Guard.this || paused) return true;
                coverReadyAt = SystemClock.uptimeMillis() + SHOWN_DELAY_MS;
                home(Guard.this, SHOWN_DELAY_MS);
                return true;
            }
        };
        observer.addOnPreDrawListener(pendingDraw);
        handler.postDelayed(launch, LAUNCH_FALLBACK_MS);
    }

    /** The overlay window exists from service start; a GONE root keeps its surface hidden. */
    private void cover() {
        if (cover == null) return;
        if (coverPicture != null) cover.setBackground(coverPicture);
        else cover.setBackgroundColor(coverBg);
        // The home screen wears its evening veil over everything; without it the colours would jump.
        int veil = 0;
        if (Walls.veiled(this)) {
            Calendar now = Calendar.getInstance();
            veil = Walls.veil(now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE),
                    coverPicture == null && coverBg == 0xFF000000);
        }
        cover.setForeground(veil == 0 ? null : new ColorDrawable(veil));
        cover.setVisibility(View.VISIBLE);
        handler.removeCallbacks(uncover);
        handler.postDelayed(uncover, COVER_MAX_MS);
    }

    /** Reads the picture when it changed. While an app opens, so the way back need not wait. */
    private void loadCover() {
        File f = Walls.cover(this);
        String name = f == null ? null : f.getName();
        if (name == null ? coverFile == null : name.equals(coverFile)) return;
        // Let go of the old one first: two at once would double what this process holds.
        coverPicture = null;
        if (cover != null && cover.getVisibility() != View.VISIBLE) cover.setBackground(null);
        Bitmap b = null;
        try {
            if (f != null) b = BitmapFactory.decodeFile(f.getPath());
        } catch (OutOfMemoryError ignored) {
            // plain, then
        }
        coverFile = b == null ? null : name;
        coverPicture = b == null ? null : new BitmapDrawable(getResources(), b);
    }

    private void uncover() {
        clearPreDraw();
        handler.removeCallbacks(launch);
        handler.removeCallbacks(uncover);
        coverReadyAt = 0;
        if (cover != null) cover.setVisibility(View.GONE);
    }

    /**
     * What Guard knew at each step, for `adb logcat -s cleartv` and `dumpsys activity service
     * tv.cleartv.home/.Guard` (which keeps the last {@link #TRACE_SIZE} lines after logcat wraps).
     */
    private void log(String what) {
        String msg = "guard: " + what + " (amazonHome=" + onAmazonHome + " paused=" + paused
                + " homeInFront=" + homeInFront + " lastSawHome=" + lastSawHome + ")";
        Log.i("cleartv", msg);
        String stamp = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
        synchronized (trace) {
            trace[traceNext++ % TRACE_SIZE] = stamp + " " + msg;
        }
    }

    @Override
    protected void dump(FileDescriptor fd, PrintWriter writer, String[] args) {
        synchronized (trace) {
            int count = Math.min(traceNext, TRACE_SIZE);
            int start = traceNext - count;
            for (int i = 0; i < count; i++) {
                writer.println(trace[(start + i) % TRACE_SIZE]);
            }
        }
    }

    @Override
    public void onInterrupt() {}
}
