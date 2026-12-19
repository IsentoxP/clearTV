package tv.cleartv.home;

import android.app.Application;

/** Loads the bundled typeface before any screen is built. */
public final class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Ui.fonts(this);
    }
}
