package tv.cleartv.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.Shader;
import android.view.View;

import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The next hours in the forecast window ({@link Forecast}): the temperature as a line of light
 * over a soft fill in the accent colour, the degrees and the time at every third hour, and the
 * chance of rain as blue bars along the foot. Drawn once; nothing moves.
 */
final class Hours extends View {
    /** Hours across the pane. */
    static final int SHOWN = 13;
    private static final int EACH = 3;

    private final List<Weather.Hour> hours;
    private final String[] times;
    private final int accent;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rain = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint degrees = new Paint(Paint.ANTI_ALIAS_FLAG), time = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path curve = new Path(), area = new Path();

    /** {@code hours}: at least two, the running one first. {@code offset}: the place's clock, seconds. */
    Hours(Context c, List<Weather.Hour> hours, int offset, boolean h24, int accent) {
        super(c);
        this.hours = hours.size() > SHOWN ? hours.subList(0, SHOWN) : hours;
        this.accent = accent;
        times = new String[this.hours.size()];
        Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.ROOT);
        for (int i = 0; i < times.length; i++) {
            cal.setTimeInMillis(this.hours.get(i).at + offset * 1000L);
            times[i] = i == 0 ? c.getString(R.string.forecast_now)
                    : clock(cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE), h24, true);
        }
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(Ui.dp(c, 2.5f));
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        dot.setColor(0xFFFFFFFF);
        degrees.setTypeface(Ui.BOLD);
        degrees.setTextSize(Ui.dp(c, 16));
        degrees.setTextAlign(Paint.Align.CENTER);
        degrees.setColor(Ui.TEXT);
        time.setTypeface(Ui.MEDIUM);
        time.setTextSize(Ui.dp(c, 12));
        time.setTextAlign(Paint.Align.CENTER);
        time.setColor(0xA6FFFFFF);
    }

    /** A minute of the day as the clock shows it: "08:20", "8:20 AM", or short "8 AM" on the hour. */
    static String clock(int minute, boolean h24, boolean brief) {
        int h = minute / 60, m = minute % 60;
        if (h24) return String.format(Locale.ROOT, "%02d:%02d", h, m);
        String half = h < 12 ? " AM" : " PM";
        int h12 = h % 12 == 0 ? 12 : h % 12;
        return brief && m == 0 ? h12 + half : String.format(Locale.ROOT, "%d:%02d", h12, m) + half;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), Ui.dp(getContext(), 128));
    }

    private float x(int i) {
        float side = Ui.dp(getContext(), 34);
        return side + (getWidth() - 2 * side) * i / (hours.size() - 1);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Context c = getContext();
        int n = hours.size();
        float top = Ui.dp(c, 30), low = Ui.dp(c, 78), foot = Ui.dp(c, 102);
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
        for (Weather.Hour h : hours) {
            min = Math.min(min, h.temp);
            max = Math.max(max, h.temp);
        }
        // A day that stays within a few degrees is a gentle line, not a mountain range.
        float span = Math.max(40, max - min), mid = (max + min) / 2f;
        float[] y = new float[n];
        for (int i = 0; i < n; i++) y[i] = (top + low) / 2 - (hours.get(i).temp - mid) / span * (low - top);

        curve.reset();
        curve.moveTo(x(0), y[0]);
        for (int i = 0; i < n - 1; i++) {
            // Through every point; level at a peak or a dip, so the line never overshoots.
            float third = (x(i + 1) - x(i)) / 3;
            curve.cubicTo(x(i) + third, y[i] + slope(y, i) / 3, x(i + 1) - third, y[i + 1] - slope(y, i + 1) / 3,
                    x(i + 1), y[i + 1]);
        }
        area.set(curve);
        area.lineTo(x(n - 1), foot);
        area.lineTo(x(0), foot);
        area.close();
        Shader down = new LinearGradient(0, top, 0, foot, accent & 0x00FFFFFF | 0x59000000, accent & 0x00FFFFFF,
                Shader.TileMode.CLAMP);
        // It fades out to the sides as well: a cut edge would look like a box.
        fill.setShader(new ComposeShader(down, new LinearGradient(x(0), 0, x(n - 1), 0,
                new int[] {0x00FFFFFF, 0xFFFFFFFF, 0xFFFFFFFF, 0x00FFFFFF}, new float[] {0f, 0.25f, 0.75f, 1f},
                Shader.TileMode.CLAMP), PorterDuff.Mode.DST_IN));
        canvas.drawPath(area, fill);

        float half = Ui.dp(c, 5), tall = Ui.dp(c, 24);
        rain.setShader(new LinearGradient(0, foot - tall, 0, foot, 0xCC8FC8FF, 0x66478FE6, Shader.TileMode.CLAMP));
        for (int i = 0; i < n; i++) {
            int chance = hours.get(i).rain;
            if (chance < 10) continue;
            canvas.drawRoundRect(x(i) - half, foot - Math.max(half, tall * chance / 100f), x(i) + half, foot,
                    half / 2, half / 2, rain);
        }

        line.setShader(new LinearGradient(x(0), 0, x(n - 1), 0, 0xFFFFFFFF, 0x99FFFFFF, Shader.TileMode.CLAMP));
        canvas.drawPath(curve, line);
        for (int i = 0; i < n; i += EACH) {
            canvas.drawCircle(x(i), y[i], Ui.dp(c, i == 0 ? 5 : 3.5f), dot);
            canvas.drawText(Weather.degrees(Math.round(hours.get(i).temp / 10f)), x(i), y[i] - Ui.dp(c, 12), degrees);
            canvas.drawText(times[i], x(i), Ui.dp(c, 121), time);
        }
    }

    /** The line's rise per hour at a point: none at a turn, else the gentler of both sides. */
    private static float slope(float[] y, int i) {
        if (i == 0 || i == y.length - 1) return 0;
        float a = y[i] - y[i - 1], b = y[i + 1] - y[i];
        return a * b <= 0 ? 0 : 2 * a * b / (a + b);
    }
}
