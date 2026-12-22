package tv.cleartv.home;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The home screen the TV came with, which {@link Guard} replaces. On Fire OS that is always
 * Amazon's launcher, by name. On other Android TVs (Google TV, Android TV) it is whatever system
 * app answers HOME, so no maker's launcher has to be known here.
 */
final class Stock {
    static final String AMAZON = "com.amazon.tv.launcher";
    static final String AMAZON_HOME = "com.amazon.tv.launcher.ui.HomeActivity_vNext";
    private static Boolean fire;

    private Stock() {}

    static synchronized boolean fire(Context c) {
        if (fire == null) {
            PackageManager pm = c.getPackageManager();
            boolean yes = pm.hasSystemFeature("amazon.hardware.fire_tv");
            if (!yes) {
                try {
                    pm.getPackageInfo(AMAZON, 0);
                    yes = true;
                } catch (PackageManager.NameNotFoundException ignored) {
                    // not a Fire TV
                }
            }
            fire = yes;
        }
        return fire;
    }

    /** Package -> class of each home screen that came with the TV. */
    static Map<String, String> homes(Context c) {
        Map<String, String> out = new LinkedHashMap<>();
        if (fire(c)) {
            out.put(AMAZON, AMAZON_HOME);
            return out;
        }
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for (ResolveInfo r : c.getPackageManager().queryIntentActivities(home, 0)) {
            ActivityInfo a = r.activityInfo;
            if (a == null || c.getPackageName().equals(a.packageName) || a.applicationInfo == null
                    || (a.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) == 0) continue;
            // Settings' empty stand-in (priority -1000) and the setup wizard are not home screens.
            String cls = a.targetActivity != null ? a.targetActivity : a.name;
            if (r.priority < 0 || cls.contains("FallbackHome") || a.packageName.contains("setup")) continue;
            if (!out.containsKey(a.packageName)) out.put(a.packageName, cls);
        }
        return out;
    }

    /** Whether {@code pkg} is such a home screen, which Guard must let through when asked for. */
    static boolean is(Context c, String pkg) {
        if (pkg == null) return false;
        return AMAZON.equals(pkg) || !fire(c) && homes(c).containsKey(pkg);
    }
}
