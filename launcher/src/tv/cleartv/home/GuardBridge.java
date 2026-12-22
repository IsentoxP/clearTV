package tv.cleartv.home;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

/**
 * Unexported synchronous IPC bridge from the UI process to {@link Guard} in {@code :guard}.
 *
 * Guard runs in its own tiny process so LMKD can reclaim the heavy launcher UI process under
 * memory pressure (e.g. HDMI decoder startup) without killing the accessibility service and
 * leaving HOME unhandled during Android's service-restart backoff.
 */
public final class GuardBridge extends ContentProvider {
    private static final Uri URI = Uri.parse("content://tv.cleartv.home.guard");

    static final String PAUSE = "pause";
    static final String UNPAUSE = "unpause";
    static final String ARRIVED = "arrived";
    static final String LEFT = "left";
    static final String SHOWN = "shown";
    static final String CLEAR_WOKE = "clearWoke";
    static final String BOUND = "bound";
    static final String EXTRA_BG = "bg";
    static final String EXTRA_WOKE_AT = "wokeAt";

    static Bundle call(Context c, String method, Bundle extras) {
        try {
            return c.getContentResolver().call(URI, method, null, extras);
        } catch (RuntimeException e) {
            Log.w("cleartv", "guard bridge " + method, e);
            return null;
        }
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (PAUSE.equals(method)) {
            Guard.pauseLocal();
            return null;
        }
        if (UNPAUSE.equals(method)) {
            Guard.unpauseLocal();
            return null;
        }
        if (ARRIVED.equals(method)) {
            int bg = extras == null ? 0 : extras.getInt(EXTRA_BG, 0);
            Bundle out = new Bundle();
            out.putLong(EXTRA_WOKE_AT, Guard.arrivedLocal(bg));
            return out;
        }
        if (LEFT.equals(method)) {
            Guard.leftLocal();
            return null;
        }
        if (SHOWN.equals(method)) {
            Guard.shownLocal();
            return null;
        }
        if (BOUND.equals(method)) {
            Bundle out = new Bundle();
            out.putBoolean(BOUND, Guard.boundLocal());
            return out;
        }
        if (CLEAR_WOKE.equals(method)) {
            Guard.clearWokeLocal();
            return null;
        }
        return null;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
