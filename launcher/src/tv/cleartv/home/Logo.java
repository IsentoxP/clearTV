package tv.cleartv.home;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

/**
 * Calmer app art for the dock, worked out once when a tile's art loads (io thread), never per
 * frame.
 * <ul>
 * <li>{@link #plate} turns a phone icon on a plain square (the Appstore, personalDNSfilter: a
 * small logo on white) into a rounded app icon cut close to its logo, so the tile can draw it
 * large.</li>
 * <li>{@link #mono} takes the logo out of a banner or icon as a mask (App logos › Accent colour):
 * the tile paints it in white on a card in the accent colour, so every tile has the same two
 * colours.</li>
 * </ul>
 */
final class Logo {
    /** Corner radius of a plate, as part of its side (about what a phone icon has). */
    static final float ROUND = 0.225f;
    /** Size of a banner's mask; the tile scales it to the card. */
    static final int BANNER_W = 480, BANNER_H = 270;
    private static final int PROBE = 384, OUT = 256;

    private Logo() {}

    /**
     * The icon as a rounded square cut close to its logo, or null when the icon does not sit on
     * a plain opaque square (it has its own shape or is see-through at the corners).
     */
    static Drawable plate(Resources r, Drawable icon) {
        Bitmap src = render(icon, PROBE, PROBE, 0);
        if (src == null) return null;
        try {
            int[] px = new int[PROBE * PROBE];
            src.getPixels(px, 0, PROBE, 0, 0, PROBE, PROBE);
            Rect box = content(px, PROBE);
            if (box == null) return null;
            Bitmap out = Bitmap.createBitmap(OUT, OUT, Bitmap.Config.ARGB_8888);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            BitmapShader shader = new BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            Matrix m = new Matrix();
            float s = OUT / (float) box.side;
            m.setScale(s, s);
            m.preTranslate(-box.left, -box.top);
            shader.setLocalMatrix(m);
            p.setShader(shader);
            new Canvas(out).drawRoundRect(0, 0, OUT, OUT, OUT * ROUND, OUT * ROUND, p);
            return new BitmapDrawable(r, out);
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;
        } finally {
            src.recycle();
        }
    }

    /** A square window of the icon: its logo with some room around it. */
    static final class Rect {
        final float left, top;
        final int side;

        Rect(float left, float top, int side) {
            this.left = left;
            this.top = top;
            this.side = side;
        }
    }

    /**
     * Finds the logo on a plain square: null when the four corners are not one opaque colour.
     * The window keeps 18 % room on each side of the logo and never leaves the icon.
     */
    static Rect content(int[] px, int size) {
        // 8 % in from each corner: still on the plate of an icon with slightly rounded corners,
        // already outside a round one (which keeps its own shape).
        int m = Math.max(2, Math.round(size * 0.08f));
        int c0 = px[m * size + m], c1 = px[m * size + size - 1 - m];
        int c2 = px[(size - 1 - m) * size + m], c3 = px[(size - 1 - m) * size + size - 1 - m];
        if (!opaque(c0) || !opaque(c1) || !opaque(c2) || !opaque(c3)) return null;
        if (dist(c0, c1) > 30 || dist(c0, c2) > 30 || dist(c0, c3) > 30) return null;
        int l = size, t = size, r = -1, b = -1;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int p = px[y * size + x];
                if (p >>> 24 < 128 || dist(p, c0) < 60) continue;
                if (x < l) l = x;
                if (x > r) r = x;
                if (y < t) t = y;
                if (y > b) b = y;
            }
        }
        if (r < 0) return new Rect(0, 0, size); // a plain square: round it, nothing to cut
        int side = Math.round(Math.max(r - l + 1, b - t + 1) * 1.36f);
        if (side > size * 0.92f) side = size;
        side = Math.max(size / 4, side);
        float cx = (l + r + 1) / 2f, cy = (t + b + 1) / 2f;
        float left = Math.max(0, Math.min(size - side, cx - side / 2f));
        float top = Math.max(0, Math.min(size - side, cy - side / 2f));
        return new Rect(left, top, side);
    }

    /** The logo of a banner as an ALPHA_8 mask of {@link #BANNER_W}x{@link #BANNER_H}, or null. */
    static Bitmap monoBanner(Drawable banner) {
        Bitmap b = render(banner, BANNER_W, BANNER_H, Ui.SURFACE);
        if (b == null) return null;
        try {
            int[] px = new int[BANNER_W * BANNER_H];
            b.getPixels(px, 0, BANNER_W, 0, 0, BANNER_W, BANNER_H);
            return alpha(mask(px, BANNER_W, BANNER_H), BANNER_W, BANNER_H);
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;
        } finally {
            b.recycle();
        }
    }

    /**
     * The logo of an icon as a square ALPHA_8 mask: on a plain square what stands out from it,
     * cut close like {@link #plate}; otherwise the icon's own shape. Null if it cannot be drawn.
     */
    static Bitmap monoIcon(Drawable icon) {
        Bitmap b = render(icon, PROBE, PROBE, 0);
        if (b == null) return null;
        try {
            int[] px = new int[PROBE * PROBE];
            b.getPixels(px, 0, PROBE, 0, 0, PROBE, PROBE);
            Rect box = content(px, PROBE);
            int[] a = new int[px.length];
            if (box != null) {
                int plate = px[Math.round(PROBE * 0.08f) * (PROBE + 1)];
                for (int i = 0; i < px.length; i++) a[i] = level(px[i], plate);
            } else {
                for (int i = 0; i < px.length; i++) {
                    int p = px[i];
                    a[i] = Math.round((p >>> 24) * tone(p));
                }
                box = new Rect(0, 0, PROBE);
            }
            Bitmap full = alpha(a, PROBE, PROBE);
            if (full == null) return null;
            int side = box.side;
            Bitmap cut = Bitmap.createBitmap(full, Math.round(box.left), Math.round(box.top),
                    Math.min(side, PROBE - Math.round(box.left)), Math.min(side, PROBE - Math.round(box.top)));
            if (cut != full) full.recycle();
            return cut;
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;
        } finally {
            b.recycle();
        }
    }

    /**
     * How much of each pixel is logo, 0 to 255, for an opaque banner. The background is read off
     * the four edges and filled in between (a Coons patch), so plain cards and gradients alike
     * drop out; whatever differs from it is logo. Brighter parts of a logo stay brighter, so a
     * white letter on a red shape still shows.
     */
    static int[] mask(int[] px, int w, int h) {
        int in = Math.max(1, h / 60);
        float[][] top = edge(px, w, h, in, true), bottom = edge(px, w, h, h - 1 - in, true);
        float[][] left = edge(px, w, h, in, false), right = edge(px, w, h, w - 1 - in, false);
        int[] out = new int[w * h];
        float[] diff = new float[w * h];
        float[] bg = new float[3];
        for (int y = 0; y < h; y++) {
            float v = y / (float) (h - 1);
            for (int x = 0; x < w; x++) {
                float u = x / (float) (w - 1);
                for (int c = 0; c < 3; c++) {
                    float corners = (1 - u) * (1 - v) * top[c][0] + u * (1 - v) * top[c][w - 1]
                            + (1 - u) * v * bottom[c][0] + u * v * bottom[c][w - 1];
                    bg[c] = (1 - v) * top[c][x] + v * bottom[c][x] + (1 - u) * left[c][y] + u * right[c][y] - corners;
                }
                int p = px[y * w + x];
                float dr = ((p >> 16) & 255) - bg[0], dg = ((p >> 8) & 255) - bg[1], db = (p & 255) - bg[2];
                float d = (float) Math.sqrt(dr * dr + dg * dg + db * db);
                diff[y * w + x] = d;
                out[y * w + x] = Math.round(255 * ramp(d) * tone(p));
            }
        }
        joined(out, diff, w, h);
        twoTone(out, px, w, h);
        return out;
    }

    /** How far from the background a part of the logo must be somewhere, see {@link #joined}. */
    private static final float STRONG = 120;
    /** Differs so little that it is a logo's soft edge or no logo at all: kept only this close to one. */
    private static final float WEAK = 60;
    private static final int SOFT = 3;

    /**
     * Only what is joined to a clear part of the logo counts: a soft glow that differs a little
     * from the edges everywhere (Joyn's light along the bottom) falls away, while the logo's own
     * soft edges stay, as they touch its clear parts. The faint
     * remains of a background that is no plain gradient (Stremio) end {@link #SOFT} pixels from it.
     */
    private static void joined(int[] out, float[] diff, int w, int h) {
        boolean[] keep = new boolean[out.length];
        int[] stack = new int[out.length];
        int sp = 0;
        for (int i = 0; i < out.length; i++) {
            if (diff[i] >= STRONG) {
                keep[i] = true;
                stack[sp++] = i;
            }
        }
        while (sp > 0) {
            int i = stack[--sp], x = i % w, y = i / w;
            for (int k = 0; k < 4; k++) {
                int nx = x + (k == 0 ? 1 : k == 1 ? -1 : 0), ny = y + (k == 2 ? 1 : k == 3 ? -1 : 0);
                if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                int j = ny * w + nx;
                if (!keep[j] && out[j] > 0 && diff[j] >= WEAK) {
                    keep[j] = true;
                    stack[sp++] = j;
                }
            }
        }
        for (int pass = 0; pass < SOFT; pass++) {
            boolean[] was = keep.clone();
            for (int i = 0; i < out.length; i++) {
                if (was[i] || out[i] == 0) continue;
                int x = i % w;
                keep[i] = x > 0 && was[i - 1] || x < w - 1 && was[i + 1] || i >= w && was[i - w] || i + w < out.length && was[i + w];
            }
        }
        for (int i = 0; i < out.length; i++) if (!keep[i]) out[i] = 0;
    }

    /**
     * White on a coloured shape (ZDF: the white 2 on the orange disc), only in a logo that has
     * both: the coloured parts a little see-through and a dark seam around the white, so the two
     * do not run into one white blot. Antialiased edges go by how white they are.
     */
    private static void twoTone(int[] out, int[] px, int w, int h) {
        int logo = 0, whites = 0, colours = 0;
        float[] white = new float[out.length];
        for (int i = 0; i < out.length; i++) {
            int p = px[i];
            int r = p >> 16 & 255, g = p >> 8 & 255, b = p & 255;
            int mn = Math.min(r, Math.min(g, b)), mx = Math.max(r, Math.max(g, b));
            white[i] = Math.max(0, Math.min(1, (mn - 120) / 100f));
            if (out[i] < 128) continue;
            logo++;
            if (white[i] > 0.8f) whites++;
            else if (mx > 60 && mx - mn > 0.45f * mx) colours++;
        }
        if (whites < logo * 0.04f || colours < logo * 0.04f) return;
        int reach = Math.max(1, Math.round(w / 160f));
        int[] was = out.clone();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                if (was[i] == 0) continue;
                float f = 0.62f + 0.38f * white[i];
                if (white[i] < 0.3f && nearWhite(was, white, w, h, x, y, reach)) f = 0.12f;
                out[i] = Math.round(was[i] * f);
            }
        }
    }

    private static boolean nearWhite(int[] level, float[] white, int w, int h, int x, int y, int reach) {
        for (int dy = -reach; dy <= reach; dy++) {
            for (int dx = -reach; dx <= reach; dx++) {
                int nx = x + dx, ny = y + dy;
                if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                int j = ny * w + nx;
                if (white[j] > 0.8f && level[j] > 0) return true;
            }
        }
        return false;
    }

    /** One edge (a row, or a column), averaged along itself so a logo touching it barely counts. */
    private static float[][] edge(int[] px, int w, int h, int at, boolean row) {
        int n = row ? w : h, r = Math.max(2, n / 40);
        float[][] raw = new float[3][n], out = new float[3][n];
        for (int i = 0; i < n; i++) {
            int p = row ? px[at * w + i] : px[i * w + at];
            raw[0][i] = (p >> 16) & 255;
            raw[1][i] = (p >> 8) & 255;
            raw[2][i] = p & 255;
        }
        for (int c = 0; c < 3; c++) {
            for (int i = 0; i < n; i++) {
                float sum = 0;
                int a = Math.max(0, i - r), b = Math.min(n - 1, i + r);
                for (int j = a; j <= b; j++) sum += raw[c][j];
                out[c][i] = sum / (b - a + 1);
            }
        }
        return out;
    }

    /** Logo level of one icon pixel against its plain plate colour. */
    private static int level(int p, int plate) {
        float a = (p >>> 24) / 255f;
        float dr = ((p >> 16) & 255) - ((plate >> 16) & 255), dg = ((p >> 8) & 255) - ((plate >> 8) & 255),
                db = (p & 255) - (plate & 255);
        float d = (float) Math.sqrt(dr * dr + dg * dg + db * db);
        // A logo darker than its plate (black text on white) is the logo all the same.
        return Math.round(255 * a * ramp(d) * Math.max(tone(p), 0.82f));
    }

    private static float ramp(float d) {
        return Math.max(0, Math.min(1, (d - 32f) / 56f));
    }

    /** Darker parts of a logo a little see-through, so the logo keeps some of its own shape. */
    private static float tone(int p) {
        float l = (0.2126f * ((p >> 16) & 255) + 0.7152f * ((p >> 8) & 255) + 0.0722f * (p & 255)) / 255f;
        return 0.62f + 0.38f * l;
    }

    private static Bitmap alpha(int[] level, int w, int h) {
        boolean any = false;
        int[] argb = new int[level.length];
        for (int i = 0; i < level.length; i++) {
            if (level[i] > 0) any = true;
            argb[i] = level[i] << 24 | 0xFFFFFF;
        }
        if (!any) return null;
        Bitmap full = Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888);
        Bitmap a = full.extractAlpha();
        full.recycle();
        return a;
    }

    private static Bitmap render(Drawable d, int w, int h, int under) {
        if (d == null || d.getConstantState() == null) return null;
        try {
            Drawable copy = d.getConstantState().newDrawable().mutate();
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            if (under != 0) c.drawColor(under);
            copy.setBounds(0, 0, w, h);
            copy.draw(c);
            return b;
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;
        }
    }

    private static boolean opaque(int c) {
        return c >>> 24 >= 250;
    }

    private static int dist(int a, int b) {
        return Math.max(Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)),
                Math.max(Math.abs(((a >> 8) & 255) - ((b >> 8) & 255)), Math.abs((a & 255) - (b & 255))));
    }
}
