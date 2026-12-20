package tv.cleartv.home;

import android.os.SystemClock;
import android.view.View;

/**
 * A scroll position gliding to a goal on a critically damped spring, for {@link DockScroll} and
 * the Options list. Android's scroll views jump when two presses come within 250 ms and scroll a
 * second time, at once, when the focus moves; here a quick run of presses only moves the goal on
 * and the list keeps its speed. Solved exactly per frame, so a long frame cannot make it swing.
 */
final class Glide {
    /** Stiffness: settles in about a quarter second, like the lens. */
    private static final float STIFF = 520;

    interface Mover {
        int current();

        void moveTo(int position);
    }

    private final View view;
    private final Mover mover;
    private final Runnable frame = this::step;
    private int goal;
    private float pos, speed;
    private long last;
    private boolean on;

    Glide(View view, Mover mover) {
        this.view = view;
        this.mover = mover;
    }

    /** Where the list will rest. */
    int goal() {
        return goal;
    }

    boolean running() {
        return on;
    }

    /** Glides to {@code to}, or jumps there when {@code now}. */
    void to(int to, boolean now) {
        goal = to;
        if (now || mover.current() == goal && !on) {
            stop();
            mover.moveTo(goal);
            return;
        }
        if (!on) {
            on = true;
            pos = mover.current();
            last = SystemClock.uptimeMillis();
            view.postOnAnimation(frame);
        }
    }

    /** The list was moved from outside: no glide left to finish. */
    void reset(int at) {
        stop();
        goal = at;
    }

    void stop() {
        on = false;
        speed = 0;
        view.removeCallbacks(frame);
    }

    private void step() {
        if (!on) return;
        long time = SystemClock.uptimeMillis();
        float dt = Math.min(0.034f, (time - last) / 1000f);
        last = time;
        float w = (float) Math.sqrt(STIFF), x = pos - goal;
        float e = (float) Math.exp(-w * dt), k = (speed + w * x) * dt;
        float nx = (x + k) * e, nv = (speed - w * k) * e;
        if (x > 0 ? nx < 0 : x < 0 && nx > 0) {
            nx = 0;
            nv = 0;
        }
        pos = goal + nx;
        speed = nv;
        if (Math.abs(nx) < 0.5f && Math.abs(nv) < 8) {
            stop();
            mover.moveTo(goal);
            return;
        }
        mover.moveTo(Math.round(pos));
        view.postOnAnimation(frame);
    }
}
