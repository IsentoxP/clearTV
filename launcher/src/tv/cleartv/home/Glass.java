package tv.cleartv.home;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * The glass look: a pane shows the wallpaper behind it, frosted in the middle and bent along its
 * rim the way a thick, rounded piece of glass bends it. Fire OS 8 (Android 11) has no blur or
 * shader API for apps, so the panes are computed here, on a third of the screen's resolution:
 * a full-width dock is about 45,000 pixels, and it is only computed again when it moves or the
 * wallpaper changes. The crisp parts (edge light, shadow) are drawn by the GPU on top.
 *
 * <p>Everything but {@link Source#of} runs on the UI thread.
 */
final class Glass {
    /** Screen pixels per computed pixel. */
    static final int SCALE = 3;

    /** What lies behind the glass: the background scaled down, once clear and once frosted. */
    static final class Source {
        final int w, h;
        final int[] clear, frost;

        private Source(int w, int h, int[] clear, int[] frost) {
            this.w = w;
            this.h = h;
            this.clear = clear;
            this.frost = frost;
        }

        static Source fromCache(int w, int h, int[] clear, int[] frost) {
            return new Source(w, h, clear, frost);
        }

        /**
         * The source for a picture shown centre-cropped on a {@code screenW}x{@code screenH}
         * screen under a black shade of {@code dim} percent. Slow (tens of ms): off the UI thread.
         */
        static Source of(Bitmap picture, int screenW, int screenH, int dim) {
            int w = Math.max(1, screenW / SCALE), h = Math.max(1, screenH / SCALE);
            int[] clear = pixels(picture, w, h);
            if (dim > 0) {
                int keep = 256 * (100 - dim) / 100;
                for (int i = 0; i < clear.length; i++) {
                    int c = clear[i];
                    clear[i] = 0xFF000000 | ((c >> 16 & 255) * keep >> 8) << 16
                            | ((c >> 8 & 255) * keep >> 8) << 8 | (c & 255) * keep >> 8;
                }
            }
            int[] frost = clear.clone();
            int[] spare = new int[frost.length];
            for (int i = 0; i < 3; i++) {
                blur(frost, spare, w, h, 7);
                blur(spare, frost, h, w, 7);
            }
            return new Source(w, h, clear, frost);
        }

        /** A source that is soft already (Aurora), used as it is. */
        static Source soft(Bitmap picture, int screenW, int screenH, int dim) {
            int w = Math.max(1, screenW / SCALE), h = Math.max(1, screenH / SCALE);
            int[] px = pixels(picture, w, h);
            int keep = 256 * (100 - dim) / 100;
            if (dim > 0) {
                for (int i = 0; i < px.length; i++) {
                    int c = px[i];
                    px[i] = 0xFF000000 | ((c >> 16 & 255) * keep >> 8) << 16
                            | ((c >> 8 & 255) * keep >> 8) << 8 | (c & 255) * keep >> 8;
                }
            }
            return new Source(w, h, px, px);
        }

        private static int[] pixels(Bitmap picture, int w, int h) {
            Bitmap small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(small);
            c.drawColor(0xFF000000);
            // Halve first: a single filtered step from 1920 to 640 would skip source pixels.
            Bitmap from = picture;
            while (from.getWidth() >= w * 2 && from.getHeight() >= h * 2) {
                Bitmap half = Bitmap.createScaledBitmap(from, from.getWidth() / 2, from.getHeight() / 2, true);
                if (from != picture && half != from) from.recycle();
                from = half;
            }
            float s = Math.max(w / (float) from.getWidth(), h / (float) from.getHeight());
            float dw = from.getWidth() * s, dh = from.getHeight() * s;
            c.drawBitmap(from, null, new RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2),
                    new Paint(Paint.FILTER_BITMAP_FLAG));
            if (from != picture) from.recycle();
            int[] px = new int[w * h];
            small.getPixels(px, 0, w, 0, 0, w, h);
            small.recycle();
            return px;
        }

        /** One box blur along the rows of {@code in}, written transposed to {@code out}. */
        static void blur(int[] in, int[] out, int w, int h, int radius) {
            int n = radius * 2 + 1;
            int mul = (1 << 16) / n;
            for (int y = 0; y < h; y++) {
                int row = y * w, r = 0, g = 0, b = 0;
                for (int i = -radius; i <= radius; i++) {
                    int c = in[row + Math.max(0, Math.min(w - 1, i))];
                    r += c >> 16 & 255;
                    g += c >> 8 & 255;
                    b += c & 255;
                }
                for (int x = 0; x < w; x++) {
                    out[x * h + y] = 0xFF000000 | (r * mul + 32768 >> 16) << 16
                            | (g * mul + 32768 >> 16) << 8 | b * mul + 32768 >> 16;
                    int add = in[row + Math.min(w - 1, x + radius + 1)];
                    int sub = in[row + Math.max(0, x - radius)];
                    r += (add >> 16 & 255) - (sub >> 16 & 255);
                    g += (add >> 8 & 255) - (sub >> 8 & 255);
                    b += (add & 255) - (sub & 255);
                }
            }
        }
    }

    /** Pre-rendered shadows by corner radius in pixels (UI thread only). */
    private static final android.util.SparseArray<Bitmap> SHADOWS = new android.util.SparseArray<>();

    private static Source source;
    /** Counts source changes; a pane drawn for an older one is stale. */
    static int generation;
    /** Names the background the source was made from, so two screens do not compute it twice. */
    static String key;

    /**
     * Background › Black (OLED): the panes are black like the screen and only their edge is drawn,
     * so a pixel that shows nothing stays off. UI thread only.
     */
    private static boolean black;

    static void black(boolean on) {
        if (black == on) return;
        black = on;
        generation++;
    }

    static boolean black() {
        return black;
    }

    private Glass() {}

    static void set(Source s, String name) {
        key = name;
        if (s == null && source == null) return;
        source = s;
        generation++;
    }

    static Source source() {
        return source;
    }

    /** One piece of glass; keeps its pixels until its place, size, tint or the source changes. */
    static final class Pane {
        private final float density;
        private int[] px = new int[0];
        private Bitmap bitmap;
        private int bw, bh, seen = -1, seenTint;
        private float seenX, seenY, seenW, seenH, seenR, seenMix;
        private final RectF edge = new RectF();
        /** The glass as a shader on a round rect: no clipPath, whose stencil the GPU pays for. */
        private final Paint picture = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        private final Matrix texture = new Matrix();
        private Bitmap shaded;
        private final Paint flat = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint slice = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final android.graphics.Rect src = new android.graphics.Rect();
        private final RectF dst = new RectF();
        private final Matrix matrix = new Matrix();
        private final LinearGradient light = new LinearGradient(0, 0, 1, 1,
                new int[] {0xE6FFFFFF, 0x59FFFFFF, 0x1FFFFFFF, 0x2EFFFFFF, 0x99FFFFFF},
                new float[] {0f, 0.22f, 0.5f, 0.78f, 1f}, Shader.TileMode.CLAMP);

        Pane(float density) {
            this.density = density;
            rim.setStyle(Paint.Style.STROKE);
            shade.setStyle(Paint.Style.STROKE);
            rim.setShader(light);
        }

        /**
         * Draws the pane in {@code at} (the canvas' coordinates), whose origin sits at
         * {@code originX},{@code originY} in the window. {@code tint} is mixed into the glass
         * by {@code mix}, 0 to 1; {@code alpha} fades the whole pane; {@code lift} is the
         * strength of its shadow, 0 to 1.
         */
        void draw(Canvas canvas, RectF at, float radius, float originX, float originY,
                int tint, float mix, float alpha, float lift, boolean refract) {
            if (at.width() < 2 || at.height() < 2 || alpha <= 0.01f) return;
            radius = Math.min(radius, Math.min(at.width(), at.height()) / 2);
            if (lift > 0) shadow(canvas, at, radius, alpha * lift);

            Source s = refract ? source : null;
            if (s != null) {
                compute(s, originX + at.left, originY + at.top, at.width(), at.height(), radius, tint, mix);
                if (shaded != bitmap) {
                    shaded = bitmap;
                    picture.setShader(new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
                }
                texture.setScale(at.width() / bw, at.height() / bh);
                texture.postTranslate(at.left, at.top);
                picture.getShader().setLocalMatrix(texture);
                picture.setAlpha(Math.round(255 * alpha));
                canvas.drawRoundRect(at, radius, radius, picture);
            } else {
                // Nothing to bend (a plain background or a video): a translucent sheet.
                float a = 0.12f + (1 - 0.12f) * mix;
                flat.setColor(tint & 0x00FFFFFF | Math.round(255 * a * alpha) << 24);
                canvas.drawRoundRect(at, radius, radius, flat);
            }
            edge(canvas, at, radius, alpha * (0.62f + 0.38f * mix));
        }

        /** The pane on a black screen: black, with the line of light around it and no shadow. */
        void outline(Canvas canvas, RectF at, float radius) {
            if (at.width() < 2 || at.height() < 2) return;
            radius = Math.min(radius, Math.min(at.width(), at.height()) / 2);
            flat.setColor(0xFF000000);
            canvas.drawRoundRect(at, radius, radius, flat);
            edge(canvas, at, radius, 0.5f);
        }

        private void edge(Canvas canvas, RectF at, float radius, float strength) {
            float line = 1.1f * density;
            edge.set(at);
            edge.inset(line / 2, line / 2);
            // The light comes from the top left whatever the pane's proportions.
            matrix.setScale(at.width(), at.height());
            matrix.postTranslate(at.left, at.top);
            light.setLocalMatrix(matrix);
            rim.setStrokeWidth(line);
            rim.setAlpha(Math.round(255 * strength));
            canvas.drawRoundRect(edge, radius - line / 2, radius - line / 2, rim);
        }

        /** Rings of falling darkness outside the edge: no blur, and no overdraw under the pane. */
        private void rings(Canvas canvas, RectF at, float radius, float strength) {
            float step = 1.5f * density;
            shade.setStrokeWidth(step);
            for (int i = 0; i < 11; i++) {
                float out = step * (i + 0.5f), fall = 1 - i / 11f;
                shade.setColor(Math.round(255 * 0.20f * strength * fall * fall) << 24);
                edge.set(at);
                edge.inset(-out, -out);
                canvas.drawRoundRect(edge, radius + out, radius + out, shade);
            }
        }

        /**
         * The rings, drawn once per corner radius into a small picture and laid around the pane
         * in eight pieces: the corners as they are, the sides stretched from a sliver. Drawing
         * the eleven rings themselves in every frame took the dock about 5 ms of GPU time.
         */
        private void shadow(Canvas canvas, RectF at, float radius, float strength) {
            int r = Math.max(0, Math.round(radius));
            int ext = (int) Math.ceil(1.5f * density * 11);
            Bitmap b = SHADOWS.get(r);
            if (b == null) {
                if (SHADOWS.size() > 24) SHADOWS.clear();
                int size = 2 * (r + ext) + 2;
                b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                RectF inner = new RectF(ext, ext, size - ext, size - ext);
                rings(new Canvas(b), inner, r, 1f);
                SHADOWS.put(r, b);
            }
            int c = r + ext, size = b.getWidth();
            float l = at.left - ext, t = at.top - ext, rr = at.right + ext, bb = at.bottom + ext;
            slice.setAlpha(Math.round(255 * Math.min(1f, strength)));
            // corners
            piece(canvas, b, 0, 0, c, c, l, t, l + c, t + c);
            piece(canvas, b, size - c, 0, size, c, rr - c, t, rr, t + c);
            piece(canvas, b, 0, size - c, c, size, l, bb - c, l + c, bb);
            piece(canvas, b, size - c, size - c, size, size, rr - c, bb - c, rr, bb);
            // sides
            if (rr - l > 2 * c) {
                piece(canvas, b, c, 0, c + 2, c, l + c, t, rr - c, t + c);
                piece(canvas, b, c, size - c, c + 2, size, l + c, bb - c, rr - c, bb);
            }
            if (bb - t > 2 * c) {
                piece(canvas, b, 0, c, c, c + 2, l, t + c, l + c, bb - c);
                piece(canvas, b, size - c, c, size, c + 2, rr - c, t + c, rr, bb - c);
            }
        }

        private void piece(Canvas canvas, Bitmap b, int sl, int st, int sr, int sb,
                float dl, float dt, float dr, float db) {
            src.set(sl, st, sr, sb);
            dst.set(dl, dt, dr, db);
            canvas.drawBitmap(b, src, dst, slice);
        }

        private void compute(Source s, float x, float y, float w, float h, float r, int tint, float mix) {
            if (bitmap != null && seen == generation && seenX == x && seenY == y && seenW == w
                    && seenH == h && seenR == r && seenTint == tint && seenMix == mix) {
                return;
            }
            seen = generation;
            seenX = x;
            seenY = y;
            seenW = w;
            seenH = h;
            seenR = r;
            seenTint = tint;
            seenMix = mix;
            // Heavily tinted lenses (68-90% solid accent, moving every frame) compute at half
            // resolution (4x fewer pixels & GPU upload); clear dock bodies stay at full SCALE.
            int scale = mix >= 0.5f ? SCALE * 2 : SCALE;
            bw = Math.max(2, Math.round(w / scale));
            bh = Math.max(2, Math.round(h / scale));
            if (px.length < bw * bh) px = new int[bw * bh];
            if (bitmap == null || bitmap.getWidth() < bw || bitmap.getHeight() < bh) {
                // A moving lens changes size every frame: keep the largest one it needed.
                int mw = bitmap == null ? bw : Math.max(bw, bitmap.getWidth());
                int mh = bitmap == null ? bh : Math.max(bh, bitmap.getHeight());
                bitmap = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888);
            }
            bend(px, bw, bh, s, x / SCALE, y / SCALE, w / bw / SCALE, h / bh / SCALE,
                    r / SCALE, Math.min(r, 17 * density) / SCALE, tint, mix);
            bitmap.setPixels(px, 0, bw, 0, 0, bw, bh);
            // The bitmap can be larger than this pane: repeat the last column and row, so the
            // filtered edge never blends in pixels of an earlier, larger lens.
            if (bitmap.getWidth() > bw) bitmap.setPixels(px, bw - 1, bw, bw, 0, 1, bh);
            if (bitmap.getHeight() > bh) bitmap.setPixels(px, (bh - 1) * bw, bw, 0, bh, bw, 1);
            if (bitmap.getWidth() > bw && bitmap.getHeight() > bh) bitmap.setPixel(bw, bh, px[bh * bw - 1]);
        }
    }

    /** Quarter-circle bezel push profile table: avoids per-pixel Math.sqrt on every lens frame. */
    private static final int PUSH_N = 256;
    private static final float[] PUSH = new float[PUSH_N + 1];

    static {
        for (int i = 0; i <= PUSH_N; i++) {
            float t = i / (float) PUSH_N;
            PUSH[i] = 1.25f * (1f - (float) Math.sqrt(1f - t * t * 0.985f));
        }
    }

    /**
     * Fills {@code out} with a {@code w}x{@code h} pane whose corner sits at {@code x},{@code y}
     * in {@code s}. One output pixel is {@code dx}x{@code dy} source pixels; {@code r} is the
     * corner radius and {@code bezel} the width of the curved rim, both in source pixels. Plain
     * arithmetic on arrays.
     */
    static void bend(int[] out, int w, int h, Source s, float x, float y, float dx, float dy,
            float r, float bezel, int tint, float mix) {
        int sw = s.w, sh = s.h;
        int[] clearPx = s.clear, frost = s.frost;
        float halfW = w * dx / 2, halfH = h * dy / 2;
        float innerW = halfW - r, innerH = halfH - r;
        float rb = r - bezel, invBezel = bezel > 0 ? 1f / bezel : 0f, invDx = 1f / dx;
        int tr = tint >> 16 & 255, tg = tint >> 8 & 255, tb = tint & 255;
        // The glass keeps most of what is behind it and adds a little of its own light.
        int keep = Math.round(256 * (1 - mix) * 0.76f);
        int own = Math.round(256 * mix);
        for (int j = 0; j < h; j++) {
            float cy = y + (j + 0.5f) * dy;
            float py = (j + 0.5f) * dy - halfH, ay = py < 0 ? -py : py;
            float qy = ay - innerH;
            int sheen = Math.round(22 * (1 - mix) * (1 - j / (float) h)) + 12;
            int baseR = tr * own + sheen * 256, baseG = tg * own + sheen * 256, baseB = tb * own + sheen * 256;
            int sy = clamp((int) cy, sh) * sw;
            int rowOut = j * w;
            // Interior columns (d >= bezel) need no distance/refraction math: split each row into
            // left bezel, branchless interior span, and right bezel.
            int midStart = 0, midEnd = 0;
            if (ay <= halfH - bezel) {
                float limitX = qy <= 0 ? halfW - bezel
                        : rb > 0 && qy < rb ? innerW + (float) Math.sqrt(rb * rb - qy * qy) : innerW;
                if (limitX > 0) {
                    midStart = Math.max(0, (int) Math.ceil((halfW - limitX) * invDx - 0.5f));
                    midEnd = Math.min(w, (int) Math.floor((halfW + limitX) * invDx - 0.5f) + 1);
                    if (midStart > midEnd) midStart = midEnd = 0;
                }
            }
            if (midStart > 0) {
                bendRim(out, rowOut, 0, midStart, clearPx, frost, sw, sh, x, cy, dx, halfW, halfH,
                        innerW, py, ay, qy, r, bezel, invBezel, keep, baseR, baseG, baseB, sy);
            }
            if (midEnd > midStart) {
                float sxF = x + (midStart + 0.5f) * dx;
                for (int i = midStart, o = rowOut + midStart; i < midEnd; i++, o++, sxF += dx) {
                    int sx = (int) sxF;
                    if (sx < 0) sx = 0;
                    else if (sx >= sw) sx = sw - 1;
                    int c = frost[sy + sx];
                    int cr = c >> 16 & 255, cg = c >> 8 & 255, cb = c & 255;
                    int lum = cr * 77 + cg * 151 + cb * 28 >> 8;
                    cr = (lum + ((cr - lum) * 310 >> 8)) * keep + baseR >> 8;
                    cg = (lum + ((cg - lum) * 310 >> 8)) * keep + baseG >> 8;
                    cb = (lum + ((cb - lum) * 310 >> 8)) * keep + baseB >> 8;
                    cr = cr < 0 ? 0 : cr > 255 ? 255 : cr;
                    cg = cg < 0 ? 0 : cg > 255 ? 255 : cg;
                    cb = cb < 0 ? 0 : cb > 255 ? 255 : cb;
                    out[o] = 0xFF000000 | cr << 16 | cg << 8 | cb;
                }
            }
            if (midEnd < w) {
                bendRim(out, rowOut, midEnd, w, clearPx, frost, sw, sh, x, cy, dx, halfW, halfH,
                        innerW, py, ay, qy, r, bezel, invBezel, keep, baseR, baseG, baseB, sy);
            }
        }
    }

    private static void bendRim(int[] out, int rowOut, int from, int to, int[] clearPx, int[] frost,
            int sw, int sh, float x, float cy, float dx, float halfW, float halfH, float innerW,
            float py, float ay, float qy, float r, float bezel, float invBezel,
            int keep, int baseR, int baseG, int baseB, int sy) {
        float distY = halfH - ay;
        for (int i = from, o = rowOut + from; i < to; i++, o++) {
            float pxx = (i + 0.5f) * dx - halfW, ax = pxx < 0 ? -pxx : pxx;
            float qx = ax - innerW;
            float d, nx, ny;
            if (qx > 0 && qy > 0) {
                float len = (float) Math.sqrt(qx * qx + qy * qy);
                d = r - len;
                nx = len == 0 ? 0 : qx / len;
                ny = len == 0 ? 0 : qy / len;
            } else if (halfW - ax < distY) {
                d = halfW - ax;
                nx = 1;
                ny = 0;
            } else {
                d = distY;
                nx = 0;
                ny = 1;
            }
            int cr, cg, cb, glow = 0;
            if (d >= bezel) {
                int c = frost[sy + clamp((int) (x + halfW + pxx), sw)];
                cr = c >> 16 & 255;
                cg = c >> 8 & 255;
                cb = c & 255;
            } else {
                float t = d <= 0 ? 1 : 1 - d * invBezel;
                float ft = t * PUSH_N;
                int pi = (int) ft;
                float push = bezel * (pi >= PUSH_N ? PUSH[PUSH_N] : PUSH[pi] + (PUSH[pi + 1] - PUSH[pi]) * (ft - pi));
                if (pxx < 0) nx = -nx;
                if (py < 0) ny = -ny;
                float cx = x + halfW + pxx;
                float clear = t * t * (3 - 2 * t);
                // Red bends a little less than blue: the faint colour fringe of real glass.
                cr = sample(clearPx, frost, sw, sh, cx - nx * push * 0.93f, cy - ny * push * 0.93f, clear, 16);
                cg = sample(clearPx, frost, sw, sh, cx - nx * push, cy - ny * push, clear, 8);
                cb = sample(clearPx, frost, sw, sh, cx - nx * push * 1.07f, cy - ny * push * 1.07f, clear, 0);
                glow = Math.round(34 * t * t * t);
            }
            // Colours behind glass look richer, not greyer.
            int lum = cr * 77 + cg * 151 + cb * 28 >> 8;
            cr = lum + ((cr - lum) * 310 >> 8);
            cg = lum + ((cg - lum) * 310 >> 8);
            cb = lum + ((cb - lum) * 310 >> 8);
            cr = (cr * keep + baseR >> 8) + glow;
            cg = (cg * keep + baseG >> 8) + glow;
            cb = (cb * keep + baseB >> 8) + glow;
            cr = cr < 0 ? 0 : cr > 255 ? 255 : cr;
            cg = cg < 0 ? 0 : cg > 255 ? 255 : cg;
            cb = cb < 0 ? 0 : cb > 255 ? 255 : cb;
            out[o] = 0xFF000000 | cr << 16 | cg << 8 | cb;
        }
    }

    private static int clamp(int v, int size) {
        return v < 0 ? 0 : v >= size ? size - 1 : v;
    }

    /** One channel, bilinear, between the frosted ({@code clear} 0) and the clear picture (1). */
    private static int sample(int[] c, int[] frost, int sw, int sh, float x, float y, float clear, int shift) {
        x -= 0.5f;
        y -= 0.5f;
        int x0 = (int) x;
        if (x < x0) x0--;
        int y0 = (int) y;
        if (y < y0) y0--;
        float fx = x - x0, fy = y - y0;
        int xa = x0 < 0 ? 0 : x0 >= sw ? sw - 1 : x0;
        int xb = x0 + 1 < 0 ? 0 : x0 + 1 >= sw ? sw - 1 : x0 + 1;
        int ya = (y0 < 0 ? 0 : y0 >= sh ? sh - 1 : y0) * sw;
        int yb = (y0 + 1 < 0 ? 0 : y0 + 1 >= sh ? sh - 1 : y0 + 1) * sw;
        float top = (c[ya + xa] >> shift & 255) * (1 - fx) + (c[ya + xb] >> shift & 255) * fx;
        float low = (c[yb + xa] >> shift & 255) * (1 - fx) + (c[yb + xb] >> shift & 255) * fx;
        float sharp = top + (low - top) * fy;
        float soft = frost[ya + xa] >> shift & 255;
        return (int) (soft + (sharp - soft) * clear + 0.5f);
    }
}
