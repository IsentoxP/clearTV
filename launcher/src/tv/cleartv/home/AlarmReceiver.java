package tv.cleartv.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.UserManager;

/** Unexported receiver for internal AlarmManager timers (Filter, Watch, Adb, Rebind). */
public final class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (action == null) return;
        UserManager users = (UserManager) context.getSystemService(Context.USER_SERVICE);
        if (users != null && !users.isUserUnlocked()) return;
        if (Filter.CHECK.equals(action)) {
            Filter.wake(context);
            Watch.dailyFromReceiver(context, this);
        } else if (Watch.ACTION.equals(action)) {
            Watch.runFromReceiver(context, true, this);
        } else if (Watch.RECHECK.equals(action)) {
            Watch.runFromReceiver(context, false, this);
        } else if (Rebind.ACTION.equals(action)) {
            Rebind.fromReceiver(context, this);
        } else if (Adb.ACTION.equals(action)) {
            if (Adb.allowed(context)) Adb.keep(context);
        }
    }
}
