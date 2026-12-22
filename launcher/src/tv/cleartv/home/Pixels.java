package tv.cleartv.home;

/** The arithmetic the painted pictures share: e^x from a table, colour channels and blends. Pure Java. */
final class Pixels {
    private Pixels() {}

    /** e^x for x <= 0 from a table, linearly between its steps: Math.exp is slow on the TV. */
    private static final float EXP_RANGE = 16, EXP_STEPS = 64;
    private static final float[] EXP = new float[(int) (EXP_RANGE * EXP_STEPS) + 2];

    static {
        for (int i = 0; i < EXP.length; i++) EXP[i] = (float) Math.exp(-i / EXP_STEPS);
    }

    static float exp(float x) {
        float f = -x * EXP_STEPS;
        if (f <= 0) return 1;
        if (f >= EXP_RANGE * EXP_STEPS) return 0;
        int i = (int) f;
        float t = f - i;
        return EXP[i] + (EXP[i + 1] - EXP[i]) * t;
    }

    static int channel(float c, float noise) {
        int v = Math.round(c * 255 + noise);
        return v < 0 ? 0 : v > 255 ? 255 : v;
    }

    /** Straight per-channel blend; {@code t} 0 gives {@code a}, 1 gives {@code b}. */
    static int mix(int a, int b, float t) {
        if (t <= 0f) return a;
        if (t >= 1f) return b;
        int out = 0xFF000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            int x = a >> shift & 255, y = b >> shift & 255;
            out |= Math.round(x + (y - x) * t) << shift;
        }
        return out;
    }
}
