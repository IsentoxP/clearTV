package tv.cleartv.home;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.Map;

/**
 * When each app was last opened from this launcher, for Options › App order › Recently used.
 * Needs no permission. The times are kept in private preferences rather than home.conf: they are
 * history, not settings.
 */
final class Recent {
    private static final String PREFS = "recent";

    private Recent() {}

    static void opened(Context c, String pkg) {
        prefs(c).edit().putLong(pkg, System.currentTimeMillis()).apply();
    }

    /** Last-used time per package. Reads preferences: call off the UI thread. */
    static Map<String, Long> times(Context c) {
        Map<String, Long> out = new HashMap<>();
        for (Map.Entry<String, ?> e : prefs(c).getAll().entrySet()) {
            if (e.getValue() instanceof Long) out.put(e.getKey(), (Long) e.getValue());
        }
        return out;
    }

    /** Newest first; apps with no record keep the order they came in. */
    static int compare(Map<String, Long> times, String a, String b) {
        Long ta = times.get(a), tb = times.get(b);
        return Long.compare(tb == null ? 0 : tb, ta == null ? 0 : ta);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
