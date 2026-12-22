package tv.cleartv.home;

import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The gear's quick settings: a pane of glass with the network, Bluetooth, the volume, two switches
 * of the home screen and the way into the TV's own pages. It shows Wi-Fi and Bluetooth and opens
 * their page, but does not switch them off: the remote is a Bluetooth device, and without either
 * one the TV could not be reached any more.
 */
final class Quick {
    interface Host {
        void leave(Intent settings);

        void allSettings();

        void saverNow();

        void evening(boolean on);
    }

    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final String AMAZON = "com.amazon.tv.settings.v2";

    final GlassPanel view;
    private final Activity c;
    private final Config cfg;
    private final int accent, ink;
    private final Wide net, bluetooth, evening;
    private final AudioManager audio;
    private LinearLayout volume;
    private ImageView volumeIcon;
    private TextView percent;
    private Bar bar;
    private boolean listening;

    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent i) {
            refresh();
        }
    };

    Quick(Activity c, Host host) {
        this.c = c;
        cfg = Config.get(c);
        accent = cfg.accent();
        ink = Ui.ink(accent);
        audio = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        view = new GlassPanel(c, dp(34));
        view.setOrientation(LinearLayout.VERTICAL);
        view.setLensRadius(dp(20));
        view.style(accent, cfg.glassy());
        view.deep();
        view.setPadding(dp(14), dp(20), dp(14), dp(14));
        TextView head = Ui.text(c, 20, Ui.TEXT, Ui.BOLD);
        head.setText(R.string.settings);
        head.setPadding(dp(12), 0, dp(12), dp(14));
        view.addView(head);

        net = new Wide(R.drawable.q_wifi, c.getString(R.string.quick_wifi));
        bluetooth = new Wide(R.drawable.q_bluetooth, c.getString(R.string.quick_bluetooth));
        net.row.setOnClickListener(v -> open(host, Settings.ACTION_WIFI_SETTINGS));
        bluetooth.row.setOnClickListener(v -> open(host,
                "android.settings.CONTROLLERS_SETTINGS", Settings.ACTION_BLUETOOTH_SETTINGS));
        pair(net.row, bluetooth.row);
        if (audio != null && !audio.isVolumeFixed()) volumeRow();
        evening = new Wide(R.drawable.q_moon, c.getString(R.string.choice_evening));
        evening.row.setOnClickListener(v -> {
            host.evening(!"on".equals(cfg.get(Config.EVENING)));
            refresh();
        });
        Wide saver = new Wide(R.drawable.q_saver, c.getString(R.string.quick_saver));
        saver.say(c.getString(R.string.quick_saver_now), false);
        saver.row.setOnClickListener(v -> host.saverNow());
        pair(evening.row, saver.row);

        LinearLayout small = line();
        small(small, R.drawable.q_display, R.string.quick_display, host, Settings.ACTION_DISPLAY_SETTINGS);
        small(small, R.drawable.q_apps, R.string.row_apps, host, Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS);
        small(small, R.drawable.q_device, R.string.quick_device, host, Settings.ACTION_DEVICE_INFO_SETTINGS);
        small(small, R.drawable.chip_settings, R.string.quick_all, null);
        small.getChildAt(small.getChildCount() - 1).setOnClickListener(v -> host.allSettings());
        ((ViewGroup.MarginLayoutParams) small.getLayoutParams()).bottomMargin = 0;
        refresh();
    }

    /** Listens while it is open, so a device that connects shows at once. */
    void start() {
        if (listening) return;
        listening = true;
        IntentFilter f = new IntentFilter("android.net.conn.CONNECTIVITY_CHANGE");
        f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        f.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        f.addAction("android.media.VOLUME_CHANGED_ACTION");
        f.addAction("android.media.STREAM_MUTE_CHANGED_ACTION");
        c.registerReceiver(changes, f);
        net.row.requestFocus();
    }

    void stop() {
        if (listening) c.unregisterReceiver(changes);
        listening = false;
    }

    private void refresh() {
        network();
        devices();
        boolean dark = "on".equals(cfg.get(Config.EVENING));
        evening.say(c.getString(dark ? R.string.choice_evening_on : R.string.choice_evening_off), dark);
        if (volume != null) showVolume();
    }

    /** The cable or the Wi-Fi underneath: the DNS filter's tunnel is a network of its own on top. */
    private void network() {
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        boolean wifi = false, cable = false;
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities can = cm.getNetworkCapabilities(n);
            if (can == null || can.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
            wifi |= can.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
            cable |= can.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
        }
        net.name(c.getString(cable ? R.string.quick_cable : R.string.quick_wifi), cable ? R.drawable.q_cable : R.drawable.q_wifi);
        if (cable) net.say(c.getString(R.string.quick_connected), true);
        else if (wifi) net.say(signal(), true);
        else net.say(c.getString(R.string.quick_not_connected), false);
    }

    /** The network's name would need the location permission, so only how well it comes in. */
    private String signal() {
        WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        WifiInfo now = wm == null ? null : wm.getConnectionInfo();
        if (now == null || now.getRssi() <= -127) return c.getString(R.string.quick_connected);
        int bars = WifiManager.calculateSignalLevel(now.getRssi(), 4);
        return c.getString(bars >= 3 ? R.string.quick_strong : bars == 2 ? R.string.quick_good : R.string.quick_weak);
    }

    private void devices() {
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt == null || !bt.isEnabled()) {
            bluetooth.say(c.getString(R.string.choice_lock_off), false);
            return;
        }
        List<String> names = new ArrayList<>();
        Set<BluetoothDevice> known = bt.getBondedDevices();
        if (known != null) {
            for (BluetoothDevice d : known) {
                if (connected(d) && d.getName() != null) names.add(d.getName());
            }
        }
        bluetooth.say(names.isEmpty() ? c.getString(R.string.quick_no_device)
                : names.size() == 1 ? names.get(0) : c.getString(R.string.quick_devices, names.size()), !names.isEmpty());
    }

    /** Hidden in the SDK, open to apps on every version this runs on. */
    private static boolean connected(BluetoothDevice d) {
        try {
            return Boolean.TRUE.equals(BluetoothDevice.class.getMethod("isConnected").invoke(d));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    private void volumeRow() {
        volume = new LinearLayout(c);
        volume.setGravity(Gravity.CENTER_VERTICAL);
        volume.setPadding(dp(16), 0, dp(16), 0);
        key(volume);
        volumeIcon = icon(R.drawable.q_volume, 22);
        volume.addView(volumeIcon);
        bar = new Bar(c);
        bar.setDuplicateParentStateEnabled(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, MATCH, 1f);
        lp.leftMargin = lp.rightMargin = dp(14);
        volume.addView(bar, lp);
        percent = Ui.text(c, 14, Ui.TEXT, Ui.BOLD);
        percent.setFontFeatureSettings("tnum");
        percent.setGravity(Gravity.END);
        percent.setTextColor(Ui.focused(ink, Ui.TEXT));
        percent.setDuplicateParentStateEnabled(true);
        volume.addView(percent, new LinearLayout.LayoutParams(dp(42), WRAP));
        volume.setOnKeyListener((v, code, e) -> {
            boolean left = code == KeyEvent.KEYCODE_DPAD_LEFT, right = code == KeyEvent.KEYCODE_DPAD_RIGHT;
            if (!left && !right) return false;
            if (e.getAction() == KeyEvent.ACTION_DOWN) turn(right ? 1 : -1);
            return true;
        });
        volume.setOnClickListener(v -> {
            quietly(() -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0));
            showVolume();
        });
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(MATCH, dp(54));
        row.bottomMargin = dp(10);
        view.addView(volume, row);
    }

    private void turn(int by) {
        int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int step = Math.max(1, Math.round(max / 50f));
        int to = Math.max(0, Math.min(max, audio.getStreamVolume(AudioManager.STREAM_MUSIC) + by * step));
        quietly(() -> audio.setStreamVolume(AudioManager.STREAM_MUSIC, to, 0));
        showVolume();
    }

    /** A TV may refuse, while Do not disturb is on for one. */
    private static void quietly(Runnable r) {
        try {
            r.run();
        } catch (SecurityException e) {
            android.util.Log.w("cleartv", "volume", e);
        }
    }

    private void showVolume() {
        boolean mute = audio.isStreamMute(AudioManager.STREAM_MUSIC);
        int max = Math.max(1, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        int now = mute ? 0 : audio.getStreamVolume(AudioManager.STREAM_MUSIC);
        volumeIcon.setImageResource(now == 0 ? R.drawable.q_mute : R.drawable.q_volume);
        percent.setText(c.getString(R.string.quick_percent, now * 100 / max));
        volume.setContentDescription(c.getString(R.string.quick_volume) + " " + percent.getText());
        bar.set(now / (float) max);
    }

    /** The page for one of {@code actions}, or the TV's settings as a whole. */
    private void open(Host host, String... actions) {
        Intent page = page(actions);
        if (page != null) host.leave(page);
        else host.allSettings();
    }

    /** The first of the TV's pages that answers one of {@code actions} and lets apps open it, or null. */
    private Intent page(String... actions) {
        for (String action : actions) {
            ActivityInfo best = null;
            for (ResolveInfo r : c.getPackageManager().queryIntentActivities(new Intent(action), 0)) {
                ActivityInfo a = r.activityInfo;
                // Fire OS answers some with an empty page made for Android's compatibility tests.
                if (!a.exported || a.permission != null || a.name.contains("CTSDummy")) continue;
                if (best == null || AMAZON.equals(a.packageName)) best = a;
                if (AMAZON.equals(best.packageName)) break;
            }
            if (best != null) return new Intent(action).setClassName(best.packageName, best.name);
        }
        return null;
    }

    private LinearLayout line() {
        LinearLayout l = new LinearLayout(c);
        l.setClipChildren(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.bottomMargin = dp(10);
        view.addView(l, lp);
        return l;
    }

    private void pair(View a, View b) {
        LinearLayout l = line();
        LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, dp(72), 1f);
        left.rightMargin = dp(10);
        l.addView(a, left);
        l.addView(b, new LinearLayout.LayoutParams(0, dp(72), 1f));
    }

    private void small(LinearLayout into, int icon, int name, Host host, String... actions) {
        // Amazon keeps its picture and sound page to itself on Fire OS 8: no tile that cannot go there.
        if (host != null && page(actions) == null) return;
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        key(box);
        box.addView(icon(icon, 24));
        TextView t = Ui.text(c, 12, Ui.TEXT, Ui.MEDIUM);
        t.setText(name);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(dp(4), dp(8), dp(4), 0);
        t.setTextColor(Ui.focused(ink, 0xD9FFFFFF));
        t.setDuplicateParentStateEnabled(true);
        box.addView(t);
        if (host != null) box.setOnClickListener(v -> open(host, actions));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(76), 1f);
        if (into.getChildCount() > 0) lp.leftMargin = dp(10);
        into.addView(box, lp);
    }

    /** A sheet of lighter glass that makes room for the lens when it has the focus. */
    private void key(View v) {
        v.setFocusable(true);
        v.setClickable(true);
        Ui.noHighlight(v);
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[] {android.R.attr.state_focused}, Ui.round(0, dp(20)));
        d.addState(new int[0], Ui.round(0x17FFFFFF, dp(20)));
        v.setBackground(d);
    }

    private ImageView icon(int res, int size) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        v.setImageTintList(Ui.focused(ink, 0xE6FFFFFF));
        v.setDuplicateParentStateEnabled(true);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        return v;
    }

    private int dp(float v) {
        return Ui.dp(c, v);
    }

    /** Icon in a disc, a name and what it is doing; the disc carries the accent while it is on. */
    private final class Wide {
        final LinearLayout row = new LinearLayout(c);
        private final ImageView icon;
        private final TextView name, state;
        private Boolean on;

        Wide(int res, String title) {
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), 0, dp(12), 0);
            key(row);
            icon = icon(res, 40);
            icon.setPadding(dp(9), dp(9), dp(9), dp(9));
            row.addView(icon);
            LinearLayout words = new LinearLayout(c);
            words.setOrientation(LinearLayout.VERTICAL);
            words.setPadding(dp(12), 0, 0, 0);
            words.setDuplicateParentStateEnabled(true);
            name = Ui.text(c, 15, Ui.TEXT, Ui.BOLD);
            state = Ui.text(c, 12, Ui.TEXT, Ui.MEDIUM);
            name.setText(title);
            name.setTextColor(Ui.focused(ink, Ui.TEXT));
            state.setTextColor(Ui.focused(ink & 0x00FFFFFF | 0xB3000000, 0xA6FFFFFF));
            state.setPadding(0, dp(4), 0, 0);
            for (TextView t : new TextView[] {name, state}) {
                t.setSingleLine();
                t.setEllipsize(TextUtils.TruncateAt.END);
                t.setDuplicateParentStateEnabled(true);
                words.addView(t);
            }
            row.addView(words, new LinearLayout.LayoutParams(0, WRAP, 1f));
        }

        void name(String title, int res) {
            name.setText(title);
            icon.setImageResource(res);
        }

        void say(String text, boolean on) {
            state.setText(text);
            row.setContentDescription(name.getText() + ", " + text);
            if (this.on != null && this.on == on) return;
            this.on = on;
            StateListDrawable disc = new StateListDrawable();
            Drawable held = Ui.round(ink & 0x00FFFFFF | 0x1F000000, dp(20));
            disc.addState(new int[] {android.R.attr.state_focused}, held);
            disc.addState(new int[0], Ui.round(on ? accent : 0x1FFFFFFF, dp(20)));
            icon.setBackground(disc);
            icon.setImageTintList(Ui.focused(ink, on ? ink : 0xE6FFFFFF));
        }
    }

    private final class Bar extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float part;

        Bar(Context c) {
            super(c);
        }

        void set(float part) {
            if (this.part == part) return;
            this.part = part;
            invalidate();
        }

        @Override
        protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            boolean focused = volume.isFocused();
            float h = dp(6), top = (getHeight() - h) / 2, w = getWidth();
            paint.setColor(focused ? ink & 0x00FFFFFF | 0x33000000 : 0x2EFFFFFF);
            canvas.drawRoundRect(0, top, w, top + h, h / 2, h / 2, paint);
            if (part <= 0) return;
            paint.setColor(focused ? ink : accent);
            canvas.drawRoundRect(0, top, Math.max(h, w * part), top + h, h / 2, h / 2, paint);
        }
    }
}
