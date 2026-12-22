package tv.cleartv.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/**
 * A glass surface with a focus lens: one drop of brighter glass that glides to whichever child
 * has the focus, its front edge ahead of its back edge, so it stretches on the way and settles.
 */
final class GlassPanel extends LinearLayout
        implements ViewTreeObserver.OnPreDrawListener, ViewTreeObserver.OnGlobalFocusChangeListener {
    /** A child that wants the lens somewhere else than on its bounds. */
    interface Target {
        /** Where the lens goes, in the view's own coordinates. Returns its corner radius. */
        float lens(RectF out);

        /** How much of the accent the lens carries, 0 (clear) to 1 (solid). */
        float lensMix();
    }

    /** A scrolling container still on its way: the lens aims at where its content will rest. */
    interface Settling {
        int settledScrollX();

        int settledScrollY();
    }

    /** How solid the lens is under text: bright enough to read from the sofa. */
    static final float SOLID = 0.90f;
    private static final float FRONT = 900, BACK = 460;

    private final Glass.Pane body, lens;
    private final float radius;
    /** Corner radius of the lens on plain children; below 0, a capsule. */
    private float lensRadius = -1;
    private int accent = 0xFFFFFFFF;
    private boolean refract = true;
    /** The glass' own colour and how much of it shows; dark under long text, see {@link #deep}. */
    private int tone = 0xFFFFFFFF;
    private float toneMix = 0.06f;

    private final int[] at = new int[2];
    private int drawnX, drawnY, drawnGeneration = -1;
    private final RectF bounds = new RectF(), goal = new RectF(), lastGoal = new RectF(), now = new RectF();
    private final Path clip = new Path();
    private final float[] pos = new float[4], speed = new float[4];
    private View target;
    private float alpha, corner, goalCorner, mix, goalMix;
    private long last;
    private boolean placed, still, overVideo;

    /** {@code radius} in pixels; below 0, a capsule. */
    GlassPanel(Context c, float radius) {
        super(c);
        this.radius = radius;
        float density = c.getResources().getDisplayMetrics().density;
        body = new Glass.Pane(density);
        lens = new Glass.Pane(density);
        setWillNotDraw(false);
        setClipChildren(false);
        setClipToPadding(false);
    }

    void style(int accent, boolean refract) {
        this.accent = accent;
        this.refract = refract;
        invalidate();
    }

    void setLensRadius(float r) {
        lensRadius = r;
    }

    /** The pane lies over a video: Background › Black must not make it a black box there. */
    void overVideo() {
        overVideo = true;
    }

    /** Smoked glass, so a list of text reads on any picture. */
    void deep() {
        tone = 0xFF0B0D16;
        toneMix = 0.46f;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        // The shadow lies outside the pane: a parent that clips leaves dark squares at the corners.
        if (getParent() instanceof ViewGroup) ((ViewGroup) getParent()).setClipChildren(false);
        getViewTreeObserver().addOnPreDrawListener(this);
        getViewTreeObserver().addOnGlobalFocusChangeListener(this);
        follow(findFocus());
    }

    @Override
    protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnPreDrawListener(this);
        getViewTreeObserver().removeOnGlobalFocusChangeListener(this);
        super.onDetachedFromWindow();
    }

    @Override
    public void onGlobalFocusChanged(View before, View after) {
        follow(after != null && after != this && within(after) ? after : null);
    }

    private boolean within(View v) {
        while (v != null && v != this) v = v.getParent() instanceof View ? (View) v.getParent() : null;
        return v == this;
    }

    private void follow(View v) {
        if (v == this) v = null;
        if (v == target) return;
        target = v;
        // Read here, not in every frame: a settings lookup is a call into another process.
        still = Ui.still(getContext());
        invalidate();
    }

    /** The goal in this panel's coordinates; false when there is none. */
    private boolean aim() {
        if (target == null || !within(target) || target.getWidth() == 0) return false;
        if (target instanceof Target) {
            goalCorner = ((Target) target).lens(goal);
            goalMix = ((Target) target).lensMix();
        } else {
            goal.set(0, 0, target.getWidth(), target.getHeight());
            goalCorner = lensRadius < 0 ? goal.height() / 2 : lensRadius;
            goalMix = SOLID;
        }
        if (goal.width() < 2 || goal.height() < 2) return false;
        float x = 0, y = 0;
        View v = target;
        while (v != this) {
            ViewGroup p = (ViewGroup) v.getParent();
            x += v.getLeft() - (p instanceof Settling ? ((Settling) p).settledScrollX() : p.getScrollX());
            y += v.getTop() - (p instanceof Settling ? ((Settling) p).settledScrollY() : p.getScrollY());
            v = p;
        }
        goal.offset(x, y);
        return true;
    }

    /** Scrolling or a new wallpaper changes what is behind the glass without touching this view. */
    @Override
    public boolean onPreDraw() {
        if (!isShown()) return true;
        getLocationInWindow(at);
        boolean stale = at[0] != drawnX || at[1] != drawnY || drawnGeneration != Glass.generation;
        if (!stale && target != null) stale = aim() ? !goal.equals(lastGoal) : alpha > 0;
        if (stale) invalidate();
        return true;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        bounds.set(0, 0, w, h);
        float r = corner(h);
        clip.reset();
        clip.addRoundRect(bounds, r, r, Path.Direction.CW);
    }

    private float corner(int h) {
        return radius < 0 ? h / 2f : Math.min(radius, h / 2f);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        getLocationInWindow(at);
        drawnX = at[0];
        drawnY = at[1];
        drawnGeneration = Glass.generation;
        if (Glass.black() && !overVideo) body.outline(canvas, bounds, corner(getHeight()));
        else body.draw(canvas, bounds, corner(getHeight()), at[0], at[1], tone, toneMix, 1f, 1f, refract);
        lens.moving = step();
        if (lens.moving) postInvalidateOnAnimation();
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        // Only pay for a GPU clipPath stencil when the lens is active or a child scrolls past
        // the rounded corners; idle panels (chips, inputs, hint) skip it altogether.
        boolean clipIt = alpha > 0.01f || overflows();
        int save = clipIt ? canvas.save() : 0;
        if (clipIt) canvas.clipPath(clip);
        if (alpha > 0.01f) {
            lens.draw(canvas, now, corner, at[0], at[1], accent, mix, alpha, 0.8f, refract);
        }
        super.dispatchDraw(canvas);
        if (clipIt) canvas.restoreToCount(save);
    }

    private boolean overflows() {
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            if (c instanceof HorizontalScrollView && ((HorizontalScrollView) c).getChildCount() > 0) {
                if (((HorizontalScrollView) c).getChildAt(0).getWidth() > c.getWidth()) return true;
            } else if (c instanceof ScrollView && ((ScrollView) c).getChildCount() > 0) {
                if (((ScrollView) c).getChildAt(0).getHeight() > c.getHeight()) return true;
            }
        }
        return false;
    }

    /** Moves the lens by the time since the last frame. Returns whether it is still moving. */
    private boolean step() {
        long time = SystemClock.uptimeMillis();
        float dt = Math.min(0.034f, (time - last) / 1000f);
        last = time;
        boolean has = aim();
        if (!has) {
            alpha = still ? 0 : Math.max(0, alpha - dt / 0.14f);
            if (alpha == 0) placed = false;
            return alpha > 0;
        }
        lastGoal.set(goal);
        if (still || !placed) {
            // Arriving from another panel: grow into place instead of flying in.
            float in = still ? 0 : Math.min(goal.width(), goal.height()) * 0.12f;
            put(goal.left + in, goal.top + in, goal.right - in, goal.bottom - in);
            for (int i = 0; i < 4; i++) speed[i] = 0;
            corner = goalCorner;
            mix = goalMix;
            alpha = still ? 1 : Math.max(alpha, 0.25f);
            placed = true;
            return !still;
        }
        alpha = Math.min(1, alpha + dt / 0.12f);
        float ease = Math.min(1, dt * 16);
        corner += (goalCorner - corner) * ease;
        mix += (goalMix - mix) * ease;
        float dx = goal.centerX() - now.centerX(), dy = goal.centerY() - now.centerY();
        boolean moving = alpha < 1 || Math.abs(goalMix - mix) > 0.004f || Math.abs(goalCorner - corner) > 0.2f;
        for (int n = 0; n < 2; n++) { // two half steps keep the stiff edge steady at 30 fps
            moving |= spring(0, goal.left, dx < 0 ? FRONT : BACK, dt / 2);
            moving |= spring(2, goal.right, dx > 0 ? FRONT : BACK, dt / 2);
            moving |= spring(1, goal.top, dy < 0 ? FRONT : BACK, dt / 2);
            moving |= spring(3, goal.bottom, dy > 0 ? FRONT : BACK, dt / 2);
        }
        if (!moving) {
            put(goal.left, goal.top, goal.right, goal.bottom);
            corner = goalCorner;
            mix = goalMix;
        } else {
            now.set(Math.min(pos[0], pos[2] - 2), Math.min(pos[1], pos[3] - 2), pos[2], pos[3]);
        }
        return moving;
    }

    private void put(float l, float t, float r, float b) {
        pos[0] = l;
        pos[1] = t;
        pos[2] = r;
        pos[3] = b;
        now.set(l, t, r, b);
    }

    /**
     * One step of a critically damped spring, solved exactly so a long frame cannot make it
     * swing: the edge glides onto its goal and never past it, also when the goal moves on
     * mid-way (a quick run of presses), so the lens never reaches into the neighbouring tile.
     */
    private boolean spring(int i, float to, float stiffness, float dt) {
        float w = (float) Math.sqrt(stiffness);
        float x = pos[i] - to, v = speed[i];
        float e = (float) Math.exp(-w * dt), k = (v + w * x) * dt;
        float nx = (x + k) * e, nv = (v - w * k) * e;
        if (x > 0 ? nx < 0 : x < 0 && nx > 0) {
            nx = 0;
            nv = 0;
        }
        pos[i] = to + nx;
        speed[i] = nv;
        if (Math.abs(to - pos[i]) < 0.3f && Math.abs(speed[i]) < 6) {
            pos[i] = to;
            speed[i] = 0;
            return false;
        }
        return true;
    }
}
