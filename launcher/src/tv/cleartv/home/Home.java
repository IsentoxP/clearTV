package tv.cleartv.home;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.ActivityOptions;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.format.DateFormat;
import android.text.style.RelativeSizeSpan;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

public final class Home extends Activity {
    /** How long Menu is held to open Options while the child lock is on. */
    static final long UNLOCK_MS = 3000;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final String APPSTORE = "com.amazon.venezia";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService wallIo = Executors.newSingleThreadExecutor();
    private final ExecutorService colorIo = Executors.newSingleThreadExecutor();
    private final List<TextView> chips = new ArrayList<>();
    /** Opens Art mode; shown only with Options › Art mode on. */
    private TextView artChip, shieldChip, hintText;
    private GlassPanel hint;
    /** The shield's tick: green while the DNS filter's tunnel is up. Null until first looked. */
    private Boolean shieldOn;
    private Config cfg;
    private TvInputManager tv;
    private int applied = -1, appsGeneration;
    /** The accent apply() used: "Changing" turns to the next colour while the screen stays open. */
    private int appliedAccent;
    /** The resumed home screen, for {@link #refreshWatch}; null while another screen is in front. */
    private static Home current;
    /** elapsedRealtime of the last screen-on reported by Guard or ACTION_SCREEN_ON, 0 once acted on. */
    private long lastWokeAt, handledWokeAt;
    /** A wake older than this is not acted on: Home was resumed for another reason. */
    private static final long WAKE_WINDOW_MS = 10_000;
    private final Runnable idle = this::idleInput;
    private final Runnable saverOn = this::showSaver;
    private Saver saver;
    /** The black screensaver covers everything: aurora and video behind it stand still. */
    private boolean saverRests;
    private final Runnable saverRest = this::restBehindSaver;
    private View scrollView;
    /** The key that ended the screensaver: its repeats and its release do nothing. */
    private int saverKey = -1;
    private boolean resumed, landed, unlockOpened, leavingForApp;
    private long pausedAt;
    private String lastFocusedKind;
    private final Map<String, String> lastIds = new HashMap<>();
    private FrameLayout root;
    private LinearLayout column;
    private ImageView wall;
    private Aurora aurora;
    private Backdrop backdrop;
    private View shade;
    private View tint;
    private FrameLayout head;
    private LinearLayout when;
    private GlassPanel chipBar;
    private GlassText clock;
    private TextView date;
    /** Options › Greeting: "Good morning" and so on above the clock, in the date's style. */
    private TextView greet;
    /** Options › Evening mode: a warm, dark veil over everything from about 22:00 to 06:00. */
    private View night;
    private int nightColor;
    /** Fade the page in at the next resume: after the start and after the TV wakes. */
    private boolean fadePending = true;
    private WeatherView weather;
    /** The last weather answer, the place URL it belongs to, last failure, and busy flag. UI thread. */
    private Weather.Now weatherNow;
    private String weatherUrl;
    private long weatherFailedAt;
    private boolean weatherBusy;
    /** Network only: a slow or missing network must not hold up the icons on {@link #io}. */
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private Meter meter;
    private Row apps, allApps, inputs;
    private Hero hero;
    /** Options › Home position › Bottom: the empty stretch between the clock and the rows. */
    private View spacer;
    private int libraryGeneration;
    private Map<String, Long> recent = new HashMap<>();
    private Tile moving;
    private String wallKey, glassKey;
    private boolean glassLoading;
    /** Preloaded wallpaper + glass from onCreate(); applied before Frame 1 if already ready. */
    private Future<WallReady> preWall;
    private String preWallGlassKey;
    private AtomicBoolean preWallApplied, preGlassApplied;

    private static final class WallReady {
        final String key, glassKey;
        final Bitmap bitmap;
        final Glass.Source source;

        WallReady(String key, String glassKey, Bitmap bitmap, Glass.Source source) {
            this.key = key;
            this.glassKey = glassKey;
            this.bitmap = bitmap;
            this.source = source;
        }
    }
    private int rootColor = 1, tintColor = 1, shadeColor = 1;
    private long auroraGlassAt;
    private String backgroundMode;
    private ValueAnimator colorAnimation;
    private int displayedColor, targetColor;
    private boolean tintWallpaper;
    /** Options › Icon pack and the picked icons as the tiles' art was last loaded for. UI thread. */
    private String artState = "";
    /** Icon packs read so far by package, null for one that would not load; io thread only. */
    private final Map<String, IconPack> packs = new HashMap<>();
    /** The installed icon packs, package -> name, read on io; UI thread. */
    private Map<String, String> iconPacks = new HashMap<>();

    private final BroadcastReceiver packages = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            Uri data = i.getData();
            String changed = data == null ? null : data.getSchemeSpecificPart();
            if (changed != null) {
                // Forget what was read from that package, a pack that would not load included:
                // a pack installed again while another was chosen must load when chosen.
                try {
                    io.execute(() -> packs.remove(changed));
                } catch (RejectedExecutionException ignored) {
                    return;
                }
                loadIconPacks();
                if (artState.contains(changed)) {
                    for (Item it : apps.all) resetItemArt(it);
                } else {
                    for (Item it : apps.all) {
                        if (it.id.equals(changed)) resetItemArt(it);
                    }
                }
            }
            loadApps(changed);
        }
    };

    private final BroadcastReceiver time = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            tick();
        }
    };

    private final BroadcastReceiver screenOn = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            long now = SystemClock.elapsedRealtime();
            if (handledWokeAt != 0 && now - handledWokeAt < 2000) return;
            handledWokeAt = now;
            lastWokeAt = now;
            woke();
        }
    };

    private final TvInputManager.TvInputCallback inputWatch = new TvInputManager.TvInputCallback() {
        @Override
        public void onInputStateChanged(String id, int state) {
            loadInputs();
        }

        @Override
        public void onInputAdded(String id) {
            loadInputs();
        }

        @Override
        public void onInputRemoved(String id) {
            loadInputs();
        }

        @Override
        public void onInputUpdated(String id) {
            loadInputs();
        }
    };

    private final class Row {
        final String kind;
        final TextView title;
        final HorizontalScrollView scroll;
        final LinearLayout strip;
        final Grid grid;
        /** The dock the tiles sit in. */
        final GlassPanel panel;
        private final String name;
        List<Item> all = new ArrayList<>();

        Row(String kind, String name, LinearLayout parent) {
            this.kind = kind;
            this.name = name;
            boolean app = Catalog.isApp(kind);
            int side = dp(app ? 8 : 6);
            title = Ui.text(Home.this, 14, 0xB3FFFFFF, Ui.BOLD);
            title.setShadowLayer(dp(4), 0, dp(1), 0x59000000);
            title.setText(name);
            strip = new LinearLayout(Home.this);
            strip.setClipChildren(false);
            strip.setClipToPadding(false);
            strip.setPadding(side, dp(app ? 16 : 6), side, dp(app ? 16 : 6));
            scroll = new DockScroll(Home.this);
            scroll.setFocusable(false);
            scroll.setHorizontalScrollBarEnabled(false);
            scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            scroll.setClipChildren(false);
            scroll.setClipToPadding(false);
            scroll.addView(strip, new FrameLayout.LayoutParams(WRAP, WRAP));
            grid = new Grid(Home.this);
            grid.setPadding(dp(16), dp(16), dp(16), dp(16));
            panel = new GlassPanel(Home.this, app ? dp(32) : -1);
            panel.setOrientation(LinearLayout.VERTICAL);
            parent.addView(title, new LinearLayout.LayoutParams(MATCH, WRAP));
            panel.addView(scroll, new LinearLayout.LayoutParams(WRAP, WRAP));
            panel.addView(grid, new LinearLayout.LayoutParams(MATCH, WRAP));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
            lp.leftMargin = lp.rightMargin = dp(32);
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            parent.addView(panel, lp);
        }

        /** Whichever container currently holds the tiles, following Options › Layout. */
        ViewGroup tiles() {
            return "grid".equals(cfg.get(Config.LAYOUT)) ? grid : strip;
        }

        void setVisible(boolean on) {
            boolean gridMode = "grid".equals(cfg.get(Config.LAYOUT));
            title.setVisibility(on ? View.VISIBLE : View.GONE);
            panel.setVisibility(on ? View.VISIBLE : View.GONE);
            scroll.setVisibility(on && !gridMode ? View.VISIBLE : View.GONE);
            grid.setVisibility(on && gridMode ? View.VISIBLE : View.GONE);
        }

        /** {@code text} over the dock, or only a gap where the docks speak for themselves. */
        void look(boolean named, String text) {
            boolean gridMode = "grid".equals(cfg.get(Config.LAYOUT));
            int edge = dp(56);
            title.setText(named ? text == null ? name : text : "");
            title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, named ? 14 : 1);
            title.setGravity(gridMode ? Gravity.START : Gravity.CENTER_HORIZONTAL);
            title.setPadding(edge, dp(named ? 16 : 12), edge, dp(named ? 8 : 0));
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) panel.getLayoutParams();
            int width = gridMode ? MATCH : WRAP;
            if (lp.width != width) {
                lp.width = width;
                panel.setLayoutParams(lp);
            }
            panel.style(cfg.accent(), glassy());
            int side = dp(Catalog.isApp(kind) ? 8 : 6);
            // With names under the cards their line is the lower margin.
            boolean line = Catalog.isApp(kind) && !"never".equals(cfg.get(Config.LABELS))
                    && !"afterglow".equals(cfg.get(Config.TILE_STYLE));
            strip.setPadding(side, strip.getPaddingTop(), side, line ? dp(3) : strip.getPaddingTop());
            grid.setPadding(dp(16), dp(16), dp(16), line ? dp(3) : dp(16));
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Future<List<Item>> catalog = io.submit(() -> Catalog.apps(this));
        cfg = Config.get(this);
        Future<Map<String, Long>> times = recentFor(Catalog.APPS) == null ? null
                : io.submit(() -> Recent.times(this));
        tv = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
        setContentView(build());
        if (!cfg.rotatesOnVisit()) preloadWall();

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(packages, f);
        if (tv != null) tv.registerCallback(inputWatch, ui);
        firstApps(catalog, times);
        finishPreloadWall();
        loadInputs();
        ui.post(this::loadIconPacks);
    }

    private void loadIconPacks() {
        if (isDestroyed()) return;
        try {
            io.execute(() -> {
                Map<String, String> found = IconPack.installed(getPackageManager());
                ui.post(() -> {
                    if (!isDestroyed()) iconPacks = found;
                });
            });
        } catch (RejectedExecutionException ignored) {
            // activity is tearing down
        }
    }

    /**
     * Waits for the app list so the first frame already has the Apps row and focuses its first
     * tile, then gives the visible tiles a short window (up to 250 ms) to finish loading from
     * cache so Frame 1 is complete without stalling on a cold cache miss.
     */
    private void firstApps(Future<List<Item>> catalog, Future<Map<String, Long>> times) {
        artState = artState();
        try {
            apps.all = catalog.get();
            if (times != null) recent = times.get();
        } catch (ExecutionException e) {
            loadApps(null);
            return;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            loadApps(null);
            return;
        }
        if (!IconPack.OFF.equals(cfg.get(IconPack.KEY, IconPack.OFF))) return;
        int fit = getResources().getDisplayMetrics().widthPixels / (cardSize()[0] + dp(16)) + 1;
        boolean cornerIcon = "afterglow".equals(cfg.get(Config.TILE_STYLE));
        List<Item> first = new ArrayList<>();
        List<Runnable> jobs = new ArrayList<>();
        for (Item it : Catalog.visible(cfg, Catalog.APPS, apps.all, recentFor(Catalog.APPS))) {
            if (fit-- <= 0) break;
            first.add(it);
            jobs.add(artJob(it, cornerIcon));
        }
        if (first.isEmpty()) return;
        for (Item it : first) it.artRequested = true;
        Future<?> done = io.submit(() -> {
            for (int i = 0; i < jobs.size(); i++) {
                jobs.get(i).run();
                Item it = first.get(i);
                cardColor(it);
                ui.post(() -> {
                    if (isDestroyed()) return;
                    for (Row row : new Row[] {apps, allApps}) {
                        ViewGroup tiles = row.tiles();
                        for (int j = 0; j < tiles.getChildCount(); j++) {
                            View v = tiles.getChildAt(j);
                            if (v instanceof Tile && ((Tile) v).item == it) v.invalidate();
                        }
                    }
                    if (focusedItem() == it) focusBackground(it);
                });
            }
        });
        try {
            done.get(250, TimeUnit.MILLISECONDS);
        } catch (TimeoutException ignored) {
            // Remaining tiles invalidate themselves on ui as io finishes them.
        } catch (ExecutionException ignored) {
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Starts loading the wallpaper + glass cache in parallel with Catalog.apps() during onCreate(). */
    private void preloadWall() {
        String mode = cfg.get(Config.BACKGROUND);
        if ("aurora".equals(mode)) return;
        Walls walls = new Walls(cfg);
        String key = walls.key, bent = walls.glassKey();
        if (key == null || bent == null) return;
        wallKey = key;
        glassKey = bent;
        glassLoading = true;
        AtomicBoolean wallApplied = new AtomicBoolean();
        AtomicBoolean glassApplied = new AtomicBoolean();
        preWallApplied = wallApplied;
        preGlassApplied = glassApplied;
        preWallGlassKey = bent;
        preWall = wallIo.submit(() -> {
            Bitmap b = null;
            Glass.Source s = null;
            try {
                b = walls.load(this);
                final Bitmap wallBitmap = b;
                ui.post(() -> {
                    if (isDestroyed() || !key.equals(wallKey)) return;
                    if (wallApplied.compareAndSet(false, true)) {
                        wall.setImageBitmap(wallBitmap);
                        if (resumed) {
                            wall.setAlpha(0f);
                            wall.animate().alpha(1f).setDuration(260).start();
                        } else {
                            wall.setAlpha(1f);
                        }
                    }
                });
                s = walls.glass(this, b);
                return new WallReady(key, bent, b, s);
            } finally {
                final Glass.Source glassSource = s;
                ui.post(() -> {
                    if (isDestroyed() || !bent.equals(glassKey)) return;
                    if (glassApplied.compareAndSet(false, true)) {
                        glassLoading = false;
                        Glass.set(glassSource, bent);
                    }
                });
            }
        });
    }

    /** If the cached wallpaper + glass already finished during onCreate(), apply before Frame 1. */
    private void finishPreloadWall() {
        Future<WallReady> pending = preWall;
        String bent = preWallGlassKey;
        AtomicBoolean wallApplied = preWallApplied, glassApplied = preGlassApplied;
        preWall = null;
        preWallGlassKey = null;
        preWallApplied = null;
        preGlassApplied = null;
        if (pending == null) return;
        try {
            WallReady r = pending.get(150, TimeUnit.MILLISECONDS);
            if (r == null) return;
            if (r.key.equals(wallKey) && wallApplied.compareAndSet(false, true)) {
                wall.setImageBitmap(r.bitmap);
                wall.setAlpha(1f);
            }
            if (r.glassKey.equals(glassKey) && glassApplied.compareAndSet(false, true)) {
                glassLoading = false;
                Glass.set(r.source, r.glassKey);
            }
        } catch (TimeoutException ignored) {
            // wallIo will deliver via ui.post once ready.
        } catch (ExecutionException ignored) {
            if (bent != null && bent.equals(glassKey)) glassLoading = false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** What the tiles' art depends on besides the apps themselves. */
    private String artState() {
        return cfg.get(IconPack.KEY, IconPack.OFF) + "|" + cfg.joined(IconPack.CHOSEN)
                + "|" + cfg.get(Config.LOGOS) + "|" + cfg.get(Config.TILE_STYLE);
    }

    /** Loads one tile's art: the settings are read here, on the UI thread; run it on io. */
    private Runnable artJob(Item it, boolean cornerIcon) {
        String pack = cfg.get(IconPack.KEY, IconPack.OFF);
        String chosen = cfg.get(IconPack.CHOSEN + it.id, null);
        boolean themed = "accent".equals(cfg.get(Config.LOGOS));
        return () -> Catalog.art(this, it, cornerIcon, replacementArt(it, chosen, pack), themed);
    }

    /**
     * The picture that replaces an app's own art: the icon picked for it from the chosen pack,
     * then the chosen pack's match. Null keeps the app's own. io thread only.
     */
    private Drawable replacementArt(Item it, String chosen, String pack) {
        if (IconPack.OWN.equals(chosen)) return null;
        IconPack p = iconPack(pack);
        if (p == null) return null;
        // A picked icon belongs to the pack it came from and only counts while that pack is the
        // chosen one: switching packs needs no tile fixed by hand, switching back restores it.
        String picked = IconMatch.picked(chosen, pack);
        Drawable d = picked == null ? null : p.picture(picked);
        return d != null ? d : p.drawable(it);
    }

    /** An icon pack by package, read once. io thread only. */
    private IconPack iconPack(String pkg) {
        if (!packs.containsKey(pkg)) {
            IconPack p = IconPack.load(getPackageManager(), pkg);
            packs.put(pkg, p);
            if (p != null) Log.i("cleartv", "icon pack " + pkg + ": " + p.size() + " apps");
        }
        return packs.get(pkg);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        leavingForApp = false;
        registerReceiver(screenOn, new IntentFilter(Intent.ACTION_SCREEN_ON));
        lastWokeAt = Guard.arrived(this, cfg.background());
        if (lastWokeAt != 0) handledWokeAt = lastWokeAt;
        Filter.wake(this);
        cfg.refresh();
        Watch.daily(this);
        cfg.visited();
        if (cfg.version() != applied) apply();
        else background();
        refreshRecent();
        loadLibrary();
        hero.start();
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(time, f);
        tick();
        showWatch();
        current = this;
        if (lastWokeAt != 0 && SystemClock.elapsedRealtime() - lastWokeAt < WAKE_WINDOW_MS) fadePending = true;
        fadeIn();
        if (!wakeInput()) scheduleIdle();
    }

    /** Guard saw the screen come on while this screen was already resumed. */
    private void woke() {
        hideSaver();
        fadePending = true;
        fadeIn();
        if (!wakeInput()) scheduleIdle();
    }

    /**
     * {@code wake_input=<input id>} in home.conf: right after the TV wakes, open that input
     * instead of staying on the home screen. Returns whether it did.
     */
    private boolean wakeInput() {
        long at = lastWokeAt;
        if (at == 0 || SystemClock.elapsedRealtime() - at > WAKE_WINDOW_MS) return false;
        lastWokeAt = 0;
        Guard.clearWoke(this);
        if (!openConfiguredInput("wake")) return false;
        Guard.shown(this); // the input goes on top at once; do not keep the cover up over it
        return true;
    }

    /**
     * {@code idle_input=<minutes>}: after that long on the home screen with no key pressed, open
     * the {@code wake_input}. Set it below the screensaver delay (Settings, 5 minutes by default)
     * and the input's own picture takes the screensaver's place.
     */
    private void scheduleIdle() {
        ui.removeCallbacks(saverOn);
        long saverMs = saverMs();
        if (saverMs > 0) ui.postDelayed(saverOn, saverMs);
        ui.removeCallbacks(idle);
        int minutes;
        try {
            minutes = Integer.parseInt(cfg.get(Config.IDLE_INPUT, "0").trim());
        } catch (NumberFormatException e) {
            minutes = 0;
        }
        String id = cfg.get(Config.WAKE_INPUT, null);
        if (minutes <= 0 || id == null || "home".equals(id) || "off".equals(id) || idlePaused()) return;
        ui.postDelayed(idle, minutes * 60_000L);
    }

    /** {@link Config#IDLE_PAUSE}: "off", or a time in the future. */
    private boolean idlePaused() {
        String pause = cfg.get(Config.IDLE_PAUSE, null);
        if (pause == null || "0".equals(pause)) return false;
        if ("off".equalsIgnoreCase(pause)) return true;
        try {
            return System.currentTimeMillis() < Long.parseLong(pause.trim());
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * {@link Config#SAVER} in milliseconds, 0 for off. {@code screensaver.seconds} in home.conf
     * overrides it, for testing the screensaver without waiting minutes.
     */
    private long saverMs() {
        try {
            long seconds = Long.parseLong(cfg.get("screensaver.seconds", "0").trim());
            if (seconds > 0) return seconds * 1000L;
        } catch (NumberFormatException ignored) {
            // not set: the option below
        }
        try {
            return Integer.parseInt(cfg.get(Config.SAVER)) * 60_000L;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void restBehindSaver() {
        saverRests = true;
        aurora.stop();
        backdrop.pause();
    }

    private void showSaver() {
        if (!resumed || saver.showing() || saverMs() <= 0 || Sheet.anyOpen()) return;
        saverText();
        boolean black = "black".equals(cfg.get(Config.SAVER_LOOK));
        saver.black(black);
        scrollView.animate().cancel();
        scrollView.setAlpha(0f); // keeps the focus where it was, draws nothing
        hero.stop(); // its slow zoom would go on drawing unseen
        saver.show();
        evening(new Date());
        if (black) ui.postDelayed(saverRest, 1000); // once it has faded in
    }

    private void hideSaver() {
        if (!saver.showing()) return;
        saver.hide();
        scrollView.animate().cancel();
        scrollView.setAlpha(1f);
        ui.removeCallbacks(saverRest);
        boolean rested = saverRests;
        saverRests = false;
        evening(new Date());
        if (resumed) {
            hero.start();
            if (rested) background();
        }
        if (aurora != null && aurora.getVisibility() == View.VISIBLE) auroraGlassAt = 0;
    }

    private void saverText() {
        saver.clock.setText(clock.getText());
        saver.date.setText(date.getText());
        saver.drift("on".equals(cfg.get(Config.SAVER_SHIFT)), minuteOfDay(new Date()));
        Weather.Now w = "on".equals(cfg.get(Config.WEATHER))
                && Weather.url(cfg.get(Weather.LAT, null), cfg.get(Weather.LON, null)) != null ? weatherNow : null;
        if (w == null || !w.fresh(System.currentTimeMillis())) saver.weather(null, 0, true);
        else saver.weather(Weather.degrees(w.temp) + "   " + getString(WeatherView.words(w.code)),
                Weather.kind(w.code), w.day);
    }

    private void idleInput() {
        if (resumed) openConfiguredInput("idle");
    }

    private boolean openConfiguredInput(String why) {
        String id = cfg.get(Config.WAKE_INPUT, null);
        if (id == null || "home".equals(id) || "off".equals(id)) return false;
        Item match = null;
        for (Item it : Catalog.inputs(this, tv)) {
            if (it.id.equals(id)) {
                match = it;
                break;
            }
        }
        if (match == null) return false;
        CharSequence name = Catalog.label(cfg, match);
        Log.i("cleartv", why + ": opening " + id);
        try {
            Intent own = Input.intent(this, cfg, match, name);
            if (own != null) startActivity(own);
            else launch(new Intent(match.intent), null);
            return true;
        } catch (RuntimeException e) {
            Log.w("cleartv", why + ": could not open " + id, e);
            return false;
        }
    }

    @Override
    public void onEnterAnimationComplete() {
        Guard.shown(this);
    }

    @Override
    public void startActivity(Intent intent, Bundle options) {
        leavingForApp = true;
        super.startActivity(intent, options);
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        pausedAt = leavingForApp ? 0 : SystemClock.uptimeMillis();
        if (current == this) current = null;
        Guard.left(this);
        ui.removeCallbacks(idle);
        ui.removeCallbacks(saverOn);
        saverKey = -1;
        hideSaver();
        hero.stop();
        aurora.stop();
        backdrop.pause();
        stopColorAnimation();
        targetColor = 0;
        unregisterReceiver(time);
        unregisterReceiver(screenOn);
        if (moving != null) stopMoving();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        Sheet.closeFor(this);
        unregisterReceiver(packages);
        if (tv != null) tv.unregisterCallback(inputWatch);
        io.shutdownNow();
        wallIo.shutdownNow();
        colorIo.shutdownNow();
        net.shutdownNow();
        super.onDestroy();
    }

    /**
     * Android 9 keeps a hidden window's GPU context (about 35 MB on this TV) unless memory is
     * critical. Dropping it while an app plays costs one context rebuild on the way back.
     */
    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level < TRIM_MEMORY_UI_HIDDEN || level >= TRIM_MEMORY_COMPLETE) return;
        try {
            Class<?> wmg = Class.forName("android.view.WindowManagerGlobal");
            Object global = wmg.getMethod("getInstance").invoke(null);
            wmg.getMethod("trimMemory", int.class).invoke(global, TRIM_MEMORY_COMPLETE);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // not reachable on this build: the context simply stays
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // HOME comes back here: a menu left open would catch the next keys.
        Sheet.closeAll();
        saverKey = -1;
        hideSaver();
        if (moving != null) stopMoving();
        if (resumed || (pausedAt != 0 && SystemClock.uptimeMillis() - pausedAt < 1500)) focusFirst();
    }

    @Override
    public void onBackPressed() {
        focusFirst();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (resumed) scheduleIdle();
        if (saver.showing() && e.getAction() == KeyEvent.ACTION_DOWN) {
            // any key ends the screensaver and does nothing else
            saverKey = e.getKeyCode();
            hideSaver();
            return true;
        }
        if (e.getKeyCode() == saverKey) {
            if (e.getAction() == KeyEvent.ACTION_UP) saverKey = -1;
            return true;
        }
        if (moving == null) return super.dispatchKeyEvent(e);
        int code = e.getKeyCode();
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN
                || code == KeyEvent.KEYCODE_VOLUME_MUTE) {
            return super.dispatchKeyEvent(e);
        }
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    shift(-1);
                    break;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    shift(1);
                    break;
                case KeyEvent.KEYCODE_DPAD_UP:
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    // In a grid, up and down move the tile a whole line; a strip has no lines.
                    if (moving.getParent() instanceof Grid) {
                        int cols = ((Grid) moving.getParent()).columns();
                        shift(e.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP ? -cols : cols);
                    }
                    break;
                default:
                    stopMoving();
            }
        }
        return true;
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_MENU && locked()) {
            // Repeats keep arriving while the button is held; the first one past the hold opens it.
            if (e.getRepeatCount() == 0) {
                unlockOpened = false;
            } else if (!unlockOpened && e.getEventTime() - e.getDownTime() >= UNLOCK_MS) {
                unlockOpened = true;
                startActivity(new Intent(this, Options.class));
            }
            return true;
        }
        if (code == KeyEvent.KEYCODE_MENU) {
            if (e.getRepeatCount() == 0) {
                View f = getCurrentFocus();
                if (f instanceof Tile) menu((Tile) f);
                else startActivity(new Intent(this, Options.class));
            }
            return true;
        }
        return super.onKeyDown(code, e);
    }

    /**
     * The scroll position for a focused rect {@code r}: the earliest of the top or a section
     * title that still shows the row holding {@code r} whole.
     */
    private int rowTarget(ScrollView page, Rect r) {
        View content = page.getChildAt(0);
        List<int[]> rows = rowBlocks(content);
        int[] at = null;
        for (int[] b : rows) {
            if (r.centerY() >= b[0]) at = b;
        }
        if (at == null) return 0;
        int range = Math.max(0, content.getHeight() - page.getHeight());
        return Math.max(0, Math.min(range, stopFor(at, rows, page.getHeight())));
    }

    /**
     * Title top and strip bottom of each visible row, in {@code content}'s coordinates. In grid
     * mode every line of tiles is its own block (the first one starting at the row title), so
     * a grid taller than the screen still scrolls a whole line at a time.
     */
    private List<int[]> rowBlocks(View content) {
        List<int[]> rows = new ArrayList<>();
        for (Row row : rows()) {
            if (row.scroll.getVisibility() == View.VISIBLE) {
                rows.add(new int[] {topIn(row.title, content), topIn(row.scroll, content) + row.scroll.getHeight()});
            } else if (row.grid.getVisibility() == View.VISIBLE) {
                int gridTop = topIn(row.grid, content), lastTop = Integer.MIN_VALUE;
                for (int i = 0; i < row.grid.getChildCount(); i++) {
                    View t = row.grid.getChildAt(i);
                    if (t.getTop() == lastTop) continue;
                    int start = lastTop == Integer.MIN_VALUE ? topIn(row.title, content) : gridTop + t.getTop() - dp(12);
                    lastTop = t.getTop();
                    rows.add(new int[] {start, gridTop + t.getBottom() + dp(8)});
                }
            }
        }
        return rows;
    }

    /** The earliest of the top or a row title that shows the whole of {@code at}. */
    private static int stopFor(int[] at, List<int[]> rows, int height) {
        if (height >= at[1]) return 0;
        for (int[] b : rows) {
            if (b[0] <= at[0] && b[0] + height >= at[1]) return b[0];
        }
        return at[0];
    }

    /**
     * When the page is taller than the screen, pads its bottom just enough that every row's stop
     * is reachable. Otherwise the last stop is clamped and the clock above it shows half cut.
     */
    private void fitBottom(ScrollView page) {
        View content = page.getChildAt(0);
        if (content == null || page.getHeight() == 0) return;
        int base = dp(32), height = page.getHeight();
        int natural = content.getHeight() - content.getPaddingBottom() + base;
        int want = base;
        if (natural > height) {
            int last = 0;
            List<int[]> rows = rowBlocks(content);
            for (int[] b : rows) last = Math.max(last, stopFor(b, rows, height));
            want = base + Math.max(0, last + height - natural);
        }
        if (content.getPaddingBottom() != want) {
            content.setPadding(content.getPaddingLeft(), content.getPaddingTop(), content.getPaddingRight(), want);
        }
    }

    /** {@code v}'s top edge in {@code content}'s coordinates. */
    private static int topIn(View v, View content) {
        int y = 0;
        while (v != null && v != content) {
            y += v.getTop();
            v = (View) v.getParent();
        }
        return y;
    }

    private View build() {
        root = new FrameLayout(this);
        wall = new ImageView(this);
        wall.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(wall, new FrameLayout.LayoutParams(MATCH, MATCH));
        aurora = new Aurora(this);
        // The light drifts slowly: the glass over it keeps up with ten pictures a second.
        aurora.onFrame(frame -> {
            long now = SystemClock.uptimeMillis();
            if (!glassy() || saver.showing() || now - auroraGlassAt < 100) return;
            auroraGlassAt = now;
            glassKey = null;
            Glass.set(Glass.Source.soft(frame, aurora.getWidth(), aurora.getHeight(),
                    Integer.parseInt(cfg.get(Config.DIM))), "aurora");
        });
        aurora.setVisibility(View.GONE);
        root.addView(aurora, new FrameLayout.LayoutParams(MATCH, MATCH));
        backdrop = new Backdrop(this);
        backdrop.setVisibility(View.GONE);
        root.addView(backdrop, new FrameLayout.LayoutParams(MATCH, MATCH));
        shade = new View(this);
        root.addView(shade, new FrameLayout.LayoutParams(MATCH, MATCH));
        tint = new View(this);
        root.addView(tint, new FrameLayout.LayoutParams(MATCH, MATCH));

        ScrollView scroll = new ScrollView(this) {
            /** Scrolls in whole rows: the focused row shows complete, and a row starts at the top edge. */
            @Override
            protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) {
                return rowTarget(this, r) - getScrollY();
            }

            @Override
            protected void onLayout(boolean changed, int l, int t, int r, int b) {
                super.onLayout(changed, l, t, r, b);
                fitBottom(this);
            }

            /**
             * Up and down only move the focus; scrolling follows it. Left to ScrollView, a press
             * with nothing focusable that way scrolls half a screen and leaves rows cut.
             */
            @Override
            public boolean executeKeyEvent(KeyEvent e) {
                switch (e.getKeyCode()) {
                    case KeyEvent.KEYCODE_DPAD_UP:
                    case KeyEvent.KEYCODE_DPAD_DOWN:
                    case KeyEvent.KEYCODE_PAGE_UP:
                    case KeyEvent.KEYCODE_PAGE_DOWN:
                    case KeyEvent.KEYCODE_SPACE:
                        return false;
                    default:
                        return super.executeKeyEvent(e);
                }
            }
        };
        scroll.setFocusable(false);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setClipChildren(false);
        root.addView(scroll, new FrameLayout.LayoutParams(MATCH, MATCH));
        scrollView = scroll;

        LinearLayout column = new LinearLayout(this) {
            @Override
            public View focusSearch(View focused, int direction) {
                // The library banner sits between the chips and the rows; Down from it
                // goes where Down from the chips goes without it.
                if (focused == hero && direction == View.FOCUS_UP) {
                    for (TextView c : chips) if (c.getVisibility() == View.VISIBLE) return c;
                }
                if (focused == hero && direction != View.FOCUS_DOWN) return focused;
                if (direction == View.FOCUS_DOWN && (chips.contains(focused) || focused == weather) && heroShown()) {
                    return hero;
                }
                if (direction == View.FOCUS_DOWN && (chips.contains(focused) || focused == hero || focused == weather)) {
                    View remembered = rememberedTile(lastFocusedKind);
                    if (remembered != null) return remembered;
                    for (Row row : rows()) {
                        View below = nearest(row.tiles(), focused);
                        if (below != null) return below;
                    }
                }
                if (focused instanceof Tile
                        && focused.getParent() instanceof ViewGroup) {
                    Tile tile = (Tile) focused;
                    ViewGroup parent = (ViewGroup) tile.getParent();
                    int idx = parent.indexOfChild(tile);
                    int count = parent.getChildCount();
                    boolean grid = parent instanceof Grid;
                    int cols = grid ? ((Grid) parent).columns() : 1;

                    // Left and right stop at the edge of a row instead of jumping away
                    // from it: no tile of another row takes the focus.
                    if (direction == View.FOCUS_LEFT) {
                        boolean edge = grid ? idx % cols == 0 : idx == 0;
                        if (edge) return focused;
                    }
                    if (direction == View.FOCUS_RIGHT) {
                        boolean edge = grid
                                ? (idx + 1) % cols == 0 || idx == count - 1
                                : idx == count - 1;
                        if (edge) return focused;
                    }

                    // Stay in a grid until its last/first line. Crossing a section restores
                    // that section's own last tile, even if the same app is also pinned above.
                    if (direction == View.FOCUS_DOWN) {
                        int target = grid ? belowInGrid(parent, tile) : -1;
                        if (target >= 0) return parent.getChildAt(target);
                        View below = adjacentTile(tile.kind, 1, focused);
                        return below != null ? below : focused;
                    }
                    if (direction == View.FOCUS_UP && !(grid && aboveInGrid(parent, tile))) {
                        View above = adjacentTile(tile.kind, -1, focused);
                        if (above != null) return above;
                        if (heroShown()) return hero;
                        if (locked()) return focused;
                    }
                }
                View next = super.focusSearch(focused, direction);
                if (next == null && direction == View.FOCUS_UP && !chips.isEmpty()) {
                    if (focused == null) return firstChip();
                    int[] at = new int[2];
                    focused.getLocationOnScreen(at);
                    int x = at[0] + focused.getWidth() / 2;
                    TextView best = null;
                    int bestGap = Integer.MAX_VALUE;
                    for (TextView c : chips) {
                        // a chip switched off (Art mode off) is gone, and must not take the focus
                        if (c.getVisibility() != View.VISIBLE) continue;
                        c.getLocationOnScreen(at);
                        int gap = Math.abs(at[0] + c.getWidth() / 2 - x);
                        if (gap < bestGap) {
                            bestGap = gap;
                            best = c;
                        }
                    }
                    return best != null ? best : firstChip();
                }
                return next;
            }
        };
        column.setOrientation(LinearLayout.VERTICAL);
        column.setClipChildren(false);
        column.setClipToPadding(false);
        column.setPadding(0, dp(40), 0, dp(32));
        scroll.addView(column, new FrameLayout.LayoutParams(MATCH, WRAP));

        head = new FrameLayout(this);
        head.setClipChildren(false);
        head.setClipToPadding(false);
        head.setPadding(dp(56), 0, dp(40), dp(12));
        when = new LinearLayout(this);
        when.setOrientation(LinearLayout.VERTICAL);
        when.setClipChildren(false); // the soft shadows reach past the text
        clock = new GlassText(this);
        clock.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 52);
        clock.setTextColor(Ui.TEXT);
        clock.setTypeface(Ui.CLOCK);
        clock.setIncludeFontPadding(false);
        clock.setFontFeatureSettings("tnum");
        clock.setLetterSpacing(-0.03f);
        clock.setShadowLayer(dp(14), 0, dp(2), 0x40000000);
        date = Ui.text(this, 16, 0xE6FFFFFF, Ui.BOLD);
        date.setShadowLayer(dp(8), 0, dp(1), 0x4D000000);
        greet = Ui.text(this, 16, 0xE6FFFFFF, Ui.BOLD);
        greet.setShadowLayer(dp(8), 0, dp(1), 0x4D000000);
        greet.setVisibility(View.GONE);
        weather = new WeatherView(this);
        weather.setOnClickListener(v -> Forecast.show(this, weather.shown()));
        weather.setOnFocusChangeListener((v, has) -> {
            if (has) focusBackground(null);
        });
        weatherUrl = Weather.url(cfg.get(Weather.LAT, null), cfg.get(Weather.LON, null));
        weatherNow = Weather.load(this, weatherUrl);
        meter = new Meter(this);
        meter.setWords(getString(R.string.meter_title), getString(R.string.meter_free),
                getString(R.string.meter_low));
        meter.setVisibility(View.GONE);
        when.addView(greet);
        when.addView(clock);
        when.addView(date);
        when.addView(weather);
        when.addView(meter);
        head.addView(when, new FrameLayout.LayoutParams(WRAP, WRAP));
        chipBar = new GlassPanel(this, -1);
        chipBar.setGravity(Gravity.CENTER_VERTICAL);
        chipBar.setPadding(dp(5), dp(5), dp(5), dp(5));
        head.addView(chipBar, new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP | Gravity.END));
        artChip = chip(getString(R.string.art), R.drawable.chip_art, R.drawable.chip_art_mark,
                v -> startActivity(new Intent(this, ArtScreen.class)));
        chipBar.addView(artChip);
        chipBar.addView(chip(getString(R.string.options), R.drawable.chip_options, R.drawable.chip_options_mark,
                v -> startActivity(new Intent(this, Options.class))));
        chipBar.addView(chip(getString(R.string.settings), R.drawable.chip_settings, R.drawable.chip_settings_mark,
                v -> openSettings()));
        shieldChip = chip(getString(R.string.shield), R.drawable.chip_shield, R.drawable.chip_shield_mark,
                v -> shieldSheet());
        chipBar.addView(shieldChip);
        // The watch's hint (Watch): a quiet line of glass under the chips, only while something is wrong.
        hint = new GlassPanel(this, -1);
        hint.setPadding(dp(18), dp(9), dp(18), dp(9));
        hintText = Ui.text(this, 14, 0xE6FFFFFF, Ui.MEDIUM);
        hintText.setMaxWidth(dp(420));
        hintText.setMaxLines(2);
        hintText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        hint.addView(hintText);
        hint.setVisibility(View.GONE);
        FrameLayout.LayoutParams hintLp = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP | Gravity.END);
        hintLp.topMargin = dp(66);
        head.addView(hint, hintLp);
        column.addView(head, new LinearLayout.LayoutParams(MATCH, WRAP));
        // Home position › Bottom: the page fills the screen (setFillViewport), and this stretch
        // takes what the banner and the rows leave of it, so they sit on the bottom edge. When
        // they do not fit on one screen it gets nothing, and the page scrolls as with Top.
        spacer = new View(this);
        spacer.setVisibility(View.GONE);
        column.addView(spacer, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        hero = new Hero(this, ui, io);
        hero.setOnClickListener(v -> hero.openCurrent());
        hero.setOnFocusChangeListener((v, has) -> {
            if (has) focusBackground(null);
        });
        LinearLayout.LayoutParams heroLp = new LinearLayout.LayoutParams(MATCH, dp(220));
        heroLp.leftMargin = dp(56);
        heroLp.rightMargin = dp(56);
        heroLp.topMargin = dp(2);
        column.addView(hero, heroLp);
        this.column = column;

        apps = new Row(Catalog.APPS, getString(R.string.row_apps), column);
        allApps = new Row(Catalog.ALL_APPS, getString(R.string.row_all_apps), column);
        allApps.setVisible(false);
        inputs = new Row(Catalog.INPUTS, getString(R.string.row_inputs), column);
        saver = new Saver(this);
        saver.onDismiss(() -> {
            hideSaver();
            if (resumed) scheduleIdle();
        });
        root.addView(saver, new FrameLayout.LayoutParams(MATCH, MATCH));
        night = new View(this);
        night.setVisibility(View.GONE);
        night.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        root.addView(night, new FrameLayout.LayoutParams(MATCH, MATCH));
        return root;
    }

    /**
     * The index of the tile below {@code tile}, or -1 when it is in the last line. Only the
     * last line of a grid can be shorter than the others: a tile with no tile directly under
     * it takes the last tile of the line below, the nearest one in that line.
     */
    private static int belowInGrid(ViewGroup parent, Tile tile) {
        int cols = ((Grid) parent).columns();
        int index = parent.indexOfChild(tile), count = parent.getChildCount();
        if (index / cols >= (count - 1) / cols) return -1;
        return Math.min(index + cols, count - 1);
    }

    /** True when the grid has another line above {@code tile}. */
    private static boolean aboveInGrid(ViewGroup parent, Tile tile) {
        int cols = ((Grid) parent).columns();
        return parent.indexOfChild(tile) - cols >= 0;
    }

    /**
     * The child of {@code strip} horizontally closest to {@code from}, restricted to its top
     * visual row so a wrapped grid does not match a tile several rows further down.
     */
    private static View nearest(ViewGroup strip, View from) {
        int n = strip.getChildCount();
        if (n == 0) return null;
        int[] at = new int[2];
        from.getLocationOnScreen(at);
        int x = at[0] + from.getWidth() / 2;
        int[] ys = new int[n];
        int topY = Integer.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            strip.getChildAt(i).getLocationOnScreen(at);
            ys[i] = at[1];
            topY = Math.min(topY, at[1]);
        }
        View best = null;
        int bestGap = Integer.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            if (ys[i] != topY) continue;
            View c = strip.getChildAt(i);
            c.getLocationOnScreen(at);
            int gap = Math.abs(at[0] + c.getWidth() / 2 - x);
            if (gap < bestGap) {
                bestGap = gap;
                best = c;
            }
        }
        return best;
    }

    private boolean locked() {
        return "on".equals(cfg.get(Config.LOCK));
    }

    private boolean atBottom() {
        return "bottom".equals(cfg.get(Config.POSITION));
    }

    /**
     * A chip in the corner. Options › Chip style picks its look: the text chip (the default), or
     * a round icon button whose name shows next to the icon only while it has the focus, so the
     * corner stays quiet and the remote still says where OK goes. {@code shape} and
     * {@code mark} are the two layers {@link Ui#chipIcon} tints; {@link #apply} draws them.
     */
    private TextView chip(String label, int shape, int mark, View.OnClickListener click) {
        TextView v = Ui.text(this, 14, Ui.TEXT, Ui.BOLD);
        v.setTag(new int[] {shape, mark});
        v.setContentDescription(label);
        v.setGravity(Gravity.CENTER);
        v.setFocusable(true);
        v.setClickable(true);
        v.setOnClickListener(click);
        v.setOnFocusChangeListener((view, has) -> {
            chipLook(v, has);
            if (has) focusBackground(null);
        });
        chipLook(v, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        v.setLayoutParams(lp);
        Ui.noHighlight(v);
        chips.add(v);
        return v;
    }

    private boolean glassy() {
        return "full".equals(cfg.get(Config.GLASS));
    }

    /**
     * With the docks at the bottom the upper half belongs to the clock: large and centred, the
     * date above it. Otherwise it stays small in its corner.
     */
    private void headLook() {
        boolean large = atBottom() && "rows".equals(cfg.get(Config.LAYOUT)) && !"on".equals(cfg.get(Config.ALL_APPS));
        clock.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, large ? 128 : 50);
        // Large: a quiet line of spaced capitals above the glass clock, like a watch face.
        date.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15);
        date.setAllCaps(large);
        date.setLetterSpacing(large ? 0.16f : 0f);
        date.setTextColor(large ? 0xD9FFFFFF : 0xE6FFFFFF);
        // The greeting in the date's style, a little quieter, always the first line.
        greet.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15);
        greet.setAllCaps(large);
        greet.setLetterSpacing(large ? 0.16f : 0f);
        greet.setTextColor(large ? 0xA6FFFFFF : 0xB3FFFFFF);
        greet.setPadding(dp(large ? 0 : 2), 0, 0, dp(large ? 2 : 4));
        when.setGravity(large ? Gravity.CENTER_HORIZONTAL : Gravity.START);
        when.removeAllViews();
        when.addView(greet, new LinearLayout.LayoutParams(WRAP, WRAP));
        when.addView(large ? date : clock, new LinearLayout.LayoutParams(WRAP, WRAP));
        when.addView(large ? clock : date, new LinearLayout.LayoutParams(WRAP, WRAP));
        LinearLayout.LayoutParams weatherLp = new LinearLayout.LayoutParams(WRAP, WRAP);
        // the line keeps padding for its focus ring; pull it back so the text stays aligned
        weatherLp.topMargin = dp(large ? 2 : 10) - weather.padV();
        weatherLp.bottomMargin = -weather.padV();
        if (!large) weatherLp.leftMargin = -weather.padH();
        when.addView(weather, weatherLp);
        weather.look(large);
        when.addView(meter, new LinearLayout.LayoutParams(WRAP, WRAP));
        date.setPadding(dp(large ? 0 : 2), dp(large ? 0 : 8), 0, dp(large ? 4 : 0));
        ((LinearLayout.LayoutParams) meter.getLayoutParams()).topMargin = dp(12);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(WRAP, WRAP,
                Gravity.TOP | (large ? Gravity.CENTER_HORIZONTAL : Gravity.START));
        // The greeting takes the room above the date instead of pushing the rows off the screen.
        boolean greeting = "on".equals(cfg.get(Config.GREETING));
        lp.topMargin = large && !greeting ? dp(24) : 0;
        when.setLayoutParams(lp);
        // The watch's hint: under the chips while the clock sits small on the left; next to the
        // chips on the left while the big clock fills the middle, so it never covers the time.
        FrameLayout.LayoutParams hintLp = (FrameLayout.LayoutParams) hint.getLayoutParams();
        hintLp.gravity = Gravity.TOP | (large ? Gravity.START : Gravity.END);
        hintLp.topMargin = dp(large ? 20 : 66);
        hintText.setMaxWidth(dp(large ? 240 : 420));
        hint.setLayoutParams(hintLp);
        // Equal sides, or the centred clock would not be.
        head.setPadding(dp(large ? 40 : 56), 0, dp(40), dp(12));
    }

    private boolean iconChips() {
        return "icons".equals(cfg.get(Config.CHIPS));
    }

    /** Text and padding for the chip style: the name always for text, on focus only for icons. */
    private void chipLook(TextView c, boolean focused) {
        if (!iconChips()) {
            c.setText(c.getContentDescription());
            c.setCompoundDrawablePadding(c == shieldChip ? dp(8) : 0);
            c.setPadding(dp(17), dp(10), dp(17), dp(10));
            return;
        }
        c.setText(focused ? c.getContentDescription() : "");
        c.setCompoundDrawablePadding(focused ? dp(8) : 0);
        c.setPadding(dp(focused ? 14 : 12), dp(10), dp(focused ? 17 : 12), dp(10));
    }

    private void apply() {
        applied = cfg.version();
        int accent = cfg.accent();
        appliedAccent = accent;
        boolean icons = iconChips();
        for (TextView c : chips) {
            c.setTextColor(Ui.focused(Ui.ink(accent), Ui.TEXT));
            int[] art = (int[]) c.getTag();
            c.setCompoundDrawablesRelative(icons ? Ui.chipIcon(getDrawable(art[0]), getDrawable(art[1]),
                    accent, dp(20)) : null, null, null, null);
            chipLook(c, c.isFocused());
            c.setVisibility(locked() ? View.GONE : View.VISIBLE);
        }
        if (!"on".equals(cfg.get(Config.ART))) artChip.setVisibility(View.GONE);
        // On other Android TVs only the filter is watched: without it the shield has nothing to say.
        if (!Stock.fire(this) && !Watch.filterInstalled(this)) shieldChip.setVisibility(View.GONE);
        shieldLook();
        chipBar.setVisibility(locked() ? View.GONE : View.VISIBLE);
        chipBar.style(accent, glassy());
        hint.style(accent, glassy());
        hint.deep();
        clock.setGlass(glassy());
        weather.setGlass(glassy());
        headLook();
        meter.setVisibility("on".equals(cfg.get(Config.MEMORY)) ? View.VISIBLE : View.GONE);
        meter.setAccent(accent);
        hero.setAccent(accent);
        spacer.setVisibility(atBottom() ? View.VISIBLE : View.GONE);
        boolean named = "on".equals(cfg.get(Config.ALL_APPS)) || "grid".equals(cfg.get(Config.LAYOUT));
        apps.look(named, getString("on".equals(cfg.get(Config.ALL_APPS)) ? R.string.row_pinned_apps : R.string.row_apps));
        allApps.look(named, null);
        inputs.look(named, null);
        String state = artState();
        if (!state.equals(artState)) {
            artState = state;
            for (Item it : apps.all) resetItemArt(it);
        }
        render(apps);
        render(allApps);
        dropHiddenArt();
        render(inputs);
        background();
        tick();
    }

    private static void resetItemArt(Item it) {
        it.artRequested = false;
        it.artLoaded = false;
        it.backgroundColor = 0;
        it.colorRequested = false;
    }

    /** Rebuilds the app list, keeping loaded art for every package except {@code changed}. */
    private void loadApps(String changed) {
        if (isDestroyed()) return;
        int generation = ++appsGeneration;
        try {
            io.execute(() -> {
                List<Item> list = Catalog.apps(this);
                ui.post(() -> {
                    if (generation != appsGeneration || isDestroyed()) return;
                    for (Item fresh : list) {
                        for (Item old : apps.all) {
                            if (old.id.equals(fresh.id) && !old.id.equals(changed) && old.artLoaded) {
                                fresh.banner = old.banner;
                                fresh.icon = old.icon;
                                fresh.plate = old.plate;
                                fresh.mono = old.mono;
                                fresh.monoSquare = old.monoSquare;
                                fresh.artRequested = true;
                                fresh.artLoaded = true;
                                fresh.backgroundColor = old.backgroundColor;
                                fresh.colorRequested = old.colorRequested;
                            }
                        }
                    }
                    apps.all = list;
                    render(apps);
                    render(allApps);
                    dropHiddenArt();
                });
            });
        } catch (RejectedExecutionException ignored) {
            // activity is tearing down
        }
    }

    /** Releases drawables of apps no longer shown in either apps section (#246). */
    private void dropHiddenArt() {
        java.util.Set<String> keep = new java.util.HashSet<>();
        for (Row row : new Row[] {apps, allApps}) {
            ViewGroup tiles = row.tiles();
            for (int i = 0; i < tiles.getChildCount(); i++) {
                View v = tiles.getChildAt(i);
                if (v instanceof Tile) keep.add(((Tile) v).item.id);
            }
        }
        for (Item it : apps.all) {
            if (!keep.contains(it.id)) {
                it.banner = null;
                it.icon = null;
                it.plate = null;
                it.mono = null;
                it.monoSquare = false;
                it.backgroundColor = 0;
                it.colorRequested = false;
                it.artRequested = false;
                it.artLoaded = false;
            }
        }
    }

    private boolean heroShown() {
        return hero.getVisibility() == View.VISIBLE && hero.hasEntries();
    }

    /** Reads the library folder off the UI thread; the banner hides while it has no titles. */
    private void loadLibrary() {
        int generation = ++libraryGeneration;
        boolean on = "on".equals(cfg.get(Config.LIBRARY));
        io.execute(() -> {
            List<Library.Entry> list = on ? Library.load(this, cfg) : new ArrayList<>();
            ui.post(() -> {
                if (generation != libraryGeneration || isDestroyed()) return;
                boolean was = heroShown();
                hero.setEntries(list);
                if (was && !heroShown()) focusFirst();
                // A shorter top keeps the clock, banner and apps row on one screen.
                column.setPadding(0, heroShown() ? dp(26) : dp(40), 0, column.getPaddingBottom());
                adjustAppRowPosition();
            });
        });
    }

    private void loadInputs() {
        inputs.all = Catalog.inputs(this, tv);
        render(inputs);
    }

    /** The last-used times to sort {@code kind} by, or null when it keeps the user's order. */
    private Map<String, Long> recentFor(String kind) {
        return Catalog.APPS.equals(kind) && "recent".equals(cfg.get(Config.ORDER)) ? recent : null;
    }

    /** With App order › Recently used, re-sorts the apps row on the way back home. */
    private void refreshRecent() {
        if (recentFor(Catalog.APPS) == null) return;
        io.execute(() -> {
            Map<String, Long> times = Recent.times(this);
            ui.post(() -> {
                if (isDestroyed() || recentFor(Catalog.APPS) == null) return;
                List<Item> before = Catalog.visible(cfg, Catalog.APPS, apps.all, recent);
                recent = times;
                if (!before.equals(Catalog.visible(cfg, Catalog.APPS, apps.all, recent))) render(apps);
            });
        });
    }

    private void render(Row row) {
        if (moving != null && moving.kind.equals(row.kind)) stopMoving();
        View focused = getCurrentFocus();
        String keep = focused instanceof Tile && ((Tile) focused).kind.equals(row.kind)
                ? ((Tile) focused).item.id : null;
        boolean gridMode = "grid".equals(cfg.get(Config.LAYOUT));
        ViewGroup target = gridMode ? row.grid : row.strip;
        row.strip.removeAllViews();
        row.grid.removeAllViews();

        boolean enabled = !Catalog.INPUTS.equals(row.kind) || "on".equals(cfg.get(Config.INPUTS));
        List<Item> shown = enabled ? Catalog.visible(cfg, row.kind,
                row == allApps ? apps.all : row.all, recentFor(row.kind))
                : new ArrayList<>();
        int[] size = cardSize();
        int w = size[0], h = Catalog.isApp(row.kind) ? size[1] : dp(44);
        String labels = cfg.get(Config.LABELS);
        int accent = cfg.accent();
        int index = 0, restore = -1;
        for (Item it : shown) {
            Tile t = new Tile(this, it, row.kind, Catalog.label(cfg, it), w, h, labels, accent);
            t.setOnClickListener(v -> open((Tile) v));
            t.setOnFocusChangeListener((v, has) -> {
                if (has) {
                    Tile tile = (Tile) v;
                    lastFocusedKind = tile.kind;
                    lastIds.put(tile.kind, tile.item.id);
                    focusBackground(tile.item);
                }
            });
            t.setOnLongClickListener(v -> {
                if (!locked()) menu((Tile) v);
                return true;
            });
            if (gridMode) {
                target.addView(t, new ViewGroup.LayoutParams(WRAP, WRAP));
            } else {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
                lp.leftMargin = lp.rightMargin = Catalog.isApp(row.kind) ? dp(8) : 0;
                target.addView(t, lp);
            }
            if (it.id.equals(keep)) restore = index;
            index++;
            if (Catalog.isApp(row.kind) && !it.artRequested) loadArt(it);
        }
        row.setVisible(!shown.isEmpty());
        adjustAppRowPosition();
        if (shown.isEmpty()) {
            // Nothing is left to come back to: forget the tile that used to be here.
            lastIds.remove(row.kind);
        }
        if (restore >= 0) {
            target.getChildAt(restore).requestFocus();
        } else if (keep != null && target.getChildCount() > 0) {
            target.getChildAt(0).requestFocus();
        } else if (getCurrentFocus() == null || !landed) {
            focusFirst();
        }
    }

    private boolean isInputsHidden() {
        if (inputs == null || !"on".equals(cfg.get(Config.INPUTS))) return true;
        return inputs.title.getVisibility() != View.VISIBLE;
    }

    private int appRowShift() {
        int titleH = apps.title.getHeight();
        if (titleH <= 0) {
            apps.title.measure(
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            titleH = apps.title.getMeasuredHeight();
        }
        if (titleH <= 0) titleH = dp(38);
        int scrollH = cardSize()[1] + dp(54);
        int desired = Math.round((titleH + scrollH) * 0.70f);

        int screenH = getResources().getDisplayMetrics().heightPixels;
        int headH = head != null && head.getHeight() > 0 ? head.getHeight() : 0;
        if (headH <= 0 && head != null) {
            head.measure(
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            headH = head.getMeasuredHeight();
        }
        if (headH <= 0) headH = dp(96);
        int maxShift = Math.max(0, screenH - dp(40) - headH - titleH - scrollH - dp(32));
        return Math.min(desired, maxShift);
    }

    private void adjustAppRowPosition() {
        if (apps == null || apps.title == null) return;
        ViewGroup.LayoutParams params = apps.title.getLayoutParams();
        if (!(params instanceof LinearLayout.LayoutParams)) return;
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) params;
        // The library banner takes that space when it shows, and so does All apps. With Home
        // position › Bottom the spacer already puts the apps on the bottom edge: the shift is
        // measured from the display, not the page, and could push them below it.
        int targetMargin = (!atBottom() && !"grid".equals(cfg.get(Config.LAYOUT)) && isInputsHidden()
                && !heroShown() && allApps.title.getVisibility() != View.VISIBLE) ? appRowShift() : 0;
        if (lp.topMargin != targetMargin) {
            lp.topMargin = targetMargin;
            apps.title.setLayoutParams(lp);
        }
    }

    private void loadArt(Item it) {
        it.artRequested = true;
        Runnable job = artJob(it, "afterglow".equals(cfg.get(Config.TILE_STYLE)));
        io.execute(() -> {
            job.run();
            cardColor(it);
            ui.post(() -> {
                if (isDestroyed()) return;
                for (Row row : new Row[] {apps, allApps}) {
                    ViewGroup tiles = row.tiles();
                    for (int i = 0; i < tiles.getChildCount(); i++) {
                        View v = tiles.getChildAt(i);
                        if (v instanceof Tile && ((Tile) v).item == it) v.invalidate();
                    }
                }
                if (focusedItem() == it) focusBackground(it);
            });
        });
    }

    /** An app without a banner gets a card in its icon's colour. Slow: on io. */
    private static void cardColor(Item it) {
        if (it.banner == null && it.icon != null && it.backgroundColor == 0) {
            it.backgroundColor = FocusColor.from(it.icon);
        }
    }

    private Item focusedItem() {
        View focused = getCurrentFocus();
        return focused instanceof Tile ? ((Tile) focused).item : null;
    }

    private void focusBackground(Item it) {
        String mode = cfg.get(Config.BACKGROUND);
        boolean glow = "aurora".equals(mode);
        if (!resumed || !"adaptive".equals(mode) && !"adaptive-tint".equals(mode) && !glow) return;
        if ("adaptive-tint".equals(mode) && !tintWallpaper) return;
        if (it != null && it.info != null && it.backgroundColor == 0 && !it.colorRequested
                && (it.banner != null || it.icon != null)) {
            it.colorRequested = true;
            colorIo.execute(() -> {
                int color = FocusColor.from(it.banner != null ? it.banner : it.icon);
                ui.post(() -> {
                    it.backgroundColor = color;
                    if (focusedItem() == it) focusBackground(it);
                });
            });
        }
        if (glow) {
            // FALLBACK is a neutral grey: the night palette, same as no colour yet
            aurora.seed(it == null || it.backgroundColor == FocusColor.FALLBACK ? 0 : it.backgroundColor);
            return;
        }
        int color = it == null || it.backgroundColor == 0 ? FocusColor.FALLBACK : it.backgroundColor;
        if ("adaptive-tint".equals(mode)) color = FocusColor.tint(color);
        if (color == targetColor) return;
        targetColor = color;
        stopColorAnimation();
        if (Settings.Global.getFloat(getContentResolver(), "animator_duration_scale", 1f) == 0f) {
            setAdaptiveColor(color);
            return;
        }
        colorAnimation = ValueAnimator.ofArgb(displayedColor, color);
        colorAnimation.setDuration(250);
        colorAnimation.addUpdateListener(a -> setAdaptiveColor((Integer) a.getAnimatedValue()));
        colorAnimation.start();
    }

    private void setAdaptiveColor(int color) {
        displayedColor = color;
        if ("adaptive-tint".equals(backgroundMode)) setTintColor(color);
        else setRootColor(color);
    }

    private void setRootColor(int color) {
        if (rootColor == color) return;
        rootColor = color;
        root.setBackgroundColor(color);
    }

    private void setTintColor(int color) {
        if (tintColor == color) return;
        tintColor = color;
        tint.setBackgroundColor(color);
    }

    private void setShadeColor(int color) {
        if (shadeColor == color) return;
        shadeColor = color;
        shade.setBackgroundColor(color);
    }

    private void stopColorAnimation() {
        if (colorAnimation != null) {
            colorAnimation.cancel();
            colorAnimation = null;
        }
    }

    private int[] cardSize() {
        switch (cfg.get(Config.TILES)) {
            case "small":
                return new int[] {dp(130), dp(73)};
            case "large":
                return new int[] {dp(224), dp(126)};
            default:
                // Five fill the dock exactly, so no card is cut at its edge.
                return new int[] {dp(160), dp(90)};
        }
    }

    /**
     * The tile of {@code kind} that was focused last, or null when there is none left.
     */
    private View rememberedTile(String kind) {
        if (kind == null) return null;
        String id = lastIds.get(kind);
        if (id == null) return null;
        View v = findTile(kind, id);
        if (v == null) {
            // The tile is gone: the row was rebuilt without it.
            lastIds.remove(kind);
        }
        return v;
    }

    /** The tile with this id in the row of {@code kind}, or null when there is none. */
    private View findTile(String kind, String id) {
        if (kind == null || id == null) return null;
        Row row = row(kind);
        if (row == null || row.title.getVisibility() != View.VISIBLE) return null;
        ViewGroup tiles = row.tiles();
        for (int i = 0; i < tiles.getChildCount(); i++) {
            View v = tiles.getChildAt(i);
            if (v instanceof Tile
                    && ((Tile) v).kind.equals(kind)
                    && ((Tile) v).item.id.equals(id)) {
                return v;
            }
        }
        return null;
    }

    private Row[] rows() {
        return new Row[] {apps, allApps, inputs};
    }

    private Row row(String kind) {
        for (Row row : rows()) if (row.kind.equals(kind)) return row;
        return null;
    }

    /** The next nonempty section in this direction, skipping hidden sections. */
    private View adjacentTile(String kind, int step, View from) {
        Row[] sections = rows();
        for (int i = 0; i < sections.length; i++) {
            if (!sections[i].kind.equals(kind)) continue;
            for (int j = i + step; j >= 0 && j < sections.length; j += step) {
                Row next = sections[j];
                if (next.title.getVisibility() != View.VISIBLE) continue;
                View remembered = rememberedTile(next.kind);
                if (remembered != null) return remembered;
                View nearest = nearest(next.tiles(), from);
                if (nearest != null) return nearest;
            }
            break;
        }
        return null;
    }

    private TextView firstChip() {
        for (TextView c : chips) if (c.getVisibility() == View.VISIBLE) return c;
        return null;
    }

    private void focusFirst() {
        View first = null;
        for (Row row : rows()) {
            row.scroll.scrollTo(0, 0);
            if (first == null) first = row.tiles().getChildAt(0);
        }
        landed = apps.tiles().getChildCount() > 0 || allApps.tiles().getChildCount() > 0;
        if (first == null) first = firstChip();
        if (first != null) first.requestFocus();
    }

    private void tick() {
        String mode = cfg.get(Config.CLOCK);
        boolean h24 = "24h".equals(mode) || "auto".equals(mode) && DateFormat.is24HourFormat(this);
        Date now = new Date();
        if (h24) {
            clock.setText(DateFormat.format("HH:mm", now));
        } else {
            // One setText: append() would turn the buffer editable for good.
            String time = DateFormat.format("h:mm", now).toString();
            SpannableString s = new SpannableString(time + " " + DateFormat.format("a", now));
            s.setSpan(new RelativeSizeSpan(0.36f), time.length(), s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            clock.setText(s);
        }
        Locale locale = Locale.getDefault();
        CharSequence day = DateFormat.format(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), now);
        if (!day.toString().contentEquals(date.getText())) date.setText(day);
        greeting(now);
        evening(now);
        if (meter.getVisibility() == View.VISIBLE) {
            meter.update((android.app.ActivityManager) getSystemService(Context.ACTIVITY_SERVICE));
        }
        weatherTick();
        shieldCheck();
        if (saver.showing()) saverText();
        if (cfg.accent() != appliedAccent) {
            apply(); // accent "Changing" at 04:00; apply() ends with background()
            return;
        }
        // hourly and time-of-day rotations (and Slate's brightness) change while the screen
        // stays open; a no-op otherwise, so the idle screen draws nothing between them
        background();
    }

    private static int minuteOfDay(Date d) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTime(d);
        return c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE);
    }

    /** Options › Greeting: morning from 5 to 11, afternoon to 18, evening after. Set only on a change. */
    private void greeting(Date now) {
        boolean on = "on".equals(cfg.get(Config.GREETING));
        int v = on ? View.VISIBLE : View.GONE;
        if (greet.getVisibility() != v) greet.setVisibility(v);
        if (!on) return;
        int h = minuteOfDay(now) / 60;
        String s = getString(h >= 5 && h < 11 ? R.string.greet_morning
                : h >= 11 && h < 18 ? R.string.greet_day : R.string.greet_evening);
        if (!s.contentEquals(greet.getText())) greet.setText(s);
    }

    /** Steps of the evening veil: it fades in and out over an hour in this many changes. */
    static final int NIGHT_STEPS = 6;

    /**
     * The evening veil's step for a minute of the day: 0 by day, rising from 21:30 to 22:30,
     * full through the night, falling from 05:30 to 06:30. Pure, so it can be checked by hand.
     */
    static int nightStep(int minute) {
        float s;
        if (minute >= 1350 || minute < 330) s = 1;
        else if (minute >= 1290) s = (minute - 1290) / 60f;
        else if (minute < 390) s = 1 - (minute - 330) / 60f;
        else s = 0;
        return Math.round(s * NIGHT_STEPS);
    }

    /**
     * Options › Evening mode: a warm, dark veil over the whole screen, glass, logos and clock
     * alike. Drawn again only when its step changes, about every ten minutes around 22:00 and
     * 06:00; by day it is gone and costs nothing.
     */
    private void evening(Date now) {
        int step = "on".equals(cfg.get(Config.EVENING)) ? nightStep(minuteOfDay(now)) : 0;
        // Over a black screen the veil is black too: its warm brown would light every pixel.
        boolean black = "black".equals(cfg.get(Config.BACKGROUND))
                || saver.showing() && "black".equals(cfg.get(Config.SAVER_LOOK));
        int color = Math.round(255 * 0.24f * step / NIGHT_STEPS) << 24 | (black ? 0 : 0x2A1604);
        if (step == 0) color = 0;
        if (color == nightColor) return;
        nightColor = color;
        night.setBackgroundColor(color);
        night.setVisibility(step == 0 ? View.GONE : View.VISIBLE);
    }

    /**
     * After the start and after the TV wakes, the page (glass, clock, rows) comes in softly over
     * the background once, instead of all at once. Not on every return home.
     */
    private void fadeIn() {
        if (!fadePending) return;
        fadePending = false;
        if (Settings.Global.getFloat(getContentResolver(), "animator_duration_scale", 1f) == 0f) return;
        scrollView.animate().cancel();
        scrollView.setAlpha(0f);
        scrollView.animate().alpha(1f).setDuration(300).withLayer()
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }

    /**
     * Options › Weather: shows the last answer and, while this screen is in front and one is due,
     * fetches the next on {@link #net}. A failure keeps the last answer until it is too old.
     */
    private void weatherTick() {
        long now = System.currentTimeMillis();
        String url = Weather.url(cfg.get(Weather.LAT, null), cfg.get(Weather.LON, null));
        if (!"on".equals(cfg.get(Config.WEATHER)) || url == null) {
            weatherUrl = url;
            if (url == null) weatherNow = null;
            weather.show(null, now);
            return;
        }
        if (!url.equals(weatherUrl)) {
            weatherUrl = url;
            weatherNow = Weather.load(this, url);
            weatherFailedAt = 0;
        }
        weather.show(weatherNow, now);
        if (weatherBusy || !resumed || now < Weather.due(weatherNow, weatherFailedAt, now)) return;
        weatherBusy = true;
        try {
            net.execute(() -> {
                Weather.Now got = null;
                try {
                    got = Weather.fetch(url);
                } catch (java.io.IOException | RuntimeException e) {
                    Log.i("cleartv", "weather: " + e);
                }
                Weather.Now answer = got;
                ui.post(() -> {
                    weatherBusy = false;
                    if (isDestroyed()) return;
                    if (!url.equals(weatherUrl)) {
                        weatherTick();
                        return;
                    }
                    if (answer != null) {
                        weatherNow = answer;
                        weatherFailedAt = 0;
                        Weather.save(this, url, answer);
                    } else {
                        weatherFailedAt = System.currentTimeMillis();
                    }
                    if ("on".equals(cfg.get(Config.WEATHER))) weather.show(weatherNow, System.currentTimeMillis());
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            weatherBusy = false;
        }
    }

    private void background() {
        String mode = cfg.get(Config.BACKGROUND);
        Walls walls = new Walls(cfg);
        tintWallpaper = "adaptive-tint".equals(mode) && walls.custom();
        if ("adaptive".equals(mode)) {
            if (!mode.equals(backgroundMode)) {
                stopColorAnimation();
                targetColor = 0;
                setRootColor(FocusColor.FALLBACK);
                displayedColor = FocusColor.FALLBACK;
                setTintColor(Color.TRANSPARENT);
            }
            backgroundMode = mode;
            focusBackground(focusedItem());
        } else if ("adaptive-tint".equals(mode)) {
            setRootColor(walls.custom() ? Color.BLACK : cfg.background());
            if (!mode.equals(backgroundMode) || !walls.custom()) {
                stopColorAnimation();
                targetColor = 0;
                setTintColor(Color.TRANSPARENT);
                displayedColor = Color.TRANSPARENT;
            }
            backgroundMode = mode;
            if (tintWallpaper) focusBackground(focusedItem());
        } else {
            stopColorAnimation();
            targetColor = 0;
            backgroundMode = mode;
            setTintColor(Color.TRANSPARENT);
            setRootColor(cfg.background());
        }
        boolean glow = "aurora".equals(mode);
        Glass.black("black".equals(mode));
        if (glow) {
            aurora.setVisibility(View.VISIBLE);
            if (resumed && !saverRests) aurora.start();
            focusBackground(focusedItem());
        } else if (aurora.getVisibility() != View.GONE) {
            aurora.setVisibility(View.GONE);
            aurora.release();
        }
        File video = "video".equals(mode) ? cfg.video() : null;
        if (video != null) {
            backdrop.setVisibility(View.VISIBLE);
            if (resumed && !saverRests) backdrop.play(video);
        } else if (backdrop.getVisibility() != View.GONE) {
            backdrop.play(null);
            backdrop.setVisibility(View.GONE);
        }
        int dim = Integer.parseInt(cfg.get(Config.DIM));
        boolean shaded = walls.key != null || glow || video != null;
        setShadeColor(shaded ? Color.argb(dim * 255 / 100, 0, 0, 0) : Color.TRANSPARENT);
        if (glow) {
            wallKey = null;
            wall.setImageDrawable(null);
            glassKey = null;
            glassLoading = false;
            return; // the glass takes its source from each Aurora frame
        }
        String key = walls.key, bent = walls.glassKey();
        if (bent == null) {
            glassKey = null;
            glassLoading = false;
            if (Glass.source() != null) Glass.set(null, null);
        }
        if (key == null) {
            wallKey = null;
            wall.setImageDrawable(null);
            return;
        }
        // Options may have left the glass of another picture behind.
        boolean picture = !key.equals(wallKey);
        boolean glass = !bent.equals(glassKey) || (!glassLoading && !bent.equals(Glass.key));
        if (!picture && !glass) return;
        boolean first = wallKey == null;
        wallKey = key;
        glassKey = bent;
        glassLoading = true;
        try {
            wallIo.execute(() -> {
                Glass.Source source = null;
                Bitmap loaded = null;
                try {
                    Bitmap b = walls.load(this);
                    loaded = b;
                    // The first picture shows at once; a later one waits for its glass, so the
                    // dock never shows the old picture over the new one.
                    if (picture && first) {
                        ui.post(() -> {
                            if (isDestroyed() || !key.equals(wallKey)) return;
                            wall.setImageBitmap(b);
                            // "Matching the background": a new photo's colour is known only now.
                            if (cfg.accent() != appliedAccent) ui.post(this::apply);
                            if (resumed) {
                                wall.setAlpha(0f);
                                wall.animate().alpha(1f).setDuration(260).start();
                            } else {
                                wall.setAlpha(1f);
                            }
                        });
                    }
                    source = walls.glass(this, b);
                } finally {
                    final Glass.Source glassSource = source;
                    final Bitmap b = loaded;
                    ui.post(() -> {
                        if (isDestroyed()) return;
                        if (picture && !first && key.equals(wallKey)) {
                            wall.setImageBitmap(b);
                            if (cfg.accent() != appliedAccent) ui.post(this::apply);
                        }
                        if (bent.equals(glassKey)) {
                            glassLoading = false;
                            Glass.set(glassSource, bent);
                            // The panes look for new glass only when a frame is drawn: ask for one.
                            root.invalidate();
                        }
                    });
                }
            });
        } catch (RejectedExecutionException ignored) {
            glassLoading = false;
        }
    }

    /** Green while the DNS filter's tunnel is up, quiet grey otherwise. */
    private static final int SHIELD_ON = 0xFF6FD69A, SHIELD_OFF = 0x66FFFFFF;

    /** The shield chip in its colour; shown as an icon in both chip styles, it says more than a word. */
    private void shieldLook() {
        int accent = cfg.accent();
        shieldChip.setCompoundDrawablesRelative(Ui.chipIcon(getDrawable(R.drawable.chip_shield),
                getDrawable(R.drawable.chip_shield_mark), accent, dp(20),
                Boolean.TRUE.equals(shieldOn) ? SHIELD_ON : SHIELD_OFF), null, null, null);
        if (!iconChips()) shieldChip.setCompoundDrawablePadding(dp(8));
    }

    /** Looks at the tunnel off the UI thread; redraws the shield only when it changed. */
    private void shieldCheck() {
        io.execute(() -> {
            boolean on = Watch.filterInstalled(this) && Watch.tunnel();
            ui.post(() -> {
                if (isDestroyed() || Boolean.valueOf(on).equals(shieldOn)) return;
                shieldOn = on;
                shieldLook();
            });
        });
    }

    /** The watch has a new result. */
    static void watched() {
        if (current != null) current.showWatch();
    }

    /** The hint under the chips: what the watch found wrong, or nothing. */
    private void showWatch() {
        Watch.State s = Watch.last(this);
        List<String> parts = new ArrayList<>();
        if (s != null) {
            if (!s.back.isEmpty()) {
                String names = names(s.back, 3);
                parts.add(s.back.size() == 1 ? getString(R.string.hint_back_one, names)
                        : getString(R.string.hint_back, s.back.size(), names));
            }
            if (s.filter && !s.vpn) parts.add(getString(R.string.hint_filter));
            if (!s.adb) parts.add(getString(R.string.hint_adb));
        }
        String text = android.text.TextUtils.join("  ·  ", parts);
        if (!text.contentEquals(hintText.getText())) hintText.setText(text);
        hint.setVisibility(parts.isEmpty() || locked() ? View.GONE : View.VISIBLE);
    }

    private static String names(List<String> all, int max) {
        List<String> some = all.size() > max ? all.subList(0, max) : all;
        return android.text.TextUtils.join(", ", some) + (all.size() > max ? " …" : "");
    }

    /** OK on the shield: what the watch knows, a fresh check, and "leave them on". */
    private void shieldSheet() {
        Watch.State s = Watch.last(this);
        StringBuilder m = new StringBuilder();
        boolean filter = Watch.filterInstalled(this);
        m.append(getString(!filter ? R.string.shield_filter_none
                : Boolean.TRUE.equals(shieldOn) ? R.string.shield_filter_on : R.string.shield_filter_off));
        if (s != null) {
            if (Stock.fire(this)) {
                m.append('\n').append(s.back.isEmpty() ? getString(R.string.shield_apps_off, s.off)
                        : getString(R.string.shield_apps_back, names(s.back, 6)));
            }
            m.append('\n').append(getString(Adb.on(this) ? R.string.shield_adb_on : R.string.shield_adb_off));
            m.append('\n').append(getString(R.string.shield_checked,
                    DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEdMMMHHmm"), s.at)));
        } else {
            m.append('\n').append(getString(R.string.shield_never));
        }
        Sheet sheet = new Sheet(this, getString(R.string.shield), m);
        sheet.add(getString(R.string.shield_check), () -> Watch.run(this));
        if (s != null && !s.back.isEmpty()) {
            sheet.add(getString(R.string.shield_accept), () -> {
                Watch.accept(this);
                showWatch();
            });
        }
        sheet.add(getString(R.string.shield_close), null);
        sheet.wide(420).show();
    }

    /**
     * Fire OS answers the generic settings action with a stub that reopens Amazon's home, which
     * Guard then replaces with ours. The TV settings entry point opens the real settings screen.
     */
    private void openSettings() {
        Intent tvSettings = new Intent(Intent.ACTION_MAIN)
                .addCategory("android.intent.category.LEANBACK_SETTINGS");
        boolean found = tvSettings.resolveActivity(getPackageManager()) != null;
        launch(found ? tvSettings : new Intent(Settings.ACTION_SETTINGS), null);
    }

    /**
     * On Fire OS 8, and on a Fire TV Cube on Fire OS 7, the Appstore's launcher entry opens
     * Amazon's home with its apps grid, which Guard then replaces with ours, so the tile seemed
     * to do nothing (#133). Its store screen is opened instead; where the entry works, it shows
     * that same screen.
     */
    private Intent appIntent(Item it) {
        if (APPSTORE.equals(it.id)) {
            Intent store = new Intent(Intent.ACTION_MAIN)
                    .setClassName(APPSTORE, APPSTORE + ".ade.ADEHomeActivity");
            if (store.resolveActivity(getPackageManager()) != null) return store;
        }
        return new Intent(it.intent);
    }

    private void open(Tile t) {
        if (Catalog.isApp(t.kind)) {
            launch(appIntent(t.item), t.item.id);
            return;
        }
        Intent own = Input.intent(this, cfg, t.item, Catalog.label(cfg, t.item));
        // The built-in screen goes on top of this one in the same task, so BACK returns here. On
        // HOME, Guard's singleTask relaunch clears it. NEW_TASK | RESET_TASK_IF_NEEDED on an
        // activity of the task that is already in front only brings that task forward and starts
        // nothing (ActivityStarter.complyActivityFlags), so it is started plainly.
        if (own != null) startActivity(own);
        else launch(new Intent(t.item.intent), null);
    }

    private void launch(Intent i, String pkg) {
        boolean stock = Stock.is(this, pkg);
        if (stock) Guard.pause(this);
        try {
            // No transition: on a warm start of an app with a trampoline activity, such as
            // Prime Video, the animation showed home again between the two (#169).
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
                    ActivityOptions.makeCustomAnimation(this, 0, 0).toBundle());
            if (pkg != null) Recent.opened(this, pkg);
        } catch (ActivityNotFoundException | SecurityException e) {
            if (stock) Guard.unpause(this);
            Toast.makeText(this, R.string.could_not_open, Toast.LENGTH_SHORT).show();
        }
    }

    private void menu(Tile t) {
        if (locked()) return;
        if (Catalog.ALL_APPS.equals(t.kind)) {
            boolean pinned = Catalog.shown(cfg, Catalog.APPS, t.item);
            new Sheet(this, Catalog.label(cfg, t.item), null)
                    .addAll(new String[] {getString(pinned ? R.string.tile_unpin : R.string.tile_pin),
                            getString(R.string.tile_rename), getString(R.string.tile_app_info)}, which -> {
                        if (which == 0) {
                            Catalog.setShown(cfg, Catalog.APPS, t.item, !pinned);
                            render(apps);
                            render(allApps);
                        } else if (which == 1) {
                            rename(t);
                        } else {
                            appInfo(t);
                        }
                    })
                    .show();
            return;
        }
        boolean app = Catalog.APPS.equals(t.kind);
        boolean pinning = app && "on".equals(cfg.get(Config.ALL_APPS));
        // Icon picks from the chosen pack, so it is only offered while that pack is installed.
        boolean icon = app && iconPacks.containsKey(cfg.get(IconPack.KEY, IconPack.OFF));
        List<Integer> menu = new ArrayList<>();
        menu.add(R.string.tile_move);
        menu.add(R.string.tile_rename);
        if (icon) menu.add(R.string.tile_icon);
        menu.add(pinning ? R.string.tile_unpin : R.string.tile_hide);
        if (app) menu.add(R.string.tile_app_info);
        String[] actions = new String[menu.size()];
        for (int i = 0; i < actions.length; i++) actions[i] = getString(menu.get(i));
        new Sheet(this, Catalog.label(cfg, t.item), null)
                .addAll(actions, which -> {
                    switch (menu.get(which)) {
                        case R.string.tile_move:
                            if (t.getParent() == null) break;
                            if (app && recentFor(t.kind) != null) {
                                Toast.makeText(this, R.string.move_needs_order, Toast.LENGTH_LONG).show();
                                break;
                            }
                            moving = t;
                            t.setMoving(true);
                            break;
                        case R.string.tile_rename:
                            rename(t);
                            break;
                        case R.string.tile_icon:
                            startActivity(new Intent(this, IconPicker.class)
                                    .putExtra(IconPicker.APP, t.item.id)
                                    .putExtra(IconPicker.LABEL, Catalog.label(cfg, t.item).toString()));
                            break;
                        case R.string.tile_hide:
                        case R.string.tile_unpin:
                            Catalog.setShown(cfg, t.kind, t.item, false);
                            render(app ? apps : inputs);
                            Toast.makeText(this, pinning ? R.string.unpinned_toast : R.string.hidden_toast,
                                    Toast.LENGTH_SHORT).show();
                            break;
                        default:
                            appInfo(t);
                    }
                })
                .show();
    }

    private void appInfo(Tile t) {
        launch(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", t.item.id, null)), null);
    }

    /** A sheet of glass with the name to edit, then Save, Original name and Cancel. */
    private void rename(Tile t) {
        String key = "name." + t.item.id;
        Sheet sheet = new Sheet(this, getString(R.string.rename_title), null).wide(420);
        EditText field = sheet.field(Catalog.label(cfg, t.item));
        sheet.add(getString(R.string.save), () -> {
            String name = field.getText().toString().trim();
            cfg.set(key, name.isEmpty() || name.equals(t.item.label.toString()) ? null : name);
            apply();
        }).add(getString(R.string.original), () -> {
            cfg.set(key, null);
            apply();
        }).add(getString(R.string.cancel), null).show();
    }

    private void shift(int by) {
        ViewGroup strip = (ViewGroup) moving.getParent();
        int from = strip.indexOfChild(moving), to = from + by;
        if (to < 0 || to >= strip.getChildCount()) return;
        ViewGroup.LayoutParams lp = moving.getLayoutParams();
        strip.removeViewAt(from);
        strip.addView(moving, to, lp);
        moving.requestFocus();
    }

    private void stopMoving() {
        Tile t = moving;
        moving = null;
        t.setMoving(false);
        ViewGroup strip = (ViewGroup) t.getParent();
        if (strip == null) return;
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < strip.getChildCount(); i++) ids.add(((Tile) strip.getChildAt(i)).item.id);
        Catalog.saveOrder(cfg, t.kind, ids);
        applied = cfg.version();
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }
}
