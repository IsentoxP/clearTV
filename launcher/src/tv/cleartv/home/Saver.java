package tv.cleartv.home;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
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
 *
 * <p>While music plays, the clock makes room for the title: its cover with a turning record
 * ({@link Turntable}), a light in the cover's colour behind it, title and artist beside it.
 */
final class Saver extends FrameLayout {
    final GlassText clock;
    final TextView date, weather;
    private final LinearLayout weatherRow;
    private final WeatherView.Icon icon;
    /** The picture of the title, if there is one, and beside it everything written. */
    private final LinearLayout stage, group, words;
    private final Turntable table;
    private final TextView title, artist;
    private final View glow;
    /** What left, OK and right do while the title shows (NowPlaying.press). Signs, not buttons: no focus. */
    private final ImageView[] keys = new ImageView[3];
    private boolean on, music, black;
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
        date = Ui.text(c, 22, 0xCCFFFFFF, Ui.BOLD);
        date.setAllCaps(true);
        date.setLetterSpacing(0.18f);
        clock = new GlassText(c);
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
        // Room for the shadow of the digits, which ends at the edge of the view.
        int room = Ui.dp(c, 10);
        clock.setPadding(room, 0, room, 0);
        LinearLayout.LayoutParams clp = (LinearLayout.LayoutParams) clock.getLayoutParams();
        clp.setMargins(-room, Ui.dp(c, 6), -room, 0);
        group.setClipChildren(false);
        title = Ui.text(c, 30, Ui.TEXT, Ui.BOLD);
        title.setMaxLines(2);
        artist = Ui.text(c, 20, 0xB3FFFFFF, Ui.MEDIUM);
        artist.setSingleLine();
        words = new LinearLayout(c);
        words.setOrientation(LinearLayout.VERTICAL);
        for (TextView t : new TextView[] {title, artist}) {
            t.setEllipsize(TextUtils.TruncateAt.END);
            words.addView(t, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        artist.setPadding(0, Ui.dp(c, 8), 0, 0);
        LinearLayout row = new LinearLayout(c);
        row.setClipChildren(false);
        words.setClipChildren(false);
        int[] icons = {R.drawable.m_prev, R.drawable.m_pause, R.drawable.m_next};
        for (int i = 0; i < keys.length; i++) {
            keys[i] = new ImageView(c);
            keys[i].setImageResource(icons[i]);
            keys[i].setImageAlpha(0xB3);
            LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(Ui.dp(c, 28), Ui.dp(c, 28));
            klp.rightMargin = Ui.dp(c, 24);
            row.addView(keys[i], klp);
        }
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(c, 18);
        rlp.leftMargin = -Ui.dp(c, 4); // the signs have air around them, the letters above do not
        words.addView(row, rlp);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(Ui.dp(c, WORDS),
                LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(c, 26);
        group.addView(words, tlp);
        glow = new View(c);
        glow.setAlpha(0f);
        addView(glow, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        table = new Turntable(c);
        stage = new LinearLayout(c);
        stage.setGravity(Gravity.CENTER_VERTICAL);
        stage.setClipChildren(false);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        plp.rightMargin = Ui.dp(c, Turntable.OUT + 8);
        stage.addView(table, plp);
        stage.addView(group);
        addView(stage, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        arrange(false);
    }

    /** The column of text beside the cover, in dp. */
    private static final int WORDS = 360;

    /** The clock alone in the middle, or smaller beside the title that plays. */
    private void arrange(boolean music) {
        this.music = music;
        table.setVisibility(music ? VISIBLE : GONE);
        words.setVisibility(music ? VISIBLE : GONE);
        group.setGravity(music ? Gravity.START : Gravity.CENTER_HORIZONTAL);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, music ? 100 : 170);
        date.setTextSize(TypedValue.COMPLEX_UNIT_SP, music ? 16 : 22);
        weather.setTextSize(TypedValue.COMPLEX_UNIT_SP, music ? 17 : 22);
        icon.getLayoutParams().width = icon.getLayoutParams().height = Ui.dp(getContext(), music ? 28 : 38);
        icon.requestLayout();
    }

    /** Whether a title is on the screen, playing or paused. */
    boolean music() {
        return music;
    }

    /** What plays; a null {@code name} leaves the clock alone. Changes fade while the screen shows. */
    void song(String name, String by, boolean plays) {
        boolean want = name != null;
        if (want != music) {
            stage.animate().cancel();
            if (!on) {
                arrange(want);
                write(name, by);
            } else {
                music = want;
                stage.animate().alpha(0f).setDuration(400).withEndAction(() -> {
                    arrange(want);
                    if (want) write(name, by);
                    else quiet();
                    stage.animate().alpha(1f).setDuration(600).start();
                }).start();
                if (!want) glow.animate().alpha(0f).setDuration(400).start();
            }
        } else if (want && !(name.contentEquals(title.getText()) && by.contentEquals(artist.getText()))) {
            words.animate().cancel();
            words.animate().alpha(0f).setDuration(300).withEndAction(() -> {
                write(name, by);
                words.animate().alpha(1f).setDuration(500).start();
            }).start();
        }
        table.plays(want && plays);
    }

    /** The signs for what the app takes, and play or pause by what it does. */
    void keys(boolean previous, boolean plays, boolean next) {
        keys[NowPlaying.PREVIOUS].setVisibility(previous ? VISIBLE : GONE);
        keys[NowPlaying.TOGGLE].setImageResource(plays ? R.drawable.m_pause : R.drawable.m_play);
        keys[NowPlaying.NEXT].setVisibility(next ? VISIBLE : GONE);
    }

    /** A pressed key swells for a moment: the answer before the player has reacted. */
    void pressed(int what) {
        View k = keys[what];
        k.animate().cancel();
        k.setScaleX(1.4f);
        k.setScaleY(1.4f);
        k.animate().scaleX(1f).scaleY(1f).setDuration(350).start();
    }

    private void write(String name, String by) {
        title.setText(name);
        artist.setText(by);
    }

    /** The next title's picture is on its way: the record goes back into its sleeve. */
    void changing() {
        table.away();
        glow.animate().alpha(0f).setDuration(500).start();
    }

    void art(Turntable.Art a) {
        table.set(a);
        if (black) return; // OLED: only what is drawn is lit
        GradientDrawable d = new GradientDrawable();
        d.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        d.setColors(new int[] {a.color & 0x00FFFFFF | 0x70000000, a.color & 0x00FFFFFF | 0x2E000000,
                a.color & 0x00FFFFFF});
        d.setGradientRadius(Ui.dp(getContext(), 460));
        d.setGradientCenter(0.27f, 0.5f);
        glow.setBackground(d);
        glow.animate().cancel();
        glow.animate().alpha(1f).setDuration(1200).start();
    }

    /** Lets go of the pictures. */
    private void quiet() {
        table.clear();
        glow.animate().cancel();
        glow.setAlpha(0f);
        glow.setBackground(null);
    }

    /** Black hides the home screen completely; otherwise its picture stays, a little quieter. */
    void black(boolean on) {
        black = on;
        setBackgroundColor(on ? 0xFF000000 : 0x59000000);
    }

    /** How far the text wanders to either side, in dp: more than the width of the clock's strokes. */
    private static final float DRIFT_X = 96, DRIFT_Y = 40;
    /** The cover beside the clock takes more of the screen. */
    private static final float DRIFT_MUSIC = 0.6f;

    /** Moves the text to its place for this minute of the day, or back to the middle. */
    void drift(boolean on, int minute) {
        // Two slow swings whose periods share no factor: the path covers the whole area.
        float x = on ? DRIFT_X * (float) Math.sin(2 * Math.PI * minute / 61) : 0;
        float y = on ? DRIFT_Y * (float) Math.sin(2 * Math.PI * minute / 43) : 0;
        float far = music ? DRIFT_MUSIC : 1;
        stage.setTranslationX(Ui.dp(getContext(), x * far));
        stage.setTranslationY(Ui.dp(getContext(), y * far));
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
        stage.animate().cancel();
        words.animate().cancel();
        stage.setAlpha(1f);
        words.setAlpha(1f);
        quiet();
        arrange(false);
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
