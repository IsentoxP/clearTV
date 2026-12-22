package tv.cleartv.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ScrollView;

/**
 * The Options list: keeps the focused row in the middle, so what comes next is always in sight,
 * and glides there ({@link Glide}). {@link GlassPanel} aims its lens at where the row will rest
 * ({@link #settledScrollY}); before, ScrollView's second, instant scroll showed the lens for a
 * moment by the title.
 */
final class ListScroll extends ScrollView implements GlassPanel.Settling {
    private final Rect rect = new Rect();
    private final Glide glide;
    private boolean self, laidOut;

    ListScroll(Context c) {
        super(c);
        glide = new Glide(this, new Glide.Mover() {
            @Override
            public int current() {
                return getScrollY();
            }

            @Override
            public void moveTo(int y) {
                self = true;
                ListScroll.super.scrollTo(getScrollX(), y);
                self = false;
            }
        });
    }

    @Override
    public int settledScrollX() {
        return getScrollX();
    }

    @Override
    public int settledScrollY() {
        return glide.goal();
    }

    /** ScrollView scrolls by itself only through this: never, the list glides itself. */
    @Override
    protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) {
        return 0;
    }

    /** Up and down only move focus; prevent ScrollView.arrowScroll from fighting Glide. */
    @Override
    public boolean executeKeyEvent(KeyEvent e) {
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_PAGE_UP:
            case KeyEvent.KEYCODE_PAGE_DOWN:
            case KeyEvent.KEYCODE_SPACE:
                return false;
            default:
                return super.executeKeyEvent(e);
        }
    }

    @Override
    protected void onOverScrolled(int scrollX, int scrollY, boolean clampedX, boolean clampedY) {
        super.onOverScrolled(scrollX, scrollY, clampedX, clampedY);
        if (!self) glide.reset(getScrollY());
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
        else if (!glide.running()) glide.reset(Math.max(0, Math.min(range(), getScrollY())));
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
        if (!self) glide.reset(getScrollY());
    }

    /**
     * The glass panel lets its children draw past their bounds (for the lens and the shadows),
     * so nothing cuts this list at its own top and bottom: the rows scrolled past would show
     * under the title. Only the height is cut, the sides stay free.
     */
    @Override
    public void draw(Canvas canvas) {
        int save = canvas.save();
        clip(this, canvas);
        super.draw(canvas);
        canvas.restoreToCount(save);
    }

    static void clip(View v, Canvas canvas) {
        int x = v.getScrollX(), y = v.getScrollY();
        canvas.clipRect(x - v.getWidth(), y, x + 2 * v.getWidth(), y + v.getHeight());
    }

    private int range() {
        if (getChildCount() == 0) return 0;
        return Math.max(0, getChildAt(0).getHeight() - getHeight());
    }

    private void aimAt(View focused, boolean now) {
        if (getChildCount() == 0 || getHeight() == 0) return;
        focused.getDrawingRect(rect);
        offsetDescendantRectToMyCoords(focused, rect);
        glide.to(Math.max(0, Math.min(range(), rect.centerY() - getHeight() / 2)), now);
    }
}
