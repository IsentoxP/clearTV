package tv.cleartv.home;

/**
 * The "Slate" picture ({@code scene=schiefer}): black to mid grey, a few soft folds for the glass
 * to bend, painted on the device instead of shipped as a JPEG so its brightness can follow the
 * time of day and the accent colour can show as a faint shimmer. Pure Java;
 * {@link Walls} turns the pixels into a bitmap off the UI thread.
 */
final class Slate {
    private Slate() {}

    /** Brightness steps: 40 per full range, so one step is a change of 2.5 %, below notice. */
    static final int STEPS = 40;
    /** Darkest (01:30) and brightest (13:30) brightness. */
    static final float NIGHT = 0.42f, DAY = 1f;

    /**
     * The brightness step for a minute of the day (0-1439): a cosine with its top at 13:30 and its
     * bottom at 01:30, so it never jumps, rounded to {@link #STEPS} so the picture is painted again
     * only every 20-40 minutes.
     */
    static int level(int minuteOfDay) {
        double phase = 2 * Math.PI * (minuteOfDay - 810) / 1440.0;
        double b = NIGHT + (DAY - NIGHT) * (0.5 + 0.5 * Math.cos(phase));
        return (int) Math.round(b * STEPS);
    }

    /** How strongly the accent colours the slate, and the glow low on the left. */
    static final float HUE = 1.5f, GLOW = 0.28f;

    /** ARGB pixels, row by row. {@code level} from {@link #level}; {@code accent} 0 for none. */
    static int[] paint(int w, int h, int level, int accent) {
        float bright = Math.max(0, Math.min(STEPS, level)) / (float) STEPS;
        float ar = (accent >> 16 & 0xFF) / 255f, ag = (accent >> 8 & 0xFF) / 255f, ab = (accent & 0xFF) / 255f;
        boolean tint = accent != 0 && (ar != ag || ag != ab);
        // The whole slate takes on the accent's hue (stretched, the accents are muted colours),
        // at the same brightness: the grey stays a grey, but a grey of that colour.
        float am = Math.max(0.01f, (ar + ag + ab) / 3);
        float tr = tint ? Math.max(0, 1 + HUE * (ar / am - 1)) : 1, tg = tint ? Math.max(0, 1 + HUE * (ag / am - 1)) : 1,
                tb = tint ? Math.max(0, 1 + HUE * (ab / am - 1)) : 1.015f;
        int[] out = new int[w * h];
        final int folds = 3;
        // Per column: the fold edges and the light along them, so the inner loop has no sin().
        float[][] edge = new float[folds][w], light = new float[folds][w];
        float[] slope = new float[folds * w];
        float s = 1f / h;
        for (int i = 0; i < folds; i++) {
            double k = i / (double) (folds - 1);
            for (int x = 0; x < w; x++) {
                double u = x * s;
                edge[i][x] = (float) (0.50 + 0.17 * i - 0.11 * u + 0.055 * Math.sin(1.55 * u + 0.8 + 1.7 * i)
                        + 0.022 * Math.sin(3.2 * u + 2.1 * i) + 0.01 * k);
                light[i][x] = (float) (0.5 + 0.5 * Math.sin(1.15 * u + 0.6 + 1.3 * i));
            }
            for (int x = 0; x < w; x++) {
                int a = Math.max(0, x - 1), b = Math.min(w - 1, x + 1);
                float dy = (edge[i][b] - edge[i][a]) / ((b - a) * s);
                slope[i * w + x] = (float) (1 / Math.sqrt(1 + dy * dy));
            }
        }
        // Separable parts once per column and row: the ground light and the accent glow.
        float[] lightX = new float[w], glowX = new float[w], vigX = new float[w];
        for (int x = 0; x < w; x++) {
            float u = x * s, dx = u - 1.45f, gx = u - 0.25f, vx = u - 0.89f;
            lightX[x] = (float) Math.exp(-dx * dx / 0.75f);
            glowX[x] = (float) Math.exp(-gx * gx / 0.40f);
            vigX[x] = vx * vx / 1.2f;
        }
        int seed = 0x2545F491;
        float soft = 1 / (s * 1.4f);
        for (int y = 0; y < h; y++) {
            float v = y * s, dv = v - 0.08f, gy = v - 1.0f, vy = v - 0.45f;
            float lightY = (float) Math.exp(-dv * dv / 0.45f), glowY = GLOW * bright * (float) Math.exp(-gy * gy / 0.22f);
            float vigY = vy * vy / 0.9f;
            int row = y * w;
            for (int x = 0; x < w; x++) {
                // ground: near black, a wide soft light from the top right
                float base = 0.035f + 0.13f * lightX[x] * lightY;
                float cr = base * tr, cg = base * tg, cb = base * tb;
                // A fold that covers this pixel completely hides the ones before it.
                int first = 0;
                for (int i = folds - 1; i > 0; i--) {
                    if ((v - edge[i][x]) * slope[i * w + x] * soft >= 0.5f) {
                        first = i;
                        break;
                    }
                }
                for (int i = first; i < folds; i++) {
                    float d = (v - edge[i][x]) * slope[i * w + x];
                    if (d < 0) {
                        // the shadow a fold casts on what lies above it
                        float shadow = 1 - 0.45f * exp(d * 20f);
                        cr *= shadow;
                        cg *= shadow;
                        cb *= shadow;
                        if (d < -1.5f * s) continue;
                    }
                    float k = i / (float) (folds - 1), l = light[i][x], dd = Math.max(d, 0);
                    float surface = 0.06f + 0.035f * k
                            + (0.24f + 0.06f * k) * exp(-dd / (0.11f + 0.09f * l)) * (0.30f + 0.70f * l)
                            + 0.14f * exp(-dd * 166.67f) * l * l;
                    float m = Math.max(0, Math.min(1, d * soft + 0.5f)); // soft edge
                    float keep = 1 - m, add = surface * m;
                    cr = cr * keep + add * tr;
                    cg = cg * keep + add * tg;
                    cb = cb * keep + add * tb;
                }
                float shade = Math.max(0.55f, 1 - 0.28f * (vigX[x] + vigY)) * bright;
                float r = cr * shade, g = cg * shade, b = cb * shade;
                if (tint) {
                    // the accent as a faint glow low on the left, behind the rows
                    float glow = glowX[x] * glowY;
                    r += ar * glow;
                    g += ag * glow;
                    b += ab * glow;
                }
                // dither: dark gradients band without it
                seed ^= seed << 13;
                seed ^= seed >>> 17;
                seed ^= seed << 5;
                float n = ((seed & 0xFFFF) / 65535f - 0.5f) * 1.2f;
                out[row + x] = 0xFF000000 | channel(r, n) << 16 | channel(g, n) << 8 | channel(b, n);
            }
        }
        return out;
    }

    /** The hue of a colour, 0-360. */
    static float hue(float r, float g, float b) {
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), d = max - min;
        if (d <= 0) return 0;
        float h = max == r ? (g - b) / d % 6 : max == g ? (b - r) / d + 2 : (r - g) / d + 4;
        return (h * 60 + 360) % 360;
    }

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

    private static int channel(float c, float noise) {
        int v = Math.round(c * 255 + noise);
        return v < 0 ? 0 : v > 255 ? 255 : v;
    }
}
