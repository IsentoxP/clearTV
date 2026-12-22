package tv.cleartv.home;

import android.content.Context;
import android.graphics.Rect;
import android.view.KeyEvent;
import android.view.View;
import android.widget.HorizontalScrollView;

/**
 * The dock's row: keeps the focused tile centred, except near either end, and glides there
 * ({@link Glide}). {@link GlassPanel} aims its lens at where the tile will rest
 * ({@link #settledScrollX}), so it never runs ahead onto the next tile.
 */
final class DockScroll extends HorizontalScrollView implements GlassPanel.Settling {
    private final Rect rect = new Rect();
    private final Glide glide;
    private boolean self, laidOut;

    DockScroll(Context c) {
        super(c);
        setFocusable(false);
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setClipChildren(false);
        setClipToPadding(false);
        glide = new Glide(this, new Glide.Mover() {
            @Override
            public int current() {
                return getScrollX();
            }

            @Override
            public void moveTo(int x) {
                self = true;
                DockScroll.super.scrollTo(x, getScrollY());
                self = false;
            }
        });
    }

    @Override
    public int settledScrollX() {
        return glide.goal();
    }

    @Override
    public int settledScrollY() {
        return getScrollY();
    }

    /** HorizontalScrollView scrolls by itself only through this: never, the row glides itself. */
    @Override
    protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) {
        return 0;
    }

    /** Left and right only move focus; prevent HorizontalScrollView.arrowScroll from fighting Glide. */
    @Override
    public boolean executeKeyEvent(KeyEvent e) {
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return false;
            default:
                return super.executeKeyEvent(e);
        }
    }

    @Override
    protected void onOverScrolled(int scrollX, int scrollY, boolean clampedX, boolean clampedY) {
        super.onOverScrolled(scrollX, scrollY, clampedX, clampedY);
        if (!self) glide.reset(getScrollX());
    }

    @Override
    public void requestChildFocus(View child, View focused) {
        super.requestChildFocus(child, focused);
        aimAt(focused, !isLaidOut());
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        self = true;
        try {
            super.onLayout(changed, l, t, r, b);
        } finally {
            self = false;
        }
        View f = findFocus();
        if (f != null && f != this) aimAt(f, !laidOut);
        else if (!glide.running()) glide.reset(Math.max(0, Math.min(range(), getScrollX())));
        laidOut = true;
    }

    @Override
    protected void onDetachedFromWindow() {
        glide.stop();
        super.onDetachedFromWindow();
    }

    @Override
    public void scrollTo(int x, int y) {
        super.scrollTo(x, y);
        if (!self) glide.reset(getScrollX()); // from outside, a reset to the start
    }

    private int range() {
        if (getChildCount() == 0) return 0;
        return Math.max(0, getChildAt(0).getWidth() - (getWidth() - getPaddingLeft() - getPaddingRight()));
    }

    private void aimAt(View focused, boolean now) {
        if (getChildCount() == 0 || getWidth() == 0) return;
        focused.getDrawingRect(rect);
        offsetDescendantRectToMyCoords(focused, rect);
        glide.to(Math.max(0, Math.min(range(), rect.centerX() - getWidth() / 2)), now);
    }
}
