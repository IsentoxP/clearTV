package tv.cleartv.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.UserManager;

/** Puts the filter watch and ADB back after a reboot or an update, and runs the watch. */
public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        // LOCKED_BOOT_COMPLETED can arrive before the user is unlocked on an encrypted TV: the
        // app is not direct-boot-aware, so that boot is left to BOOT_COMPLETED.
        UserManager users = (UserManager) context.getSystemService(Context.USER_SERVICE);
        if (users != null && !users.isUserUnlocked()) return;
        if (Filter.CHECK.equals(intent.getAction())) {
            Filter.wake(context);
            Watch.daily(context);
            return;
        }
        if (Watch.ACTION.equals(intent.getAction())) {
            Watch.run(context);
            return;
        }
        if (!Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) Adb.afterBoot(context);
        Watch.afterBoot(context);
        Filter.watch(context);
    }
}
