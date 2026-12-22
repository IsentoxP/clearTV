package tv.cleartv.home;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.media.AudioManager;
import android.media.tv.TvContract;
import android.media.tv.TvInputManager;
import android.media.tv.TvView;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Shows an HDMI, AV or other passthrough input inside the launcher, through Android's TvView.
 *
 * Handing the passthrough channel URI to the TV's own app is not enough everywhere: on a Fire TV
 * Edition television that app is Amazon's Live TV, which lands in its channel-scan settings when
 * no channels are scanned, and Amazon's home opens inputs through a service that needs a system
 * permission. TvView is the public API for the same thing: it asks the TV input service for a
 * session and hands it this window's surface. No permission is involved, and the picture goes away
 * with this screen, so HOME and BACK behave like everywhere else in the launcher.
 */
public final class Input extends Activity {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final String EXTRA_ID = "input", EXTRA_NAME = "name";
    private static final long NAME_MS = 2500, SIGNAL_MS = 6000;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AudioManager.OnAudioFocusChangeListener focus = change -> { };
    private TvView view;
    private TextView name, status;
    /** The glass the name sits on: it shows and fades with the name. */
    private View nameBox, statusBox;
    private String id;
    private boolean started;
    /** Options › Remote controls the PC; null when off. */
    private PcRemote pc;
    private final Runnable hideName = () -> nameBox.animate().alpha(0f).setDuration(250)
            .withEndAction(() -> nameBox.setVisibility(View.GONE)).start();
    private final Runnable noSignal = () -> status(getString(R.string.input_no_signal));

    private final TvView.TvInputCallback watch = new TvView.TvInputCallback() {
        @Override
        public void onConnectionFailed(String inputId) {
            if (started) status(getString(R.string.input_failed));
        }

        @Override
        public void onDisconnected(String inputId) {
            if (started) status(getString(R.string.input_failed));
        }

        @Override
        public void onVideoAvailable(String inputId) {
            if (started) status(null);
        }

        @Override
        public void onVideoUnavailable(String inputId, int reason) {
            if (!started) return;
            // Tuning and buffering are on the way to a picture; everything else means none is coming.
            boolean pending = reason == TvInputManager.VIDEO_UNAVAILABLE_REASON_TUNING
                    || reason == TvInputManager.VIDEO_UNAVAILABLE_REASON_BUFFERING;
            if (!pending) {
                status(getString(R.string.input_no_signal));
            } else {
                // Signal lost mid-playback: let the TV sleep again and show No signal if tuning hangs.
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                ui.removeCallbacks(noSignal);
                ui.postDelayed(noSignal, SIGNAL_MS);
            }
        }
    };

    /**
     * The intent that opens {@code it} on this screen, or null when the TV's own app should get the
     * passthrough URI: always for "tv" if one exists, and for "auto" only when a single app other
     * than Amazon's Live TV claims it.
     */
    static Intent intent(Context c, Config cfg, Item it, CharSequence name) {
        if (Catalog.isLiveTv(it)) return null;
        String mode = cfg.get(Config.SWITCH);
        List<ResolveInfo> apps = c.getPackageManager().queryIntentActivities(it.intent, 0);
        boolean handOver = "tv".equals(mode) ? !apps.isEmpty()
                : "auto".equals(mode) && apps.size() == 1 && !viewerIsLiveTv(apps.get(0));
        // A deliberate choice ("tv", not the "auto" fallback) that silently does nothing is worth a
        // line in logcat: nothing else marks this - see docs/TROUBLESHOOTING.md, "Open inputs with:
        // The TV's app" still opens the built-in screen.
        if ("tv".equals(mode) && apps.isEmpty()) {
            Log.i("cleartv", "switch=tv but no app resolves the passthrough URI for " + it.id
                    + "; using the built-in screen");
        }
        if (handOver) return null;
        return open(c, it.id, name);
    }

    /** Opens input {@code id} on this screen, whatever "Open inputs with" says. */
    static Intent open(Context c, String id, CharSequence name) {
        return new Intent(c, Input.class).putExtra(EXTRA_ID, id).putExtra(EXTRA_NAME, name);
    }

    /**
     * Home screen, then every TV input. Used in Options as "Show on startup".
     */
    static Config.Choice choice(Config cfg, List<Item> inputs) {
        List<String> values = new ArrayList<>();
        List<String> names = new ArrayList<>();
        values.add("home");
        names.add("Home screen");
        String current = cfg.get(Config.WAKE_INPUT, null);
        boolean foundCurrent = current == null || "home".equals(current) || "off".equals(current);
        for (Item in : inputs) {
            values.add(in.id);
            names.add(Catalog.label(cfg, in).toString());
            if (in.id.equals(current)) foundCurrent = true;
        }
        if (!foundCurrent) {
            values.add(current);
            names.add(cfg.get("name." + current, current));
        }
        return new Config.Choice(Config.WAKE_INPUT, "Show on startup", "home",
                values.toArray(new String[0]), names.toArray(new String[0]));
    }

    /**
     * Inactivity timeout on the home screen before switching to the startup input.
     * Values in minutes, or "off".
     */
    static Config.Choice idleChoice(Config cfg) {
        String current = cfg.get(Config.IDLE_INPUT, "off");
        if ("0".equals(current)) current = "off";
        List<String> values = new ArrayList<>(Arrays.asList("off", "1", "2", "3", "4", "5", "10", "15", "30"));
        List<String> names = new ArrayList<>(Arrays.asList(
                "Off", "1 minute", "2 minutes", "3 minutes", "4 minutes",
                "5 minutes", "10 minutes", "15 minutes", "30 minutes"
        ));
        if (!values.contains(current) && current.matches("[1-9][0-9]{0,3}")) {
            values.add(current);
            names.add(current + " minutes");
        }
        return new Config.Choice(Config.IDLE_INPUT, "Switch to startup input after", "off",
                values.toArray(new String[0]), names.toArray(new String[0]));
    }

    /**
     * Amazon's Live TV claims every passthrough URI, then redirects to its own settings or a
     * channel scan instead of showing the input (seen on Fire OS 7 and 8 televisions).
     */
    private static boolean viewerIsLiveTv(ResolveInfo app) {
        return app.activityInfo != null && Catalog.LIVE_TV.equals(app.activityInfo.packageName);
    }

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Ui.speak(base));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        id = getIntent().getStringExtra(EXTRA_ID);
        // The video is a layer behind this window; a transparent window lets the text over it blend
        // instead of punching black boxes into the picture.
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));

        FrameLayout root = new FrameLayout(this);
        if (getSystemService(Context.TV_INPUT_SERVICE) != null) {
            view = new TvView(this);
            view.setCallback(watch);
            view.setFocusable(true);
            root.addView(view, new FrameLayout.LayoutParams(MATCH, MATCH));
        }

        status = Ui.text(this, 20, Ui.TEXT, Ui.MEDIUM);
        status.setPadding(dp(28), dp(14), dp(28), dp(14));
        statusBox = plate(status);
        statusBox.setVisibility(View.GONE);
        root.addView(statusBox, new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER));

        name = Ui.text(this, 20, Ui.TEXT, Ui.MEDIUM);
        name.setText(getIntent().getCharSequenceExtra(EXTRA_NAME));
        name.setPadding(dp(24), dp(11), dp(24), dp(11));
        nameBox = plate(name);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP | Gravity.START);
        lp.setMargins(dp(56), dp(40), 0, 0);
        root.addView(nameBox, lp);
        setContentView(root);
    }

    /**
     * On smoked glass like the home screen's: the picture behind is video, so the glass does
     * not bend it (that needs a still picture), it only tints and edges it with light.
     */
    private View plate(TextView text) {
        GlassPanel plate = new GlassPanel(this, -1);
        plate.style(Config.get(this).accent(), false);
        plate.deep();
        plate.overVideo();
        plate.addView(text);
        return plate;
    }

    @Override
    @SuppressWarnings("deprecation") // the AudioFocusRequest replacement is Android 8+, the build targets API 23
    protected void onStart() {
        super.onStart();
        started = true;
        statusBox.setVisibility(View.GONE);
        showName();
        if (view == null || TextUtils.isEmpty(id)) {
            status(getString(R.string.input_failed));
            return;
        }
        ((AudioManager) getSystemService(Context.AUDIO_SERVICE))
                .requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        view.setStreamVolume(1f);
        try {
            view.tune(id, TvContract.buildChannelUriForPassthroughInput(id));
        } catch (RuntimeException e) {
            Log.w("cleartv", "input tune " + id, e);
            status(getString(R.string.input_failed));
            return;
        }
        view.requestFocus();
        Config cfg = Config.get(this);
        if ("on".equals(cfg.get(Config.PC_REMOTE))) pc = PcRemote.open(cfg.pcKey());
        // Most input services report why there is no picture; this covers one that stays silent.
        ui.postDelayed(noSignal, SIGNAL_MS);
    }

    @Override
    protected void onPause() {
        // The next input's screen may start before this one's onStop, and needs the port.
        if (isFinishing() && pc != null) {
            pc.close();
            pc = null;
        }
        super.onPause();
    }

    /** Releases the input so the TV stops routing it the moment this screen leaves. */
    @Override
    @SuppressWarnings("deprecation")
    protected void onStop() {
        started = false;
        if (pc != null) pc.close();
        pc = null;
        ui.removeCallbacksAndMessages(null);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (view != null) {
            view.reset();
            ((AudioManager) getSystemService(Context.AUDIO_SERVICE)).abandonAudioFocus(focus);
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (view != null) view.setCallback(null);
        super.onDestroy();
    }

    private boolean backDown;

    /** BACK leaves; Menu or Info shows the input's name again. Other keys go to the PC or the input. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_BACK:
                if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
                    backDown = true;
                } else if (e.getAction() == KeyEvent.ACTION_UP) {
                    boolean ok = backDown && !e.isCanceled();
                    backDown = false;
                    if (ok) finish();
                }
                return true;
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_INFO:
                if (e.getAction() == KeyEvent.ACTION_DOWN) showName();
                return true;
            default:
                return pc != null && pc.key(e) || super.dispatchKeyEvent(e);
        }
    }

    private void showName() {
        ui.removeCallbacks(hideName);
        nameBox.animate().cancel();
        nameBox.setAlpha(1f);
        nameBox.setVisibility(View.VISIBLE);
        ui.postDelayed(hideName, NAME_MS);
    }

    /**
     * Keeps the TV awake while the input shows a picture, as Amazon's own input player does;
     * otherwise the screensaver and then sleep come on mid-film or mid-game. With no
     * signal the normal timeout applies again, so an input left on a dead source still sleeps.
     */
    private void status(String text) {
        Log.i("cleartv", "input " + id + ": " + (text == null ? "video" : text));
        if (text == null) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ui.removeCallbacks(noSignal);
        status.setText(text);
        statusBox.setVisibility(text == null ? View.GONE : View.VISIBLE);
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }
}
