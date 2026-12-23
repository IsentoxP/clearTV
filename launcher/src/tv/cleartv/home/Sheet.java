package tv.cleartv.home;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** A menu on a pane of glass, in place of the TV's own dialogs. Back closes it. */
final class Sheet {
    interface Picked {
        void at(int index);
    }

    private static final List<Sheet> OPEN = new ArrayList<>();
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private final Context c;
    private final Dialog dialog;
    private final LinearLayout list;
    private final int accent;
    private final GlassPanel panel;

    Sheet(Context c, CharSequence title, CharSequence message) {
        this.c = c;
        Config cfg = Config.get(c);
        accent = cfg.accent();
        dialog = new Dialog(c, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        FrameLayout root = new FrameLayout(c);
        root.setBackgroundColor(0x80000000);
        panel = new GlassPanel(c, Ui.dp(c, 28));
        panel.style(accent, cfg.glassy());
        panel.setLensRadius(Ui.dp(c, 18));
        panel.deep();
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(Ui.dp(c, 10), Ui.dp(c, 20), Ui.dp(c, 10), Ui.dp(c, 10));
        TextView head = Ui.text(c, 19, Ui.TEXT, Ui.BOLD);
        head.setText(title);
        head.setPadding(Ui.dp(c, 18), 0, Ui.dp(c, 18), Ui.dp(c, message == null ? 12 : 6));
        panel.addView(head, new LinearLayout.LayoutParams(MATCH, WRAP));
        if (message != null) {
            TextView text = Ui.text(c, 14, 0xBFFFFFFF, Ui.MEDIUM);
            text.setText(message);
            text.setLineSpacing(0, 1.3f);
            text.setPadding(Ui.dp(c, 18), 0, Ui.dp(c, 18), Ui.dp(c, 14));
            panel.addView(text, new LinearLayout.LayoutParams(MATCH, WRAP));
        }
        list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(c) {
            // As in ListScroll: keeps scrolled rows from drawing over the title and message above.
            @Override
            public void draw(Canvas canvas) {
                int save = canvas.save();
                ListScroll.clip(this, canvas);
                super.draw(canvas);
                canvas.restoreToCount(save);
            }
        };
        scroll.setFocusable(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(list, new FrameLayout.LayoutParams(MATCH, WRAP));
        panel.addView(scroll, new LinearLayout.LayoutParams(MATCH, WRAP));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.dp(c, 340), WRAP, Gravity.CENTER);
        lp.topMargin = lp.bottomMargin = Ui.dp(c, 36);
        root.addView(panel, lp);
        dialog.setContentView(root, new ViewGroup.LayoutParams(MATCH, MATCH));
    }

    /** A wider pane, {@code dp} wide, for content that is not a list. */
    Sheet wide(int dp) {
        panel.getLayoutParams().width = Ui.dp(c, dp);
        return this;
    }

    /**
     * Content of its own under the title, not focusable: OK closes the sheet like Back. The
     * GlassPanel's lens then has nothing to follow, so the pane stays still.
     */
    Sheet content(View v) {
        list.addView(v, new LinearLayout.LayoutParams(MATCH, WRAP));
        dialog.setOnKeyListener((d, code, e) -> {
            boolean ok = code == android.view.KeyEvent.KEYCODE_DPAD_CENTER
                    || code == android.view.KeyEvent.KEYCODE_ENTER;
            if (ok && e.getAction() == android.view.KeyEvent.ACTION_UP) dialog.dismiss();
            return ok;
        });
        return this;
    }

    /**
     * A line to type in, on lighter glass, as the next row; the keyboard comes up with the sheet.
     * Returns the field, to read when a row is picked.
     */
    android.widget.EditText field(CharSequence text) {
        android.widget.EditText f = new android.widget.EditText(c);
        f.setSingleLine();
        f.setText(text);
        f.setSelectAllOnFocus(true);
        int ink = Ui.ink(accent);
        f.setTextColor(Ui.focused(ink, Ui.TEXT));
        f.setHintTextColor(Ui.focused((ink & 0x00FFFFFF) | 0x80000000, Ui.FAINT));
        f.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 17);
        f.setTypeface(Ui.MEDIUM);
        f.setBackground(Ui.round(0x1FFFFFFF, Ui.dp(c, 18)));
        f.setPadding(Ui.dp(c, 18), Ui.dp(c, 12), Ui.dp(c, 18), Ui.dp(c, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.bottomMargin = Ui.dp(c, 8);
        list.addView(f, lp);
        dialog.getWindow().setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        return f;
    }

    /** Runs when the user leaves the sheet with Back or HOME. */
    Sheet onCancel(Runnable run) {
        dialog.setOnCancelListener(d -> {
            if (run != null) run.run();
        });
        return this;
    }

    /** A row that closes the sheet and then runs. */
    Sheet add(CharSequence label, Runnable run) {
        TextView v = row(label);
        v.setOnClickListener(x -> {
            dialog.dismiss();
            if (run != null) run.run();
        });
        return this;
    }

    Sheet addAll(CharSequence[] labels, Picked picked) {
        for (int i = 0; i < labels.length; i++) {
            int index = i;
            add(labels[i], () -> picked.at(index));
        }
        return this;
    }

    /** Rows that switch on and off and leave the sheet open; a tick marks the ones that are on. */
    Sheet addChecks(CharSequence[] labels, boolean[] on, Picked toggled) {
        for (int i = 0; i < labels.length; i++) {
            int index = i;
            CharSequence label = labels[i];
            TextView v = row(tick(label, on[i]));
            v.setOnClickListener(x -> {
                on[index] = !on[index];
                v.setText(tick(label, on[index]));
                toggled.at(index);
            });
        }
        return this;
    }

    private static CharSequence tick(CharSequence label, boolean on) {
        return (on ? "✓   " : "–   ") + label;
    }

    private TextView row(CharSequence label) {
        TextView v = Ui.text(c, 16, Ui.TEXT, Ui.MEDIUM);
        v.setText(label);
        v.setSingleLine();
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        v.setTextColor(Ui.focused(Ui.ink(accent), Ui.TEXT));
        v.setPadding(Ui.dp(c, 18), Ui.dp(c, 13), Ui.dp(c, 18), Ui.dp(c, 13));
        v.setFocusable(true);
        v.setClickable(true);
        Ui.noHighlight(v);
        list.addView(v, new LinearLayout.LayoutParams(MATCH, WRAP));
        return v;
    }

    static boolean anyOpen() {
        return !OPEN.isEmpty();
    }

    /** Closes every sheet that is open, as HOME should; like Back, so {@link #onCancel} runs. */
    static void closeAll() {
        for (Sheet s : new ArrayList<>(OPEN)) s.close(true);
        OPEN.clear();
    }

    /** Closes sheets belonging to {@code c}, before that Activity is destroyed. */
    static void closeFor(Context c) {
        for (Sheet s : new ArrayList<>(OPEN)) {
            if (s.c == c) s.dismiss();
        }
    }

    void dismiss() {
        close(false);
    }

    private void close(boolean cancel) {
        OPEN.remove(this);
        try {
            if (!dialog.isShowing()) return;
            if (cancel) dialog.cancel();
            else dialog.dismiss();
        } catch (IllegalArgumentException ignored) {
            // window already detached by Android during Activity teardown
        }
    }

    void show() {
        if (c instanceof Activity && (((Activity) c).isFinishing() || ((Activity) c).isDestroyed())) return;
        dialog.setOnDismissListener(d -> {
            OPEN.remove(this);
            Home.sheetClosed();
        });
        try {
            dialog.show();
        } catch (WindowManager.BadTokenException ignored) {
            return;
        }
        OPEN.add(this);
        if (list.getChildCount() > 0) list.getChildAt(0).requestFocus();
    }
}
