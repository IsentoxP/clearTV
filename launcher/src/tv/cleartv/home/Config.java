package tv.cleartv.home;

import android.content.Context;
import android.graphics.Color;
import android.text.TextUtils;
import android.util.Log;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * All settings live in one plain {@code key=value} file in the app's external files dir,
 * so {@code adb pull}/{@code adb push} is the whole export/import story and a hand edit is
 * picked up on the next return to the home screen. Where adb cannot reach that folder
 * (Fire OS 8), the same file can be pushed into the app's media folder instead.
 */
final class Config {
    static final String FILE = "home.conf";
    /** Options › Export settings writes this copy into the media folder, for adb pull. */
    static final String EXPORT = "home-export.conf";
    /**
     * Input to open right after the TV wakes: an input id, or "home" / unset to stay on Home.
     */
    static final String WAKE_INPUT = "wake_input";
    /**
     * How long on home with no key pressed before switching to {@link #WAKE_INPUT}, in minutes.
     * "off", unset or 0 disables the idle switch.
     */
    static final String IDLE_INPUT = "idle_input";
    /**
     * Stops {@code idle_input}: "off", or until an epoch time in ms. Unset or "0" lets it run.
     */
    static final String IDLE_PAUSE = "idle_pause";

    static final class Choice {
        final String key, title;
        final String[] values, names;
        final String fallback;

        Choice(String key, String title, String fallback, String[] values, String[] names) {
            this.key = key;
            this.title = title;
            this.fallback = fallback;
            this.values = values;
            this.names = names;
        }

        String name(String value) {
            int i = Arrays.asList(values).indexOf(value);
            return i < 0 ? value : names[i];
        }
    }

    static final Choice ACCENT = new Choice("accent", "Accent color", "white",
            new String[] {"white", "blue", "cyan", "green", "amber", "red", "pink", "violet", "daily", "match"},
            new String[] {"White", "Blue", "Cyan", "Green", "Amber", "Red", "Pink", "Violet", "Changing", "Matching the background"});
    static final Choice TILES = new Choice("tiles", "Tile size", "medium",
            new String[] {"small", "medium", "large"},
            new String[] {"Small", "Medium", "Large"});
    static final Choice LAYOUT = new Choice("layout", "Layout", "rows",
            new String[] {"rows", "grid"},
            new String[] {"Rows", "Grid"});
    /**
     * Where the rows sit. Bottom leaves the clock, Options and Settings at the top and moves the
     * rows down to the bottom edge, so the middle of the screen shows the wallpaper.
     */
    static final Choice POSITION = new Choice("position", "Home position", "bottom",
            new String[] {"top", "bottom"},
            new String[] {"Top", "Bottom"});
    static final Choice ORDER = new Choice("order", "App order", "custom",
            new String[] {"custom", "recent"},
            new String[] {"Your order", "Recently used"});
    static final Choice ALL_APPS = new Choice("all_apps", "All apps section", "off",
            new String[] {"off", "on"},
            new String[] {"Hidden", "Shown"});
    /** The user's folders ({@link Catalog#groups}): a tile that opens, or a row of their own under the apps. */
    static final Choice FOLDERS = new Choice("folders", "Show folders as", "tile",
            new String[] {"tile", "row"}, new String[] {"Tile", "Own row"});
    /** The card with what plays in the background (NowPlaying); needs notification access. */
    static final Choice PLAYING = new Choice("now_playing", "Now playing card", "on",
            new String[] {"on", "off"}, new String[] {"Shown", "Hidden"});
    static final Choice LABELS = new Choice("labels", "App names", "focus",
            new String[] {"focus", "always", "never"},
            new String[] {"On focus", "Always", "Never"});
    static final Choice CLOCK = new Choice("clock", "Clock", "auto",
            new String[] {"auto", "24h", "12h"},
            new String[] {"System", "24-hour", "12-hour"});
    /** Free memory under the date, for TVs that are short of it. Shows only; frees nothing. */
    static final Choice MEMORY = new Choice("memory", "Memory meter", "off",
            new String[] {"off", "on"},
            new String[] {"Hidden", "Shown"});
    /** The weather under the clock, from Open-Meteo, once a place is set in home.conf (see Weather). */
    static final Choice WEATHER = new Choice("weather", "Weather", "on",
            new String[] {"on", "off"},
            new String[] {"Shown", "Hidden"});
    /** System: Fahrenheit where the TV's region uses it (Weather.fahrenheit). */
    static final Choice WEATHER_UNIT = new Choice("weather_unit", "Temperature", "auto",
            new String[] {"auto", "c", "f"},
            new String[] {"System", "Celsius (°C)", "Fahrenheit (°F)"});
    /** Minutes on the home screen with no key before only clock, date and weather stay (Saver). */
    static final Choice SAVER = new Choice("screensaver", "Screensaver", "off",
            new String[] {"off", "3", "5", "10"},
            new String[] {"Off", "3 min", "5 min", "10 min"});
    /** Black: every pixel but the text is off, for OLED panels; the home screen behind it rests. */
    static final Choice SAVER_LOOK = new Choice("saver_look", "Screensaver background", "picture",
            new String[] {"picture", "black"}, new String[] {"Home background", "Black (OLED)"});
    /** The screensaver's text moves a little with every minute (Saver.drift), against burn-in. */
    static final Choice SAVER_SHIFT = new Choice("saver_shift", "Screensaver burn-in protection", "off",
            new String[] {"off", "on"}, new String[] {"Off", "On"});
    static final Choice INPUTS = new Choice("inputs", "Inputs row", "on",
            new String[] {"on", "off"},
            new String[] {"Shown", "Hidden"});
    static final Choice SWITCH = new Choice("switch", "Open inputs with", "auto",
            new String[] {"auto", "tv", "home"},
            new String[] {"Automatic", "The TV's app", "clearTV home"});
    /** While an input shows, the remote's keys go to the player on the computer behind it. */
    static final Choice PC_REMOTE = new Choice("pc_remote", "Remote controls the PC", "off",
            new String[] {"off", "on"}, new String[] {"Off", "On"});
    /**
     * The key {@link PcRemote} and pc/cleartv-remote.ps1 share, 64 hex digits. A settings file can
     * bring it (empty removes it), but it is kept in {@link #keyFile()}, never with the settings.
     */
    static final String PC_KEY = "pc_key";
    static final Choice BACKGROUND = new Choice("background", "Background", "scene",
            new String[] {"scene", "black", "image", "adaptive", "adaptive-tint", "video"},
            new String[] {"Built-in picture", "Black (OLED)", "Image file", "Adaptive solid", "Adaptive wallpaper tint", "Video file"});
    /** The pictures that come with the app, painted by {@link Scenes}; auto follows the clock, daily the date. */
    static final Choice SCENE = new Choice("scene", "Picture", "horizont",
            new String[] {"horizont", "morgenrot", "wellen", "papier", "faecher", "schleife", "prisma", "kapseln", "eklipse", "ringe", "polarlicht", "berge", "duene", "auto", "daily"},
            new String[] {"Horizon", "Dawn", "Waves", "Paper", "Fan", "Ribbon", "Prism", "Capsules", "Eclipse", "Rings", "Northern lights", "Misty mountains", "Dune", "By time of day", "A new one daily"});
    /** Simple: plain translucent panes, for a TV where the bending costs too much. */
    static final Choice GLASS = new Choice("glass", "Glass effect", "full",
            new String[] {"full", "simple"}, new String[] {"Full", "Simple"});
    /** Calm: the background a little darker and less saturated, so the glass stays the loudest thing. */
    static final Choice TONE = new Choice("tone", "Colors", "calm",
            new String[] {"calm", "vivid"}, new String[] {"Calm", "Vivid"});
    static final Choice DIM = new Choice("dim", "Image dim", "0",
            new String[] {"0", "20", "40", "60", "80"},
            new String[] {"0%", "20%", "40%", "60%", "80%"});

    static final Choice ROTATE = new Choice("rotate", "Wallpaper rotation", "off",
            new String[] {"off", "visit", "hourly", "daily", "daytime"},
            new String[] {"Off", "Every return home", "Every hour", "Every day", "By time of day"});

    /**
     * For a TV children use: hides Options and Settings and turns off the tile menu, so the home
     * screen only opens apps and inputs. Holding Menu for {@link Home#UNLOCK_MS} opens Options.
     */
    static final Choice LOCK = new Choice("lock", "Child lock", "off",
            new String[] {"off", "on"},
            new String[] {"Off", "On"});

    static final Choice TILE_STYLE = new Choice("tile_style", "App tile style", "original",
            new String[] {"original", "afterglow"}, new String[] {"Original", "Afterglow"});
    /** Options and Settings in the corner: text chips, or icon buttons whose name shows on focus. */
    static final Choice CHIPS = new Choice("chips", "Chip style", "icons",
            new String[] {"text", "icons"}, new String[] {"Text", "Icons"});
    /** The banner of hand-picked titles from {@link Library}; hidden anyway while it has none. */
    static final Choice LIBRARY = new Choice("library", "Library banner", "on",
            new String[] {"on", "off"}, new String[] {"Shown", "Hidden"});
    /** The Art button next to Options: paintings from art/ in the media folder, see ArtView. */
    static final Choice ART = new Choice("art", "Art mode", "off",
            new String[] {"off", "on"}, new String[] {"Off", "On"});
    /** Accent colour: every app tile is its logo in white on a card in the accent colour (Logo). */
    static final Choice LOGOS = new Choice("logos", "App logos", "original",
            new String[] {"original", "accent"}, new String[] {"Original", "Accent color"});
    /** Evening: from about 22:00 to 06:00 the whole screen a little darker and warmer (Home.evening). */
    static final Choice EVENING = new Choice("evening", "Evening mode", "on",
            new String[] {"on", "off"}, new String[] {"On", "Off"});
    /** Where the large clock stands. The docks follow it to the left edge. */
    static final Choice PLACE = new Choice("clock_place", "Clock position", "low",
            new String[] {"low", "corner", "center"}, new String[] {"Above the apps", "Top left", "Center"});
    /** "Good morning" / "Good afternoon" / "Good evening" above the clock. */
    static final Choice GREETING = new Choice("greeting", "Greeting", "on",
            new String[] {"on", "off"}, new String[] {"Shown", "Hidden"});

    /** The app in another language than the TV; {@link Ui#speak} applies it. */
    static final Choice LANGUAGE = new Choice("language", "Language", "auto",
            new String[] {"auto", "en", "de"}, new String[] {"System", "English", "Deutsch"});

    /** Folder of wallpapers, next to home.conf, that Background › Image file rotates through. */
    static final String WALLPAPERS = "wallpapers";
    /** Folder and list of {@link Library}, next to home.conf like the wallpapers. */
    static final String LIBRARY_DIR = "library", LIBRARY_FILE = "library.conf";
    private static final String OFFSET = "wallpaper.offset";

    private static final int[] ACCENTS = {
        0xFFFFFFFF, 0xFF3D8BFF, 0xFF2BC4E8, 0xFF34C759, 0xFFFFB340, 0xFFFF5147, 0xFFFF5C9D, 0xFFA07CFF,
    };
    /**
     * Accent "Changing": one of these muted colours a day, never neon. The day turns at 04:00,
     * so the colour does not change in the middle of an evening. The step (5) shares no factor
     * with the count (6), so every colour comes round; the sage green was left out (too green).
     */
    static final int[] DAILY = {
        0xFF8197B0, 0xFFC2A983, 0xFFB98C7E, 0xFFA391AE, 0xFF7FA3A6, 0xFFB0A68C,
    };

    /** The accent of the background photo in use, "#rrggbb"; kept for the next start. */
    private static final String PHOTO = "wallpaper.accent";
    private final Map<String, Integer> photos = new LinkedHashMap<>();
    /** The photo in use; empty: none; null: not looked up yet, so {@link #PHOTO} counts. */
    private String photo;

    /** Accent "Matching the background" on a built-in picture. */
    static int sceneAccent(String scene) {
        switch (sceneNow(scene)) {
            case "morgenrot": return 0xFFC99684;
            case "eklipse": return 0xFFA9A6BE;
            case "ringe": return 0xFFC2AC90;
            case "wellen": return 0xFF7FB4C4;
            case "papier": return 0xFFCB9A94;
            case "faecher": return 0xFF8E9FD8;
            case "schleife": return 0xFF9DB0C6;
            case "prisma": return 0xFF86A5DE;
            case "kapseln": return 0xFFB3AAC6;
            case "duene": return 0xFFC2A07F;
            case "polarlicht": return 0xFF7FB0A0;
            case "berge": return 0xFFA898B4;
            case "horizont": return 0xFF8FA6CC;
            default: return 0;
        }
    }

    private int matching(String scene) {
        int c = 0;
        switch (get(BACKGROUND)) {
            case "image":
            case "adaptive-tint":
                c = photoAccent();
                if (c == 0) c = sceneAccent(scene);
                break;
            case "scene": c = sceneAccent(scene); break;
            default: break;
        }
        return c != 0 ? c : daily(Calendar.getInstance());
    }

    /** Whether choosing this background moves the accent to "Matching": white and own colours stay. */
    private boolean follows(String background, String scene) {
        String v = values.get(ACCENT.key);
        if (v != null && v.startsWith("#") || "white".equals(get(ACCENT))) return false;
        switch (background) {
            case "scene": return sceneAccent(scene) != 0;
            case "image": case "adaptive-tint": return true;
            default: return false;
        }
    }

    /** The user chose another background or picture: the accent goes along instead of clashing. */
    synchronized void followBackground() {
        if (follows(get(BACKGROUND), get(SCENE))) set(ACCENT.key, "match");
    }

    /** The accent there would be with this built-in picture chosen, for its preview. */
    synchronized int accentWith(String scene) {
        if ("scene".equals(get(BACKGROUND)) && scene.equals(get(SCENE))) return accent();
        if (follows("scene", scene)) return sceneAccent(scene);
        return "match".equals(get(ACCENT)) ? daily(Calendar.getInstance()) : accent();
    }

    /** {@link Walls} shows this photo now, null for none. */
    synchronized void photo(String name) {
        photo = name == null ? "" : name;
    }

    /** The photo's colour, the last one known until a new photo has been read; 0 without one. */
    private int photoAccent() {
        if ("".equals(photo)) return 0;
        Integer known = photo == null ? null : photos.get(photo);
        if (known != null) return known;
        try {
            String hex = values.get(PHOTO);
            return hex == null ? 0 : Color.parseColor(hex);
        } catch (IllegalArgumentException e) {
            return 0;
        }
    }

    synchronized boolean photoKnown(String name) {
        return photos.containsKey(name);
    }

    /** No new version(): the settings are the same, only the colour they lead to is known now. */
    synchronized void photoAccent(String name, int color) {
        photos.put(name, color);
        if (!name.equals(photo)) return;
        String hex = String.format(Locale.ROOT, "#%06x", color & 0xFFFFFF);
        if (hex.equals(values.get(PHOTO))) return;
        values.put(PHOTO, hex);
        save();
    }

    /** Counts days that turn at 04:00. */
    private static int day(Calendar now) {
        Calendar c = (Calendar) now.clone();
        c.add(Calendar.HOUR_OF_DAY, -4);
        return c.get(Calendar.YEAR) * 366 + c.get(Calendar.DAY_OF_YEAR);
    }

    static int daily(Calendar now) {
        int day = day(now);
        return DAILY[(day * 5 % DAILY.length + DAILY.length) % DAILY.length];
    }

    private static final int[] BACKGROUNDS = {0xFF000000, 0xFF000000, 0xFF000000, 0xFF141518, 0xFF141518, 0xFF000000};

    private static Config instance;

    private final Context app;
    private final Object exportLock = new Object();
    private File dir;
    private boolean externalDir;
    private File file;
    /** The app's media folder, /sdcard/Android/media/tv.cleartv.home: adb can write there. */
    private File shared;
    private File sharedFile;
    /** What was last applied from the media folder, so the same push is not applied twice. */
    private File appliedFile;
    private final Map<String, String> values = new LinkedHashMap<>();
    private long signature = Long.MIN_VALUE;
    private int version;
    private String pcKey;
    private volatile long visits;

    private static File firstMedia(Context c) {
        File[] media = c.getExternalMediaDirs();
        return (media != null && media.length > 0 && media[0] != null) ? media[0] : null;
    }

    static synchronized Config get(Context c) {
        Context app = c.getApplicationContext();
        if (instance == null) {
            instance = new Config(app);
        } else {
            instance.ensureStorage();
        }
        return instance;
    }

    private Config(Context c) {
        app = c;
        initStorage();
        Map<String, String> kept = keyFile().isFile() ? parse(keyFile()) : null;
        if (kept != null) pcKey = kept.get(PC_KEY);
        refresh();
    }

    private void initStorage() {
        File external = app.getExternalFilesDir(null);
        externalDir = external != null;
        dir = externalDir ? external : app.getFilesDir();
        file = new File(dir, FILE);
        // Fire OS 8 (Android 11) hides /sdcard/Android/data/<pkg> from adb, so nothing can be
        // pushed into the app's own folder. The app's media folder is still writable by adb,
        // so it is used as a second source: wallpapers are read from it, and a settings file
        // pushed there is merged in once.
        shared = firstMedia(app);
        sharedFile = shared == null ? null : new File(shared, FILE);
        appliedFile = new File(dir, FILE + ".applied");
    }

    /** Picks up external/media storage if it mounted after startup, without stranding holders. */
    private synchronized void ensureStorage() {
        boolean changed = false;
        if (!externalDir) {
            File external = app.getExternalFilesDir(null);
            if (external != null) {
                externalDir = true;
                dir = external;
                file = new File(dir, FILE);
                appliedFile = new File(dir, FILE + ".applied");
                changed = true;
            }
        }
        if (shared == null) {
            File m = firstMedia(app);
            if (m != null) {
                shared = m;
                sharedFile = new File(shared, FILE);
                changed = true;
            }
        }
        if (changed) signature = Long.MIN_VALUE;
    }

    synchronized File dir() {
        return dir;
    }

    /** Changes every time a setting changes, from the UI or from the file on disk. */
    synchronized int version() {
        return version;
    }

    synchronized void refresh() {
        ensureStorage();
        long sig = signature();
        if (sig == signature) return;
        Map<String, String> loaded = null;
        if (file.isFile()) {
            loaded = parse(file);
            if (loaded == null) {
                // Transient read error: keep prior values in memory instead of wiping home.conf.
                signature = Long.MIN_VALUE;
                return;
            }
        }
        signature = sig;
        values.clear();
        if (loaded != null) values.putAll(loaded);
        // Written into the settings by hand: moved out, and only then taken off the file.
        String key = values.remove(PC_KEY);
        if (key != null) {
            if (!takeKey(key)) {
                signature = Long.MIN_VALUE;
                version++;
                return;
            }
            save();
        }
        mergeShared();
        version++;
    }

    /** Both files count: a settings file pushed into the media folder has to be noticed too. */
    private long signature() {
        long sig = file.lastModified() * 31 + file.length();
        if (sharedFile != null) sig = sig * 31 + hash(sharedFile);
        return sig;
    }

    /** Content hash, so a push is noticed even when it carries an old timestamp. */
    private static long hash(File f) {
        if (!f.isFile()) return 0;
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return Arrays.hashCode(out.toByteArray());
        } catch (IOException e) {
            return 0;
        }
    }

    /**
     * Takes the settings from a file pushed into the media folder, the one folder adb can still
     * write on Fire OS 8. The push is applied once: what was applied is remembered, so the same
     * file is not applied again and a later change on the TV is not overwritten by it.
     */
    private void mergeShared() {
        if (sharedFile == null || !sharedFile.isFile()) return;
        Map<String, String> incoming = parse(sharedFile);
        if (incoming == null) {
            signature = Long.MIN_VALUE;
            return;
        }
        String key = incoming.remove(PC_KEY);
        if (key != null && !takeKey(key)) {
            signature = Long.MIN_VALUE;
            return;
        }
        if (!incoming.isEmpty() && !apply(incoming)) {
            signature = Long.MIN_VALUE;
            return;
        }
        if (key != null) {
            // Other apps can read this folder: a file with the key does not stay.
            if (!sharedFile.delete()) Log.w("cleartv", "could not delete " + sharedFile);
            if (signature != Long.MIN_VALUE) signature = signature();
        }
    }

    /** False when it could not be saved and has to be tried again. */
    private boolean apply(Map<String, String> incoming) {
        if (appliedFile.isFile()) {
            Map<String, String> applied = parse(appliedFile);
            if (applied == null) return false;
            if (incoming.equals(applied)) return true;
        }
        Map<String, String> merged = new LinkedHashMap<>(values);
        merged.putAll(incoming);
        // The marker goes first and is taken back if the settings cannot be saved, so an import
        // is applied exactly once: a saved import without its marker would be applied again on
        // the next refresh, over whatever was changed in Options since.
        if (!writeSettings(appliedFile, incoming)) return false;
        if (!writeSettings(file, merged)) {
            if (!appliedFile.delete()) Log.w("cleartv", "could not withdraw " + appliedFile);
            return false;
        }
        values.putAll(incoming);
        signature = signature();
        // wallpaper.sh changes the background just as Options does.
        if ((incoming.containsKey(BACKGROUND.key) || incoming.containsKey(SCENE.key))
                && !incoming.containsKey(ACCENT.key)) followBackground();
        return true;
    }

    /** In the app's own storage: on Fire OS 7 other apps can read the folder of the settings. */
    private File keyFile() {
        return new File(app.getFilesDir(), "pc.key");
    }

    /** Null when no computer was set up. */
    synchronized String pcKey() {
        return pcKey;
    }

    /** False when it could not be saved. A key that is none is dropped, the one before stays. */
    private boolean takeKey(String key) {
        if (key.isEmpty()) {
            if (keyFile().exists() && !keyFile().delete()) return false;
            pcKey = null;
            return true;
        }
        if (!key.matches("[0-9a-fA-F]{64}")) {
            Log.w("cleartv", PC_KEY + " is not 64 hex digits");
            return true;
        }
        if (!key.equals(pcKey) && !writeSettings(keyFile(), Collections.singletonMap(PC_KEY, key))) return false;
        pcKey = key;
        return true;
    }

    /** Parses a key=value file, stripping any UTF-8 BOM. Returns null on I/O error. */
    private static Map<String, String> parse(File f) {
        Map<String, String> out = new LinkedHashMap<>();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            boolean first = true;
            for (String line; (line = r.readLine()) != null; ) {
                if (first) {
                    first = false;
                    if (!line.isEmpty() && line.charAt(0) == '\uFEFF') line = line.substring(1);
                }
                line = line.trim();
                int eq = line.indexOf('=');
                if (line.startsWith("#") || eq <= 0) continue;
                out.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
            }
        } catch (IOException e) {
            Log.w("cleartv", "could not read " + f, e);
            return null;
        }
        return out;
    }

    private void save() {
        signature = writeSettings(file, values) ? signature() : Long.MIN_VALUE;
    }

    /**
     * Writes a copy of the settings into the media folder, the one folder adb can read on Fire OS
     * 8. It has its own name so it is never taken for a push: pushing it back as home.conf
     * restores it. Returns the copy, or null when it could not be written.
     */
    File export() {
        File targetDir;
        Map<String, String> snapshot;
        synchronized (this) {
            ensureStorage();
            targetDir = shared;
            snapshot = new LinkedHashMap<>(values);
        }
        if (targetDir == null || (!targetDir.isDirectory() && !targetDir.mkdirs())) return null;
        File copy = new File(targetDir, EXPORT);
        String when = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT).format(new java.util.Date());
        synchronized (exportLock) {
            return writeSettings(copy, snapshot, "# exported " + when + "\n") ? copy : null;
        }
    }

    private static boolean writeSettings(File target, Map<String, String> settings) {
        return writeSettings(target, settings, "");
    }

    private static String singleLine(String s) {
        return s.replace('\r', ' ').replace('\n', ' ').trim();
    }

    private static boolean writeSettings(File target, Map<String, String> settings, String note) {
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            Log.w("cleartv", "could not create " + parent);
            return false;
        }
        File tmp = new File(parent, target.getName() + ".tmp");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            w.write("# clearTV home. Edit on the TV (Options) or here; unknown keys are kept.\n");
            w.write(note);
            for (Map.Entry<String, String> e : settings.entrySet()) {
                w.write(singleLine(e.getKey()) + "=" + singleLine(e.getValue()) + "\n");
            }
        } catch (IOException e) {
            Log.w("cleartv", "could not write " + tmp, e);
            tmp.delete();
            return false;
        }
        if (tmp.renameTo(target)) return true;
        tmp.delete();
        Log.w("cleartv", "could not replace " + target);
        return false;
    }

    synchronized String get(String key, String fallback) {
        String v = values.get(key);
        return v == null || v.isEmpty() ? fallback : v;
    }

    synchronized String get(Choice c) {
        String v = values.get(c.key);
        return v != null && Arrays.asList(c.values).contains(v) ? v : c.fallback;
    }

    synchronized void set(String key, String value) {
        String clean = value == null ? null : singleLine(value);
        if (clean == null || clean.isEmpty()) values.remove(key);
        else values.put(key, clean);
        version++;
        save();
    }

    List<String> list(String key) {
        List<String> out = new ArrayList<>();
        for (String s : get(key, "").split(",")) {
            if (!s.trim().isEmpty()) out.add(s.trim());
        }
        return out;
    }

    void setList(String key, List<String> items) {
        set(key, TextUtils.join(",", items));
    }

    /** Every key=value with this prefix in one string, to notice when any of them changes. */
    synchronized String joined(String prefix) {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, String> e : values.entrySet()) {
            if (e.getKey().startsWith(prefix)) out.append(e.getKey()).append('=').append(e.getValue()).append('\n');
        }
        return out.toString();
    }

    synchronized void removePrefix(String... prefixes) {
        for (Iterator<String> it = values.keySet().iterator(); it.hasNext(); ) {
            String k = it.next();
            for (String p : prefixes) {
                if (k.startsWith(p)) {
                    it.remove();
                    break;
                }
            }
        }
        version++;
        save();
    }

    /** Options › Glass › Full: the panes show the background bent and frosted. */
    boolean glassy() {
        return "full".equals(get(GLASS));
    }

    synchronized int accent() {
        String v = values.get(ACCENT.key);
        if (v != null && v.startsWith("#")) {
            try {
                return Color.parseColor(v) | 0xFF000000;
            } catch (IllegalArgumentException ignored) {
                // falls through to the named palette
            }
        }
        String name = get(ACCENT);
        if ("daily".equals(name)) return daily(Calendar.getInstance());
        if ("match".equals(name)) return matching(get(SCENE));
        return ACCENTS[Arrays.asList(ACCENT.values).indexOf(name)];
    }

    int background() {
        return BACKGROUNDS[Arrays.asList(BACKGROUND.values).indexOf(get(BACKGROUND))];
    }

    /** The built-in picture to show now. */
    String scene() {
        return sceneNow(get(SCENE));
    }

    /** "A new one daily": these in turn, seven apart. */
    private static final String[] SCENE_DAYS = {"horizont", "papier", "wellen", "ringe", "faecher",
        "morgenrot", "polarlicht", "schleife", "duene", "prisma", "eklipse", "berge", "kapseln"};

    /** {@code s}, or for "auto" the picture of this time of day, for "daily" the one of this day. */
    static String sceneNow(String s) {
        if ("daily".equals(s)) return SCENE_DAYS[day(Calendar.getInstance()) * 7 % SCENE_DAYS.length];
        if (!"auto".equals(s)) return s;
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        return h >= 6 && h < 11 ? "morgenrot" : h >= 11 && h < 17 ? "papier"
                : h >= 17 && h < 21 ? "wellen" : "horizont";
    }

    /** True when visited() in onResume() will advance the chosen wallpaper. */
    boolean rotatesOnVisit() {
        String bg = get(BACKGROUND);
        if (!"image".equals(bg) && !"adaptive-tint".equals(bg)) return false;
        String rot = get(ROTATE);
        if ("visit".equals(rot)) return true;
        if ("daytime".equals(rot)) {
            List<File> pool = wallpapers();
            return !pool.isEmpty() && forPeriod(pool, period()) != null;
        }
        return false;
    }

    /** Counts returns to the home screen, for the "visit" rotation. */
    void visited() {
        visits++;
    }

    /** Steps the rotation forward by one, so the next wallpaper shows now. */
    void nextWallpaper() {
        set(OFFSET, String.valueOf(offset() + 1));
    }

    private int offset() {
        try {
            return Integer.parseInt(get(OFFSET, "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** 0 morning (6-13 h), 1 afternoon (13-20 h), 2 night. */
    static int period() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        return h >= 6 && h < 13 ? 0 : h >= 13 && h < 20 ? 1 : 2;
    }

    private static final String[][] PERIOD_WORDS = {
        {"morning", "day"},
        {"afternoon", "evening"},
        {"night", "midnight"},
    };

    /**
     * Files whose name carries a word for {@code period}; empty when others are tagged but not
     * this one, null when no file is tagged at all (then the period just indexes the pool).
     */
    private static List<File> forPeriod(List<File> pool, int period) {
        List<File> fit = new ArrayList<>();
        boolean tagged = false;
        for (File f : pool) {
            // Whole words only, so "sunday.jpg" or "holiday.jpg" is not a morning picture.
            List<String> words = Arrays.asList(f.getName().toLowerCase(Locale.ROOT).split("[^a-z]+"));
            for (int p = 0; p < PERIOD_WORDS.length; p++) {
                for (String w : PERIOD_WORDS[p]) {
                    if (words.contains(w)) {
                        tagged = true;
                        if (p == period && !fit.contains(f)) fit.add(f);
                    }
                }
            }
        }
        return tagged ? fit : null;
    }

    /** Background › Video file: background.mp4 next to home.conf, the app's folder first. */
    static final String VIDEO = "background.mp4";

    synchronized File video() {
        File own = new File(dir, VIDEO);
        if (own.isFile()) return own;
        File media = shared == null ? null : new File(shared, VIDEO);
        return media != null && media.isFile() ? media : null;
    }

    List<File> wallpapers() {
        File ownDir, mediaDir;
        synchronized (this) {
            ownDir = dir;
            mediaDir = shared;
        }
        List<File> out = new ArrayList<>();
        addPictures(new File(ownDir, WALLPAPERS), out);
        if (mediaDir != null) addPictures(new File(mediaDir, WALLPAPERS), out);
        Collections.sort(out, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                int byName = a.getName().compareToIgnoreCase(b.getName());
                return byName != 0 ? byName : a.getPath().compareTo(b.getPath());
            }
        });
        return out;
    }

    /** The library folder that holds a library.conf: the app's own first, then the media one. */
    synchronized File libraryDir() {
        File own = new File(dir, LIBRARY_DIR);
        if (new File(own, LIBRARY_FILE).isFile()) return own;
        if (shared != null) {
            File media = new File(shared, LIBRARY_DIR);
            if (new File(media, LIBRARY_FILE).isFile()) return media;
        }
        return null;
    }

    private static void addPictures(File folder, List<File> out) {
        File[] files = folder.listFiles();
        if (files == null) return;
        for (File f : files) {
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (f.isFile() && (n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png")
                    || n.endsWith(".webp"))) {
                out.add(f);
            }
        }
    }

    File wallpaper() {
        List<File> pool = wallpapers();
        if (!pool.isEmpty()) {
            long now = System.currentTimeMillis();
            long step;
            String mode = get(ROTATE);
            if ("daytime".equals(mode)) {
                int period = period();
                List<File> fit = forPeriod(pool, period);
                if (fit == null) {
                    // Keep Options › Next wallpaper working here too.
                    int n = pool.size();
                    return pool.get(((period + offset()) % n + n) % n);
                }
                if (!fit.isEmpty()) pool = fit;
                mode = "visit";
            }
            switch (mode) {
                case "visit": step = visits; break;
                case "hourly": step = now / 3_600_000L; break;
                case "daily": step = (now + TimeZone.getDefault().getOffset(now)) / 86_400_000L; break;
                default: step = 0;
            }
            int n = pool.size();
            return pool.get((int) (((step + offset()) % n + n) % n));
        }
        File ownDir, mediaDir;
        synchronized (this) {
            ownDir = dir;
            mediaDir = shared;
        }
        for (String name : new String[] {"wallpaper.jpg", "wallpaper.jpeg", "wallpaper.png", "wallpaper.webp"}) {
            File f = new File(ownDir, name);
            if (f.isFile()) return f;
            if (mediaDir != null) {
                File s = new File(mediaDir, name);
                if (s.isFile()) return s;
            }
        }
        return null;
    }
}
