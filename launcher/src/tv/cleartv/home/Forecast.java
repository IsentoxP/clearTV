package tv.cleartv.home;

import android.content.Context;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * OK on the weather line: a pane of glass with today and the next three days, each with its
 * weekday, the tinted picture ({@link WeatherView.Icon}), high and low, and the chance of rain.
 * The days come with the same request as the line ({@link Weather#url}); nothing is fetched here.
 */
final class Forecast {
    private Forecast() {}

    static void show(Context c, Weather.Now now) {
        if (now == null) return;
        Calendar cal = Calendar.getInstance();
        int today = Weather.date(cal);
        cal.add(Calendar.DAY_OF_MONTH, 1);
        int tomorrow = Weather.date(cal);
        List<Weather.Day> days = now.from(today);
        if (days.isEmpty()) return;
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(Ui.dp(c, 8), Ui.dp(c, 6), Ui.dp(c, 8), Ui.dp(c, 12));
        for (Weather.Day d : days) {
            String name = d.date == today ? c.getString(R.string.forecast_today)
                    : d.date == tomorrow ? c.getString(R.string.forecast_tomorrow) : weekday(d.date);
            row.addView(day(c, name, d), new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        new Sheet(c, c.getString(R.string.forecast_title), null).wide(168 * days.size() + 40)
                .content(row).show();
    }

    private static LinearLayout day(Context c, String name, Weather.Day d) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView head = Ui.text(c, 15, 0xD9FFFFFF, Ui.BOLD);
        head.setText(name);
        head.setAllCaps(true);
        head.setLetterSpacing(0.12f);
        col.addView(head, wrap());
        WeatherView.Icon icon = new WeatherView.Icon(c);
        icon.set(Weather.kind(d.code), true);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(c, 56), Ui.dp(c, 56));
        ilp.topMargin = Ui.dp(c, 12);
        ilp.bottomMargin = Ui.dp(c, 10);
        col.addView(icon, ilp);
        TextView temps = Ui.text(c, 22, Ui.TEXT, Ui.MEDIUM);
        temps.setFontFeatureSettings("tnum");
        temps.setText(Weather.degrees(d.max) + "  " + Weather.degrees(d.min));
        // the low a step quieter than the high
        android.text.SpannableString s = new android.text.SpannableString(temps.getText());
        s.setSpan(new android.text.style.ForegroundColorSpan(0x99FFFFFF),
                Weather.degrees(d.max).length() + 2, s.length(), 0);
        temps.setText(s);
        col.addView(temps, wrap());
        TextView words = Ui.text(c, 13, 0xB3FFFFFF, Ui.MEDIUM);
        words.setText(c.getString(WeatherView.words(d.code)));
        words.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams wlp = wrap();
        wlp.topMargin = Ui.dp(c, 6);
        col.addView(words, wlp);
        if (d.rain >= 0) {
            TextView rain = Ui.text(c, 13, d.rain >= 50 ? 0xE68FC8FF : 0xA6B4D4F0, Ui.BOLD);
            rain.setText(c.getString(R.string.forecast_rain, d.rain));
            LinearLayout.LayoutParams rlp = wrap();
            rlp.topMargin = Ui.dp(c, 4);
            col.addView(rain, rlp);
        }
        return col;
    }

    private static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private static String weekday(int date) {
        Calendar cal = Calendar.getInstance();
        cal.clear();
        cal.set(date / 10000, date / 100 % 100 - 1, date % 100);
        return new SimpleDateFormat("EEEE", Locale.getDefault()).format(cal.getTime());
    }
}
