package tv.cleartv.home;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.UserManager;

/** Unexported receiver for internal AlarmManager timers (Filter, Watch, Adb, Rebind). */
public final class AlarmReceiver extends BroadcastReceiver {
    /** The alarm for one of the actions below; each {@code code} is a timer of its own. */
    static PendingIntent pending(Context c, int code, String action) {
        return PendingIntent.getBroadcast(c, code, new Intent(action).setClass(c, AlarmReceiver.class),
                PendingIntent.FLAG_UPDATE_CURRENT);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (action == null) return;
        UserManager users = (UserManager) context.getSystemService(Context.USER_SERVICE);
        if (users != null && !users.isUserUnlocked()) return;
        if (Filter.CHECK.equals(action)) {
            Filter.wake(context);
            Watch.daily(context, this);
        } else if (Watch.ACTION.equals(action)) {
            Watch.run(context, true, this);
        } else if (Watch.RECHECK.equals(action)) {
            Watch.run(context, false, this);
        } else if (Rebind.ACTION.equals(action)) {
            Rebind.fromReceiver(context, this);
        } else if (Adb.ACTION.equals(action)) {
            if (Adb.allowed(context)) Adb.keep(context);
        }
    }
}
