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
 * has no progress bar: it draws once per title. Needs {@link MediaAccess}.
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
    private final List<MediaController> watched = new ArrayList<>();
    private MediaController shown;
    private String key = "", artKey = "";
    private boolean on;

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
        card.setPadding(dp(6), dp(6), dp(14), dp(6));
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
        view.addView(card);
        view.setVisibility(View.GONE);
        card.setOnClickListener(v -> {
            if (shown != null) opener.open(shown.getPackageName(), shown.getSessionActivity());
        });
        card.setOnLongClickListener(v -> {
            if (shown == null) return true;
            if (playing(shown)) shown.getTransportControls().pause();
            else shown.getTransportControls().play();
            return true;
        });
    }

    void style(int accent, boolean glassy) {
        view.style(accent, glassy);
        view.deep();
        int ink = Ui.ink(accent);
        title.setTextColor(Ui.focused(ink, Ui.TEXT));
        line.setTextColor(Ui.focused(ink & 0x00FFFFFF | 0xB3000000, 0xB3FFFFFF));
        mark.colors(ink, accent);
    }

    boolean focused() {
        return card.isFocused();
    }

    /** Takes the focus when the card shows. */
    View target() {
        return view.getVisibility() == View.VISIBLE ? card : null;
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
        try {
            List<MediaController> now = sessions.getActiveSessions(access(c));
            sessions.addOnActiveSessionsChangedListener(changed, access(c), ui);
            on = true;
            watch(now);
        } catch (RuntimeException e) {
            hide(); // no access
        }
    }

    /** Behind another screen nothing listens; a paused title is forgotten. */
    void stop() {
        if (on) sessions.removeOnActiveSessionsChangedListener(changed);
        on = false;
        unwatch();
        if (shown != null && !playing(shown)) hide();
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
        String now = pkg + "\n" + name + "\n" + by + "\n" + plays;
        Bitmap cover = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (cover == null) cover = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (cover == null) cover = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        picture(pkg + "\n" + name + "\n" + (cover != null), pkg, cover);
        // Some apps report their position every second: nothing is drawn for that.
        if (now.equals(key)) return;
        key = now;
        String app = label(pkg);
        title.setText(name);
        line.setText(by.isEmpty() ? app : by + "  ·  " + app);
        card.setContentDescription(name + ", " + line.getText());
        mark.set(plays);
        if (view.getVisibility() != View.VISIBLE) view.setVisibility(View.VISIBLE);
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
        Drawable d = c.getPackageManager().getApplicationIcon(pkg);
        int size = dp(42);
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, size, size);
        d.draw(new Canvas(b));
        return round(b);
    }

    private Bitmap round(Bitmap from) {
        int size = dp(42);
        // Covers can be hardware bitmaps, which a software canvas cannot draw.
        Bitmap in = from.getConfig() == Bitmap.Config.ARGB_8888 ? from : from.copy(Bitmap.Config.ARGB_8888, false);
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

    /** Three bars of sound while it plays, two of a pause sign otherwise. They stand still. */
    private static final class Mark extends View {
        private static final float[] BARS = {0.55f, 1f, 0.72f};
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bar = new RectF();
        private boolean plays;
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
            int n = plays ? 3 : 2;
            for (int i = 0; i < n; i++) {
                float x = plays ? (w - thick) * i / 2 : w * (i == 0 ? 0.22f : 0.58f);
                float tall = plays ? h * BARS[i] : h * 0.8f;
                bar.set(x, (h - tall) / 2, x + thick, (h + tall) / 2);
                canvas.drawRoundRect(bar, thick / 2, thick / 2, paint);
            }
        }
    }
}
