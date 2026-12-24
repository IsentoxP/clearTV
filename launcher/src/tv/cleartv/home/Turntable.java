package tv.cleartv.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.os.SystemClock;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

/**
 * The screensaver's picture of what plays: the cover as a sleeve and a record that slides out of
 * it and turns. A pause or a new title sends the record back into its sleeve first. Everything is
 * painted once per title on the io thread ({@link #paint}); turning only moves a finished
 * picture, at every second frame of the TV, and nothing runs while the record is in the sleeve.
 */
final class Turntable extends FrameLayout {
    /** In dp: the sleeve, the record, the room for the sleeve's shadow, how far the record comes out. */
    static final int COVER = 270, DISC = 256, ROOM = 26, OUT = 116;
    /** Degrees per second. A real record turns five times as fast, too restless for a dark room. */
    private static final float SPEED = 40;
    private static final long SLIDE = 1100, BACK = 500, FADE = 500;

    /** The painted pictures of one title. */
    static final class Art {
        final Bitmap cover, disc, sheen;
        /** The cover's own colour, for the light around it. */
        final int color;

        Art(Bitmap cover, Bitmap disc, Bitmap sheen, int color) {
            this.cover = cover;
            this.disc = disc;
            this.sheen = sheen;
            this.color = color;
        }
    }

    private final FrameLayout record;
    private final ImageView disc, sheen, cover, old;
    private final Runnable frame = this::step, out = this::slideOut;
    private boolean plays, turning, odd, still, away;
    private float angle, speed;
    private long last;

    Turntable(Context c) {
        super(c);
        setClipChildren(false);
        record = new FrameLayout(c);
        disc = new ImageView(c);
        sheen = new ImageView(c);
        record.addView(disc);
        record.addView(sheen);
        cover = new ImageView(c);
        old = new ImageView(c);
        int d = dp(DISC), s = dp(COVER) + 2 * dp(ROOM);
        LayoutParams lp = new LayoutParams(d, d);
        lp.leftMargin = dp(ROOM) + (dp(COVER) - d) / 2;
        lp.topMargin = lp.leftMargin;
        record.setVisibility(INVISIBLE); // until it comes out: a sleeve that fades in would show it
        addView(record, lp);
        addView(cover, new LayoutParams(s, s));
        addView(old, new LayoutParams(s, s));
    }

    boolean empty() {
        return cover.getDrawable() == null;
    }

    /** Puts the record away, for a pause or because the next title is on its way. */
    void away() {
        away = true;
        removeCallbacks(out);
        record.animate().cancel();
        record.animate().translationX(0).setDuration(BACK).setInterpolator(new DecelerateInterpolator()).start();
    }

    /** The next title: its cover fades in over the last one, then its record comes out. */
    void set(Art a) {
        boolean first = empty();
        still = Ui.still(getContext());
        old.animate().cancel();
        if (first) {
            old.setImageDrawable(null);
            record.animate().cancel();
            record.setTranslationX(0);
            away = true;
            cover.setAlpha(0f);
            cover.animate().alpha(1f).setDuration(FADE).start();
        } else {
            old.setImageDrawable(cover.getDrawable());
            old.setAlpha(1f);
            old.animate().alpha(0f).setDuration(FADE).withEndAction(() -> old.setImageDrawable(null)).start();
        }
        cover.setImageBitmap(a.cover);
        disc.setImageBitmap(a.disc);
        sheen.setImageBitmap(a.sheen); // stays where it is while the record turns below it
        if (plays) comeOut(first ? 700 : FADE);
    }

    void plays(boolean on) {
        if (plays == on) return;
        plays = on;
        if (!on) away();
        else if (!empty()) comeOut(0);
    }

    private void comeOut(long wait) {
        removeCallbacks(out);
        postDelayed(out, wait);
    }

    private void slideOut() {
        away = false;
        record.setVisibility(VISIBLE);
        record.animate().cancel();
        record.animate().translationX(dp(OUT)).setDuration(SLIDE)
                .setInterpolator(new DecelerateInterpolator(2f)).start();
        if (turning || still) return;
        turning = true;
        odd = false;
        last = SystemClock.uptimeMillis();
        postOnAnimation(frame);
    }

    /** Off the screen: nothing moves and no picture stays in memory. */
    void clear() {
        plays = turning = false;
        speed = 0;
        removeCallbacks(out);
        removeCallbacks(frame);
        record.animate().cancel();
        old.animate().cancel();
        cover.animate().cancel();
        record.setTranslationX(0);
        record.setVisibility(INVISIBLE);
        for (ImageView v : new ImageView[] {disc, sheen, cover, old}) v.setImageDrawable(null);
    }

    private void step() {
        if (!turning) return;
        odd = !odd;
        if (!odd) {
            long now = SystemClock.uptimeMillis();
            float dt = Math.min(0.1f, (now - last) / 1000f);
            last = now;
            // it gathers speed and runs out like a real one
            speed += ((away ? 0 : SPEED) - speed) * Math.min(1, dt * (away ? 5 : 1.6f));
            if (away && speed < 1) {
                turning = false;
                speed = 0;
                return;
            }
            angle = (angle + speed * dt) % 360;
            disc.setRotation(angle);
        }
        postOnAnimation(frame);
    }

    private int dp(float v) {
        return Ui.dp(getContext(), v);
    }

    /** Paints sleeve and record from the title's picture. Not on the UI thread. */
    static Art paint(Context c, Bitmap from) {
        int size = Ui.dp(c, COVER), room = Ui.dp(c, ROOM), all = size + 2 * room;
        float d = Ui.dp(c, 1);
        Bitmap sleeve = Bitmap.createBitmap(all, all, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(sleeve);
        RectF box = new RectF(room, room, room + size, room + size);
        float r = 14 * d;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        p.setColor(0x80000000);
        p.setMaskFilter(new BlurMaskFilter(room * 0.6f, BlurMaskFilter.Blur.NORMAL));
        canvas.drawRoundRect(box, r, r, p);
        p.setMaskFilter(null);
        p.setColor(0xFF000000);
        p.setShader(fill(from, size, room, room));
        canvas.drawRoundRect(box, r, r, p);
        // the line of light the rest of the glass has
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(d);
        p.setShader(new LinearGradient(0, box.top, 0, box.bottom, 0x66FFFFFF, 0x14FFFFFF, Shader.TileMode.CLAMP));
        box.inset(d / 2, d / 2);
        canvas.drawRoundRect(box, r, r, p);

        int n = Ui.dp(c, DISC);
        float mid = n / 2f, edge = mid - 2 * d, label = mid * 0.4f;
        Bitmap disc = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        canvas = new Canvas(disc);
        p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        p.setColor(0xFF111113);
        canvas.drawCircle(mid, mid, edge, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(d * 0.5f);
        int i = 0;
        for (float at = label + 5 * d; at < edge - 3 * d; at += 1.7f * d, i++) {
            // a wider gap now and then, as between two songs
            boolean gap = i % 13 == 12;
            p.setColor(gap ? 0xFF070708 : i % 2 == 0 ? 0xFF1D1D20 : 0xFF17171A);
            p.setStrokeWidth(gap ? 1.6f * d : 0.5f * d);
            canvas.drawCircle(mid, mid, at, p);
        }
        p.setColor(0xFF3A3A3F);
        p.setStrokeWidth(d);
        canvas.drawCircle(mid, mid, edge - d / 2, p);
        p.setStyle(Paint.Style.FILL);
        int face = Math.round(2 * label);
        p.setShader(fill(from, face, mid - label, mid - label));
        canvas.drawCircle(mid, mid, label, p);
        p.setShader(null);
        p.setColor(0xFF0B0B0C);
        canvas.drawCircle(mid, mid, 4 * d, p);
        return new Art(sleeve, disc, sheen(c), color(from));
    }

    /** Two soft beams across the grooves, as a lamp leaves them on vinyl. */
    private static Bitmap sheen(Context c) {
        int n = Ui.dp(c, DISC);
        float mid = n / 2f, d = Ui.dp(c, 1), edge = mid - 2 * d, label = mid * 0.4f;
        Bitmap b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int off = 0x00FFFFFF, on = 0x3DFFFFFF;
        // from 3 o'clock, clockwise: one beam up right, its mirror image down left
        p.setShader(new SweepGradient(mid, mid, new int[] {off, off, on, off, off, on, off, off},
                new float[] {0f, 0.28f, 0.36f, 0.44f, 0.78f, 0.86f, 0.94f, 1f}));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(edge - label);
        new Canvas(b).drawCircle(mid, mid, (edge + label) / 2, p);
        return b;
    }

    /** The picture, cut to a square of {@code size} at {@code x},{@code y}. */
    private static BitmapShader fill(Bitmap from, int size, float x, float y) {
        Bitmap in = from;
        float s = size / (float) Math.min(in.getWidth(), in.getHeight());
        while (s < 0.5f) {
            in = Bitmap.createScaledBitmap(in, Math.max(1, in.getWidth() / 2), Math.max(1, in.getHeight() / 2), true);
            s = size / (float) Math.min(in.getWidth(), in.getHeight());
        }
        Matrix m = new Matrix();
        m.setScale(s, s);
        m.postTranslate(x + (size - in.getWidth() * s) / 2, y + (size - in.getHeight() * s) / 2);
        BitmapShader shader = new BitmapShader(in, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        shader.setLocalMatrix(m);
        return shader;
    }

    /** The mean of the picture, its colourful parts counting more, at an even brightness. */
    private static int color(Bitmap from) {
        Bitmap small = Bitmap.createScaledBitmap(from, 24, 24, true);
        int[] px = new int[24 * 24];
        small.getPixels(px, 0, 24, 0, 0, 24, 24);
        float r = 0, g = 0, b = 0, sum = 0;
        float[] hsv = new float[3];
        for (int c : px) {
            Color.colorToHSV(c, hsv);
            float w = 0.05f + hsv[1] * hsv[2];
            r += w * Color.red(c);
            g += w * Color.green(c);
            b += w * Color.blue(c);
            sum += w;
        }
        Color.colorToHSV(Color.rgb(Math.round(r / sum), Math.round(g / sum), Math.round(b / sum)), hsv);
        hsv[2] = 0.75f;
        return Color.HSVToColor(hsv);
    }
}
