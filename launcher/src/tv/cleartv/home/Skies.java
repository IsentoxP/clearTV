package tv.cleartv.home;

import java.util.Arrays;

/**
 * Three more pictures painted on the TV, all of them skies: "Northern lights"
 * ({@code scene=polarlicht}), "Misty mountains" ({@code scene=berge}) and "Horizon"
 * ({@code scene=horizont}). {@link Scenes} calls them; like its own they are the same every time.
 * Everything soft is worked out on a coarse grid, only edges, stars and noise per pixel.
 */
final class Skies {
    static final String POLAR = "polarlicht", PEAKS = "berge", HORIZON = "horizont";

    private Skies() {}

    static boolean has(String scene) {
        return POLAR.equals(scene) || PEAKS.equals(scene) || HORIZON.equals(scene);
    }

    static int[] paint(String scene, int w, int h) {
        return POLAR.equals(scene) ? polar(w, h) : PEAKS.equals(scene) ? peaks(w, h) : horizon(w, h);
    }

    // ---- shared ----

    /** Pixels between two computed points of a soft field. */
    private static final int STEP = 4;

    private static int[] blank(int w, int h) {
        return new int[w * h];
    }

    /** Noise against banding: the next state of the generator. */
    static int next(int seed) {
        seed ^= seed << 13;
        seed ^= seed >>> 17;
        return seed ^ seed << 5;
    }

    static float noise(int seed) {
        return ((seed & 0xFFFF) / 65535f - 0.5f) * 1.4f;
    }

    static int rgb(float r, float g, float b, float n) {
        return 0xFF000000 | Pixels.channel(r, n) << 16 | Pixels.channel(g, n) << 8 | Pixels.channel(b, n);
    }

    static float hash(int i, int salt) {
        int x = i * 374761393 + salt * 668265263;
        x = (x ^ x >>> 13) * 1274126177;
        return ((x ^ x >>> 16) & 0xFFFF) / 65535f;
    }

    /** Smooth noise along a line, 0 to 1. */
    static float wave(float x, int salt) {
        int i = (int) Math.floor(x);
        float t = x - i;
        t = t * t * (3 - 2 * t);
        return hash(i, salt) + (hash(i + 1, salt) - hash(i, salt)) * t;
    }

    /** A mountain line: noise in octaves, the finer ones weaker; about -0.5 to 0.5. */
    private static float ridge(float x, int salt, int octaves, float rough) {
        float sum = 0, amp = 1, all = 0;
        for (int o = 0; o < octaves; o++) {
            float n = wave(x, salt + o);
            // Folded noise makes peaks instead of hills; only the coarse octaves carry it.
            sum += amp * (o < 2 ? 1 - Math.abs(2 * n - 1) : n);
            all += amp;
            amp *= rough;
            x = x * 2.07f + 11.3f;
        }
        return sum / all - 0.5f;
    }

    /** Per column, how much shorter the way to the line {@code y} is than straight down to it. */
    private static float[] flat(float[] y, int h) {
        float[] f = new float[y.length];
        for (int x = 0; x < f.length; x++) {
            int a = Math.max(0, x - 1), b = Math.min(f.length - 1, x + 1);
            float k = (y[b] - y[a]) * h / Math.max(1, b - a);
            f[x] = h / (float) Math.sqrt(1 + k * k);
        }
        return f;
    }

    /** Adds stars above {@code floor[x]}: a few bright ones with a small halo, many faint ones. */
    private static void stars(int[] out, int w, int h, int count, int salt, float depth, float strength) {
        float k = h / 1080f;
        for (int i = 0; i < count; i++) {
            float x = hash(i, salt) * w, y = hash(i, salt + 1);
            y = y * y * depth * h;
            float m = hash(i, salt + 2);
            m = m * m * m * m;
            float light = (0.12f + 0.88f * m) * strength * (1 - 0.7f * y / (depth * h));
            float size = (0.62f + 0.75f * m) * Math.max(0.6f, k);
            float warm = hash(i, salt + 3);
            int reach = (int) Math.ceil(size * 2.6f);
            for (int py = Math.max(0, (int) y - reach); py <= Math.min(h - 1, (int) y + reach); py++) {
                for (int px = Math.max(0, (int) x - reach); px <= Math.min(w - 1, (int) x + reach); px++) {
                    float dx = px + 0.5f - x, dy = py + 0.5f - y;
                    float a = light * Pixels.exp(-(dx * dx + dy * dy) / (size * size));
                    if (a < 0.004f) continue;
                    int c = out[py * w + px];
                    float r = (c >> 16 & 255) / 255f, g = (c >> 8 & 255) / 255f, b = (c & 255) / 255f;
                    out[py * w + px] = rgb(r + a * (0.80f + 0.20f * warm), g + a * 0.88f, b + a * (1.0f - 0.14f * warm), 0);
                }
            }
        }
    }

    // ---- Northern lights ----

    /** One curtain: height of its foot, how it swings, its rays, its share of violet. */
    private static final float[][] CURTAINS = {
        // foot, swing, frequency, phase, height, strength, salt
        {0.45f, 0.085f, 2.1f, 0.4f, 0.34f, 0.62f, 11},
        {0.56f, 0.070f, 2.7f, 2.6f, 0.40f, 0.90f, 23},
        {0.61f, 0.045f, 3.6f, 4.4f, 0.22f, 0.45f, 37},
    };

    private static int[] polar(int w, int h) {
        float s = 1f / h;
        int gw = (w - 1) / STEP + 2, gh = (h - 1) / STEP + 2;
        float[] grid = new float[gw * gh * 3];
        for (int x = 0; x < gw; x++) {
            float u = x * STEP * s;
            float[] foot = new float[CURTAINS.length], ray = new float[CURTAINS.length], tall = new float[CURTAINS.length];
            for (int i = 0; i < CURTAINS.length; i++) {
                float[] c = CURTAINS[i];
                int salt = (int) c[6];
                foot[i] = c[0] - 0.10f * (u - 0.9f) + c[1] * (float) Math.sin(c[2] * u + c[3])
                        + 0.022f * (float) Math.sin(c[2] * 2.9f * u + 1.7f * c[3]);
                // rays: broad folds with finer ones on them
                float folds = 0.55f * wave(u * 5.5f, salt) + 0.30f * wave(u * 15f, salt + 1) + 0.15f * wave(u * 38f, salt + 2);
                ray[i] = c[5] * (0.22f + 1.15f * folds * folds) * (0.45f + 0.75f * wave(u * 1.6f + 0.3f, salt + 3));
                tall[i] = c[4] * (0.55f + 0.75f * wave(u * 9f, salt + 4));
            }
            for (int y = 0; y < gh; y++) {
                float v = y * STEP * s;
                float low = Math.min(1, v / 0.78f);
                float r = 0.012f + 0.020f * low, g = 0.022f + 0.058f * low * low, b = 0.050f + 0.075f * low;
                for (int i = 0; i < CURTAINS.length; i++) {
                    float up = foot[i] - v;
                    float a;
                    if (up < 0) {
                        a = Pixels.exp(up * 26f); // the foot fades out quickly
                    } else {
                        a = Pixels.exp(-up / tall[i] * 1.9f);
                    }
                    a *= ray[i];
                    // green at the foot, teal above, violet where the rays end
                    float t = up <= 0 ? 0 : Math.min(1, up / (tall[i] * 1.25f));
                    float viol = t * t;
                    r += a * (0.07f + 0.95f * viol);
                    g += a * (0.84f - 0.62f * t);
                    b += a * (0.52f + 0.62f * t);
                }
                int n = (y * gw + x) * 3;
                grid[n] = r;
                grid[n + 1] = g;
                grid[n + 2] = b;
            }
        }
        int[] out = blank(w, h);
        // two dark mountain lines at the bottom, the far one with a little of the light on it
        float[] far = new float[w], near = new float[w];
        for (int x = 0; x < w; x++) {
            float u = x * s;
            far[x] = 0.745f - 0.13f * ridge(u * 2.3f + 3.1f, 71, 6, 0.46f);
            near[x] = 0.885f - 0.15f * ridge(u * 1.7f + 8.4f, 83, 6, 0.44f);
        }
        float[] farFlat = flat(far, h), nearFlat = flat(near, h);
        int seed = 0x3F1D77A5;
        for (int y = 0; y < h; y++) {
            float v = y * s, ty = (y % STEP) / (float) STEP;
            int row = y / STEP * gw * 3;
            for (int x = 0; x < w; x++) {
                int i = row + x / STEP * 3, j = i + gw * 3;
                float tx = (x % STEP) / (float) STEP;
                float a = (1 - tx) * (1 - ty), b = tx * (1 - ty), c = (1 - tx) * ty, d = tx * ty;
                float cr = a * grid[i] + b * grid[i + 3] + c * grid[j] + d * grid[j + 3];
                float cg = a * grid[i + 1] + b * grid[i + 4] + c * grid[j + 1] + d * grid[j + 4];
                float cb = a * grid[i + 2] + b * grid[i + 5] + c * grid[j + 2] + d * grid[j + 5];
                float m = Motifs.cover((v - far[x]) * farFlat[x]);
                if (m > 0) {
                    float haze = Pixels.exp(-Math.max(0, v - far[x]) * 9f);
                    cr += (0.012f + 0.016f * haze - cr) * m;
                    cg += (0.030f + 0.075f * haze - cg) * m;
                    cb += (0.045f + 0.070f * haze - cb) * m;
                }
                m = Motifs.cover((v - near[x]) * nearFlat[x]);
                if (m > 0) {
                    float haze = Pixels.exp(-Math.max(0, v - near[x]) * 14f);
                    cr += (0.006f + 0.006f * haze - cr) * m;
                    cg += (0.013f + 0.022f * haze - cg) * m;
                    cb += (0.022f + 0.024f * haze - cb) * m;
                }
                seed = next(seed);
                out[y * w + x] = rgb(cr, cg, cb, noise(seed));
            }
        }
        stars(out, w, h, 420, 101, 0.60f, 0.62f);
        return out;
    }

    // ---- Misty mountains ----

    private static final int RANGES = 6;

    /** Dawn over ranges that fade into the haze: pale rose behind, deep blue in front. */
    private static int[] peaks(int w, int h) {
        float s = 1f / h;
        float[][] line = new float[RANGES][w];
        for (int i = 0; i < RANGES; i++) {
            float k = i / (float) (RANGES - 1);
            for (int x = 0; x < w; x++) {
                float u = x * s;
                line[i][x] = 0.50f + 0.40f * k - (0.15f + 0.05f * k) * ridge(u * (1.9f - 0.7f * k) + 5.7f * i + 2.2f, 200 + 17 * i, 7, 0.45f)
                        - 0.035f * (float) Math.sin(1.4f * u + 1.9f * i);
            }
        }
        float[][] flat = new float[RANGES][];
        for (int i = 0; i < RANGES; i++) flat[i] = flat(line[i], h);
        int[] out = blank(w, h);
        int seed = 0x51F2A9C3;
        for (int y = 0; y < h; y++) {
            float v = y * s;
            float t = Math.min(1, v / 0.60f), warm = t * t * t;
            for (int x = 0; x < w; x++) {
                float u = x * s, du = u - 1.28f, dv = v - 0.50f;
                float sun = Pixels.exp(-(du * du / 0.42f + dv * dv / 0.055f));
                float r = 0.105f + 0.13f * t + 0.36f * warm + 0.27f * sun;
                float g = 0.150f + 0.14f * t + 0.17f * warm + 0.17f * sun;
                float b = 0.270f + 0.16f * t + 0.08f * warm + 0.04f * sun;
                for (int i = 0; i < RANGES; i++) {
                    float d = v - line[i][x], m = Motifs.cover(d * flat[i][x]);
                    if (m <= 0) continue;
                    float k = i / (float) (RANGES - 1), q = 1 - k;
                    // each range is darker and bluer than the one behind; mist lies at its foot
                    float mist = 1 - Pixels.exp(-Math.max(0, d) * (5.2f - 2.2f * k));
                    mist *= 0.62f * q + 0.08f;
                    float br = 0.030f + 0.36f * q * q, bg = 0.060f + 0.33f * q * q, bb = 0.115f + 0.37f * q;
                    float glow = sun * 0.16f * q;
                    br += (0.60f - br) * mist + glow;
                    bg += (0.50f - bg) * mist + glow * 0.6f;
                    bb += (0.56f - bb) * mist + glow * 0.2f;
                    r += (br - r) * m;
                    g += (bg - g) * m;
                    b += (bb - b) * m;
                }
                seed = next(seed);
                out[y * w + x] = rgb(r, g, b, noise(seed));
            }
        }
        return out;
    }

    // ---- Horizon ----

    /** The edge of a planet before sunrise: black space, a thin line of air, night below. */
    private static int[] horizon(int w, int h) {
        float s = 1f / h;
        final float cx = 0.98f, top = 0.475f, radius = 2.35f, cy = top + radius;
        int[] out = blank(w, h);
        Arrays.fill(out, 0xFF000000);
        stars(out, w, h, 340, 307, 0.52f, 0.60f);
        int seed = 0x7A3B19D1;
        for (int y = 0; y < h; y++) {
            float v = y * s, dy = v - cy;
            for (int x = 0; x < w; x++) {
                float u = x * s, dx = u - cx;
                float dist = (float) Math.sqrt(dx * dx + dy * dy) - radius; // above the ground > 0
                float du = u - 1.22f;
                // The sun waits below the edge, right of the middle: the air is brightest there.
                float near = Pixels.exp(-du * du / 0.16f), wide = Pixels.exp(-du * du / 0.95f);
                int c = out[y * w + x];
                float r = (c >> 16 & 255) / 255f, g = (c >> 8 & 255) / 255f, b = (c & 255) / 255f;
                float edge = Motifs.cover(-dist * h);
                float up = Math.max(0, dist), down = Math.max(0, -dist);
                float air = Pixels.exp(-up * 9f) * (0.10f + 0.90f * wide);
                float thin = Pixels.exp(-up * 62f) * (0.12f + 0.88f * wide);
                float hot = Pixels.exp(-up * 34f) * near;
                float ar = 0.035f * air + 0.30f * thin + 0.95f * hot;
                float ag = 0.120f * air + 0.52f * thin + 0.62f * hot;
                float ab = 0.360f * air + 0.78f * thin + 0.34f * hot;
                // the ground: the light reaches a little way in, the rest is night
                float in = Pixels.exp(-down * 46f) * (0.10f + 0.90f * wide), deep = Pixels.exp(-down * 4.2f) * wide;
                float gr = 0.006f + 0.20f * in + 0.55f * Pixels.exp(-down * 60f) * near + 0.045f * deep;
                float gg = 0.010f + 0.34f * in + 0.30f * Pixels.exp(-down * 60f) * near + 0.115f * deep;
                float gb = 0.022f + 0.55f * in + 0.10f * Pixels.exp(-down * 60f) * near + 0.270f * deep;
                // Cut off at white before the edge blends in, and blended once: anything else
                // leaves steps or a dark seam along the brightest line of the picture.
                r = Math.min(1, r + ar - r * air);
                g = Math.min(1, g + ag - g * air);
                b = Math.min(1, b + ab - b * air);
                r += (gr - r) * edge;
                g += (gg - g) * edge;
                b += (gb - b) * edge;
                seed = next(seed);
                out[y * w + x] = rgb(r, g, b, r + g + b < 0.004f ? 0 : noise(seed));
            }
        }
        return out;
    }
}
