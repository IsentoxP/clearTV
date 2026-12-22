package tv.cleartv.home;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.provider.Settings;
import android.util.Log;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;

import java.util.Locale;

final class Ui {
    static final int TEXT = 0xFFF2F2F3;
    static final int MUTED = 0x99FFFFFF;
    static final int FAINT = 0x66FFFFFF;
    static final int SURFACE = 0xFF1C1D21;
    /** The corner chips' unfocused icon tint. */
    static final int CHIP_TEXT = 0xD9FFFFFF;
    /** The TV's own faces until {@link #fonts} has read the bundled Inter. */
    static Typeface LIGHT = Typeface.create("sans-serif-light", Typeface.NORMAL);
    static Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    static Typeface BOLD = MEDIUM, CLOCK = LIGHT;

    private Ui() {}

    /** Inter (assets/fonts, SIL Open Font License); scripts it lacks fall back to the TV's font. */
    static void fonts(Context c) {
        try {
            Typeface medium = Typeface.createFromAsset(c.getAssets(), "fonts/inter-medium.ttf");
            Typeface bold = Typeface.createFromAsset(c.getAssets(), "fonts/inter-semibold.ttf");
            Typeface clock = Typeface.createFromAsset(c.getAssets(), "fonts/inter-clock.ttf");
            LIGHT = BOLD = bold;
            MEDIUM = medium;
            CLOCK = clock;
        } catch (RuntimeException e) {
            Log.w("cleartv", "bundled font", e);
        }
    }

    /** The system's language, before {@link #speak} changed the default. */
    private static Locale system;

    /**
     * Options › Language: a screen's context in the language chosen, for attachBaseContext. The
     * country stays the TV's, it decides over °C or °F and the order of a date.
     */
    static Context speak(Context base) {
        if (system == null) system = Locale.getDefault();
        String want = Config.get(base).get(Config.LANGUAGE);
        Locale l = "auto".equals(want) ? system : new Locale(want, system.getCountry());
        if (!l.equals(Locale.getDefault())) Locale.setDefault(l);
        if ("auto".equals(want)) return base;
        Configuration conf = new Configuration();
        conf.setLocale(l);
        return base.createConfigurationContext(conf);
    }

    /**
     * The language of the screen {@code c} belongs to. Android puts its own default back when the
     * process or its configuration changes, and dates are written in the default: set it again.
     */
    @SuppressWarnings("deprecation")
    static Locale locale(Context c) {
        Locale l = c.getResources().getConfiguration().locale;
        if (!l.equals(Locale.getDefault())) Locale.setDefault(l);
        return l;
    }

    /** Animations are switched off on the TV. A call into another process: not for every frame. */
    static boolean still(Context c) {
        return Settings.Global.getFloat(c.getContentResolver(), "animator_duration_scale", 1f) == 0f;
    }

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** Black on light accents, white on dark ones. */
    static int ink(int color) {
        return Color.luminance(color) > 0.5f ? 0xFF000000 : 0xFFFFFFFF;
    }

    static TextView text(Context c, float sp, int color, Typeface face) {
        TextView v = new TextView(c);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        v.setTextColor(color);
        v.setTypeface(face);
        v.setIncludeFontPadding(false);
        return v;
    }

    static GradientDrawable round(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    /**
     * Android 8 and later shade a focused view that has no focus state of its own. The method is
     * newer than the platform this compiles against, hence the reflection.
     */
    static void noHighlight(View v) {
        try {
            View.class.getMethod("setDefaultFocusHighlightEnabled", boolean.class).invoke(v, false);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Android 7.1 has no such highlight
        }
    }

    /**
     * A chip icon: {@code shape} in the chip's text colour and
     * {@code mark} in the accent, both turning the ink colour on the accent lens when focused.
     */
    static Drawable chipIcon(Drawable shape, Drawable mark, int accent, int size) {
        return chipIcon(shape, mark, accent, size, accent);
    }

    /** A chip icon whose {@code mark} keeps a colour of its own (the shield's tick). */
    static Drawable chipIcon(Drawable shape, Drawable mark, int accent, int size, int markColor) {
        shape.mutate().setTintList(focused(ink(accent), CHIP_TEXT));
        mark.mutate().setTintList(focused(ink(accent), markColor));
        LayerDrawable d = new LayerDrawable(new Drawable[] {shape, mark});
        d.setBounds(0, 0, size, size);
        return d;
    }

    static ColorStateList focused(int on, int off) {
        return new ColorStateList(new int[][] {{android.R.attr.state_focused}, {}}, new int[] {on, off});
    }
}
