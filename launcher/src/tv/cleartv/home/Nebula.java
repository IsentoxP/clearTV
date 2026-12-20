package tv.cleartv.home;

/**
 * "Nebula in the accent" ({@code scene=nebel-akzent}): the Nebula picture with its violet to pink
 * turned to the accent's hue and its neighbours. The waves, the light and the brightness of every
 * pixel stay as they were, so the glass bends the same strong folds; only the colour changes.
 * Pure Java; {@link Walls} runs it once per accent off the UI thread.
 */
final class Nebula {
    private Nebula() {}

    /** Nebula's own hues run from blue-violet to pink, in degrees (pinks past 360). */
    static final float FROM = 235, RANGE = 110;
    /** The new hues: the accent ± half of SPAN; colour is Nebula's times SAT. */
    static final float SPAN = 70, SAT = 0.70f;

    /** Recolours ARGB pixels in place. */
    static void tint(int[] px, int accent) {
        float ar = (accent >> 16 & 0xFF) / 255f, ag = (accent >> 8 & 0xFF) / 255f, ab = (accent & 0xFF) / 255f;
        float amax = Math.max(ar, Math.max(ag, ab)), amin = Math.min(ar, Math.min(ag, ab));
        boolean grey = amax == 0 || (amax - amin) / amax < 0.10f;
        float centre = Slate.hue(ar, ag, ab);
        for (int i = 0; i < px.length; i++) {
            int p = px[i];
            int r = p >> 16 & 0xFF, g = p >> 8 & 0xFF, b = p & 0xFF;
            int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
            if (max == 0) continue;
            float d = max - min, sat = grey ? 0f : d / max * SAT, v = max / 255f;
            float hue = 0;
            if (d > 0) {
                float h = max == r ? (g - b) / d : max == g ? (b - r) / d + 2 : (r - g) / d + 4;
                hue = (h * 60 + 360) % 360;
            }
            if (hue < 120) hue += 360;
            float t = Math.max(0, Math.min(1, (hue - FROM) / RANGE));
            float nh = centre + (t - 0.5f) * SPAN;
            nh = ((nh % 360) + 360) % 360 / 60f;
            // HSV to RGB
            float c = v * sat, x = c * (1 - Math.abs(nh % 2 - 1)), m = v - c;
            float nr, ng, nb;
            if (nh < 1) {
                nr = c; ng = x; nb = 0;
            } else if (nh < 2) {
                nr = x; ng = c; nb = 0;
            } else if (nh < 3) {
                nr = 0; ng = c; nb = x;
            } else if (nh < 4) {
                nr = 0; ng = x; nb = c;
            } else if (nh < 5) {
                nr = x; ng = 0; nb = c;
            } else {
                nr = c; ng = 0; nb = x;
            }
            nr += m;
            ng += m;
            nb += m;
            // Keep the brightness the eye sees: a blue looks darker than a green of the same value.
            float l0 = 0.2126f * r + 0.7152f * g + 0.0722f * b;
            float l1 = (0.2126f * nr + 0.7152f * ng + 0.0722f * nb) * 255;
            float k = l1 < 1 ? 255 : 255 * l0 / l1;
            px[i] = p & 0xFF000000 | clamp(nr * k) << 16 | clamp(ng * k) << 8 | clamp(nb * k);
        }
    }

    private static int clamp(float v) {
        return v <= 0 ? 0 : v >= 255 ? 255 : (int) (v + 0.5f);
    }
}
