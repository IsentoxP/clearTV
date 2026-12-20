package tv.cleartv.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.util.DisplayMetrics;

import java.io.File;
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
        String name = file != null ? file.getPath() + ":" + file.lastModified()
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

    /** Slow: off the UI thread. Null when the picture cannot be read. */
    Bitmap load(Context c) {
        DisplayMetrics m = c.getResources().getDisplayMetrics();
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
            return calm ? calm(b) : b;
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    /** Slow: off the UI thread. */
    Glass.Source glass(Context c, Bitmap picture) {
        if (picture == null) return null;
        DisplayMetrics m = c.getResources().getDisplayMetrics();
        return Glass.Source.of(picture, m.widthPixels, m.heightPixels, dim);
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
            return b;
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
