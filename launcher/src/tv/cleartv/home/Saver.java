package tv.cleartv.home;

import android.content.Context;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Options › Screensaver: after some minutes on the home screen with no key pressed, only the
 * clock, the date and the weather stay, large and centred over the background under a light
 * shade. A view over the home screen, not a DreamService: it is no user activity, so Fire OS
 * still switches the panel off at its own sleep time. It draws only when the clock changes.
 * For OLED panels it can be pure black ({@link #black}) and move its text a little in that same
 * frame ({@link #drift}), so no pixel shows the same thing all evening.
 */
final class Saver extends FrameLayout {
    final GlassText clock;
    final TextView date, weather;
    private final LinearLayout weatherRow;
    private final WeatherView.Icon icon;
    private final LinearLayout group;
    private boolean on;
    private Runnable onDismiss;

    void onDismiss(Runnable r) {
        onDismiss = r;
    }

    Saver(Context c) {
        super(c);
        black(false);
        setAlpha(0f);
        setVisibility(GONE);
        group = new LinearLayout(c);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setGravity(Gravity.CENTER_HORIZONTAL);
        date = Ui.text(c, 22, 0xCCFFFFFF, Ui.BOLD);
        date.setAllCaps(true);
        date.setLetterSpacing(0.18f);
        clock = new GlassText(c);
        clock.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 170);
        clock.setTextColor(0xEBFFFFFF);
        clock.setTypeface(Ui.CLOCK);
        clock.setIncludeFontPadding(false);
        clock.setShadowLayer(Ui.dp(c, 18), 0, Ui.dp(c, 2), 0x66000000);
        weather = Ui.text(c, 22, 0xCCFFFFFF, Ui.BOLD);
        weather.setLetterSpacing(0.08f);
        for (TextView t : new TextView[] {date, clock}) {
            t.setGravity(Gravity.CENTER);
            group.addView(t, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        weatherRow = new LinearLayout(c);
        weatherRow.setOrientation(LinearLayout.HORIZONTAL);
        weatherRow.setGravity(Gravity.CENTER_VERTICAL);
        icon = new WeatherView.Icon(c);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(c, 38), Ui.dp(c, 38));
        ilp.rightMargin = Ui.dp(c, 12);
        weatherRow.addView(icon, ilp);
        weatherRow.addView(weather);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        wlp.topMargin = Ui.dp(c, 10);
        group.addView(weatherRow, wlp);
        ((LinearLayout.LayoutParams) clock.getLayoutParams()).topMargin = Ui.dp(c, 6);
        addView(group, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));
    }

    /** Black hides the home screen completely; otherwise its picture stays, a little quieter. */
    void black(boolean on) {
        setBackgroundColor(on ? 0xFF000000 : 0x59000000);
    }

    /** How far the text wanders to either side, in dp: more than the width of the clock's strokes. */
    private static final float DRIFT_X = 96, DRIFT_Y = 40;

    /** Moves the text to its place for this minute of the day, or back to the middle. */
    void drift(boolean on, int minute) {
        // Two slow swings whose periods share no factor: the path covers the whole area.
        float x = on ? DRIFT_X * (float) Math.sin(2 * Math.PI * minute / 61) : 0;
        float y = on ? DRIFT_Y * (float) Math.sin(2 * Math.PI * minute / 43) : 0;
        group.setTranslationX(Ui.dp(getContext(), x));
        group.setTranslationY(Ui.dp(getContext(), y));
    }

    boolean showing() {
        return on;
    }

    void show() {
        if (on) return;
        on = true;
        setVisibility(VISIBLE);
        animate().cancel();
        animate().alpha(1f).setDuration(900).start();
    }

    /** Gone at once: the key that ends it does nothing else, and the home screen is back. */
    void hide() {
        if (!on) return;
        on = false;
        animate().cancel();
        setAlpha(0f);
        setVisibility(GONE);
    }

    /** The line under the clock with its tinted picture; null hides both. */
    void weather(String text, int kind, boolean day) {
        boolean on = text != null && !text.isEmpty();
        weather.setText(text);
        icon.set(kind, day);
        weatherRow.setVisibility(on ? VISIBLE : GONE);
    }

    @Override
    public boolean onTouchEvent(android.view.MotionEvent e) {
        if (on && e.getAction() == android.view.MotionEvent.ACTION_DOWN && onDismiss != null) {
            onDismiss.run();
        }
        return true;
    }
}
