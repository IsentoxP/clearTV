package tv.cleartv.home;

/**
 * The pictures "Dune" ({@code scene=duene}) and "Midnight silk" ({@code scene=seide}), painted on
 * the TV like {@link Slate} instead of shipped as JPEGs, so they add nothing to the APK. They are
 * the same every time; {@link Walls} paints one off the UI thread and keeps it in its disk cache.
 * Pure Java.
 */
final class Scenes {
    static final String DUNE = "duene", SILK = "seide";

    private Scenes() {}

    static boolean has(String scene) {
        return DUNE.equals(scene) || SILK.equals(scene);
    }

    /** ARGB pixels, row by row. */
    static int[] paint(String scene, int w, int h) {
        return SILK.equals(scene) ? silk(w, h) : dune(w, h);
    }

    // ---- sine from a table: Math.sin is slow on the TV, and silk needs several per pixel ----

    private static final int SIN_N = 4096;
    private static final float SIN_K = (float) (SIN_N / (2 * Math.PI));
    private static final float[] SIN = new float[SIN_N + 1];

    static {
        for (int i = 0; i <= SIN_N; i++) SIN[i] = (float) Math.sin(2 * Math.PI * i / SIN_N);
    }

    private static float sin(float x) {
        float f = x * SIN_K;
        int i = (int) f;
        if (f < i) i--;
        float t = f - i;
        i &= SIN_N - 1;
        return SIN[i] + (SIN[i + 1] - SIN[i]) * t;
    }

    // ---- Dune ----

    /** Crest height, crest slope, body colour at the crest and in the valley, per ridge. */
    private static final float[][] LIT = {
        {0.58f, 0.44f, 0.41f}, {0.62f, 0.43f, 0.35f}, {0.62f, 0.39f, 0.28f}, {0.52f, 0.30f, 0.20f},
    };
    private static final float[][] DARK = {
        {0.40f, 0.31f, 0.33f}, {0.34f, 0.23f, 0.23f}, {0.23f, 0.14f, 0.13f}, {0.12f, 0.07f, 0.07f},
    };

    /** Evening sand: four ridges, each with a lit face, a sharp crest and a face in shadow. */
    private static int[] dune(int w, int h) {
        int n = LIT.length;
        float s = 1f / h;
        float[][] crest = new float[n][w], split = new float[n][w];
        for (int i = 0; i < n; i++) {
            for (int x = 0; x < w; x++) {
                float u = x * s;
                crest[i][x] = 0.47f + 0.135f * i + (0.030f + 0.022f * i) * sin((1.9f - 0.22f * i) * u + 1.1f + 2.3f * i)
                        + 0.012f * sin(4.1f * u + 1.7f * i);
                // Where the lit face turns into shadow, as a share of the way down the ridge.
                split[i][x] = 0.5f + 0.5f * sin((1.9f - 0.22f * i) * u + 1.1f + 2.3f * i + 1.35f);
            }
        }
        int[] out = new int[w * h];
        int seed = 0x1B56C4E9;
        float soft = h / 1.6f;
        for (int y = 0; y < h; y++) {
            float v = y * s;
            float sky = Math.min(1, v / 0.62f), low = sky * sky;
            for (int x = 0; x < w; x++) {
                float u = x * s;
                // dusk: dim violet above, a warm band over the horizon, lighter where the sun went
                float du = u - 1.30f, dv = v - 0.50f;
                float sun = Slate.exp(-(du * du / 0.55f + dv * dv / 0.09f));
                float r = 0.16f + 0.40f * low + 0.22f * sun;
                float g = 0.13f + 0.25f * low + 0.15f * sun;
                float b = 0.20f + 0.18f * low + 0.07f * sun;
                for (int i = 0; i < n; i++) {
                    float d = v - crest[i][x];
                    float m = d * soft + 0.5f;
                    if (m <= 0) continue;
                    if (m > 1) m = 1;
                    float dd = d > 0 ? d : 0;
                    float lit = split[i][x];
                    // The light grazes the crest and dies down the slope.
                    float light = (0.25f + 0.75f * lit) * Slate.exp(-dd / (0.05f + 0.16f * lit));
                    // wind ripples, only on the two nearest ridges and only just visible
                    if (i >= 2) {
                        light += 0.018f * sin(170f * (dd + 0.05f * sin(3.1f * u + i)) / (1f + 2.2f * dd)) * lit;
                    }
                    float edge = 0.10f * lit * Slate.exp(-dd * 210f);
                    float[] a = LIT[i], z = DARK[i];
                    float keep = 1 - m;
                    r = r * keep + (z[0] + (a[0] - z[0]) * light + edge) * m;
                    g = g * keep + (z[1] + (a[1] - z[1]) * light + edge * 0.8f) * m;
                    b = b * keep + (z[2] + (a[2] - z[2]) * light + edge * 0.6f) * m;
                }
                seed ^= seed << 13;
                seed ^= seed >>> 17;
                seed ^= seed << 5;
                float noise = ((seed & 0xFFFF) / 65535f - 0.5f) * 1.4f;
                out[y * w + x] = 0xFF000000 | channel(r, noise) << 16 | channel(g, noise) << 8 | channel(b, noise);
            }
        }
        return out;
    }

    // ---- Midnight silk ----

    /** The cloth's height at a point: long folds, bent by slower waves across them. */
    private static float cloth(float u, float v) {
        float a = v + 0.42f * u, bend = 0.34f * sin(1.7f * u - 0.9f * v + 0.4f) + 0.13f * sin(3.3f * u + 1.6f * v + 2.0f);
        return 0.56f * sin(5.2f * a + 3.1f * bend) + 0.30f * sin(9.6f * a - 2.3f * u + 4.4f * bend + 1.3f)
                + 0.10f * sin(17.5f * a + 2.9f * u + 5.0f * bend);
    }

    /** Pixels between two computed points of the silk: it has no hard edge, so the rest is blended. */
    private static final int STEP = 4;

    /**
     * Midnight blue cloth in long folds, lit from the top left with a satin sheen. The light is
     * worked out on a coarse grid; the noise against banding is added per pixel.
     */
    private static int[] silk(int w, int h) {
        int gw = (w - 1) / STEP + 2, gh = (h - 1) / STEP + 2;
        float[] grid = silkGrid(gw, gh, (float) STEP / h);
        int[] out = new int[w * h];
        int seed = 0x6C8E9CF5;
        for (int y = 0; y < h; y++) {
            int row = y / STEP * gw * 3;
            float ty = (y % STEP) / (float) STEP;
            for (int x = 0; x < w; x++) {
                int i = row + x / STEP * 3, j = i + gw * 3;
                float tx = (x % STEP) / (float) STEP;
                float a = (1 - tx) * (1 - ty), b = tx * (1 - ty), c = (1 - tx) * ty, d = tx * ty;
                seed ^= seed << 13;
                seed ^= seed >>> 17;
                seed ^= seed << 5;
                float noise = ((seed & 0xFFFF) / 65535f - 0.5f) * 1.4f;
                out[y * w + x] = 0xFF000000
                        | channel(a * grid[i] + b * grid[i + 3] + c * grid[j] + d * grid[j + 3], noise) << 16
                        | channel(a * grid[i + 1] + b * grid[i + 4] + c * grid[j + 1] + d * grid[j + 4], noise) << 8
                        | channel(a * grid[i + 2] + b * grid[i + 5] + c * grid[j + 2] + d * grid[j + 5], noise);
            }
        }
        return out;
    }

    /** Red, green, blue (0 to 1) of each grid point, {@code s} apart in picture heights. */
    private static float[] silkGrid(int w, int h, float s) {
        float[] out = new float[w * h * 3];
        float e = 0.004f;
        int n = 0;
        for (int y = 0; y < h; y++) {
            float v = y * s;
            for (int x = 0; x < w; x++) {
                float u = x * s;
                float z = cloth(u, v), dx = (cloth(u + e, v) - z) / e, dy = (cloth(u, v + e) - z) / e;
                float nx = -dx * 0.20f, ny = -dy * 0.20f;
                float inv = 1f / (float) Math.sqrt(nx * nx + ny * ny + 1);
                float diffuse = Math.max(0, (-0.42f * nx - 0.62f * ny + 0.66f) * inv);
                float half = Math.max(0, (-0.24f * nx - 0.36f * ny + 0.90f) * inv);
                float p = half * half;
                p *= p;
                p *= p;
                float sheen = p * p * p * p;
                float fold = 0.55f + 0.45f * z; // valleys sink into the dark
                float vx = u - 0.89f, vy = v - 0.45f;
                float shade = Math.max(0.45f, 1 - 0.26f * vx * vx - 0.42f * vy * vy);
                float body = (0.14f + 0.86f * diffuse) * (0.42f + 0.58f * fold);
                float r = (0.012f + 0.150f * body + 0.26f * sheen * fold) * shade;
                float g = (0.018f + 0.205f * body + 0.31f * sheen * fold) * shade;
                float b = (0.045f + 0.400f * body + 0.38f * sheen * fold) * shade;
                out[n++] = r;
                out[n++] = g;
                out[n++] = b;
            }
        }
        return out;
    }

    private static int channel(float c, float noise) {
        int v = Math.round(c * 255 + noise);
        return v < 0 ? 0 : v > 255 ? 255 : v;
    }
}
