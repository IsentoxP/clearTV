package tv.cleartv.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.UserManager;

/** Puts the filter watch and ADB back after a reboot or an update, and runs the watch. */
public final class BootReceiver extends BroadcastReceiver {
    private static final String LOCKED_BOOT = "android.intent.action.LOCKED_BOOT_COMPLETED";
    private static boolean booted;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (action == null) return;
        // LOCKED_BOOT_COMPLETED can arrive before the user is unlocked on an encrypted TV: the
        // app is not direct-boot-aware, so that boot is left to BOOT_COMPLETED.
        UserManager users = (UserManager) context.getSystemService(Context.USER_SERVICE);
        if (users != null && !users.isUserUnlocked()) return;
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            Rebind.afterUpdate(context);
            Watch.afterBoot(context);
            Filter.watch(context);
            return;
        }
        if (LOCKED_BOOT.equals(action) || Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            // Unencrypted TVs deliver both LOCKED_BOOT_COMPLETED and BOOT_COMPLETED back-to-back.
            if (booted) return;
            booted = true;
            Adb.afterBoot(context);
            Watch.afterBoot(context);
            Filter.watch(context);
        }
    }
}
