package tv.cleartv.home;

import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;

/** One tile: an installed app (id = package name) or a TV input (id = input id). */
final class Item {
    final String id;
    final CharSequence label;
    final Intent intent;
    ActivityInfo info;
    boolean leanback;
    int state = -1;
    volatile boolean artRequested;
    volatile boolean artLoaded;
    volatile Drawable banner, icon;
    /** The icon as a rounded plate ({@link Logo#plate}), or null. */
    volatile Drawable plate;
    /** App logos › Accent colour: the logo as an ALPHA_8 mask ({@link Logo}), or null. */
    volatile Bitmap mono;
    /** Whether {@link #mono} came from an icon (a square, drawn in the middle of the card). */
    volatile boolean monoSquare;
    volatile int backgroundColor;
    volatile boolean colorRequested;
    /** A folder (Options › Folders): the apps in it, in order; null for everything else. */
    java.util.List<Item> members;

    Item(String id, CharSequence label, Intent intent) {
        this.id = id;
        this.label = label;
        this.intent = intent;
    }
}
