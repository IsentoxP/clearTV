package tv.cleartv.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.media.ExifInterface;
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

/** The still picture behind the home screen and Options, and the glass source made from it. */
final class Walls {
    /** Names the picture on screen; null when the background has none. Read on the UI thread. */
    final String key;
    private final File file;
    private final String scene;
    private final int dim;
    private final boolean calm;
    private volatile boolean calmFailed;
    private final Config cfg;
    private final String photo;
    /** Only looked at in Options › Picture: the disk cache keeps the picture that is in use. */
    private final boolean preview;

    Walls(Config cfg) {
        this(cfg, null);
    }

    /** {@code look}: this built-in picture whatever is set, for the preview; null for the settings. */
    Walls(Config cfg, String look) {
        this.cfg = cfg;
        preview = look != null;
        String mode = preview ? "scene" : cfg.get(Config.BACKGROUND);
        boolean image = "image".equals(mode) || "adaptive-tint".equals(mode);
        file = image ? cfg.wallpaper() : null;
        photo = file == null ? null : file.getPath() + ":" + file.lastModified() + ":" + file.length();
        if (!preview) cfg.photo(photo);
        scene = preview ? Config.sceneNow(look)
                : "scene".equals(mode) || "image".equals(mode) && file == null ? cfg.scene() : null;
        dim = Integer.parseInt(cfg.get(Config.DIM));
        calm = "calm".equals(cfg.get(Config.TONE));
        String name = photo != null ? photo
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

    private static final int CACHE_VER = 3;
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

    /** Slow: off the UI thread. Null when the picture cannot be read. Also learns a photo's accent. */
    Bitmap load(Context c) {
        Bitmap b = read(c);
        if (b != null && photo != null && !cfg.photoKnown(photo)) {
            Bitmap small = Bitmap.createScaledBitmap(b, 48, 48, true);
            int[] px = new int[48 * 48];
            small.getPixels(px, 0, 48, 0, 0, 48, 48);
            cfg.photoAccent(photo, FocusColor.accent(px));
        }
        return b;
    }

    private Bitmap read(Context c) {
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
                b = decode(file, m.widthPixels, m.heightPixels, 1080, 2, Bitmap.Config.ARGB_8888);
            } else {
                b = picture(m.widthPixels, m.heightPixels);
            }
            if (calm && b != null) {
                Bitmap calmed = calm(b);
                if (calmed != null) {
                    b = calmed;
                } else {
                    calmFailed = true;
                }
            }
            if (b != null && diskKey != null && !calmFailed && !preview) writeWallCache(c, diskKey, b);
            return b;
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    private Bitmap picture(int w, int h) {
        return Bitmap.createBitmap(Scenes.paint(scene, w, h), w, h, Bitmap.Config.ARGB_8888);
    }

    /** The built-in picture small, for the preview's strip. Off the UI thread; null on failure. */
    Bitmap thumb() {
        try {
            Bitmap b = picture(640, 360);
            // Halved by averaging: painted smaller at once, the fine lines would turn jagged.
            if (b != null) {
                b = Bitmap.createScaledBitmap(b, b.getWidth() / 2, b.getHeight() / 2, true);
            }
            Bitmap quiet = calm && b != null ? calm(b) : null;
            return quiet != null ? quiet : b;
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
        if (diskKey != null && !calmFailed && !preview) writeGlassCache(c, diskKey, s);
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
                return new Glass.Source(w, h, clear, frost);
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

    private static final String COVER = "cover_";
    private static final int COVER_W = 960, COVER_H = 540;

    /**
     * Keeps a small copy of the picture, shade included, for {@link Guard}'s cover: it stands in
     * while this process starts. The name holds the key, so it is written once per picture.
     * Half the screen's size: 2 MB in Guard's small process, where the whole would take 8.
     */
    void keepCover(Context c, Bitmap b) {
        File dir = c.getCacheDir();
        if (dir == null || b == null || preview) return;
        File f = new File(dir, COVER + Integer.toHexString((CACHE_VER + ":" + appStamp(c) + ":" + glassKey()).hashCode()));
        if (f.isFile()) return;
        File tmp = new File(dir, "cover.tmp");
        try {
            // Halved by averaging first: one longer step skips pixels, and thin edges turn jagged.
            Bitmap from = b;
            while (from.getWidth() >= COVER_W * 2 && from.getHeight() >= COVER_H * 2) {
                Bitmap half = Bitmap.createScaledBitmap(from, from.getWidth() / 2, from.getHeight() / 2, true);
                if (from != b) from.recycle();
                from = half;
            }
            Bitmap small = Bitmap.createBitmap(COVER_W, COVER_H, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(small);
            float s = Math.max(COVER_W / (float) from.getWidth(), COVER_H / (float) from.getHeight());
            canvas.translate((COVER_W - from.getWidth() * s) / 2, (COVER_H - from.getHeight() * s) / 2);
            canvas.scale(s, s);
            canvas.drawBitmap(from, 0, 0, new Paint(Paint.FILTER_BITMAP_FLAG));
            if (from != b) from.recycle();
            canvas.drawColor(android.graphics.Color.argb(dim * 255 / 100, 0, 0, 0));
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                if (!small.compress(Bitmap.CompressFormat.PNG, 100, out)) return;
            }
            dropCover(c);
            tmp.renameTo(f);
        } catch (IOException | RuntimeException | OutOfMemoryError ignored) {
            // the cover stays plain
        } finally {
            tmp.delete();
        }
    }

    /** No picture behind the home screen: the cover is plain again. */
    static void dropCover(Context c) {
        File[] old = covers(c);
        if (old != null) for (File f : old) f.delete();
    }

    private static File[] covers(Context c) {
        File dir = c.getCacheDir();
        return dir == null ? null : dir.listFiles((d, name) -> name.startsWith(COVER));
    }

    /** The picture for the cover, or null. */
    static File cover(Context c) {
        File[] f = covers(c);
        return f == null || f.length == 0 ? null : f[0];
    }

    // ---- the evening veil, on the home screen and on Guard's cover ----

    /** Steps of the evening veil: it fades in and out over an hour in this many changes. */
    private static final int NIGHT_STEPS = 6;
    private static final String VEIL = "evening-veil";
    /** What {@link #keepVeil} last wrote; null before the first time. */
    private static Boolean veilKept;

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

    /** The veil's colour, 0 for none. Over a black screen its warm brown would light every pixel. */
    static int veil(int minute, boolean black) {
        int step = nightStep(minute);
        return step == 0 ? 0 : Math.round(255 * 0.24f * step / NIGHT_STEPS) << 24 | (black ? 0 : 0x2A1604);
    }

    /** Leaves word for Guard, which has no settings of its own, whether the evening mode is on. */
    static void keepVeil(Context c, boolean on) {
        if (veilKept != null && veilKept == on) return;
        File f = new File(c.getNoBackupFilesDir(), VEIL);
        try {
            if (on) f.createNewFile();
            else f.delete();
            veilKept = on;
        } catch (IOException ignored) {
            // tried again within a minute
        }
    }

    static boolean veiled(Context c) {
        return new File(c.getNoBackupFilesDir(), VEIL).exists();
    }

    /** Less saturated and a little darker, the way a picture looks through tinted glass. */
    static ColorMatrix calming() {
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(0.8f);
        ColorMatrix dark = new ColorMatrix();
        dark.setScale(0.86f, 0.86f, 0.88f, 1f);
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

    /**
     * A picture file at about {@code w}x{@code h}, and never more than {@code screens} times that
     * many pixels ({@code minH}: the height counted at least), upright as its EXIF orientation
     * says. Null when it cannot be read.
     */
    static Bitmap decode(File f, int w, int h, int minH, long screens, Bitmap.Config config) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        int turn = orientation(f);
        boolean onSide = turn >= ExifInterface.ORIENTATION_TRANSPOSE;
        int fullW = onSide ? o.outHeight : o.outWidth, fullH = onSide ? o.outWidth : o.outHeight;
        int maxDim = Math.max(4096, Math.max(w, h) * 2);
        long maxPixels = (long) Math.max(w, 1920) * Math.max(h, minH) * screens;
        o.inSampleSize = 1;
        while ((fullW / (o.inSampleSize * 2) >= w && fullH / (o.inSampleSize * 2) >= h)
                || fullW / o.inSampleSize > maxDim || fullH / o.inSampleSize > maxDim
                || (long) (fullW / o.inSampleSize) * (fullH / o.inSampleSize) > maxPixels) {
            o.inSampleSize *= 2;
        }
        o.inJustDecodeBounds = false;
        o.inPreferredConfig = config;
        try {
            return upright(BitmapFactory.decodeFile(f.getPath(), o), turn);
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    /** How the camera was held: 1 (upright) to 8, from the photo's EXIF data. */
    private static int orientation(File f) {
        try {
            int turn = new ExifInterface(f.getPath()).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            return turn >= 1 && turn <= 8 ? turn : ExifInterface.ORIENTATION_NORMAL;
        } catch (IOException | RuntimeException e) {
            return ExifInterface.ORIENTATION_NORMAL; // no EXIF data, as in most PNG files
        }
    }

    private static Bitmap upright(Bitmap b, int turn) {
        if (b == null || turn == ExifInterface.ORIENTATION_NORMAL) return b;
        Matrix m = new Matrix();
        if (turn == ExifInterface.ORIENTATION_ROTATE_180) m.setRotate(180);
        else if (turn == ExifInterface.ORIENTATION_FLIP_VERTICAL) m.setScale(1, -1);
        else if (turn == ExifInterface.ORIENTATION_ROTATE_90
                || turn == ExifInterface.ORIENTATION_TRANSPOSE) m.setRotate(90);
        else if (turn == ExifInterface.ORIENTATION_ROTATE_270
                || turn == ExifInterface.ORIENTATION_TRANSVERSE) m.setRotate(270);
        if (turn == ExifInterface.ORIENTATION_FLIP_HORIZONTAL
                || turn == ExifInterface.ORIENTATION_TRANSPOSE
                || turn == ExifInterface.ORIENTATION_TRANSVERSE) m.postScale(-1, 1);
        try {
            Bitmap out = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, false);
            if (out != b) b.recycle();
            return out;
        } catch (OutOfMemoryError e) {
            return b; // on its side is better than not at all
        }
    }
}
