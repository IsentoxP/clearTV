package tv.cleartv.home;

/**
 * The built-in pictures, painted on the TV instead of shipped as files, so they add next to nothing
 * to the APK: "Dune" ({@code scene=duene}) here, the skies in {@link Skies} and the ones made for the
 * glass in {@link Motifs}. The same every time; {@link Walls} paints one off the UI thread and keeps
 * it in its disk cache. Pure Java.
 */
final class Scenes {
    static final String DUNE = "duene";

    private Scenes() {}

    /** ARGB pixels, row by row. */
    static int[] paint(String scene, int w, int h) {
        if (Forms.has(scene)) return Forms.paint(scene, w, h);
        if (Skies.has(scene)) return Skies.paint(scene, w, h);
        return Motifs.has(scene) ? Motifs.paint(scene, w, h) : dune(w, h);
    }

    // ---- sine from a table: Math.sin is slow on the TV ----

    private static final int SIN_N = 4096;
    private static final float SIN_K = (float) (SIN_N / (2 * Math.PI));
    private static final float[] SIN = new float[SIN_N + 1];

    static {
        for (int i = 0; i <= SIN_N; i++) SIN[i] = (float) Math.sin(2 * Math.PI * i / SIN_N);
    }

    static float sin(float x) {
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
                float sun = Pixels.exp(-(du * du / 0.55f + dv * dv / 0.09f));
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
                    float light = (0.25f + 0.75f * lit) * Pixels.exp(-dd / (0.05f + 0.16f * lit));
                    // wind ripples, only on the two nearest ridges and only just visible
                    if (i >= 2) {
                        light += 0.018f * sin(170f * (dd + 0.05f * sin(3.1f * u + i)) / (1f + 2.2f * dd)) * lit;
                    }
                    float edge = 0.10f * lit * Pixels.exp(-dd * 210f);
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
                out[y * w + x] = 0xFF000000 | Pixels.channel(r, noise) << 16 | Pixels.channel(g, noise) << 8 | Pixels.channel(b, noise);
            }
        }
        return out;
    }
}
