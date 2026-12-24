package tv.cleartv.home;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;

/**
 * A small card of glass with what plays in the background: picture, title, artist and app. Gone
 * while nothing plays. Android calls when something changes, so there is no polling, and the card
 * has no progress bar: only its three small bars move. {@link Saver} shows the same title large.
 * Needs {@link MediaAccess}.
 */
final class NowPlaying {
    interface Opener {
        void open(String pkg, PendingIntent own);
    }

    final GlassPanel view;
    private final Context c;
    private final Handler ui;
    private final ExecutorService io;
    private final MediaSessionManager sessions;
    private final LinearLayout card;
    private final ImageView art;
    private final TextView title, line;
    private final Mark mark;
    /** Previous, play or pause, next: beside the card, each with the lens of its own. */
    private final ImageView[] keys = new ImageView[3];
    static final int PREVIOUS = 0, TOGGLE = 1, NEXT = 2;
    private final List<MediaController> watched = new ArrayList<>();
    private MediaController shown;
    private String key = "", artKey = "";
    private boolean on;
    /** What the screensaver shows of the title, and who wants to know when it changes. */
    private String name = "", by = "";
    private boolean plays;
    private Runnable onChange;

    private final MediaSessionManager.OnActiveSessionsChangedListener changed = this::watch;

    private final MediaController.Callback state = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState s) {
            update();
        }

        @Override
        public void onMetadataChanged(MediaMetadata m) {
            update();
        }
    };

    NowPlaying(Context c, Handler ui, ExecutorService io, Opener opener) {
        this.c = c;
        this.ui = ui;
        this.io = io;
        sessions = (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
        view = new GlassPanel(c, dp(20));
        view.setLensRadius(dp(16));
        view.setPadding(dp(4), dp(4), dp(4), dp(4));
        card = new LinearLayout(c);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(6), dp(6), dp(12), dp(6));
        card.setFocusable(true);
        card.setClickable(true);
        card.setLongClickable(true);
        Ui.noHighlight(card);
        art = new ImageView(c);
        LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(dp(42), dp(42));
        artLp.rightMargin = dp(12);
        card.addView(art, artLp);
        LinearLayout words = new LinearLayout(c);
        words.setOrientation(LinearLayout.VERTICAL);
        title = Ui.text(c, 14, Ui.TEXT, Ui.BOLD);
        line = Ui.text(c, 12, 0xB3FFFFFF, Ui.MEDIUM);
        for (TextView v : new TextView[] {title, line}) {
            v.setSingleLine();
            v.setEllipsize(TextUtils.TruncateAt.END);
            v.setMaxWidth(dp(210));
            v.setDuplicateParentStateEnabled(true);
        }
        line.setPadding(0, dp(4), 0, 0);
        // wrap, not the default match: with that a new text would keep the old width
        words.addView(title, new LinearLayout.LayoutParams(-2, -2));
        words.addView(line, new LinearLayout.LayoutParams(-2, -2));
        card.addView(words);
        mark = new Mark(c);
        mark.setDuplicateParentStateEnabled(true);
        LinearLayout.LayoutParams markLp = new LinearLayout.LayoutParams(dp(14), dp(14));
        markLp.leftMargin = dp(14);
        card.addView(mark, markLp);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.addView(card);
        int[] names = {R.string.music_previous, R.string.music_pause, R.string.music_next};
        int[] icons = {R.drawable.m_prev, R.drawable.m_pause, R.drawable.m_next};
        for (int i = 0; i < keys.length; i++) {
            int what = i;
            ImageView k = keys[i] = new ImageView(c);
            k.setImageResource(icons[i]);
            k.setContentDescription(c.getString(names[i]));
            k.setPadding(dp(9), dp(9), dp(9), dp(9));
            k.setFocusable(true);
            k.setClickable(true);
            Ui.noHighlight(k);
            k.setOnClickListener(v -> press(what));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(40), dp(40));
            lp.rightMargin = i == NEXT ? dp(6) : dp(2);
            view.addView(k, lp);
        }
        view.setVisibility(View.GONE);
        card.setOnClickListener(v -> {
            if (shown != null) opener.open(shown.getPackageName(), shown.getSessionActivity());
        });
        card.setOnLongClickListener(v -> {
            press(TOGGLE);
            return true;
        });
    }

    /** One of the three keys, here or in the screensaver. False when the app does not offer it. */
    boolean press(int what) {
        if (!can(what)) return false;
        MediaController.TransportControls t = shown.getTransportControls();
        if (what == PREVIOUS) t.skipToPrevious();
        else if (what == NEXT) t.skipToNext();
        else if (playing(shown)) t.pause();
        else t.play();
        return true;
    }

    /** Whether the app that plays takes this key: a radio has no next title. */
    boolean can(int what) {
        return shown != null && can(shown, what);
    }

    private static boolean can(MediaController m, int what) {
        if (what == TOGGLE) return true;
        PlaybackState s = m.getPlaybackState();
        return s != null && (s.getActions() & (what == PREVIOUS ? PlaybackState.ACTION_SKIP_TO_PREVIOUS
                : PlaybackState.ACTION_SKIP_TO_NEXT)) != 0;
    }

    /** Called on the UI thread after the title, its picture or play and pause changed. */
    void onChange(Runnable r) {
        onChange = r;
    }

    /** Something is on the card, playing or paused. */
    boolean showing() {
        return shown != null;
    }

    boolean plays() {
        return shown != null && plays;
    }

    String name() {
        return name;
    }

    /** The artist, or the app without one. */
    String by() {
        return by;
    }

    /** Changes with the title's picture. */
    String picture() {
        return artKey;
    }

    /** Behind the screensaver the bars on the card stand still. */
    void rest(boolean on) {
        mark.rest(on);
    }

    /**
     * The title's picture at full size, or the app's icon without one; may be null. Asked for
     * again each time, so no large picture stays in memory. Not on the UI thread.
     */
    static Bitmap large(Context c, MediaController m) {
        try {
            MediaMetadata d = m.getMetadata();
            Bitmap b = d == null ? null : cover(d);
            return b != null ? soft(b) : draw(c, m.getPackageName(), Ui.dp(c, Turntable.COVER));
        } catch (RuntimeException | OutOfMemoryError | PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    MediaController session() {
        return shown;
    }

    void style(int accent, boolean glassy) {
        view.style(accent, glassy);
        view.deep();
        int ink = Ui.ink(accent);
        title.setTextColor(Ui.focused(ink, Ui.TEXT));
        line.setTextColor(Ui.focused(ink & 0x00FFFFFF | 0xB3000000, 0xB3FFFFFF));
        mark.colors(ink, accent);
        for (ImageView k : keys) k.setImageTintList(Ui.focused(ink, Ui.CHIP_TEXT));
    }

    boolean focused() {
        return view.hasFocus();
    }

    /** Takes the focus when the card shows: play or pause, what one comes here for most. */
    View target() {
        return view.getVisibility() == View.VISIBLE ? keys[TOGGLE] : null;
    }

    /** Left and right stay on the card and its keys. */
    View beside(View from, int step) {
        for (int i = view.indexOfChild(from) + step; i >= 0 && i < view.getChildCount(); i += step) {
            if (view.getChildAt(i).getVisibility() == View.VISIBLE) return view.getChildAt(i);
        }
        return from;
    }

    private static ComponentName access(Context c) {
        return new ComponentName(c, MediaAccess.class);
    }

    /** Whether notification access is granted: only then does Android name the sessions. */
    static boolean allowed(Context c) {
        try {
            ((MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE)).getActiveSessions(access(c));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The home screen is in front: look now, then listen. */
    void start() {
        if (on || sessions == null) return;
        mark.rest(false);
        try {
            List<MediaController> now = sessions.getActiveSessions(access(c));
            sessions.addOnActiveSessionsChangedListener(changed, access(c), ui);
            on = true;
            watch(now);
        } catch (RuntimeException e) {
            hide(); // no access
        }
    }

    /**
     * Behind another screen nothing listens. A paused title stays, to go on from here later; it
     * was on the card, so it is one that plays in the background. It goes when its app closes.
     */
    void stop() {
        if (on) sessions.removeOnActiveSessionsChangedListener(changed);
        on = false;
        mark.rest(true);
        unwatch();
    }

    void off() {
        stop();
        hide();
    }

    private void unwatch() {
        for (MediaController m : watched) m.unregisterCallback(state);
        watched.clear();
    }

    private void watch(List<MediaController> now) {
        unwatch();
        if (!on) return;
        if (now != null) {
            for (MediaController m : now) {
                if (c.getPackageName().equals(m.getPackageName())) continue;
                m.registerCallback(state, ui);
                watched.add(m);
            }
        }
        update();
    }

    private static boolean playing(MediaController m) {
        PlaybackState s = m.getPlaybackState();
        if (s == null) return false;
        switch (s.getState()) {
            case PlaybackState.STATE_PLAYING:
            case PlaybackState.STATE_BUFFERING:
            case PlaybackState.STATE_FAST_FORWARDING:
            case PlaybackState.STATE_REWINDING:
            case PlaybackState.STATE_SKIPPING_TO_NEXT:
            case PlaybackState.STATE_SKIPPING_TO_PREVIOUS:
                return true;
            default:
                return false;
        }
    }

    private static boolean paused(MediaController m) {
        PlaybackState s = m.getPlaybackState();
        return s != null && s.getState() == PlaybackState.STATE_PAUSED;
    }

    private static String text(MediaMetadata m, String... keys) {
        for (String k : keys) {
            CharSequence s = m.getText(k);
            if (s != null && s.toString().trim().length() > 0) return s.toString().trim();
        }
        return "";
    }

    /** What plays wins; the title on the card stays while it is only paused. */
    private void update() {
        if (!on) return;
        MediaController pick = null;
        for (MediaController m : watched) {
            if (named(m) && playing(m)) {
                pick = m;
                break;
            }
        }
        if (pick == null && shown != null) {
            for (MediaController m : watched) {
                if (m.getSessionToken().equals(shown.getSessionToken()) && named(m) && paused(m)) pick = m;
            }
        }
        if (pick == null) {
            hide();
            return;
        }
        shown = pick;
        MediaMetadata m = pick.getMetadata();
        if (m == null) return; // gone since
        String pkg = pick.getPackageName(), name = title(m);
        String by = text(m, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
                MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        boolean plays = playing(pick);
        String now = pkg + "\n" + name + "\n" + by + "\n" + plays + can(pick, PREVIOUS) + can(pick, NEXT);
        Bitmap cover = cover(m);
        String art = artKey;
        picture(pkg + "\n" + name + "\n" + (cover != null), pkg, cover);
        // Some apps report their position every second: nothing is drawn for that.
        if (now.equals(key)) {
            if (!art.equals(artKey)) changed();
            return;
        }
        key = now;
        String app = label(pkg);
        this.name = name;
        this.by = by.isEmpty() ? app : by;
        this.plays = plays;
        title.setText(name);
        line.setText(by.isEmpty() ? app : by + "  ·  " + app);
        card.setContentDescription(name + ", " + line.getText());
        mark.set(plays);
        keys[TOGGLE].setImageResource(plays ? R.drawable.m_pause : R.drawable.m_play);
        keys[TOGGLE].setContentDescription(c.getString(plays ? R.string.music_pause : R.string.music_play));
        keys[PREVIOUS].setVisibility(can(pick, PREVIOUS) ? View.VISIBLE : View.GONE);
        keys[NEXT].setVisibility(can(pick, NEXT) ? View.VISIBLE : View.GONE);
        if (view.getVisibility() != View.VISIBLE) view.setVisibility(View.VISIBLE);
        changed();
    }

    private void changed() {
        if (onChange != null) onChange.run();
    }

    private static Bitmap cover(MediaMetadata m) {
        for (String k : new String[] {MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART,
                MediaMetadata.METADATA_KEY_DISPLAY_ICON}) {
            Bitmap b = m.getBitmap(k);
            if (b != null) return b;
        }
        return null;
    }

    private static String title(MediaMetadata m) {
        return text(m, MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE);
    }

    private static boolean named(MediaController m) {
        MediaMetadata d = m.getMetadata();
        return d != null && !title(d).isEmpty();
    }

    private void hide() {
        shown = null;
        key = artKey = "";
        if (view.getVisibility() == View.GONE) return;
        view.setVisibility(View.GONE);
        art.setImageDrawable(null);
        mark.set(false);
        changed();
    }

    private String label(String pkg) {
        PackageManager pm = c.getPackageManager();
        try {
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    /** The cover, or the app's icon without one; cut and scaled once, off the UI thread. */
    private void picture(String want, String pkg, Bitmap cover) {
        if (want.equals(artKey)) return;
        artKey = want;
        try {
            io.execute(() -> {
                Bitmap b = null;
                try {
                    b = cover != null ? round(cover) : icon(pkg);
                } catch (RuntimeException | OutOfMemoryError | PackageManager.NameNotFoundException ignored) {
                    // a card without a picture
                }
                Bitmap done = b;
                ui.post(() -> {
                    if (!want.equals(artKey)) return;
                    art.setImageBitmap(done);
                    art.setVisibility(done == null ? View.GONE : View.VISIBLE);
                });
            });
        } catch (RejectedExecutionException ignored) {
            // the screen is closing
        }
    }

    private Bitmap icon(String pkg) throws PackageManager.NameNotFoundException {
        return round(draw(c, pkg, dp(42)));
    }

    private static Bitmap draw(Context c, String pkg, int size) throws PackageManager.NameNotFoundException {
        Drawable d = c.getPackageManager().getApplicationIcon(pkg);
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, size, size);
        d.draw(new Canvas(b));
        return b;
    }

    /** Covers can be hardware bitmaps, which a software canvas cannot draw. */
    private static Bitmap soft(Bitmap b) {
        return b.getConfig() == Bitmap.Config.ARGB_8888 ? b : b.copy(Bitmap.Config.ARGB_8888, false);
    }

    private Bitmap round(Bitmap from) {
        int size = dp(42);
        Bitmap in = soft(from);
        float s = size / (float) Math.min(in.getWidth(), in.getHeight());
        // in halves first, or a large cover would flicker with hard pixels
        while (s < 0.5f) {
            in = Bitmap.createScaledBitmap(in, Math.max(1, in.getWidth() / 2), Math.max(1, in.getHeight() / 2), true);
            s = size / (float) Math.min(in.getWidth(), in.getHeight());
        }
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Matrix fit = new Matrix();
        fit.setScale(s, s);
        fit.postTranslate((size - in.getWidth() * s) / 2, (size - in.getHeight() * s) / 2);
        BitmapShader shader = new BitmapShader(in, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        shader.setLocalMatrix(fit);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        p.setShader(shader);
        new Canvas(out).drawRoundRect(0, 0, size, size, dp(10), dp(10), p);
        return out;
    }

    private int dp(float v) {
        return Ui.dp(c, v);
    }

    /**
     * Three bars of sound while it plays, three dots otherwise. The bars move, a few
     * pixels a dozen times a second; behind the screensaver and other screens they rest.
     */
    private static final class Mark extends View {
        private static final float[] BARS = {0.55f, 1f, 0.72f};
        /** Swings per second of each bar; they share no rhythm, so the pattern never repeats visibly. */
        private static final float[] PACE = {0.83f, 1.13f, 0.97f};
        private static final long EVERY = 80;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bar = new RectF();
        private final Runnable tick = this::tick;
        private boolean plays, rests, moves;
        private int ink, accent;

        Mark(Context c) {
            super(c);
        }

        void colors(int ink, int accent) {
            this.ink = ink;
            this.accent = accent;
            invalidate();
        }

        void set(boolean plays) {
            this.plays = plays;
            invalidate();
            run();
        }

        void rest(boolean on) {
            rests = on;
            run();
        }

        private void run() {
            removeCallbacks(tick);
            moves = plays && !rests && !Ui.still(getContext());
            if (moves) postDelayed(tick, EVERY);
        }

        private void tick() {
            if (!moves) return;
            invalidate();
            postDelayed(tick, EVERY);
        }

        @Override
        protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            boolean focused = false;
            for (int s : getDrawableState()) focused |= s == android.R.attr.state_focused;
            paint.setColor(focused ? ink : accent);
            float w = getWidth(), h = getHeight(), thick = w * 0.2f;
            double t = SystemClock.uptimeMillis() % 3_600_000 / 1000.0;
            for (int i = 0; i < 3; i++) {
                float x = (w - thick) * i / 2;
                float tall = !plays ? thick : !moves ? h * BARS[i]
                        : h * (0.68f + 0.32f * (float) Math.sin(2 * Math.PI * PACE[i] * t + i * 2));
                bar.set(x, (h - tall) / 2, x + thick, (h + tall) / 2);
                canvas.drawRoundRect(bar, thick / 2, thick / 2, paint);
            }
        }
    }
}
