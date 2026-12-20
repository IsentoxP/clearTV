package tv.cleartv.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The weather line under the clock: a small tinted glass picture, the temperature in the same
 * frosted glass as the clock ({@link GlassText}) and the words in the style of the date. Gone
 * while there is nothing to show. It takes the focus; OK opens the forecast ({@link Forecast}).
 */
final class WeatherView extends LinearLayout {
    private final Icon icon;
    final GlassText temp;
    private final TextView words;
    private Weather.Now shown;
    private final int padH, padV;

    WeatherView(Context c) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setClipChildren(false);
        setClipToPadding(false);
        icon = new Icon(c);
        temp = new GlassText(c);
        temp.setTextColor(Ui.TEXT);
        temp.setTypeface(Ui.MEDIUM);
        temp.setIncludeFontPadding(false);
        temp.setFontFeatureSettings("tnum");
        temp.setLetterSpacing(-0.02f);
        temp.setShadowLayer(Ui.dp(c, 10), 0, Ui.dp(c, 2), 0x40000000);
        words = Ui.text(c, 15, 0xD9FFFFFF, Ui.BOLD);
        words.setShadowLayer(Ui.dp(c, 8), 0, Ui.dp(c, 1), 0x4D000000);
        addView(icon);
        addView(temp, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        addView(words, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        // The padding is always there, so the focus ring does not move the line; Home pulls the
        // line back by as much with negative margins.
        padH = Ui.dp(c, 16);
        padV = Ui.dp(c, 6);
        setPadding(padH, padV, padH, padV);
        setFocusable(true);
        setClickable(true);
        Ui.noHighlight(this);
        setVisibility(GONE);
        look(true);
    }

    int padH() {
        return padH;
    }

    int padV() {
        return padV;
    }

    @Override
    protected void onFocusChanged(boolean has, int direction, Rect previous) {
        super.onFocusChanged(has, direction, previous);
        if (has) {
            int accent = Config.get(getContext()).accent();
            GradientDrawable ring = Ui.round(0x1FFFFFFF, Ui.dp(getContext(), 999));
            ring.setStroke(Ui.dp(getContext(), 2), (accent & 0x00FFFFFF) | 0xCC000000);
            setBackground(ring);
        } else {
            setBackground(null);
        }
    }

    /** Large: under the big centred clock. Small: under the date in the corner. */
    void look(boolean large) {
        Context c = getContext();
        int size = Ui.dp(c, large ? 40 : 30);
        LayoutParams lp = new LayoutParams(size, size);
        lp.rightMargin = Ui.dp(c, large ? 14 : 10);
        icon.setLayoutParams(lp);
        temp.setTextSize(TypedValue.COMPLEX_UNIT_SP, large ? 44 : 32);
        words.setAllCaps(large);
        words.setLetterSpacing(large ? 0.16f : 0f);
        words.setTextSize(TypedValue.COMPLEX_UNIT_SP, large ? 15 : 14);
        ((LayoutParams) words.getLayoutParams()).leftMargin = Ui.dp(c, large ? 18 : 12);
        requestLayout();
    }

    void setGlass(boolean on) {
        temp.setGlass(on);
    }

    Weather.Now shown() {
        return shown;
    }

    /** Shows {@code now}, or hides the line for null or an answer too old to trust. */
    void show(Weather.Now now, long wallClock) {
        if (now == null || !now.fresh(wallClock)) {
            shown = null;
            setVisibility(GONE);
            return;
        }
        if (shown == null || !now.encode().equals(shown.encode())) {
            shown = now;
            icon.set(Weather.kind(now.code), now.day);
            temp.setText(Weather.degrees(now.temp));
            words.setText(getContext().getString(words(now.code)));
        }
        setVisibility(VISIBLE);
    }

    /** WMO weather code -> the words next to the temperature. */
    static int words(int code) {
        if (code == 0) return R.string.weather_clear;
        if (code == 1) return R.string.weather_mostly_clear;
        if (code == 2) return R.string.weather_partly;
        if (code == 3) return R.string.weather_cloudy;
        if (code == 45 || code == 48) return R.string.weather_fog;
        if (code >= 51 && code <= 57) return R.string.weather_drizzle;
        if (code >= 61 && code <= 67) return R.string.weather_rain;
        if (code >= 80 && code <= 82) return R.string.weather_showers;
        if (code >= 71 && code <= 77 || code == 85 || code == 86) return R.string.weather_snow;
        if (code >= 95) return R.string.weather_storm;
        return R.string.weather_cloudy;
    }

    /**
     * The picture, drawn as tinted glass like the lens: milky inside, a line of light along the
     * edges, and a muted colour where the weather has one (a warm sun, blue drops, white flakes,
     * a yellow flash, pale fog, a moon at night). Not animated: the paths and shaders are built
     * when the weather changes, and the view sits in its own layer, so it draws once per change.
     */
    static final class Icon extends View {
        private static final int SUN_IN = 0xF2FFE9A8, SUN_OUT = 0xCCFFB24A, SUN_GLOW = 0x66FFB040;
        private static final int SUN_RAY = 0xD9FFCB78;
        private static final int MOON_IN = 0xEBF6F2E4, MOON_OUT = 0xB3C9D3EC, MOON_GLOW = 0x40B8C8FF;
        private static final int CLOUD = 0x6BFFFFFF, CLOUD_DARK = 0x5CC4CEDD;
        private static final int DROP_IN = 0xE68FC8FF, DROP_OUT = 0xD9478FE6;
        private static final int FLAKE = 0xF2FFFFFF, FOG = 0xB8D2D6DC;
        private static final int BOLT_IN = 0xF2FFE58A, BOLT_OUT = 0xE6F5B82E;

        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint colour = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path sun = new Path(), cloud = new Path(), rays = new Path(), drops = new Path();
        private final Path bolt = new Path(), tmp = new Path();
        private final RectF r = new RectF();
        private int kind = Weather.CLOUDY;
        private boolean day = true;
        private int builtFor = -1;

        Icon(Context c) {
            super(c);
            rim.setStyle(Paint.Style.STROKE);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeCap(Paint.Cap.ROUND);
            shadow.setColor(0x22000000);
            setLayerType(LAYER_TYPE_HARDWARE, null);
        }

        void set(int kind, boolean day) {
            if (this.kind == kind && this.day == day) return;
            this.kind = kind;
            this.day = day;
            builtFor = -1;
            invalidate();
        }

        private void build(float s) {
            sun.reset();
            cloud.reset();
            rays.reset();
            drops.reset();
            bolt.reset();
            glow.setShader(null);
            body.setShader(null);
            colour.setShader(null);
            boolean withSun = kind == Weather.CLEAR || kind == Weather.PARTLY;
            boolean withCloud = kind != Weather.CLEAR;
            float d = s / 40f;
            rim.setStrokeWidth(1.3f * d * 1.2f);
            rim.setShader(new LinearGradient(0, 0, 0, s, new int[] {0xE6FFFFFF, 0x40FFFFFF, 0x80FFFFFF},
                    new float[] {0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
            line.setStrokeWidth(2.4f * d);
            if (withSun) {
                float cx = withCloud ? s * 0.36f : s * 0.5f, cy = withCloud ? s * 0.34f : s * 0.5f;
                float rad = withCloud ? s * 0.2f : s * 0.27f;
                if (day) {
                    sun.addCircle(cx, cy, rad, Path.Direction.CW);
                    if (!withCloud) {
                        for (int i = 0; i < 8; i++) {
                            double a = Math.PI / 4 * i;
                            float in = rad * 1.35f, out = rad * 1.75f;
                            rays.moveTo(cx + (float) Math.cos(a) * in, cy + (float) Math.sin(a) * in);
                            rays.lineTo(cx + (float) Math.cos(a) * out, cy + (float) Math.sin(a) * out);
                        }
                    }
                    body.setShader(new RadialGradient(cx - rad * 0.3f, cy - rad * 0.3f, rad * 1.3f,
                            SUN_IN, SUN_OUT, Shader.TileMode.CLAMP));
                    glow.setShader(new RadialGradient(cx, cy, rad * 1.8f,
                            new int[] {SUN_GLOW, 0x00FFB040}, new float[] {0.35f, 1f}, Shader.TileMode.CLAMP));
                } else {
                    sun.addCircle(cx, cy, rad * 1.15f, Path.Direction.CW);
                    tmp.reset();
                    tmp.addCircle(cx + rad * 0.65f, cy - rad * 0.45f, rad * 1.0f, Path.Direction.CW);
                    sun.op(tmp, Path.Op.DIFFERENCE);
                    body.setShader(new RadialGradient(cx - rad * 0.4f, cy + rad * 0.1f, rad * 1.4f,
                            MOON_IN, MOON_OUT, Shader.TileMode.CLAMP));
                    glow.setShader(new RadialGradient(cx, cy, rad * 1.7f,
                            new int[] {MOON_GLOW, 0x00B8C8FF}, new float[] {0.4f, 1f}, Shader.TileMode.CLAMP));
                }
            }
            if (withCloud) {
                float top = kind == Weather.PARTLY ? s * 0.38f : s * 0.22f;
                float h = kind == Weather.CLOUDY || kind == Weather.PARTLY ? s * 0.42f : s * 0.36f;
                float left = s * 0.1f, right = s * 0.9f, bottom = top + h;
                r.set(left, bottom - h * 0.5f, right, bottom);
                cloud.addRoundRect(r, h * 0.25f, h * 0.25f, Path.Direction.CW);
                tmp.reset();
                tmp.addCircle(left + (right - left) * 0.34f, bottom - h * 0.48f, h * 0.36f, Path.Direction.CW);
                cloud.op(tmp, Path.Op.UNION);
                tmp.reset();
                tmp.addCircle(left + (right - left) * 0.62f, bottom - h * 0.56f, h * 0.48f, Path.Direction.CW);
                cloud.op(tmp, Path.Op.UNION);
                if (withSun) sun.op(cloud, Path.Op.DIFFERENCE); // the cloud in front of the sun
                boolean dark = kind == Weather.RAIN || kind == Weather.STORM || kind == Weather.FOG;
                fill.setColor(dark ? CLOUD_DARK : CLOUD);
                float y0 = bottom + s * 0.06f;
                if (kind == Weather.RAIN) {
                    for (int i = 0; i < 3; i++) {
                        float x = s * (0.3f + 0.2f * i), y = y0 + s * (i == 1 ? 0.09f : 0.02f);
                        drop(x, y, s * 0.055f);
                    }
                    colour.setShader(new LinearGradient(0, y0, 0, y0 + s * 0.24f, DROP_IN, DROP_OUT,
                            Shader.TileMode.CLAMP));
                } else if (kind == Weather.SNOW) {
                    for (int i = 0; i < 3; i++) {
                        float x = s * (0.3f + 0.2f * i), y = y0 + s * (i % 2 == 0 ? 0.07f : 0.15f);
                        flake(x, y, s * 0.06f);
                    }
                    line.setColor(FLAKE);
                } else if (kind == Weather.FOG) {
                    for (int i = 0; i < 2; i++) {
                        float y = y0 + s * (0.04f + 0.11f * i);
                        rays.moveTo(s * (0.16f + 0.08f * i), y);
                        rays.lineTo(s * (0.84f - 0.08f * i), y);
                    }
                    line.setColor(FOG);
                } else if (kind == Weather.STORM) {
                    bolt.moveTo(s * 0.54f, y0 - s * 0.05f);
                    bolt.lineTo(s * 0.37f, y0 + s * 0.13f);
                    bolt.lineTo(s * 0.49f, y0 + s * 0.13f);
                    bolt.lineTo(s * 0.41f, y0 + s * 0.28f);
                    bolt.lineTo(s * 0.65f, y0 + s * 0.06f);
                    bolt.lineTo(s * 0.53f, y0 + s * 0.06f);
                    bolt.close();
                    colour.setShader(new LinearGradient(0, y0, 0, y0 + s * 0.28f, BOLT_IN, BOLT_OUT,
                            Shader.TileMode.CLAMP));
                }
            }
            if (kind == Weather.CLEAR) line.setColor(day ? SUN_RAY : FLAKE);
            builtFor = (int) s;
        }

        /** A drop with its point up, centred on (x, y), {@code w} half wide. */
        private void drop(float x, float y, float w) {
            tmp.reset();
            tmp.moveTo(x, y - w * 2.1f);
            tmp.cubicTo(x + w * 0.3f, y - w * 1.1f, x + w * 1.05f, y - w * 0.2f, x + w, y + w * 0.35f);
            tmp.cubicTo(x + w, y + w * 1.05f, x - w, y + w * 1.05f, x - w, y + w * 0.35f);
            tmp.cubicTo(x - w * 1.05f, y - w * 0.2f, x - w * 0.3f, y - w * 1.1f, x, y - w * 2.1f);
            tmp.close();
            drops.addPath(tmp);
        }

        /** Three crossed strokes: a small six-armed flake. */
        private void flake(float x, float y, float r) {
            for (int i = 0; i < 3; i++) {
                double a = Math.PI / 3 * i + Math.PI / 2;
                float dx = (float) Math.cos(a) * r, dy = (float) Math.sin(a) * r;
                rays.moveTo(x - dx, y - dy);
                rays.lineTo(x + dx, y + dy);
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float s = Math.min(getWidth(), getHeight());
            if (s < 4) return;
            if (builtFor != (int) s) build(s);
            float d = s / 40f;
            if (glow.getShader() != null) canvas.drawRect(0, 0, getWidth(), getHeight(), glow);
            canvas.save();
            canvas.translate(0, 1.5f * d);
            canvas.drawPath(sun, shadow);
            canvas.drawPath(cloud, shadow);
            canvas.drawPath(drops, shadow);
            canvas.drawPath(bolt, shadow);
            canvas.restore();
            if (!sun.isEmpty()) {
                canvas.drawPath(sun, body);
                canvas.drawPath(sun, rim);
            }
            if (!cloud.isEmpty()) {
                canvas.drawPath(cloud, fill);
                canvas.drawPath(cloud, rim);
            }
            if (!drops.isEmpty()) {
                canvas.drawPath(drops, colour);
                canvas.drawPath(drops, rim);
            }
            if (!bolt.isEmpty()) {
                canvas.drawPath(bolt, colour);
                canvas.drawPath(bolt, rim);
            }
            if (!rays.isEmpty()) canvas.drawPath(rays, line);
        }
    }
}
