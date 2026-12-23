package tv.cleartv.home;

import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.WindowManager;

/**
 * Art mode from the Art button, shown with Options › Art mode. Left/right change the painting,
 * any other key goes back to the home screen.
 */
public final class ArtScreen extends Activity {
    /** The paintings hold the screensaver off this long after the last key, not all night. */
    private static final long AWAKE_MS = 4 * 60 * 60_000L;
    private ArtView art;
    private final Runnable rest =
            () -> getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ArtView.translucent(getWindow());
        art = new ArtView(this, 5 * 60_000L);
        setContentView(art);
        stayAwake();
    }

    private void stayAwake() {
        if (!art.any()) return;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().removeCallbacks(rest);
        getWindow().getDecorView().postDelayed(rest, AWAKE_MS);
    }

    @Override
    protected void onDestroy() {
        getWindow().getDecorView().removeCallbacks(rest);
        super.onDestroy();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!isFinishing()) finish();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        stayAwake();
        if (ArtView.passesThrough(keyCode)) return super.onKeyDown(keyCode, event);
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) art.step(-1);
        else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) art.step(1);
        else finish();
        return true;
    }
}
