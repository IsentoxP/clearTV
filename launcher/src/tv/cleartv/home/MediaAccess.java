package tv.cleartv.home;

import android.service.notification.NotificationListenerService;

/**
 * Android shows an app what others are playing ({@link NowPlaying}) only while it has notification
 * access, and that is granted to a service like this one. It reads no notification: it lets go as
 * soon as it is bound. The access stays, and nothing keeps running for it.
 */
public final class MediaAccess extends NotificationListenerService {
    @Override
    public void onListenerConnected() {
        try {
            // Android 7 and later, newer than the platform this compiles against
            NotificationListenerService.class.getMethod("requestUnbind").invoke(this);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // stays bound, and still reads nothing
        }
    }
}
