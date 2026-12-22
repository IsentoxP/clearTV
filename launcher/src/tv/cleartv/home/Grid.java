package tv.cleartv.home;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * Lays out same-size tiles in as many columns as fit the available width, wrapping to a new
 * row instead of scrolling sideways. Used in place of the horizontal strip when Options >
 * Layout is "grid"; column count follows the tile size setting, not a fixed number, so Small,
 * Medium and Large each pack a different number of columns into the same screen width.
 *
 * The outer vertical ScrollView does all the scrolling; this view only ever grows as tall as
 * its rows need.
 */
final class Grid extends ViewGroup {
    private final int hGap, vGap;

    Grid(Context c) {
        super(c);
        setClipChildren(false);
        setClipToPadding(false);
        hGap = Ui.dp(c, 16);
        vGap = Ui.dp(c, 14);
    }

    private int columns(int availableWidth, int childWidth) {
        return Math.max(1, (availableWidth + hGap) / (childWidth + hGap));
    }

    private int maxChildWidth() {
        int cw = 0;
        for (int i = 0; i < getChildCount(); i++) cw = Math.max(cw, getChildAt(i).getMeasuredWidth());
        return cw;
    }

    private int maxChildHeight() {
        int ch = 0;
        for (int i = 0; i < getChildCount(); i++) ch = Math.max(ch, getChildAt(i).getMeasuredHeight());
        return ch;
    }

    /**
     * Keep the outer edges aligned with the title. A row with fewer tiles than columns keeps the
     * columns of a full row, so a short section lines up with the one above it.
     */
    private int columnLeft(int availableWidth, int childWidth, int columns, int column) {
        if (columns <= 1) return 0;
        int spaces = columns - 1;
        int extra = Math.max(0, availableWidth - columns * childWidth - spaces * hGap);
        return column * (childWidth + hGap) + (extra * column + spaces / 2) / spaces;
    }

    /** Columns in the current layout; 1 before the first layout pass or with no tiles. */
    int columns() {
        if (getChildCount() == 0 || getWidth() == 0) return 1;
        return columns(getWidth() - getPaddingLeft() - getPaddingRight(), maxChildWidth());
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int n = getChildCount();
        for (int i = 0; i < n; i++) getChildAt(i).measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED);
        int height = getPaddingTop() + getPaddingBottom();
        if (n > 0) {
            int avail = Math.max(0, width - getPaddingLeft() - getPaddingRight());
            int cols = columns(avail, maxChildWidth());
            int rows = (n + cols - 1) / cols;
            height += rows * maxChildHeight() + (rows - 1) * vGap;
        }
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int n = getChildCount();
        if (n == 0) return;
        int cw = maxChildWidth(), ch = maxChildHeight();
        int avail = Math.max(0, (r - l) - getPaddingLeft() - getPaddingRight());
        int cols = columns(avail, cw);
        for (int i = 0; i < n; i++) {
            View child = getChildAt(i);
            int w = child.getMeasuredWidth(), h = child.getMeasuredHeight();
            int col = i % cols, row = i / cols;
            int x = getPaddingLeft() + columnLeft(avail, cw, cols, col) + (cw - w) / 2;
            int y = getPaddingTop() + row * (ch + vGap) + (ch - h) / 2;
            child.layout(x, y, x + w, y + h);
        }
    }
}
