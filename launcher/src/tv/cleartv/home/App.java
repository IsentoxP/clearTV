package tv.cleartv.home;

import android.app.Application;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Loads the bundled typeface before any screen is built (skipped in the headless :guard process). */
public final class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        if (!isGuardProcess()) Ui.fonts(this);
    }

    private static boolean isGuardProcess() {
        byte[] buf = new byte[128];
        try (FileInputStream in = new FileInputStream("/proc/self/cmdline")) {
            int n = in.read(buf);
            if (n <= 0) return false;
            int end = 0;
            while (end < n && buf[end] != 0) end++;
            return new String(buf, 0, end, StandardCharsets.US_ASCII).endsWith(":guard");
        } catch (IOException e) {
            return false;
        }
    }
}
