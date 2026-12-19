package tv.cleartv.home;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.tv.TvInputManager;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Every setting is a row: left/right or OK cycles it, and the change is saved at once. The rows
 * sit on a pane of glass over the current background, so a new picture shows at once beside them.
 */
public final class Options extends Activity {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private final List<Runnable> refreshers = new ArrayList<>();
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private Config cfg;
    private FrameLayout root;
    private ImageView wall;
    private View shade;
    private Aurora aurora;
    private GlassPanel panel;
    private String shownWall, shownGlass;
    private boolean hasWall, hasCustomWall;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        cfg = Config.get(this);

        root = new FrameLayout(this);
        wall = new ImageView(this);
        wall.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(wall, new FrameLayout.LayoutParams(MATCH, MATCH));
        aurora = new Aurora(this);
        aurora.setVisibility(View.GONE);
        root.addView(aurora, new FrameLayout.LayoutParams(MATCH, MATCH));
        shade = new View(this);
        root.addView(shade, new FrameLayout.LayoutParams(MATCH, MATCH));

        panel = new GlassPanel(this, dp(34));
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setLensRadius(dp(17));
        panel.deep();
        TextView title = Ui.text(this, 24, Ui.TEXT, Ui.BOLD);
        title.setText(R.string.options);
        title.setPadding(dp(30), dp(22), dp(30), dp(12));
        panel.addView(title);
        ScrollView scroll = new ListScroll(this);
        scroll.setFocusable(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        // Rows fade out under the title instead of being cut.
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(dp(22));
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(12), 0, dp(12), dp(20));
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(500), MATCH);
        lp.setMargins(dp(36), dp(30), 0, dp(30));
        root.addView(panel, lp);

        TvInputManager tv = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
        List<Item> inputs = Catalog.inputs(this, tv);
        Config.Choice startup = inputs.isEmpty() ? null : Input.choice(cfg, inputs);
        Config.Choice idle = inputs.isEmpty() ? null : Input.idleChoice(cfg);

        add(list, R.string.group_design, Config.GLASS, Config.ACCENT, Config.TILES, Config.LAYOUT,
                Config.POSITION, Config.LABELS, Config.TILE_STYLE, Config.LOGOS, Config.CHIPS, Config.CLOCK, Config.GREETING, Config.WEATHER, Config.SAVER, Config.EVENING, Config.MEMORY);
        add(list, R.string.group_background, Config.BACKGROUND, Config.SCENE, Config.TONE, Config.DIM, Config.ROTATE);
        list.addView(action(getString(R.string.next_wallpaper), () -> {
            if ("scene".equals(cfg.get(Config.BACKGROUND))) {
                step(Config.SCENE, 1);
                return;
            }
            cfg.nextWallpaper();
            refresh();
        }));
        add(list, R.string.group_apps, Config.ORDER, Config.ALL_APPS, Config.LIBRARY, Config.ART);
        LinearLayout packRow = new LinearLayout(this);
        packRow.setOrientation(LinearLayout.VERTICAL);
        list.addView(packRow);
        // Finding the packs opens every theme app's resources: keep it off the UI thread.
        io.execute(() -> {
            Config.Choice packs = IconPack.choice(IconPack.installed(getPackageManager()),
                    getString(R.string.icon_pack_off), getString(R.string.icon_pack_none));
            runOnUiThread(() -> {
                if (!isDestroyed()) packRow.addView(choice(packs));
            });
        });
        list.addView(action(getString(R.string.apps_on_home), () -> pick(Catalog.APPS)));
        add(list, R.string.row_inputs, Config.INPUTS, Config.SWITCH);
        if (startup != null) list.addView(choice(startup));
        if (startup != null && idle != null) list.addView(choice(idle));
        list.addView(action(getString(R.string.inputs_on_home), () -> pick(Catalog.INPUTS)));
        add(list, R.string.group_more, Config.LOCK);
        list.addView(action(getString(R.string.reset_layout), this::reset));
        list.addView(action(getString(R.string.export_settings), this::export));
        list.addView(action(getString(R.string.open_amazon_home), () -> {
            Guard.amazon(this);
            finish();
        }));

        TextView about = Ui.text(this, 12, 0x8CFFFFFF, Ui.MEDIUM);
        about.setLineSpacing(0, 1.4f);
        about.setPadding(dp(18), dp(22), dp(18), dp(8));
        about.setText(getString(R.string.about, cfg.dir + "/" + Config.FILE, Config.WALLPAPERS,
                "/sdcard/Android/media/" + getPackageName() + "/", Library.FILE, Library.DIR));
        list.addView(about);

        setContentView(root);
        refresh();
    }

    @Override
    protected void onPause() {
        super.onPause();
        aurora.stop();
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    private void add(LinearLayout list, int title, Config.Choice... choices) {
        TextView head = Ui.text(this, 13, 0x99FFFFFF, Ui.BOLD);
        head.setText(title);
        head.setPadding(dp(18), dp(list.getChildCount() == 0 ? 4 : 22), dp(18), dp(8));
        list.addView(head);
        for (Config.Choice c : choices) list.addView(choice(c));
    }

    /** The background as the home screen will show it, and the glass made from it. */
    private void background(Walls walls) {
        panel.style(cfg.accent(), "full".equals(cfg.get(Config.GLASS)));
        String mode = cfg.get(Config.BACKGROUND);
        int dim = Integer.parseInt(cfg.get(Config.DIM));
        boolean glow = "aurora".equals(mode);
        root.setBackgroundColor(cfg.background());
        shade.setBackgroundColor(glow || walls.key != null ? Color.argb(dim * 255 / 100, 0, 0, 0) : Color.TRANSPARENT);
        aurora.setVisibility(glow ? View.VISIBLE : View.GONE);
        if (glow) {
            String auroraKey = "aurora:" + dim;
            aurora.onFrame(frame -> {
                // One picture is enough here: the pane covers text, not the light show.
                if (auroraKey.equals(Glass.key)) return;
                Glass.set(Glass.Source.soft(frame, aurora.getWidth(), aurora.getHeight(), dim), auroraKey);
            });
            aurora.start();
        } else {
            aurora.release();
        }
        String key = walls.key, bent = walls.glassKey();
        if (key == null) {
            wall.setImageDrawable(null);
            shownWall = shownGlass = null;
            if (!glow && Glass.source() != null) Glass.set(null, null);
            return;
        }
        boolean picture = !key.equals(shownWall);
        if (!picture && bent.equals(shownGlass)) return;
        shownWall = key;
        shownGlass = bent;
        io.execute(() -> {
            Bitmap b = walls.load(this);
            Glass.Source source = walls.glass(this, b);
            runOnUiThread(() -> {
                if (isDestroyed() || !bent.equals(shownGlass)) return;
                wall.setImageBitmap(b);
                Glass.set(source, bent);
            });
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        cfg.refresh();
        refresh();
    }

    private void refresh() {
        Walls walls = new Walls(cfg);
        hasWall = walls.key != null;
        hasCustomWall = walls.custom();
        for (Runnable r : refreshers) r.run();
        background(walls);
    }

    private View choice(Config.Choice c) {
        LinearLayout row = row();
        TextView name = label(Text.title(this, c));
        TextView value = Ui.text(this, 15, Ui.MUTED, Ui.MEDIUM);
        value.setGravity(Gravity.END);
        row.addView(name, new LinearLayout.LayoutParams(0, WRAP, 1f));
        row.addView(value, new LinearLayout.LayoutParams(WRAP, WRAP));
        row.setOnClickListener(v -> step(c, 1));
        row.setOnKeyListener((v, code, e) -> {
            if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) return step(c, -1);
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT) return step(c, 1);
            return false;
        });
        Runnable show = () -> {
            boolean focused = row.isFocused();
            String text = Text.name(this, c, cfg.get(c));
            if (c == Config.ACCENT) {
                SpannableString s = new SpannableString(focused ? "‹  ●  " + text + "  ›" : "●  " + text);
                // On the lens, which has that colour already, the dot would vanish.
                if (!focused) s.setSpan(new ForegroundColorSpan(cfg.accent()), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                value.setText(s);
            } else {
                value.setText(focused ? "‹  " + text + "  ›" : text);
            }
            int ink = Ui.ink(cfg.accent());
            name.setTextColor(focused ? ink : Ui.TEXT);
            value.setTextColor(focused ? ink & 0x00FFFFFF | 0xCC000000 : 0xBFFFFFFF);
            String back = cfg.get(Config.BACKGROUND);
            boolean off = c == Config.SCENE && !"scene".equals(back) && !("image".equals(back) && !hasCustomWall)
                    || c == Config.GLASS && !hasWall && !"aurora".equals(back)
                    || c == Config.TONE && !hasWall
                    || (c == Config.DIM || c == Config.ROTATE)
                    && !"image".equals(back)
                    && !(c == Config.DIM && "scene".equals(back))
                    && !"adaptive-tint".equals(back)
                    && !(c == Config.DIM && "aurora".equals(back))
                    && !(c == Config.DIM && "video".equals(back))
                    || c == Config.SWITCH && "off".equals(cfg.get(Config.INPUTS))
                    || Config.IDLE_INPUT.equals(c.key) && ("home".equals(cfg.get(Config.WAKE_INPUT, "home")) || "off".equals(cfg.get(Config.INPUTS)))
                    || c == Config.ALL_APPS && "on".equals(cfg.get(Config.LOCK));
            row.setAlpha(off ? 0.4f : 1f);
        };
        row.setOnFocusChangeListener((v, has) -> show.run());
        refreshers.add(show);
        return row;
    }

    private boolean step(Config.Choice c, int by) {
        int n = c.values.length;
        // Nothing to switch to, as Icon pack with none installed: keep what is saved, so a pack
        // that comes back is still the chosen one.
        if (n < 2) return true;
        int i = Arrays.asList(c.values).indexOf(cfg.get(c));
        cfg.set(c.key, c.values[((i + by) % n + n) % n]);
        refresh();
        if (c == Config.LOCK && "on".equals(cfg.get(c))) {
            Toast.makeText(this, getString(R.string.lock_on, (int) (Home.UNLOCK_MS / 1000)),
                    Toast.LENGTH_LONG).show();
        }
        return true;
    }

    private View action(String text, Runnable run) {
        LinearLayout row = row();
        TextView name = label(text);
        row.addView(name, new LinearLayout.LayoutParams(0, WRAP, 1f));
        TextView chevron = Ui.text(this, 16, Ui.MUTED, Ui.MEDIUM);
        chevron.setText("›");
        row.addView(chevron);
        row.setOnClickListener(v -> run.run());
        Runnable show = () -> {
            int ink = Ui.ink(cfg.accent());
            name.setTextColor(row.isFocused() ? ink : Ui.TEXT);
            chevron.setTextColor(row.isFocused() ? ink : 0x80FFFFFF);
        };
        row.setOnFocusChangeListener((v, has) -> show.run());
        refreshers.add(show);
        return row;
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setClickable(true);
        row.setPadding(dp(18), dp(12), dp(18), dp(12));
        Ui.noHighlight(row);
        row.setLayoutParams(new LinearLayout.LayoutParams(MATCH, WRAP));
        return row;
    }

    private TextView label(String text) {
        TextView v = Ui.text(this, 15, Ui.TEXT, Ui.MEDIUM);
        v.setSingleLine();
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setPadding(0, 0, dp(12), 0);
        v.setText(text);
        return v;
    }

    private void pick(String kind) {
        List<Item> items = Catalog.APPS.equals(kind)
                ? Catalog.apps(this)
                : Catalog.inputs(this, (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE));
        CharSequence[] names = new CharSequence[items.size()];
        boolean[] on = new boolean[items.size()];
        for (int i = 0; i < items.size(); i++) {
            names[i] = Catalog.label(cfg, items.get(i));
            on[i] = Catalog.shown(cfg, kind, items.get(i));
        }
        new Sheet(this, getString(Catalog.APPS.equals(kind) ? R.string.apps_on_home : R.string.inputs_on_home), null)
                .addChecks(names, on, i -> Catalog.setShown(cfg, kind, items.get(i), on[i]))
                .add(getString(R.string.done), null)
                .show();
    }

    private void export() {
        java.io.File copy = cfg.export();
        Toast.makeText(this, copy == null ? getString(R.string.export_failed)
                : getString(R.string.export_done, copy.getPath()), Toast.LENGTH_LONG).show();
    }

    private void reset() {
        new Sheet(this, getString(R.string.reset_title), getString(R.string.reset_message))
                .add(getString(R.string.cancel), null)
                .add(getString(R.string.reset), () -> cfg.removePrefix("name.", "apps.", "inputs.", IconPack.CHOSEN))
                .show();
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }
}
