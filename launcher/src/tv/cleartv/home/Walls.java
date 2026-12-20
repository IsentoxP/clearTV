package tv.cleartv.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.util.DisplayMetrics;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;

/** The still picture behind the home screen and Options, and the glass source made from it. */
final class Walls {
    /** Names the picture on screen; null when the background has none. Read on the UI thread. */
    final String key;
    private final File file;
    private final String scene;
    private final int dim;
    private final boolean calm;
    /** {@link Slate}: painted here, at {@link #level} with {@link #accent}; {@link Nebula}: tinted with {@link #accent}. */
    static final String SLATE = "schiefer", NEBULA = "nebel-akzent";
    private final boolean slate, nebula;
    private final int level, accent;
    private volatile boolean calmFailed;

    Walls(Config cfg) {
        String mode = cfg.get(Config.BACKGROUND);
        boolean image = "image".equals(mode) || "adaptive-tint".equals(mode);
        file = image ? cfg.wallpaper() : null;
        scene = "scene".equals(mode) || "image".equals(mode) && file == null ? cfg.scene() : null;
        dim = Integer.parseInt(cfg.get(Config.DIM));
        slate = SLATE.equals(scene);
        nebula = NEBULA.equals(scene);
        // Slate and the tinted Nebula are calm already and carry the accent; Slate's brightness follows the clock.
        calm = !slate && !nebula && "calm".equals(cfg.get(Config.TONE));
        Calendar now = Calendar.getInstance();
        level = slate ? Slate.level(now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)) : 0;
        accent = slate || nebula ? cfg.accent() : 0;
        String name = file != null ? file.getPath() + ":" + file.lastModified() + ":" + file.length()
                : slate || nebula ? "scene:" + scene + ":" + level + ":" + Integer.toHexString(accent)
                : scene != null ? "scene:" + scene : null;
        key = name == null ? null : calm ? name + ":calm" : name;
    }

    boolean custom() {
        return file != null;
    }

    /** The picture with its shade: what the glass source depends on. */
    String glassKey() {
        return key == null ? null : key + ":" + dim;
    }

    private static final int CACHE_VER = 2;
    private static final String WALL_KEY = "wall_cache.key";
    private static final String WALL_IMG = "wall_cache.jpg";
    private static final String GLASS_BIN = "glass_cache.bin";
    private static final Object WALL_CACHE_LOCK = new Object();
    private static final Object GLASS_CACHE_LOCK = new Object();
    private static volatile long cachedAppStamp = -1;

    private static long appStamp(Context c) {
        long s = cachedAppStamp;
        if (s >= 0) return s;
        String src = c.getApplicationInfo() != null ? c.getApplicationInfo().sourceDir : null;
        s = src == null ? 0 : new File(src).lastModified();
        cachedAppStamp = s;
        return s;
    }

    /** Slow: off the UI thread. Null when the picture cannot be read. */
    Bitmap load(Context c) {
        DisplayMetrics m = c.getResources().getDisplayMetrics();
        String diskKey = key == null ? null
                : CACHE_VER + ":" + appStamp(c) + ":" + m.widthPixels + "x" + m.heightPixels + ":" + key;
        if (diskKey != null) {
            Bitmap cached = readWallCache(c, diskKey);
            if (cached != null) return cached;
        }
        try {
            Bitmap b;
            if (file != null) {
                b = decode(file, m.widthPixels, m.heightPixels);
            } else if (slate) {
                int w = m.widthPixels, h = m.heightPixels;
                b = Bitmap.createBitmap(Slate.paint(w, h, level, accent), w, h, Bitmap.Config.ARGB_8888);
            } else {
                String name = nebula ? "nebel" : scene;
                int id = c.getResources().getIdentifier("scene_" + name, "drawable", c.getPackageName());
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inScaled = false;
                o.inMutable = nebula;
                b = id == 0 ? null : BitmapFactory.decodeResource(c.getResources(), id, o);
                if (b != null && nebula) {
                    int w = b.getWidth(), h = b.getHeight();
                    int[] px = new int[w * h];
                    b.getPixels(px, 0, w, 0, 0, w, h);
                    Nebula.tint(px, accent);
                    b.setPixels(px, 0, w, 0, 0, w, h);
                }
            }
            if (calm && b != null) {
                Bitmap calmed = calm(b);
                if (calmed != null) {
                    b = calmed;
                } else {
                    calmFailed = true;
                }
            }
            if (b != null && diskKey != null && !calmFailed) writeWallCache(c, diskKey, b);
            return b;
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    /** Slow: off the UI thread. */
    Glass.Source glass(Context c, Bitmap picture) {
        if (picture == null) return null;
        DisplayMetrics m = c.getResources().getDisplayMetrics();
        String gk = glassKey();
        String diskKey = gk == null ? null : CACHE_VER + ":" + appStamp(c) + ":" + gk;
        int expectW = Math.max(1, m.widthPixels / Glass.SCALE);
        int expectH = Math.max(1, m.heightPixels / Glass.SCALE);
        if (diskKey != null && !calmFailed) {
            Glass.Source cached = readGlassCache(c, diskKey, expectW, expectH);
            if (cached != null) return cached;
        }
        Glass.Source s;
        try {
            s = Glass.Source.of(picture, m.widthPixels, m.heightPixels, dim);
        } catch (OutOfMemoryError e) {
            return null;
        }
        if (diskKey != null && !calmFailed) writeGlassCache(c, diskKey, s);
        return s;
    }

    private static Bitmap readWallCache(Context c, String expectKey) {
        File dir = c.getCacheDir();
        if (dir == null) return null;
        synchronized (WALL_CACHE_LOCK) {
            File kf = new File(dir, WALL_KEY), img = new File(dir, WALL_IMG);
            if (!kf.isFile() || !img.isFile()) return null;
            try {
                byte[] kb = new byte[(int) Math.min(kf.length(), 4096)];
                try (FileInputStream in = new FileInputStream(kf)) {
                    int n = in.read(kb);
                    if (n <= 0 || !expectKey.equals(new String(kb, 0, n, StandardCharsets.UTF_8))) return null;
                }
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inScaled = false;
                o.inPreferredConfig = Bitmap.Config.ARGB_8888;
                return BitmapFactory.decodeFile(img.getPath(), o);
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                return null;
            }
        }
    }

    private static void writeWallCache(Context c, String cacheKey, Bitmap b) {
        File dir = c.getCacheDir();
        if (dir == null) return;
        synchronized (WALL_CACHE_LOCK) {
            File img = new File(dir, WALL_IMG), imgTmp = new File(dir, WALL_IMG + ".tmp");
            File kf = new File(dir, WALL_KEY), keyTmp = new File(dir, WALL_KEY + ".tmp");
            try {
                try (FileOutputStream out = new FileOutputStream(imgTmp)) {
                    if (!b.compress(Bitmap.CompressFormat.JPEG, 92, out)) {
                        imgTmp.delete();
                        return;
                    }
                }
                // Remove old key before swapping the image so an interrupted update never pairs
                // the new bitmap with the old key.
                kf.delete();
                if (!imgTmp.renameTo(img)) {
                    imgTmp.delete();
                    return;
                }
                try (FileOutputStream out = new FileOutputStream(keyTmp)) {
                    out.write(cacheKey.getBytes(StandardCharsets.UTF_8));
                }
                if (!keyTmp.renameTo(kf)) keyTmp.delete();
            } catch (IOException | RuntimeException ignored) {
                imgTmp.delete();
                keyTmp.delete();
            }
        }
    }

    private static Glass.Source readGlassCache(Context c, String expectKey, int expectW, int expectH) {
        File dir = c.getCacheDir();
        if (dir == null) return null;
        synchronized (GLASS_CACHE_LOCK) {
            File f = new File(dir, GLASS_BIN);
            if (!f.isFile()) return null;
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f), 65536))) {
                if (in.readInt() != CACHE_VER) return null;
                if (!expectKey.equals(in.readUTF())) return null;
                int w = in.readInt(), h = in.readInt();
                if (w != expectW || h != expectH) return null;
                int n = w * h;
                byte[] raw = new byte[n * 4];
                in.readFully(raw);
                int[] clear = new int[n];
                ByteBuffer.wrap(raw).asIntBuffer().get(clear);
                in.readFully(raw);
                int[] frost = new int[n];
                ByteBuffer.wrap(raw).asIntBuffer().get(frost);
                return Glass.Source.fromCache(w, h, clear, frost);
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                return null;
            }
        }
    }

    private static void writeGlassCache(Context c, String cacheKey, Glass.Source s) {
        File dir = c.getCacheDir();
        if (dir == null) return;
        synchronized (GLASS_CACHE_LOCK) {
            File f = new File(dir, GLASS_BIN), tmp = new File(dir, GLASS_BIN + ".tmp");
            try {
                int n = s.w * s.h;
                byte[] raw = new byte[n * 4];
                try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp), 65536))) {
                    out.writeInt(CACHE_VER);
                    out.writeUTF(cacheKey);
                    out.writeInt(s.w);
                    out.writeInt(s.h);
                    ByteBuffer.wrap(raw).asIntBuffer().put(s.clear);
                    out.write(raw);
                    ByteBuffer.wrap(raw).asIntBuffer().put(s.frost);
                    out.write(raw);
                }
                if (!tmp.renameTo(f)) tmp.delete();
            } catch (IOException | RuntimeException | OutOfMemoryError ignored) {
                tmp.delete();
            }
        }
    }

    /** Less saturated and a little darker, the way a picture looks through tinted glass. */
    static ColorMatrix calming() {
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(0.6f);
        ColorMatrix dark = new ColorMatrix();
        dark.setScale(0.78f, 0.78f, 0.8f, 1f);
        m.postConcat(dark);
        return m;
    }

    private static Bitmap calm(Bitmap b) {
        if (b == null) return null;
        try {
            Bitmap out = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888);
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
            p.setColorFilter(new ColorMatrixColorFilter(calming()));
            new Canvas(out).drawBitmap(b, 0, 0, p);
            b.recycle();
            return out;
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    private static Bitmap decode(File f, int w, int h) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        int maxDim = Math.max(4096, Math.max(w, h) * 2);
        long maxPixels = (long) Math.max(w, 1920) * Math.max(h, 1080) * 2L;
        o.inSampleSize = 1;
        while ((o.outWidth / (o.inSampleSize * 2) >= w && o.outHeight / (o.inSampleSize * 2) >= h)
                || o.outWidth / o.inSampleSize > maxDim || o.outHeight / o.inSampleSize > maxDim
                || (long) (o.outWidth / o.inSampleSize) * (o.outHeight / o.inSampleSize) > maxPixels) {
            o.inSampleSize *= 2;
        }
        o.inJustDecodeBounds = false;
        try {
            return BitmapFactory.decodeFile(f.getPath(), o);
        } catch (OutOfMemoryError e) {
            return null;
        }
    }
}
