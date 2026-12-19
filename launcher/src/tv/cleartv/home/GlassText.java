package tv.cleartv.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.Layout;
import android.text.Spanned;
import android.text.style.CharacterStyle;
import android.view.ViewTreeObserver;
import android.widget.TextView;

/**
 * Text cut out of frosted glass: the letters show the wallpaper behind them, blurred and
 * brightened, with a line of light along their top edges and a soft shadow underneath. Used for
 * the large clock. The glass is computed once per minute (or when the wallpaper or the place
 * changes), from the same {@link Glass.Source} as the docks.
 *
 * <p>Falls back to plain text without a source (a plain background, Glass effect › Simple) and
 * for styled text (the small AM/PM of the 12-hour clock).
 */
final class GlassText extends TextView implements ViewTreeObserver.OnPreDrawListener {
    private final float density;
    private final Path path = new Path(), empty = new Path();
    private final RectF bounds = new RectF();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix = new Matrix();
    private final int[] at = new int[2];
    private boolean glass = true;
    private Bitmap frosted;
    private int[] px = new int[0];
    private String seenText;
    private int seenGeneration = -1, seenX, seenY;
    private float seenSize;

    GlassText(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        rim.setStyle(Paint.Style.STROKE);
        shade.setStyle(Paint.Style.STROKE);
        // The letters are paths: rasterised again for every frame of the window, they cost the
        // GPU of this TV more than the docks. In their own layer they are drawn once a minute.
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    /** Off: plain text, as Glass effect › Simple wants it. */
    void setGlass(boolean on) {
        if (glass == on) return;
        glass = on;
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnPreDrawListener(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnPreDrawListener(this);
        super.onDetachedFromWindow();
    }

    /** A new wallpaper changes the glass without touching this view. */
    @Override
    public boolean onPreDraw() {
        // Plain text has no glass to bring up to date: asking for a frame here would ask again
        // in that frame, for ever.
        if (glass && seenGeneration != Glass.generation && isShown() && !plain()) {
            invalidate();
        }
        return true;
    }

    private boolean plain() {
        CharSequence t = getText();
        Layout layout = getLayout();
        return !glass || Glass.source() == null || layout == null || layout.getLineCount() != 1
                || t.length() == 0
                // Only styling counts: an editable buffer always carries TextView's own watchers.
                || t instanceof Spanned && ((Spanned) t).getSpans(0, t.length(), CharacterStyle.class).length > 0;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (plain()) {
            super.onDraw(canvas);
            return;
        }
        Layout layout = getLayout();
        String text = getText().toString();
        float x = getCompoundPaddingLeft() + layout.getLineLeft(0);
        float y = getExtendedPaddingTop() + layout.getLineBaseline(0);
        Paint paint = getPaint();
        path.reset();
        paint.getTextPath(text, 0, text.length(), x, y, path);
        // Variable fonts overlap their contours (the bar of a 4 crosses its stem): merged, the
        // edge light runs only around the outside.
        path.op(empty, Path.Op.UNION);
        path.computeBounds(bounds, true);
        if (bounds.width() < 2 || bounds.height() < 2) {
            super.onDraw(canvas);
            return;
        }
        getLocationInWindow(at);
        frost(text, paint.getTextSize());

        // A soft shadow: the letters seem to float a little above the picture.
        float drop = 3 * density;
        canvas.save();
        canvas.translate(0, drop);
        for (int i = 3; i >= 1; i--) {
            shade.setStrokeWidth(i * 4 * density);
            shade.setColor((0x12 - i * 3) << 24);
            canvas.drawPath(path, shade);
        }
        canvas.restore();

        // The glass itself.
        matrix.setScale(Glass.SCALE, Glass.SCALE);
        matrix.postTranslate((float) Math.floor(bounds.left), (float) Math.floor(bounds.top));
        BitmapShader shader = new BitmapShader(frosted, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        shader.setLocalMatrix(matrix);
        fill.setShader(shader);
        canvas.drawPath(path, fill);

        // Light along the top edges, a fainter one along the bottom: a rounded, thick glass.
        rim.setStrokeWidth(1.3f * density);
        rim.setShader(new LinearGradient(0, bounds.top, 0, bounds.bottom,
                new int[] {0xD9FFFFFF, 0x33FFFFFF, 0x14FFFFFF, 0x66FFFFFF},
                new float[] {0f, 0.35f, 0.7f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawPath(path, rim);
    }

    /** The picture under the letters, frosted and lit; computed again only when something moved. */
    private void frost(String text, float size) {
        Glass.Source s = Glass.source();
        int left = (int) Math.floor(bounds.left), top = (int) Math.floor(bounds.top);
        int sx = at[0] + left, sy = at[1] + top;
        if (frosted != null && seenGeneration == Glass.generation && text.equals(seenText)
                && seenX == sx && seenY == sy && seenSize == size) {
            return;
        }
        seenGeneration = Glass.generation;
        seenText = text;
        seenX = sx;
        seenY = sy;
        seenSize = size;
        int w = Math.max(2, (int) Math.ceil((bounds.right - left) / Glass.SCALE) + 1);
        int h = Math.max(2, (int) Math.ceil((bounds.bottom - top) / Glass.SCALE) + 1);
        if (px.length < w * h) px = new int[w * h];
        milk(px, w, h, s, sx / Glass.SCALE, sy / Glass.SCALE);
        if (frosted == null || frosted.getWidth() != w || frosted.getHeight() != h) {
            if (frosted != null) frosted.recycle();
            frosted = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        }
        frosted.setPixels(px, 0, w, 0, 0, w, h);
    }

    /**
     * Fills {@code out} ({@code w}x{@code h}) with the frosted source from {@code x},{@code y}
     * on: richer colour, lifted towards white, brightest at the top. Plain arithmetic.
     */
    static void milk(int[] out, int w, int h, Glass.Source s, int x, int y) {
        for (int j = 0; j < h; j++) {
            int sy = Math.max(0, Math.min(s.h - 1, y + j)) * s.w;
            // 0.56 of white at the top, 0.40 at the bottom
            int white = Math.round(256 * (0.56f - 0.16f * j / Math.max(1, h - 1)));
            int keep = 256 - white;
            int add = 255 * white;
            for (int i = 0; i < w; i++) {
                int c = s.frost[sy + Math.max(0, Math.min(s.w - 1, x + i))];
                int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
                int lum = r * 77 + g * 151 + b * 28 >> 8;
                r = lum + ((r - lum) * 330 >> 8);
                g = lum + ((g - lum) * 330 >> 8);
                b = lum + ((b - lum) * 330 >> 8);
                r = r < 0 ? 0 : r > 255 ? 255 : r;
                g = g < 0 ? 0 : g > 255 ? 255 : g;
                b = b < 0 ? 0 : b > 255 ? 255 : b;
                out[j * w + i] = 0xFF000000 | (r * keep + add >> 8) << 16
                        | (g * keep + add >> 8) << 8 | (b * keep + add >> 8);
            }
        }
    }
}
