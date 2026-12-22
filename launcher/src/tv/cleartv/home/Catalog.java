package tv.cleartv.home;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Where tiles come from, and which of them the user wants on the home screen. */
final class Catalog {
    static final String APPS = "apps", ALL_APPS = "allapps", INPUTS = "inputs";
    static final String LIVE_TV = "com.amazon.tv.livetv";
    private static final String CHANNEL = "vnd.android.cursor.item/channel";

    private Catalog() {}

    static boolean isApp(String kind) {
        return APPS.equals(kind) || ALL_APPS.equals(kind) || isGroup(kind);
    }

    /** A folder is called "group.1" and so on: the kind of its row and the id of its tile. */
    static boolean isGroup(String kind) {
        return kind.startsWith("group.");
    }

    /** The folders, in the order they were made. */
    static List<String> groups(Config cfg) {
        List<String> out = new ArrayList<>();
        for (String g : cfg.list("groups")) if (isGroup(g)) out.add(g);
        return out;
    }

    static String groupName(Config cfg, String group) {
        return cfg.get("name." + group, "Folder");
    }

    /** A new, empty folder. The caller puts an app in it. */
    static String addGroup(Config cfg, String name) {
        List<String> all = groups(cfg);
        int n = 1;
        while (all.contains("group." + n)) n++;
        String group = "group." + n;
        all.add(group);
        cfg.setList("groups", all);
        cfg.set("name." + group, name);
        return group;
    }

    /** Moves an app into {@code group}, out of the one it was in; null: back among the apps. */
    static void setGroup(Config cfg, Item it, String group) {
        for (String g : groups(cfg)) {
            List<String> in = cfg.list(g + ".order");
            boolean had = in.remove(it.id);
            if (g.equals(group)) in.add(it.id);
            else if (!had) continue;
            if (in.isEmpty()) removeGroup(cfg, g);
            else cfg.setList(g + ".order", in);
        }
    }

    /** The folder goes, its apps are back in the apps row. */
    static void removeGroup(Config cfg, String group) {
        List<String> all = groups(cfg);
        all.remove(group);
        cfg.setList("groups", all);
        cfg.set(group + ".order", null);
        cfg.set("name." + group, null);
    }

    /** Every launchable app, TV apps first; drawables are left for {@link #art}. */
    static List<Item> apps(Context c) {
        PackageManager pm = c.getPackageManager();
        Map<String, Item> found = new LinkedHashMap<>();
        collect(pm, found, Intent.CATEGORY_LEANBACK_LAUNCHER, true, c.getPackageName());
        collect(pm, found, Intent.CATEGORY_LAUNCHER, false, c.getPackageName());
        List<Item> out = new ArrayList<>(found.values());
        Collator collator = Collator.getInstance();
        Collections.sort(out, (a, b) -> collator.compare(a.label.toString(), b.label.toString()));
        pruneMonoCache(c, found.keySet());
        return out;
    }

    private static void pruneMonoCache(Context c, java.util.Set<String> active) {
        File cache = c.getCacheDir();
        if (cache == null) return;
        File dir = new File(cache, "mono");
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            String name = f.getName();
            if (name.endsWith(".bin")) {
                String id = name.substring(0, name.length() - 4);
                if (!active.contains(id)) f.delete();
            }
        }
    }

    private static void collect(PackageManager pm, Map<String, Item> found, String category,
            boolean leanback, String self) {
        Intent query = new Intent(Intent.ACTION_MAIN).addCategory(category);
        for (ResolveInfo ri : pm.queryIntentActivities(query, 0)) {
            ActivityInfo ai = ri.activityInfo;
            if (ai.packageName.equals(self) || found.containsKey(ai.packageName)) continue;
            Intent launch = new Intent(Intent.ACTION_MAIN).addCategory(category)
                    .setClassName(ai.packageName, ai.name);
            Item it = new Item(ai.packageName, ri.loadLabel(pm), launch);
            it.info = ai;
            it.leanback = leanback;
            found.put(ai.packageName, it);
        }
    }

    private static final int MONO_CACHE_VER = 3;

    /**
     * Loads a banner, plus an icon for Afterglow or when there is no banner. A {@code replacement}
     * (an icon picked for the app, or the icon pack's match) is used instead of the app's own
     * art: a wide one fills the tile like a banner, any other is drawn as a centered icon.
     * Slow: off the UI thread.
     */
    static void art(Context c, Item it, boolean cornerIcon, Drawable replacement, boolean themed) {
        if (it.info == null) return;
        boolean mono = themed && !cornerIcon;
        if (mono && replacement == null && readMonoCache(c, it)) {
            it.artLoaded = true;
            return;
        }
        boolean wide = replacement != null && isWide(replacement);
        Drawable banner = wide ? replacement : replacement == null ? loadBanner(c, it.info) : null;
        Drawable icon = replacement != null && !wide ? replacement
                : banner == null || cornerIcon ? sharpIcon(c, it.info) : null;
        // Worked out here, once, so the dock draws plain bitmaps (see Logo).
        Resources r = c.getResources();
        Drawable plate = banner == null && icon != null && !cornerIcon ? Logo.plate(r, icon) : null;
        it.plate = plate;
        it.monoSquare = banner == null;
        it.mono = !mono ? null : banner != null ? Logo.monoBanner(banner) : icon != null ? Logo.monoIcon(icon) : null;
        it.banner = banner;
        it.icon = icon;
        it.artLoaded = true;
        if (mono && replacement == null && it.mono != null) {
            if (it.backgroundColor == 0 && (banner != null || icon != null)) {
                it.backgroundColor = FocusColor.from(banner != null ? banner : icon);
            }
            writeMonoCache(c, it);
        }
    }

    private static long apkStamp(ActivityInfo info) {
        if (info == null || info.applicationInfo == null || info.applicationInfo.sourceDir == null) return 0;
        long stamp = new File(info.applicationInfo.sourceDir).lastModified();
        if (stamp == 0) return 0;
        String[] splits = info.applicationInfo.splitSourceDirs;
        if (splits != null) {
            for (String s : splits) {
                if (s != null) stamp = stamp * 31 + new File(s).lastModified();
            }
        }
        return stamp;
    }

    private static int artResKey(ActivityInfo info) {
        int banner = info.banner != 0 ? info.banner
                : (info.applicationInfo != null ? info.applicationInfo.banner : 0);
        int icon = info.getIconResource();
        int nameHash = info.name == null ? 0 : info.name.hashCode();
        return (banner * 31 + icon) * 31 + nameHash;
    }

    private static File monoCacheFile(Context c, String id) {
        File dir = c.getCacheDir();
        if (dir == null) return null;
        return new File(new File(dir, "mono"), id.replace('/', '_') + ".bin");
    }

    private static boolean readMonoCache(Context c, Item it) {
        File f = monoCacheFile(c, it.id);
        if (f == null || !f.isFile()) return false;
        long stamp = apkStamp(it.info);
        if (stamp == 0) return false;
        int resKey = artResKey(it.info);
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f), 32768))) {
            if (in.readInt() != MONO_CACHE_VER) return false;
            if (in.readLong() != stamp) return false;
            if (in.readInt() != resKey) return false;
            int flags = in.readInt();
            int bg = in.readInt();
            int w = in.readInt(), h = in.readInt();
            if (w <= 0 || h <= 0 || w > 512 || h > 512) return false;
            byte[] buf = new byte[w * h];
            in.readFully(buf);
            Bitmap mono = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8);
            mono.copyPixelsFromBuffer(ByteBuffer.wrap(buf));
            it.mono = mono;
            it.monoSquare = (flags & 1) != 0;
            it.backgroundColor = bg;
            it.banner = null;
            it.icon = null;
            it.plate = null;
            return true;
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            return false;
        }
    }

    private static void writeMonoCache(Context c, Item it) {
        File f = monoCacheFile(c, it.id);
        if (f == null) return;
        long stamp = apkStamp(it.info);
        if (stamp == 0) return;
        Bitmap mono = it.mono;
        if (mono == null || mono.getConfig() != Bitmap.Config.ALPHA_8) return;
        File parent = f.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) return;
        File tmp = new File(parent, f.getName() + ".tmp");
        try {
            int w = mono.getWidth(), h = mono.getHeight();
            if (mono.getRowBytes() != w) return;
            byte[] buf = new byte[w * h];
            mono.copyPixelsToBuffer(ByteBuffer.wrap(buf));
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp), 32768))) {
                out.writeInt(MONO_CACHE_VER);
                out.writeLong(stamp);
                out.writeInt(artResKey(it.info));
                out.writeInt(it.monoSquare ? 1 : 0);
                out.writeInt(it.backgroundColor);
                out.writeInt(w);
                out.writeInt(h);
                out.write(buf);
            }
            if (!tmp.renameTo(f)) tmp.delete();
        } catch (IOException | RuntimeException | OutOfMemoryError ignored) {
            tmp.delete();
        }
    }

    /** Power-of-two sample size that keeps both dimensions at or above {@code maxW}x{@code maxH}. */
    static int sampleSize(int w, int h, int maxW, int maxH) {
        int sample = 1;
        while (w / (sample * 2) >= maxW && h / (sample * 2) >= maxH) sample *= 2;
        return sample;
    }

    /**
     * Decodes a raster drawable at no more than tile size and without density upscaling (#246):
     * a 1080p banner in mdpi drawable/ would otherwise upscale to 4K (~33 MB in Java heap).
     * Returns null for XML/vector/9-patch drawables so callers fall back to Android.
     */
    static Drawable decodeRes(Resources r, int id, int maxW, int maxH) {
        if (id == 0) return null;
        TypedValue tv = new TypedValue();
        try {
            r.getValue(id, tv, true);
        } catch (Resources.NotFoundException e) {
            return null;
        }
        CharSequence path = tv.string;
        if (path == null) return null;
        String name = path.toString();
        if (name.endsWith(".xml") || name.endsWith(".9.png")) return null;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        o.inScaled = false;
        try (InputStream in = r.openRawResource(id, tv)) {
            BitmapFactory.decodeStream(in, null, o);
        } catch (IOException | RuntimeException e) {
            return null;
        }
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        o.inJustDecodeBounds = false;
        o.inSampleSize = sampleSize(o.outWidth, o.outHeight, maxW, maxH);
        try (InputStream in = r.openRawResource(id, tv)) {
            Bitmap b = BitmapFactory.decodeStream(in, null, o);
            return b == null ? null : new BitmapDrawable(r, b);
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            return null;
        }
    }

    private static Drawable loadBanner(Context c, ActivityInfo ai) {
        PackageManager pm = c.getPackageManager();
        int res = ai.banner != 0 ? ai.banner : ai.applicationInfo.banner;
        if (res != 0) {
            try {
                Drawable d = decodeRes(pm.getResourcesForApplication(ai.applicationInfo), res, 480, 270);
                if (d != null) return d;
            } catch (PackageManager.NameNotFoundException | RuntimeException | OutOfMemoryError ignored) {
                // fall through to the system's choice
            }
        }
        try {
            return ai.loadBanner(pm);
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;
        }
    }

    private static Drawable cap(Resources r, Drawable d, int max) {
        if (!(d instanceof BitmapDrawable)) return d;
        Bitmap b = ((BitmapDrawable) d).getBitmap();
        if (b == null) return d;
        int w = b.getWidth(), h = b.getHeight();
        if (w <= max && h <= max) return d;
        float s = Math.min(max / (float) w, max / (float) h);
        return new BitmapDrawable(r, Bitmap.createScaledBitmap(b,
                Math.max(1, Math.round(w * s)), Math.max(1, Math.round(h * s)), true));
    }

    /**
     * The app's icon at the highest density it ships rather than the TV's own (xhdpi on a 1080p
     * Fire TV): tiles draw icons larger than a launcher grid would, and the xhdpi bitmap blurs
     * when it is scaled up. Oversized bitmaps are capped to tile-icon size.
     */
    static Drawable sharpIcon(Context c, ActivityInfo ai) {
        int res = ai.getIconResource();
        if (res != 0) {
            try {
                Resources r = c.getPackageManager().getResourcesForApplication(ai.applicationInfo);
                Drawable d = decodeRes(r, res, 256, 256);
                if (d == null) d = r.getDrawableForDensity(res, DisplayMetrics.DENSITY_XXXHIGH, null);
                if (d != null) return cap(r, d, 256);
            } catch (PackageManager.NameNotFoundException | RuntimeException | OutOfMemoryError e) {
                // fall through to the system's choice
            }
        }
        try {
            return cap(c.getResources(), ai.loadIcon(c.getPackageManager()), 256);
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;
        }
    }

    /** TV banners are 16:9; anything clearly wider than tall is drawn across the whole tile. */
    static boolean isWide(Drawable d) {
        int w = d.getIntrinsicWidth(), h = d.getIntrinsicHeight();
        return w > 0 && h > 0 && w * 3 > h * 4;
    }

    /**
     * HDMI, AV and other passthrough inputs; HDMI first in port order, then Live TV when the TV
     * has a tuner. The intent is the TV's own
     * app for the input; {@link Input#intent} decides whether a tile opens that or the built-in
     * screen.
     */
    static List<Item> inputs(Context c, TvInputManager tv) {
        List<Item> out = new ArrayList<>();
        if (tv == null) return out;
        List<TvInputInfo> list;
        try {
            list = tv.getTvInputList();
        } catch (RuntimeException e) {
            return out;
        }
        if (list == null) return out;
        List<Item> other = new ArrayList<>();
        Item live = null;
        for (TvInputInfo in : list) {
            if (live == null && isTuner(in) && !in.isHidden(c)) live = liveTv(c, in.getId());
            if (!in.isPassthroughInput() || in.isHidden(c)) continue;
            CharSequence label = in.loadCustomLabel(c);
            if (TextUtils.isEmpty(label)) label = in.loadLabel(c);
            if (TextUtils.isEmpty(label)) label = in.getId();
            Intent view = new Intent(Intent.ACTION_VIEW,
                    TvContract.buildChannelUriForPassthroughInput(in.getId()));
            Item it = new Item(in.getId(), label, view);
            it.state = tv.getInputState(in.getId());
            (in.getType() == TvInputInfo.TYPE_HDMI ? out : other).add(it);
        }
        Collator collator = Collator.getInstance();
        Collections.sort(out, (a, b) -> collator.compare(a.label.toString(), b.label.toString()));
        Collections.sort(other, (a, b) -> collator.compare(a.label.toString(), b.label.toString()));
        out.addAll(other);
        if (live != null) out.add(live);
        return out;
    }

    /** Apps' own inputs (Prime Video's, VLC's preview) report TYPE_TUNER too; only hardware has /HW. */
    private static boolean isTuner(TvInputInfo in) {
        return in.getType() == TvInputInfo.TYPE_TUNER && in.getId().matches(".*/HW\\d+");
    }

    /**
     * A channel that does not exist opens Live TV's player on the last channel, or its channel scan
     * when there is none, without the permissions its tune and guide actions need (#199).
     */
    private static Item liveTv(Context c, String tunerId) {
        Intent view = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(TvContract.buildChannelUri(Integer.MAX_VALUE), CHANNEL)
                .setPackage(LIVE_TV);
        PackageManager pm = c.getPackageManager();
        ResolveInfo app = pm.resolveActivity(view, 0);
        return app == null ? null : new Item(tunerId, app.loadLabel(pm), view);
    }

    static boolean isLiveTv(Item it) {
        return CHANNEL.equals(it.intent.getType());
    }

    static CharSequence label(Config cfg, Item it) {
        return cfg.get("name." + it.id, it.label.toString());
    }

    static boolean shown(Config cfg, String kind, Item it) {
        if (cfg.list(kind + ".hide").contains(it.id)) return false;
        return !APPS.equals(kind) || it.leanback || cfg.list("apps.show").contains(it.id);
    }

    static void setShown(Config cfg, String kind, Item it, boolean on) {
        List<String> hide = cfg.list(kind + ".hide");
        hide.remove(it.id);
        if (!on && (it.leanback || !APPS.equals(kind))) hide.add(it.id);
        cfg.setList(kind + ".hide", hide);
        if (APPS.equals(kind) && !it.leanback) {
            List<String> show = cfg.list("apps.show");
            show.remove(it.id);
            if (on) show.add(it.id);
            cfg.setList("apps.show", show);
        }
    }

    /** The shown items in the user's order, then newest first by {@code recent} when set. */
    static List<Item> visible(Config cfg, String kind, List<Item> all, Map<String, Long> recent) {
        // Pinning, hiding and recent use only affect the pinned section. Child lock keeps apps
        // hidden there out of reach on this screen. Sort the full list by its displayed names.
        if (ALL_APPS.equals(kind)) {
            List<Item> out = new ArrayList<>();
            if (!"on".equals(cfg.get(Config.ALL_APPS)) || "on".equals(cfg.get(Config.LOCK))) return out;
            out.addAll(all);
            Collator collator = Collator.getInstance();
            Collections.sort(out, (a, b) -> collator.compare(label(cfg, a).toString(), label(cfg, b).toString()));
            return out;
        }
        List<String> order = cfg.list(kind + ".order");
        List<Item> out = new ArrayList<>();
        if (isGroup(kind)) {
            for (Item it : all) if (order.contains(it.id) && shown(cfg, APPS, it)) out.add(it);
        } else {
            List<String> groups = APPS.equals(kind) ? groups(cfg) : new ArrayList<String>();
            List<String> grouped = new ArrayList<>();
            for (String g : groups) grouped.addAll(cfg.list(g + ".order"));
            for (Item it : all) if (shown(cfg, kind, it) && !grouped.contains(it.id)) out.add(it);
            if ("tile".equals(cfg.get(Config.FOLDERS))) {
                for (String g : groups) {
                    List<Item> in = visible(cfg, g, all, null);
                    if (in.isEmpty()) continue; // all of them hidden or uninstalled
                    Item folder = new Item(g, "Folder", null);
                    folder.members = in;
                    out.add(folder);
                }
            }
        }
        Collections.sort(out, (a, b) -> Integer.compare(rank(order, a.id), rank(order, b.id)));
        // The sort is stable, so apps with no record keep the user's order after the rest.
        if (recent != null) Collections.sort(out, (a, b) -> Recent.compare(recent, a.id, b.id));
        return out;
    }

    private static int rank(List<String> order, String id) {
        int i = order.indexOf(id);
        return i < 0 ? Integer.MAX_VALUE : i;
    }

    /** Saves {@code ids} as the new order, keeping the old positions of hidden items after them. */
    static void saveOrder(Config cfg, String kind, List<String> ids) {
        List<String> order = new ArrayList<>(ids);
        for (String id : cfg.list(kind + ".order")) {
            if (!order.contains(id)) order.add(id);
        }
        cfg.setList(kind + ".order", order);
    }
}
