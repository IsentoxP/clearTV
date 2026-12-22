package tv.cleartv.home;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.tv.TvInputManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Every setting is a row: left/right or OK cycles it, and the change is saved at once. The rows
 * sit on a pane of glass over the current background, so a new picture shows at once beside them.
 */
public final class Options extends Activity {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private final List<Runnable> refreshers = new ArrayList<>();
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private Config cfg;
    /** Counts requests: an answer to one that was cancelled or left behind is dropped. */
    private int netGen;
    private FrameLayout root;
    private ImageView wall;
    private View shade;
    private Aurora aurora;
    private GlassPanel panel;
    private String shownWall;
    /** The picture asked for last; io skips one that has been stepped past already. */
    private volatile String shownGlass;
    private boolean hasWall, hasCustomWall;
    private final Handler ui = new Handler(Looper.getMainLooper());
    /** Options › Picture, OK: the strip of pictures along the bottom; null while it is closed. */
    private GlassPanel strip;
    private volatile boolean stripOpen;
    private View stripFrom;
    private int panelAccent;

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
                Config.POSITION, Config.LABELS, Config.TILE_STYLE, Config.LOGOS, Config.CHIPS, Config.CLOCK, Config.GREETING, Config.WEATHER);
        list.addView(weatherLocationRow());
        list.addView(choice(Config.WEATHER_UNIT));
        for (Config.Choice c : new Config.Choice[] {Config.SAVER, Config.SAVER_LOOK, Config.SAVER_SHIFT,
                Config.EVENING, Config.MEMORY}) {
            list.addView(choice(c));
        }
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
        list.addView(action(getString(R.string.check_updates), this::checkUpdates));
        list.addView(action(getString(Stock.fire(this) ? R.string.open_amazon_home : R.string.open_stock_home), () -> {
            if (Guard.stockHome(this)) finish();
            else Toast.makeText(this, R.string.could_not_open, Toast.LENGTH_SHORT).show();
        }));

        TextView about = Ui.text(this, 12, 0x8CFFFFFF, Ui.MEDIUM);
        about.setLineSpacing(0, 1.4f);
        about.setPadding(dp(18), dp(22), dp(18), dp(8));
        about.setText(getString(R.string.about, cfg.dir() + "/" + Config.FILE, Config.WALLPAPERS,
                "/sdcard/Android/media/" + getPackageName() + "/", Library.FILE, Library.DIR));
        list.addView(about);

        setContentView(root);
        refresh();
    }

    @Override
    protected void onPause() {
        super.onPause();
        netGen++;
        closeStrip();
        aurora.stop();
    }

    @Override
    public void onBackPressed() {
        if (strip != null) closeStrip();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        Sheet.closeFor(this);
        ui.removeCallbacksAndMessages(null);
        io.shutdownNow();
        net.shutdownNow();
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
        panelAccent = cfg.accent();
        panel.style(panelAccent, "full".equals(cfg.get(Config.GLASS)));
        String mode = cfg.get(Config.BACKGROUND);
        int dim = Integer.parseInt(cfg.get(Config.DIM));
        boolean glow = "aurora".equals(mode);
        root.setBackgroundColor(cfg.background());
        Glass.black("black".equals(mode));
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
        if (walls.key == null) {
            wall.setImageDrawable(null);
            shownWall = shownGlass = null;
            if (!glow && Glass.source() != null) Glass.set(null, null);
            return;
        }
        picture(walls);
    }

    /** Loads the picture and its glass, unless they are on screen already. */
    private void picture(Walls walls) {
        String key = walls.key, bent = walls.glassKey();
        boolean picture = !key.equals(shownWall);
        if (!picture && bent.equals(shownGlass)) return;
        shownWall = key;
        shownGlass = bent;
        io.execute(() -> {
            if (!bent.equals(shownGlass)) return;
            Bitmap b = walls.load(this);
            Glass.Source source = walls.glass(this, b);
            runOnUiThread(() -> {
                if (isDestroyed() || !bent.equals(shownGlass)) return;
                wall.setImageBitmap(b);
                Glass.set(source, bent);
                // Accent "Matching": a new photo's colour is known only once it has been read.
                if (strip == null && cfg.accent() != panelAccent) refresh();
            });
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        cfg.refresh();
        refresh();
    }

    /**
     * OK on Options › Picture: the settings make room for the whole picture and a strip of all of
     * them. Moving along it shows each one on the screen at once; OK takes it, Back changes nothing.
     */
    private void openStrip(View from) {
        if (strip != null) return;
        stripOpen = true;
        stripFrom = from;
        String now = cfg.get(Config.SCENE);
        boolean wasScene = "scene".equals(cfg.get(Config.BACKGROUND));
        LinearLayout tiles = new LinearLayout(this);
        tiles.setClipChildren(false);
        tiles.setClipToPadding(false);
        tiles.setPadding(dp(12), dp(16), dp(12), dp(4));
        SceneTile first = null;
        for (String scene : Config.SCENE.values) {
            boolean current = scene.equals(now);
            SceneTile t = new SceneTile(this, scene, Text.name(this, Config.SCENE, scene), current);
            t.setOnFocusChangeListener((v, has) -> {
                if (!has) return;
                ui.removeCallbacksAndMessages(null);
                // A quick run along the strip loads only the picture it ends on.
                ui.postDelayed(() -> preview(scene), 140);
            });
            t.setOnClickListener(v -> {
                cfg.set(Config.BACKGROUND.key, "scene");
                cfg.set(Config.SCENE.key, scene);
                if (!current || !wasScene) cfg.followBackground();
                closeStrip();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
            lp.leftMargin = lp.rightMargin = dp(8);
            tiles.addView(t, lp);
            if (current || first == null) first = t;
            Walls small = new Walls(cfg, scene);
            io.execute(() -> {
                if (!stripOpen) return;
                Bitmap b = small.thumb(this);
                runOnUiThread(() -> {
                    if (!isDestroyed()) t.show(b);
                });
            });
        }
        DockScroll scroll = new DockScroll(this);
        scroll.setFocusable(false);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);
        scroll.addView(tiles, new FrameLayout.LayoutParams(WRAP, WRAP));
        strip = new GlassPanel(this, dp(30));
        strip.setOrientation(LinearLayout.VERTICAL);
        strip.style(cfg.accent(), "full".equals(cfg.get(Config.GLASS)));
        strip.deep();
        strip.addView(scroll, new LinearLayout.LayoutParams(MATCH, WRAP));
        TextView hint = Ui.text(this, 13, 0x99FFFFFF, Ui.MEDIUM);
        hint.setText(R.string.preview_hint);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(dp(18), 0, dp(18), dp(14));
        strip.addView(hint, new LinearLayout.LayoutParams(MATCH, WRAP));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM);
        lp.setMargins(dp(32), 0, dp(32), dp(30));
        root.addView(strip, lp);
        first.requestFocus();
        panel.setVisibility(View.INVISIBLE);
    }

    private void preview(String scene) {
        if (strip == null || isDestroyed()) return;
        aurora.setVisibility(View.GONE);
        aurora.release();
        Glass.black(false);
        shade.setBackgroundColor(Color.argb(Integer.parseInt(cfg.get(Config.DIM)) * 255 / 100, 0, 0, 0));
        strip.style(cfg.accentWith(scene), "full".equals(cfg.get(Config.GLASS)));
        picture(new Walls(cfg, scene));
    }

    /** Back to the settings, on the picture they name. */
    private void closeStrip() {
        if (strip == null) return;
        ui.removeCallbacksAndMessages(null);
        panel.setVisibility(View.VISIBLE);
        if (stripFrom != null) stripFrom.requestFocus();
        root.removeView(strip);
        stripOpen = false;
        strip = null;
        stripFrom = null;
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
        row.setOnClickListener(v -> {
            if (c == Config.SCENE) openStrip(row);
            else step(c, 1);
        });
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
                    || c == Config.WEATHER_UNIT && ("off".equals(cfg.get(Config.WEATHER)) || weatherPlaceSummary() == null)
                    || (c == Config.SAVER_LOOK || c == Config.SAVER_SHIFT) && "off".equals(cfg.get(Config.SAVER))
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
        show.run();
        return row;
    }

    private boolean step(Config.Choice c, int by) {
        int n = c.values.length;
        // Nothing to switch to, as Icon pack with none installed: keep what is saved, so a pack
        // that comes back is still the chosen one.
        if (n < 2) return true;
        int i = Arrays.asList(c.values).indexOf(cfg.get(c));
        cfg.set(c.key, c.values[((i + by) % n + n) % n]);
        if (c == Config.BACKGROUND || c == Config.SCENE) cfg.followBackground();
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
        show.run();
        return row;
    }

    /** Options › Weather location: shows the current city (or coordinates) and opens city search. */
    private View weatherLocationRow() {
        LinearLayout row = row();
        TextView name = label(getString(R.string.weather_location));
        TextView value = Ui.text(this, 15, Ui.MUTED, Ui.MEDIUM);
        value.setSingleLine();
        value.setEllipsize(TextUtils.TruncateAt.END);
        value.setMaxWidth(dp(220));
        value.setGravity(Gravity.END);
        value.setPadding(0, 0, dp(8), 0);
        TextView chevron = Ui.text(this, 16, Ui.MUTED, Ui.MEDIUM);
        chevron.setText("›");
        row.addView(name, new LinearLayout.LayoutParams(0, WRAP, 1f));
        row.addView(value, new LinearLayout.LayoutParams(WRAP, WRAP));
        row.addView(chevron);
        row.setOnClickListener(v -> weatherLocationSheet(""));
        Runnable show = () -> {
            boolean focused = row.isFocused();
            String cur = weatherPlaceSummary();
            value.setText(cur == null ? getString(R.string.weather_not_set) : cur);
            int ink = Ui.ink(cfg.accent());
            name.setTextColor(focused ? ink : Ui.TEXT);
            value.setTextColor(focused ? ink & 0x00FFFFFF | 0xCC000000 : 0xBFFFFFFF);
            chevron.setTextColor(focused ? ink : 0x80FFFFFF);
            row.setAlpha("off".equals(cfg.get(Config.WEATHER)) ? 0.4f : 1f);
        };
        row.setOnFocusChangeListener((v, has) -> show.run());
        refreshers.add(show);
        show.run();
        return row;
    }

    private String weatherPlaceSummary() {
        String lat = cfg.get(Weather.LAT, null), lon = cfg.get(Weather.LON, null);
        if (Weather.url(lat, lon) == null) return null;
        String place = cfg.get(Weather.PLACE, null);
        return place != null ? place : lat.trim() + ", " + lon.trim();
    }

    private void weatherLocationSheet(String initialQuery) {
        String cur = weatherPlaceSummary();
        String msg = cur != null ? getString(R.string.weather_location_current, cur)
                : getString(R.string.weather_location_hint);
        Sheet sheet = new Sheet(this, getString(R.string.weather_location), msg).wide(460);
        EditText field = sheet.field(initialQuery);
        field.setHint(R.string.weather_search_hint);
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        field.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                            && event.getAction() == KeyEvent.ACTION_DOWN)) {
                sheet.dismiss();
                searchWeather(field.getText().toString());
                return true;
            }
            return false;
        });
        sheet.add(getString(R.string.weather_search), () -> searchWeather(field.getText().toString()));
        if (cur != null) {
            sheet.add(getString(R.string.weather_clear_place), () -> {
                cfg.set(Weather.LAT, null);
                cfg.set(Weather.LON, null);
                cfg.set(Weather.PLACE, null);
                refresh();
                Toast.makeText(this, R.string.weather_location_cleared, Toast.LENGTH_SHORT).show();
            });
        }
        sheet.add(getString(R.string.cancel), null);
        sheet.show();
    }

    private void searchWeather(String raw) {
        String q = raw == null ? "" : raw.trim();
        if (q.isEmpty()) {
            Toast.makeText(this, R.string.weather_search_hint, Toast.LENGTH_SHORT).show();
            weatherLocationSheet("");
            return;
        }
        final int gen = ++netGen;
        Sheet busy = new Sheet(this, getString(R.string.weather_location),
                getString(R.string.weather_searching, q)).wide(420);
        busy.onCancel(() -> netGen++);
        busy.add(getString(R.string.cancel), () -> netGen++);
        busy.show();
        final String lang = Locale.getDefault().getLanguage();
        try {
            net.execute(() -> {
                List<Weather.Place> found = null;
                try {
                    found = Weather.search(q, lang);
                } catch (IOException | RuntimeException e) {
                    android.util.Log.i("cleartv", "weather search: " + e);
                }
                final List<Weather.Place> places = found;
                runOnUiThread(() -> {
                    busy.dismiss();
                    if (isDestroyed() || isFinishing() || gen != netGen) return;
                    if (places == null) {
                        Toast.makeText(this, R.string.weather_search_failed, Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (places.isEmpty()) {
                        Toast.makeText(this, getString(R.string.weather_no_results, q), Toast.LENGTH_LONG).show();
                        weatherLocationSheet(q);
                        return;
                    }
                    Sheet pick = new Sheet(this, getString(R.string.weather_location),
                            getString(R.string.weather_pick_place)).wide(500);
                    for (Weather.Place p : places) {
                        pick.add(p.label(), () -> pickWeatherPlace(p));
                    }
                    pick.add(getString(R.string.weather_search_again), () -> weatherLocationSheet(q));
                    pick.add(getString(R.string.cancel), null);
                    pick.show();
                });
            });
        } catch (RejectedExecutionException ignored) {
            busy.dismiss();
        }
    }

    private void pickWeatherPlace(Weather.Place p) {
        cfg.set(Weather.LAT, Weather.coord(p.lat));
        cfg.set(Weather.LON, Weather.coord(p.lon));
        cfg.set(Weather.PLACE, p.shortName());
        if ("off".equals(cfg.get(Config.WEATHER))) cfg.set(Config.WEATHER.key, "on");
        refresh();
        Toast.makeText(this, getString(R.string.weather_location_saved, p.shortName()), Toast.LENGTH_SHORT).show();
    }

    /** Asks GitHub once, now, and says what it found. Installing stays with the user. */
    private void checkUpdates() {
        final int gen = ++netGen;
        String title = getString(R.string.check_updates);
        Sheet busy = new Sheet(this, title, getString(R.string.update_checking)).wide(420);
        busy.onCancel(() -> netGen++);
        busy.add(getString(R.string.cancel), () -> netGen++);
        busy.show();
        net.execute(() -> {
            String found = null;
            try {
                found = Update.latest();
            } catch (IOException | RuntimeException e) {
                android.util.Log.i("cleartv", "update check: " + e);
            }
            final String latest = found;
            runOnUiThread(() -> {
                busy.dismiss();
                if (isDestroyed() || isFinishing() || gen != netGen) return;
                String have = Update.installed(this);
                String text = latest == null ? getString(R.string.update_failed)
                        : Update.newer(latest, have) ? getString(R.string.update_available, latest, have, Update.PAGE)
                        : getString(R.string.update_none, have);
                new Sheet(this, title, text).wide(460).add(getString(R.string.done), null).show();
            });
        });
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
                .add(getString(R.string.reset), () -> {
                    cfg.removePrefix("name.", "apps.", "inputs.", IconPack.CHOSEN);
                    refresh(); // rows name inputs, which have their own names back
                })
                .show();
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }
}
