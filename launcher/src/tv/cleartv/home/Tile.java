package tv.cleartv.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.media.tv.TvInputManager;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.Locale;

/**
 * One tile, drawn in one pass. An app is a rounded card (banner, or icon on its own colour) with
 * light on its edge; an input is a name with a small plug, straight on the glass. The focus is
 * not drawn here: it is the lens of the {@link GlassPanel} the tile sits in.
 */
final class Tile extends View implements GlassPanel.Target {
    private static final float FOCUS_SCALE = 1.08f;

    final Item item;
    final String kind;
    private final CharSequence title;
    private final int cardW, cardH, labelH;
    private final boolean app, labelAlways, labelOnFocus;
    private final float radius, stroke, frame;
    private final RectF card = new RectF(), box = new RectF();
    private final Path clip = new Path();
    private final Path shape = new Path();
    private final Matrix matrix = new Matrix();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gloss = new Paint();
    private final Paint sweep = new Paint();
    private final Paint mark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint inner = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint under = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final int accent;
    private boolean moving;
    private final AfterglowTile afterglow;
    /** App logos › Accent colour: the logo's mask in {@link #monoPaint} on a card of glass. */
    private final boolean themed;
    /** How many of a folder's apps its tile shows. */
    static final int MINIS = 4;
    private final Paint monoCard = new Paint(), monoFocus = new Paint();
    private final Paint monoPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF monoBox = new RectF();
    private CharSequence underText;
    private int filledWith = 1;
    private LinearGradient sweepLight;
    /** The light that runs over a card when it takes the focus, 0 to 1; 1 is gone. */
    private float swept = 1;
    private ValueAnimator sweeping;

    Tile(Context c, Item item, String kind, CharSequence title, int cardW, int cardH,
            String labels, int accent) {
        super(c);
        this.item = item;
        this.kind = kind;
        this.title = title;
        this.accent = accent;
        app = Catalog.isApp(kind);
        afterglow = app && item.members == null && "afterglow".equals(Config.get(c).get(Config.TILE_STYLE))
                ? new AfterglowTile(c, item.id, title, accent) : null;
        themed = app && afterglow == null && "accent".equals(Config.get(c).get(Config.LOGOS));
        if (themed || item.members != null) {
            // A thin sheet of glass with a breath of the accent: the dock's bent picture shows through
            // it, and moves behind it while the row glides, at no cost.
            int tint = Pixels.mix(accent, 0xFFFFFFFF, 0.45f) & 0x00FFFFFF;
            monoCard.setShader(new LinearGradient(0, 0, 0, cardH, 0x36000000 | tint, 0x14000000 | tint, Shader.TileMode.CLAMP));
            monoFocus.setShader(new LinearGradient(0, 0, 0, cardH, 0x24FFFFFF, 0x05FFFFFF, Shader.TileMode.CLAMP));
            monoPaint.setColor(Ui.TEXT);
        }
        labelAlways = "always".equals(labels);
        labelOnFocus = "focus".equals(labels);
        labelH = app && afterglow == null && (labelAlways || labelOnFocus) ? Ui.dp(c, 32) : 0;
        stroke = Ui.dp(c, 2);
        frame = Ui.dp(c, 5.5f);

        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(stroke);
        ring.setColor(accent);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(Math.max(1, Ui.dp(c, 1)));
        mark.setStyle(Paint.Style.STROKE);
        mark.setStrokeWidth(Ui.dp(c, 1.5f));
        mark.setStrokeJoin(Paint.Join.ROUND);
        mark.setStrokeCap(Paint.Cap.ROUND);
        inner.setColor(Ui.TEXT);
        inner.setTypeface(Ui.BOLD);
        inner.setTextSize(Ui.dp(c, app ? 14 : 15));
        under.setColor(Ui.TEXT);
        under.setTypeface(Ui.BOLD);
        under.setTextAlign(Paint.Align.CENTER);
        under.setTextSize(Ui.dp(c, 13.5f));
        under.setShadowLayer(Ui.dp(c, 4), 0, Ui.dp(c, 1), 0x66000000);

        if (app) {
            this.cardW = cardW;
        } else {
            // An input is as wide as its name, within reason.
            int want = Math.round(inner.measureText(title, 0, title.length())) + Ui.dp(c, 18 * 2 + 18 + 9);
            this.cardW = Math.max(Ui.dp(c, 112), Math.min(Ui.dp(c, 240), want));
        }
        this.cardH = cardH;
        radius = app ? cardH * 0.19f : cardH / 2f;

        setFocusable(true);
        setClickable(true);
        setLongClickable(true);
        // The lens is the highlight; Android 8+ would draw its own over the tile too.
        Ui.noHighlight(this);
        setContentDescription(title);
        // Each card is cached in its own GPU layer so unfocused tiles draw as one textured quad
        // during dock glides instead of replaying clipPath + gradients + logos every frame.
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    void setMoving(boolean on) {
        moving = on;
        invalidate();
    }

    @Override
    public float lens(RectF out) {
        out.set(0, 0, cardW, cardH);
        if (!app) return radius;
        float s = getScaleX(), grow = cardW * (s - 1) / 2, rise = cardH * (s - 1) / 2;
        out.inset(-grow - frame, -rise - frame);
        return radius * s + frame;
    }

    @Override
    public float lensMix() {
        if (!app) return GlassPanel.SOLID;
        // Clear glass around a glass card; white needs less, or a white logo would not read on it.
        return themed || item.members != null ? accent == 0xFFFFFFFF ? 0.20f : 0.34f : 0.68f;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(cardW, cardH + labelH);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        card.set(0, 0, cardW, cardH);
        clip.reset();
        clip.addRoundRect(card, radius, radius, Path.Direction.CW);
        if (afterglow != null) afterglow.resize(cardW, cardH);
        if (labelH > 0) {
            // Keep label + shadow inside the hardware layer bounds.
            float room = Math.max(0, cardW - Ui.dp(getContext(), 8));
            underText = TextUtils.ellipsize(title, under, room, TextUtils.TruncateAt.END);
        }
        edge.setShader(new LinearGradient(0, 0, cardW * 0.6f, cardH,
                new int[] {0x8CFFFFFF, 0x2EFFFFFF, 0x14FFFFFF, 0x4DFFFFFF},
                new float[] {0f, 0.35f, 0.7f, 1f}, Shader.TileMode.CLAMP));
        gloss.setShader(new LinearGradient(0, 0, 0, cardH * 0.5f, 0x24FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        sweepLight = new LinearGradient(0, 0, cardW * 0.45f, cardH * 0.35f,
                new int[] {0x00FFFFFF, 0x52FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP);
        sweep.setShader(sweepLight);
        setPivotX(cardW / 2f);
        setPivotY(cardH / 2f);
    }

    @Override
    protected void onFocusChanged(boolean focused, int direction, Rect previous) {
        super.onFocusChanged(focused, direction, previous);
        if (app) {
            animate().cancel();
            float to = focused ? FOCUS_SCALE : 1f;
            animate().scaleX(to).scaleY(to).setDuration(focused ? 190 : 120)
                    // no overshoot: the lens follows the tile and would reach past it
                    .setInterpolator(focused ? new DecelerateInterpolator(1.6f) : new DecelerateInterpolator())
                    .start();
            if (sweeping != null) sweeping.cancel();
            swept = 1;
            if (focused) {
                sweeping = ValueAnimator.ofFloat(0f, 1f);
                sweeping.setDuration(440);
                sweeping.setStartDelay(30);
                sweeping.setInterpolator(new DecelerateInterpolator(1.4f));
                sweeping.addUpdateListener(a -> {
                    swept = (Float) a.getAnimatedValue();
                    invalidate();
                });
                sweeping.start();
            }
        }
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (sweeping != null) sweeping.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (app) drawApp(canvas);
        else drawInput(canvas);
        if (moving) {
            float half = stroke / 2;
            ring.setColor(!app && isFocused() ? Ui.ink(accent) : accent);
            ring.setPathEffect(new DashPathEffect(new float[] {stroke * 4, stroke * 2.5f}, 0));
            canvas.drawRoundRect(half, half, cardW - half, cardH - half, radius - half, radius - half, ring);
            drawArrows(canvas);
        }
    }

    private void drawApp(Canvas canvas) {
        canvas.save();
        canvas.clipPath(clip);
        if (afterglow != null) afterglow.draw(canvas, item.icon, cardW, cardH);
        else if (item.members != null) drawFolder(canvas);
        else drawArt(canvas, item);
        canvas.drawRect(0, 0, cardW, cardH * 0.5f, gloss);
        if (swept < 1) {
            matrix.setTranslate(-cardW * 0.6f + cardW * 1.9f * swept, 0);
            sweepLight.setLocalMatrix(matrix);
            canvas.drawRect(card, sweep);
        }
        if (moving) canvas.drawColor(0x8C000000);
        canvas.restore();

        float half = edge.getStrokeWidth() / 2;
        canvas.drawRoundRect(half, half, cardW - half, cardH - half, radius - half, radius - half, edge);
        if (labelH > 0 && underText != null && (labelAlways || labelOnFocus && isFocused())) {
            canvas.drawText(underText, 0, underText.length(), cardW / 2f, cardH + labelH - Ui.dp(getContext(), 9), under);
        }
    }

    private void drawArt(Canvas canvas, Item item) {
        Drawable banner = item.banner;
        if (themed && item.mono != null) {
            drawMono(canvas, item);
        } else if (banner != null) {
            // Banners may have transparent corners or parts: they sit on a dark card.
            canvas.drawColor(Ui.SURFACE);
            banner.setBounds(0, 0, cardW, cardH);
            banner.draw(canvas);
        } else {
            drawIconCard(canvas, item);
        }
    }

    /** A folder: a card of glass with its first apps on it, small, two by two. */
    private void drawFolder(Canvas canvas) {
        canvas.drawRect(card, isFocused() ? monoFocus : monoCard);
        float gap = cardH * 0.07f, h = (cardH * 0.80f - gap) / 2, s = h / cardH, w = cardW * s;
        float left = (cardW - 2 * w - gap) / 2, top = cardH * 0.10f;
        for (int i = 0; i < Math.min(MINIS, item.members.size()); i++) {
            canvas.save();
            canvas.translate(left + (i % 2) * (w + gap), top + (i / 2) * (h + gap));
            canvas.scale(s, s);
            canvas.clipPath(clip);
            drawArt(canvas, item.members.get(i));
            canvas.restore();
        }
    }

    /**
     * An app without a TV banner: its icon on a card in the icon's own colour. An icon on a plain
     * square is drawn as a large rounded plate cut close to its logo (Logo.plate), so a small logo
     * on white does not sit lost in the middle of the card.
     */
    private void drawIconCard(Canvas canvas, Item item) {
        Drawable icon = item.icon;
        int color = item.backgroundColor == 0 || item.backgroundColor == FocusColor.FALLBACK
                ? 0xFF3A3F4B : item.backgroundColor;
        if (filledWith != color) {
            filledWith = color;
            fill.setShader(new LinearGradient(0, 0, 0, cardH, Pixels.mix(color, 0xFFFFFFFF, 0.30f),
                    Pixels.mix(color, 0xFF000000, 0.12f), Shader.TileMode.CLAMP));
        }
        canvas.drawRect(card, fill);
        Drawable plate = item.plate;
        if (plate != null) icon = plate;
        if (icon == null) return;
        int size = cardH * (plate != null ? 72 : 56) / 100;
        int left = (cardW - size) / 2, top = (cardH - size) / 2;
        icon.setBounds(left, top, left + size, top + size);
        icon.draw(canvas);
    }

    /** App logos › Accent colour: a card of glass with the logo's mask on it in white. */
    private void drawMono(Canvas canvas, Item item) {
        boolean focused = isFocused();
        canvas.drawRect(card, focused ? monoFocus : monoCard);
        if (item.monoSquare) {
            float size = cardH * 0.66f;
            monoBox.set((cardW - size) / 2, (cardH - size) / 2, (cardW + size) / 2, (cardH + size) / 2);
        } else {
            monoBox.set(0, 0, cardW, cardH);
        }
        canvas.drawBitmap(item.mono, null, monoBox, monoPaint);
    }

    private void drawInput(Canvas canvas) {
        boolean on = isFocused();
        int ink = on ? Ui.ink(accent) : Ui.TEXT;
        boolean connected = item.state == TvInputManager.INPUT_STATE_CONNECTED;
        float density = getResources().getDisplayMetrics().density;
        float w = 18 * density, gap = 9 * density;
        inner.setColor(ink);
        inner.setShadowLayer(on ? 0 : 4 * density, 0, density, 0x59000000);
        CharSequence s = TextUtils.ellipsize(title, inner, cardW - w - gap - 32 * density, TextUtils.TruncateAt.END);
        float total = w + gap + inner.measureText(s, 0, s.length());
        float x = (cardW - total) / 2, mid = cardH / 2f;
        mark.setColor(ink);
        shape.reset();
        if (title.toString().toUpperCase(Locale.ROOT).contains("HDMI") || item.id.contains("HW") && !isPlain()) {
            // The socket as seen from behind the TV: flat top, slanted lower corners.
            float h = 9 * density;
            shape.moveTo(x, mid - h / 2);
            shape.lineTo(x + w, mid - h / 2);
            shape.lineTo(x + w, mid + h * 0.1f);
            shape.lineTo(x + w * 0.80f, mid + h / 2);
            shape.lineTo(x + w * 0.20f, mid + h / 2);
            shape.lineTo(x, mid + h * 0.1f);
            shape.close();
            canvas.drawPath(shape, mark);
            canvas.drawLine(x + w * 0.28f, mid - h * 0.06f, x + w * 0.72f, mid - h * 0.06f, mark);
        } else {
            float h = 11 * density;
            box.set(x, mid - h * 0.62f, x + w, mid + h * 0.38f);
            canvas.drawRoundRect(box, 2.5f * density, 2.5f * density, mark);
            canvas.drawLine(x + w * 0.3f, mid + h * 0.66f, x + w * 0.7f, mid + h * 0.66f, mark);
        }
        if (connected) {
            // Ringed in black or white, so the green shows on glass of any colour.
            float cx = x + w, cy = mid - 5.5f * density;
            fill.setShader(null);
            fill.setColor(on && ink == 0xFF000000 ? 0xFFFFFFFF : 0xFF10241A);
            canvas.drawCircle(cx, cy, 5 * density, fill);
            fill.setColor(0xFF30D158);
            canvas.drawCircle(cx, cy, 3.5f * density, fill);
        }
        canvas.drawText(s, 0, s.length(), x + w + gap, mid - (inner.ascent() + inner.descent()) / 2, inner);
    }

    /** Analogue and tuner inputs have no HDMI plug. */
    private boolean isPlain() {
        String t = title.toString().toUpperCase(Locale.ROOT);
        return t.startsWith("AV") || t.contains("COMPOSITE") || t.contains("TV") || t.contains("TUNER");
    }

    private void drawArrows(Canvas canvas) {
        float h = Math.max(cardH / 6f, Ui.dp(getContext(), 9)), w = h * 0.7f, mid = cardH / 2f, pad = h * 0.8f;
        inner.setColor(!app && isFocused() ? Ui.ink(accent) : Ui.TEXT);
        inner.setStyle(Paint.Style.FILL);
        shape.reset();
        shape.moveTo(pad, mid);
        shape.lineTo(pad + w, mid - h / 2);
        shape.lineTo(pad + w, mid + h / 2);
        shape.close();
        shape.moveTo(cardW - pad, mid);
        shape.lineTo(cardW - pad - w, mid - h / 2);
        shape.lineTo(cardW - pad - w, mid + h / 2);
        shape.close();
        canvas.drawPath(shape, inner);
    }
}
