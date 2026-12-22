package tv.cleartv.home;

import android.content.Context;
import android.content.pm.PackageManager;

import java.io.IOException;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Options › Check for updates: asks GitHub once which release is the newest. Only on that press,
 * never by itself; nothing is sent but the request, and nothing is downloaded or installed.
 */
final class Update {
    static final String PAGE = "github.com/IsentoxP/clearTV/releases";
    private static final String LATEST = "https://api.github.com/repos/IsentoxP/clearTV/releases/latest";

    private Update() {}

    /** The newest release's version, e.g. "3.3.0". Blocks: off the UI thread. */
    static String latest() throws IOException {
        try {
            String tag = new JSONObject(Weather.httpGet(LATEST, 512 * 1024)).optString("tag_name", "").trim();
            String v = tag.startsWith("v") ? tag.substring(1) : tag;
            if (!v.matches("[0-9]+(\\.[0-9]+)*")) throw new IOException("no version in the answer");
            return v;
        } catch (JSONException e) {
            throw new IOException("bad answer", e);
        }
    }

    static String installed(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "0";
        }
    }

    /** Whether version {@code a} is newer than {@code b}, number by number: 3.10 is after 3.9. */
    static boolean newer(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int d = part(x, i) - part(y, i);
            if (d != 0) return d > 0;
        }
        return false;
    }

    private static int part(String[] v, int i) {
        if (i >= v.length) return 0;
        try {
            return Integer.parseInt(v[i]);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
