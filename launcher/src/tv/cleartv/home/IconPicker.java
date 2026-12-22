package tv.cleartv.home;

import android.content.Context;
import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Picks one app's icon from the icon pack chosen in Options. The choice is saved as
 * {@code icon.<app>=<pack>/<drawable>} in home.conf and only counts while that pack is the chosen
 * one; Automatic removes it, App's own picture keeps the app's art whatever the pack holds.
 */
public final class IconPicker extends Activity {
    static final String APP = "app", LABEL = "label";
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;

    /** One cell: a pack's picture, or Automatic / App's own picture (no pack). */
    private static final class Entry {
        final String value, title, match;
        final IconPack pack;
        final String drawable;

        Entry(String value, String title, IconPack pack, String drawable) {
            this.value = value;
            this.title = title;
            this.pack = pack;
            this.drawable = drawable;
            this.match = IconMatch.squash(title);
        }
    }

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    /** Byte-budgeted thumbnail cache (10 MB) so scrolling huge icon packs stays safe on 1 GB TVs. */
    private final LruCache<String, Drawable> cache = new LruCache<String, Drawable>(10 * 1024) {
        @Override
        protected int sizeOf(String key, Drawable value) {
            if (value instanceof BitmapDrawable) {
                Bitmap b = ((BitmapDrawable) value).getBitmap();
                if (b != null) return Math.max(1, b.getAllocationByteCount() / 1024);
            }
            return 8;
        }
    };
    private final List<Entry> all = new ArrayList<>();
    private final List<Entry> shown = new ArrayList<>();
    private Config cfg;
    private String app, label, pack, current;
    private EditText filter;
    private TextView status;
    private GridView grid;
    private BaseAdapter adapter;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Ui.speak(base));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        cfg = Config.get(this);
        app = getIntent().getStringExtra(APP);
        label = getIntent().getStringExtra(LABEL);
        if (app == null) {
            finish();
            return;
        }
        if (label == null) label = app;
        pack = cfg.get(IconPack.KEY, IconPack.OFF);
        current = cfg.get(IconPack.CHOSEN + app, null);
        // A pick from another pack does not count now, so Automatic is what this tile shows.
        if (current != null && !IconPack.OWN.equals(current) && IconMatch.picked(current, pack) == null) current = null;
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);

        // Glass like Options: the home screen's background, the picker on a pane of smoked glass.
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(cfg.background());
        ImageView wall = new ImageView(this);
        wall.setScaleType(ImageView.ScaleType.CENTER_CROP);
        frame.addView(wall, new FrameLayout.LayoutParams(MATCH, MATCH));
        Walls walls = new Walls(cfg);
        if (walls.key != null) {
            int dim = Integer.parseInt(cfg.get(Config.DIM));
            View shade = new View(this);
            shade.setBackgroundColor(Color.argb(dim * 255 / 100, 0, 0, 0));
            frame.addView(shade, new FrameLayout.LayoutParams(MATCH, MATCH));
            String bent = walls.glassKey();
            boolean needGlass = !bent.equals(Glass.key);
            io.execute(() -> {
                Bitmap b = walls.load(this);
                Glass.Source source = needGlass ? walls.glass(this, b) : null;
                ui.post(() -> {
                    if (isDestroyed()) return;
                    wall.setImageBitmap(b);
                    if (source != null) Glass.set(source, bent);
                    frame.invalidate();
                });
            });
        }
        GlassPanel root = new GlassPanel(this, dp(34));
        root.style(cfg.accent(), walls.key != null && cfg.glassy());
        root.deep();
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(32), dp(24), dp(32), 0);
        FrameLayout.LayoutParams rootLp = new FrameLayout.LayoutParams(MATCH, MATCH);
        rootLp.setMargins(dp(36), dp(30), dp(36), dp(30));
        frame.addView(root, rootLp);

        TextView title = Ui.text(this, 26, Ui.TEXT, Ui.LIGHT);
        title.setText(getString(R.string.icon_for, label));
        root.addView(title);

        filter = new EditText(this);
        filter.setSingleLine();
        filter.setHint(R.string.icon_filter);
        int ink = Ui.ink(cfg.accent());
        filter.setTextColor(Ui.focused(ink, Ui.TEXT));
        filter.setHintTextColor(Ui.focused((ink & 0x00FFFFFF) | 0x80000000, Ui.FAINT));
        // a field of lighter glass instead of the system's underline
        filter.setBackground(Ui.round(0x1FFFFFFF, dp(22)));
        filter.setPadding(dp(20), dp(10), dp(20), dp(10));
        filter.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void afterTextChanged(Editable s) {
                show(s.toString());
            }
        });
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(dp(420), WRAP);
        fl.topMargin = dp(12);
        root.addView(filter, fl);

        status = Ui.text(this, 13, Ui.FAINT, Ui.MEDIUM);
        status.setText(R.string.icon_reading);
        status.setPadding(0, dp(6), 0, dp(10));
        root.addView(status);

        grid = new Lens(this);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(196));
        grid.setHorizontalSpacing(dp(12));
        grid.setVerticalSpacing(dp(12));
        grid.setStretchMode(GridView.STRETCH_SPACING);
        grid.setClipToPadding(false);
        grid.setPadding(0, dp(4), 0, dp(32));
        // The grid's own selector would frame the name under the picture too: the glass lens
        // of the pane goes to the selected card instead (Lens).
        grid.setSelector(new ColorDrawable(Color.TRANSPARENT));
        adapter = new Cells();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, position, id) -> choose(shown.get(position)));
        root.addView(grid, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        setContentView(frame);
        grid.requestFocus();
        io.execute(this::load);
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    /** The grid shows its selection with the glass pane's lens, on the card of the selected cell. */
    private final class Lens extends GridView implements GlassPanel.Target {
        Lens(android.content.Context c) {
            super(c);
        }

        @Override
        public float lens(RectF out) {
            View sel = getSelectedView();
            if (sel == null) {
                out.set(0, 0, getWidth(), 0);
                return 0;
            }
            float grow = dp(5);
            out.set(sel.getLeft() - grow, sel.getTop() - grow, sel.getRight() + grow, sel.getTop() + dp(108) + grow);
            return dp(18) + grow;
        }

        @Override
        public float lensMix() {
            return 0.68f;
        }
    }

    /** Reads the chosen pack's names; pictures are only decoded as their cells appear. */
    private void load() {
        IconPack chosen = IconPack.load(getPackageManager(), pack);
        List<Entry> found = new ArrayList<>();
        if (chosen != null) {
            for (String name : chosen.names()) {
                found.add(new Entry(chosen.pkg + "/" + name, name.replace('_', ' '), chosen, name));
            }
        }
        ui.post(() -> {
            if (isDestroyed()) return;
            all.clear();
            all.add(new Entry(null, getString(R.string.icon_automatic), null, null));
            all.add(new Entry(IconPack.OWN, getString(R.string.icon_own), null, null));
            all.addAll(found);
            show(filter.getText().toString());
            for (int i = 0; i < shown.size(); i++) {
                if (TextUtils.equals(shown.get(i).value, current)) grid.setSelection(i);
            }
            if (!filter.hasFocus()) grid.requestFocus();
        });
    }

    /**
     * Narrows the cells to names containing {@code query}. Without one, pictures whose name
     * matches the app's come first, after Automatic and App's own picture.
     */
    private void show(String query) {
        String q = IconMatch.squash(query);
        String name = IconMatch.squash(label);
        shown.clear();
        List<Entry> rest = new ArrayList<>();
        for (Entry e : all) {
            if (!q.isEmpty()) {
                if (e.pack != null && e.match.contains(q)) shown.add(e);
            } else if (e.pack == null || IconMatch.likeApp(e.match, name)) {
                shown.add(e);
            } else {
                rest.add(e);
            }
        }
        shown.addAll(rest);
        int pictures = all.size() - 2;
        status.setText(all.isEmpty() ? getString(R.string.icon_reading)
                : pictures <= 0 ? getString(R.string.icon_no_pack)
                : !q.isEmpty() ? getString(R.string.icon_count_of, shown.size(), pictures)
                : getString(R.string.icon_count, pictures));
        adapter.notifyDataSetChanged();
    }

    private void choose(Entry e) {
        cfg.set(IconPack.CHOSEN + app, e.value);
        finish();
    }


    private int dp(float v) {
        return Ui.dp(this, v);
    }

    private final class Cells extends BaseAdapter {
        @Override
        public int getCount() {
            return shown.size();
        }

        @Override
        public Object getItem(int position) {
            return shown.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View view, ViewGroup parent) {
            if (view == null) view = cell();
            Entry e = shown.get(position);
            FrameLayout card = (FrameLayout) ((LinearLayout) view).getChildAt(0);
            ImageView image = (ImageView) card.getChildAt(0);
            TextView text = (TextView) card.getChildAt(1);
            TextView name = (TextView) ((LinearLayout) view).getChildAt(1);
            boolean picked = TextUtils.equals(e.value, current);
            name.setText(picked ? "✓ " + e.title : e.title);
            name.setTextColor(picked ? cfg.accent() : Ui.MUTED);
            @SuppressWarnings("unchecked")
            AtomicReference<String> slot = (AtomicReference<String>) image.getTag();
            if (slot == null) {
                slot = new AtomicReference<>();
                image.setTag(slot);
            }
            slot.set(e.value);
            if (e.pack == null) {
                image.setImageDrawable(null);
                text.setText(e.title);
                text.setVisibility(View.VISIBLE);
                return view;
            }
            text.setVisibility(View.GONE);
            Drawable d = cache.get(e.value);
            image.setImageDrawable(d);
            if (d == null && !io.isShutdown()) {
                final AtomicReference<String> ref = slot;
                final int tw = dp(196), th = dp(108);
                io.execute(() -> {
                    if (!e.value.equals(ref.get())) return;
                    Drawable loaded = e.pack.picture(e.drawable, tw, th);
                    ui.post(() -> {
                        if (isDestroyed()) return;
                        if (loaded != null) cache.put(e.value, loaded);
                        if (e.value.equals(ref.get())) image.setImageDrawable(loaded);
                    });
                });
            }
            return view;
        }

        private View cell() {
            LinearLayout cell = new LinearLayout(IconPicker.this);
            cell.setOrientation(LinearLayout.VERTICAL);
            FrameLayout card = new FrameLayout(IconPicker.this);
            // a lighter pane on the smoked glass, edged with light like the home screen's tiles
            GradientDrawable plate = Ui.round(0x1FFFFFFF, dp(18));
            plate.setStroke(Math.max(1, dp(1)), 0x33FFFFFF);
            card.setBackground(plate);
            card.setDuplicateParentStateEnabled(true);
            ImageView image = new ImageView(IconPicker.this);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            card.addView(image, new FrameLayout.LayoutParams(MATCH, MATCH));
            TextView text = Ui.text(IconPicker.this, 15, Ui.TEXT, Ui.MEDIUM);
            text.setGravity(Gravity.CENTER);
            card.addView(text, new FrameLayout.LayoutParams(MATCH, MATCH));
            cell.addView(card, new LinearLayout.LayoutParams(MATCH, dp(108)));
            TextView name = Ui.text(IconPicker.this, 12, Ui.MUTED, Ui.MEDIUM);
            name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setPadding(dp(4), dp(4), dp(4), 0);
            cell.addView(name, new LinearLayout.LayoutParams(MATCH, WRAP));
            return cell;
        }
    }
}
