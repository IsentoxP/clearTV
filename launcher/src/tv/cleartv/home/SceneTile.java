package tv.cleartv.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

/** One built-in picture in the strip of Options › Picture: a small rounded view of it, its name below. */
final class SceneTile extends View implements GlassPanel.Target {
    final String scene;
    private final String name;
    private final boolean current;
    private final int w, h, labelH;
    private final float radius, frame;
    private final RectF card = new RectF();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    /** {@code current}: the picture in use, marked with a tick. */
    SceneTile(Context c, String scene, String name, boolean current) {
        super(c);
        this.scene = scene;
        this.name = name;
        this.current = current;
        w = Ui.dp(c, 144);
        h = Ui.dp(c, 81);
        labelH = Ui.dp(c, 30);
        radius = Ui.dp(c, 15);
        frame = Ui.dp(c, 5);
        card.set(0, 0, w, h);
        fill.setColor(Ui.SURFACE);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(Math.max(1, Ui.dp(c, 1)));
        edge.setColor(0x40FFFFFF);
        text.setTypeface(Ui.BOLD);
        text.setTextSize(Ui.dp(c, 13));
        text.setTextAlign(Paint.Align.CENTER);
        setFocusable(true);
        setClickable(true);
        setContentDescription(name);
        Ui.noHighlight(this);
    }

    void show(Bitmap b) {
        if (b == null) return;
        BitmapShader s = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix m = new Matrix();
        m.setScale(w / (float) b.getWidth(), h / (float) b.getHeight());
        s.setLocalMatrix(m);
        fill.setColor(0xFFFFFFFF);
        fill.setShader(s);
        invalidate();
    }

    @Override
    public float lens(RectF out) {
        out.set(-frame, -frame, w + frame, h + frame);
        return radius + frame;
    }

    @Override
    public float lensMix() {
        return 0.68f;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(w, h + labelH);
    }

    @Override
    protected void onFocusChanged(boolean on, int direction, android.graphics.Rect previous) {
        super.onFocusChanged(on, direction, previous);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawRoundRect(card, radius, radius, fill);
        float half = edge.getStrokeWidth() / 2;
        canvas.drawRoundRect(half, half, w - half, h - half, radius - half, radius - half, edge);
        text.setColor(isFocused() ? Ui.TEXT : 0xBFFFFFFF);
        CharSequence s = TextUtils.ellipsize(current ? "✓ " + name : name, text, w, TextUtils.TruncateAt.END);
        canvas.drawText(s, 0, s.length(), w / 2f, h + labelH - Ui.dp(getContext(), 9), text);
    }
}
