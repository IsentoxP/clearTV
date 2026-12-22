package tv.cleartv.home;

/**
 * Pictures of folded, bent and poured material, made for the glass like {@link Motifs}: long
 * crisp edges in the dark that the panes' rims pick up. {@link Scenes} calls them. Pure Java.
 */
final class Forms {
    static final String WAVES = "wellen", FAN = "faecher", TWIST = "schleife", PRISM = "prisma",
            PAPER = "papier", CAPSULES = "kapseln";

    private Forms() {}

    static boolean has(String s) {
        return WAVES.equals(s) || FAN.equals(s) || TWIST.equals(s) || PRISM.equals(s)
                || PAPER.equals(s) || CAPSULES.equals(s);
    }

    static int[] paint(String s, int w, int h) {
        switch (s) {
            case WAVES: return waves(w, h);
            case FAN: return fan(w, h);
            case TWIST: return twist(w, h);
            case PRISM: return prism(w, h);
            case PAPER: return paper(w, h);
            default: return capsules(w, h);
        }
    }

    /** A smooth curve through {x, y, x, y, …}. */
    private static float curve(float[] p, float x) {
        int n = p.length / 2, i = 0;
        while (i < n - 2 && x > p[2 * i + 2]) i++;
        float x0 = p[2 * i], x1 = p[2 * i + 2], y0 = p[2 * i + 1], y1 = p[2 * i + 3], d = x1 - x0;
        float m0 = i == 0 ? (y1 - y0) / d : (y1 - p[2 * i - 1]) / (x1 - p[2 * i - 2]);
        float m1 = i == n - 2 ? (y1 - y0) / d : (p[2 * i + 5] - y0) / (p[2 * i + 4] - x0);
        float t = (x - x0) / d, t2 = t * t, t3 = t2 * t;
        return (2 * t3 - 3 * t2 + 1) * y0 + (t3 - 2 * t2 + t) * d * m0 + (3 * t2 - 2 * t3) * y1 + (t3 - t2) * d * m1;
    }

    private static float bell(float x, float at, float width) {
        float d = (x - at) / width;
        return Pixels.exp(-d * d);
    }

    // ---- Waves: sheets of dark silk, light caught on their folds ----

    private static final float[][] SHEETS = {
            {0f, -0.30f, 0.62f, -0.12f, 0.80f, 0.10f, 1.10f, 0.235f, 1.45f, 0.25f, 1.80f, 0.31f},
            {0f, 0.35f, 0.22f, 0.315f, 0.42f, 0.41f, 0.80f, 0.575f, 1.18f, 0.50f, 1.52f, 0.36f, 1.80f, 0.41f},
            {0f, 0.83f, 0.12f, 0.815f, 0.45f, 0.875f, 0.78f, 0.86f, 0.98f, 0.76f, 1.14f, 0.585f, 1.36f, 0.525f, 1.60f, 0.555f, 1.80f, 0.63f}};
    /** Where along each sheet the light falls, how wide, how strong. */
    private static final float[][] GLEAM = {{1.18f, 0.30f, 1.0f, 0f, 1f, 0f}, {0.24f, 0.34f, 0.42f, 1.62f, 0.26f, 0.30f}, {1.30f, 0.34f, 1.25f, 0.06f, 0.24f, 0.75f}};

    private static int[] waves(int w, int h) {
        float[] c = new float[w * h * 3];
        float s = 1f / h;
        for (int n = 0; n < c.length; n += 3) {
            c[n] = 0.006f;
            c[n + 1] = 0.012f;
            c[n + 2] = 0.014f;
        }
        for (int i = 0; i < 3; i++) {
            float up = i == 0 ? -1 : 1; // the first sheet hangs from above
            for (int x = 0; x < w; x++) {
                float u = x * s, y0 = curve(SHEETS[i], u), k = (curve(SHEETS[i], u + 0.004f) - y0) / 0.004f;
                float flat = 1 / (float) Math.sqrt(1 + k * k);
                // Deep in the sheet the slope counts more broadly: its bends drew a vertical crease there.
                float left = Math.max(0, u - 0.10f), right = Math.min(1.8f, u + 0.10f);
                float broad = (curve(SHEETS[i], right) - curve(SHEETS[i], left)) / (right - left);
                float deep = 1 / (float) Math.sqrt(1 + broad * broad);
                float[] g = GLEAM[i];
                float gleam = g[2] * bell(u, g[0], g[1]) + g[5] * bell(u, g[3], g[4]);
                float reach = 5.2f - 2.0f * Math.min(1, gleam);
                for (int y = 0; y < h; y++) {
                    float d = up * (y * s - y0) * flat;
                    int n = (y * w + x) * 3;
                    if (d < 0) {
                        float shade = 1 - 0.75f * Pixels.exp(d * 13f);
                        c[n] *= shade;
                        c[n + 1] *= shade;
                        c[n + 2] *= shade;
                        if (d < -s) continue;
                    }
                    float m = Motifs.cover(d * h), in = Math.max(0, d);
                    float far = in * (1 + (deep / flat - 1) * Motifs.smooth(in * 8f));
                    float body = Pixels.exp(-far * reach) * (1 - 0.55f * Pixels.exp(-in * 40f));
                    float hot = Pixels.exp(-(far - 0.17f) * (far - 0.17f) * 60f) * gleam * gleam;
                    float rim = Pixels.exp(-in * 260f) * (0.10f + 0.75f * gleam);
                    float r = 0.004f + 0.050f * body * (0.18f + gleam) + 0.30f * hot + 0.45f * rim;
                    float gr = 0.010f + 0.290f * body * (0.12f + gleam) + 0.30f * hot + 0.75f * rim;
                    float b = 0.012f + 0.390f * body * (0.12f + gleam) + 0.27f * hot + 0.82f * rim;
                    c[n] += (r - c[n]) * m;
                    c[n + 1] += (gr - c[n + 1]) * m;
                    c[n + 2] += (b - c[n + 2]) * m;
                }
            }
        }
        return Motifs.develop(c, w, h);
    }

    // ---- Fan: straight slats that together make a curve ----

    private static int[] fan(int w, int h) {
        float[] c = new float[w * h * 3];
        float s = 1f / h;
        final float cx = 1.02f, low = 0.60f, bend = 0.42f, slats = 24f;
        float[] flat = new float[w]; // from the height above the curve to the distance from it
        for (int x = 0; x < w; x++) {
            float k = 2 * bend * (x * s - cx);
            flat[x] = 1 / (float) Math.sqrt(1 + k * k);
        }
        for (int y = 0, n = 0; y < h; y++) {
            float v = y * s;
            for (int x = 0; x < w; x++, n += 3) {
                float u = x * s, e = low - bend * (u - cx) * (u - cx), d = v - e;
                float sky = 0.35f + 0.65f * v + 0.20f * bell(u, 1.35f, 0.6f);
                float r = 0.075f * sky, g = 0.105f * sky, b = 0.215f * sky;
                float glow = 0.10f * Pixels.exp(Math.min(0, d) * 16f);
                r += 0.5f * glow;
                g += 0.6f * glow;
                b += glow;
                float m = Motifs.cover(d * flat[x] * h);
                if (m > 0) {
                    d = Math.max(d, 0.25f * s);
                    float root = (float) Math.sqrt(d / bend), at = (u + root - cx) * slats;
                    float foot = slats * s * (1 + 0.5f / (bend * root)); // slats per pixel
                    float p = at - (float) Math.floor(at), fine = Motifs.clamp(1.4f - foot * 2.2f);
                    // one slat: a bright edge, falling off into the shadow of the next
                    float edge = Math.min(p, 1 - p) / foot;
                    float line = Motifs.clamp(1.3f - edge * 0.55f) * fine;
                    // the jump from one slat to the next, averaged over the pixel
                    float ax = 1 + (u - cx) / root, ay = 0.5f / (bend * root);
                    float wide = Math.min(0.9f, 1.4f * slats * s * (float) Math.sqrt(ax * ax + ay * ay));
                    float slope = (1 - p) * (1 - p);
                    if (p < wide / 2 || p > 1 - wide / 2) slope = (slats(p + wide / 2) - slats(p - wide / 2)) / wide;
                    slope = slope * fine + 0.33f * (1 - fine);
                    float near = Pixels.exp(-d * 5.0f), side = 0.55f + 0.45f * bell(u + root * 0.5f, 1.15f, 0.55f);
                    float lit = (0.10f + 0.62f * slope) * (0.16f + 0.84f * near) * side;
                    float l = line * (0.10f + 0.45f * near) * side + 0.55f * Pixels.exp(-d * 200f) * side;
                    r += (0.010f + 0.30f * lit + 0.62f * l - r) * m;
                    g += (0.016f + 0.40f * lit + 0.72f * l - g) * m;
                    b += (0.045f + 0.86f * lit + 0.98f * l - b) * m;
                }
                c[n] = r;
                c[n + 1] = g;
                c[n + 2] = b;
            }
        }
        return Motifs.develop(c, w, h);
    }

    /** The light on the slats from 0 up to {@code p}, -1 to 2: the integral of (1 - p)² on each. */
    private static float slats(float p) {
        float n = p < 0 ? -1 : p < 1 ? 0 : 1, q = 1 - (p - n);
        return (n + 1 - q * q * q) / 3;
    }

    // ---- Twist: a ribbon of smoked glass, turned once ----

    private static int[] twist(int w, int h) {
        float[] c = new float[w * h * 3];
        float s = 1f / h;
        final float ca = (float) Math.cos(0.42f), sa = (float) Math.sin(0.42f), len = 0.70f;
        for (int y = 0, n = 0; y < h; y++) {
            for (int x = 0; x < w; x++, n += 3) {
                float u = x * s, v = y * s, dx = u - 1.10f, dy = v - 0.49f;
                float a = (dx * ca + dy * sa) / len, b = -dx * sa + dy * ca;
                float light = bell(u, 1.75f, 0.75f) * bell(v, 0f, 0.62f);
                float r = 0.016f + 0.200f * light, g = 0.017f + 0.205f * light, bl = 0.021f + 0.225f * light;
                if (a > -1 && a < 1) {
                    float end = (float) Math.sqrt(1 - a * a);
                    float half = end * (0.115f + 0.30f * a * a);
                    // how steeply the outline runs here, so its tips stay as crisp as its sides
                    float steep = a * (0.60f * end - (0.115f + 0.30f * a * a) / Math.max(0.03f, end)) / len;
                    float flat = 1 / (float) Math.sqrt(1 + steep * steep);
                    float mid = 0.045f * Scenes.sin(a * 3.1f), lo = mid - half, hi = mid + half;
                    float m = Motifs.cover((b - lo) * flat * h) * Motifs.cover((hi - b) * flat * h);
                    if (m > 0) {
                        // The near edge crosses from one side to the other: that is the turn.
                        float edge = mid + half * Scenes.sin(Motifs.clamp(a * 0.72f + 0.5f) * 3.1416f - 1.5708f);
                        float q = (b - mid) / half, turn = Pixels.exp(-a * a * 9f), over = b - edge;
                        boolean front = over < 0;
                        float back = front ? 0 : 1;
                        float fold = Scenes.sin(5f * q + 9f * a + 1.8f * Scenes.sin(6 * a + 2 * q));
                        float sheen = front ? bell(q, -0.25f + 0.5f * a, 0.55f) * Motifs.smooth(a * 1.6f + 0.25f)
                                : bell(q, 0.55f + 0.9f * a, 0.30f) * Motifs.smooth(0.25f - a * 1.5f);
                        float dark = front ? 0.55f - 0.45f * turn : 0.62f - 0.30f * turn;
                        float blue = 0.03f + ((front ? 0.24f : 0.17f) * sheen + (front ? turn * 0.26f * Motifs.smooth(fold * 2.4f - 1.0f) : 0)) * Motifs.smooth(end * 2.2f - 0.2f);
                        float gr = r * dark + blue * (0.42f + 0.35f * back), gg = g * dark + blue * (0.68f + 0.14f * back), gb = bl * dark + blue * 0.95f;
                        float t1 = Math.abs(over), t2 = Math.min(b - lo, hi - b) * flat;
                        float rim = Pixels.exp(-t1 * 330f) * (0.10f + 1.0f * bell(a, 0f, 0.50f)) + 0.22f * Pixels.exp(-t1 * 45f) * bell(a, 0f, 0.35f) * back
                                + Pixels.exp(-Math.max(0, t2) * 420f) * (0.20f + 0.40f * Math.abs(a));
                        r += (gr + rim * 0.95f - r) * m;
                        g += (gg + rim * 0.96f - g) * m;
                        bl += (gb + rim - bl) * m;
                    }
                }
                c[n] = r;
                c[n + 1] = g;
                c[n + 2] = bl;
            }
        }
        return Motifs.develop(c, w, h);
    }

    // ---- Prism: two soft bodies of light with fringed edges ----

    private static int[] prism(int w, int h) {
        float[] c = new float[w * h * 3];
        float s = 1f / h;
        final float ca = (float) Math.cos(-0.30f), sa = (float) Math.sin(-0.30f);
        for (int y = 0, n = 0; y < h; y++) {
            for (int x = 0; x < w; x++, n += 3) {
                float u = x * s, v = y * s;
                float warm = 0.026f + 0.050f * bell(u, 0.45f, 0.75f) * bell(v, 0.95f, 0.75f);
                // the red one behind: soft towards the upper left, sharp towards the lower right
                float dx = u - 0.93f, dy = v - 0.50f, d = (float) Math.sqrt(dx * dx + dy * dy);
                float cut = 1 - Motifs.smooth((dx * 0.62f + dy * 0.78f - 0.20f) * 34f);
                float red = (1 - Motifs.smooth((d - 0.12f) / 0.21f)) * cut;
                float hot = bell(d, 0.10f, 0.16f) * cut;
                float r = warm + 0.74f * red, g = warm * 0.92f + 0.085f * red + 0.12f * hot * red, b = warm * 0.95f + 0.075f * red + 0.07f * hot * red;
                // the blue one in front
                float ex = u - 1.24f, ey = v - 0.86f, px = ex * ca - ey * sa, py = ex * sa + ey * ca;
                float q = (float) Math.sqrt(px * px / (0.40f * 0.40f) + py * py / (0.56f * 0.56f)), in = (1 - q) * 0.42f;
                float m = Motifs.smooth(in * 85f + 0.5f);
                float fringe = Pixels.exp(-Math.abs(in + 0.012f) * 62f) * bell(u, 1.0f, 0.36f) * (1 - m);
                r += 0.85f * fringe;
                g += 0.36f * fringe;
                b += 0.02f * fringe;
                float deep = Pixels.exp(-Math.max(0, in) * 11f), low = Motifs.smooth((v - 0.45f) / 0.75f);
                float br = 0.050f + 0.30f * low * (1 - deep), bg = 0.19f + 0.44f * low * (1 - deep) + 0.10f * (1 - deep) - 0.05f * deep, bb = 0.66f + 0.18f * low;
                float dim = 0.80f - 0.34f * Motifs.smooth((u - 1.25f) / 0.45f);
                r += (br * dim - r) * m;
                g += (bg * dim - g) * m;
                b += (bb * dim - b) * m;
                c[n] = r;
                c[n + 1] = g;
                c[n + 2] = b;
            }
        }
        return Motifs.develop(c, w, h);
    }

    // ---- Paper: a cut-paper canyon, layer on layer ----

    private static int[] paper(int w, int h) {
        float[] c = new float[w * h * 3];
        final int layers = 30;
        float s = 1f / h;
        for (int y = 0, n = 0; y < h; y++) {
            for (int x = 0; x < w; x++, n += 3) {
                float k = 0.55f + 0.45f * y * s;
                c[n] = 0.120f * k;
                c[n + 1] = 0.078f * k;
                c[n + 2] = 0.090f * k;
            }
        }
        for (int i = 0; i < layers; i++) {
            float t = i / (float) (layers - 1);
            for (int x = 0; x < w; x++) {
                float u = x * s;
                float y0 = line(u, t), k = (line(u + 0.004f, t) - y0) / 0.004f, flat = 1 / (float) Math.sqrt(1 + k * k);
                float lit = Motifs.clamp(0.52f - 0.75f * k * flat + 0.45f * (Skies.wave(u * 2f + t * 3, 641) - 0.5f));
                for (int y = Math.max(0, (int) ((y0 - 0.06f) * h)); y < h; y++) {
                    float d = (y * s - y0) * flat;
                    int n = (y * w + x) * 3;
                    if (d < 0) {
                        float shade = 1 - 0.55f * Pixels.exp(d * 110f);
                        c[n] *= shade;
                        c[n + 1] *= shade;
                        c[n + 2] *= shade;
                        if (d < -s) continue;
                    }
                    if (d > 0.20f) break;
                    float m = Motifs.cover(d * h), rim = Pixels.exp(-Math.max(0, d) * 330f);
                    float l = 0.045f + 0.62f * lit * lit * lit + rim * (0.06f + 0.55f * lit);
                    c[n] += (l * 1.02f + 0.010f - c[n]) * m;
                    c[n + 1] += (l * 0.70f - c[n + 1]) * m;
                    c[n + 2] += (l * 0.66f + 0.008f - c[n + 2]) * m;
                }
            }
        }
        return Motifs.develop(c, w, h);
    }

    private static float line(float u, float t) {
        float open = 0.42f + 0.62f * t;
        return open + 0.62f * (1 - 0.35f * t) * (Skies.wave(u * 1.15f + 1.3f * t + 2.2f, 631) - 0.5f)
                + 0.20f * (Skies.wave(u * 2.7f - 1.9f * t + 7, 632) - 0.5f) - 0.14f * bell(u, 1.50f, 0.32f) * (1 - t);
    }

    // ---- Capsules: clear pills with a film of color ----

    private static int[] capsules(int w, int h) {
        float[] c = new float[w * h * 3];
        float s = 1f / h;
        for (int y = 0, n = 0; y < h; y++) {
            for (int x = 0; x < w; x++, n += 3) {
                float k = 0.6f + 0.4f * bell(x * s, 1.1f, 0.8f);
                c[n] = 0.074f * k;
                c[n + 1] = 0.071f * k;
                c[n + 2] = 0.076f * k;
            }
        }
        pill(c, w, h, 1.44f, -0.6f, 0.48f, 0.205f, 0.62f);
        pill(c, w, h, 1.02f, 0.44f, 1.6f, 0.225f, 1f);
        return Motifs.develop(c, w, h);
    }

    private static void pill(float[] c, int w, int h, float cx, float y0, float y1, float r, float strength) {
        float s = 1f / h;
        for (int y = 0; y < h; y++) {
            for (int x = Math.max(0, (int) ((cx - r - 0.1f) * h)); x < Math.min(w, (cx + r + 0.1f) * h); x++) {
                float u = x * s - cx, v = y * s, dy = v < y0 ? v - y0 : v > y1 ? v - y1 : 0;
                float q = (float) Math.sqrt(u * u + dy * dy), d = r - q;
                int n = (y * w + x) * 3;
                float shade = d < 0 ? 1 - 0.35f * Pixels.exp(d * 22f) : 1;
                float m = Motifs.cover(d * h), in = Math.max(0, d) / r;
                float nx = u / r, ny = dy / r;
                float cap = Motifs.smooth(Math.abs(ny) * 1.6f);
                // film: the color runs through the spectrum towards the rim
                float film = Pixels.exp(-(in - 0.24f) * (in - 0.24f) * 26f) * (0.40f + 0.60f * cap + 0.25f * Math.abs(nx)) * strength;
                float hue = 4.4f * in + 1.7f * nx + 0.6f * ny + 0.8f * cap;
                float fr = 0.5f + 0.5f * Scenes.sin(hue * 2.1f + 0.7f), fg = 0.5f + 0.5f * Scenes.sin(hue * 2.1f - 1.5f), fb = 0.5f + 0.5f * Scenes.sin(hue * 2.1f + 2.9f);
                float rim = Pixels.exp(-in * 34f) * 0.42f + Pixels.exp(-in * 170f) * 0.40f + 0.10f * bell(nx, -0.80f, 0.05f);
                rim *= 0.45f + 0.55f * strength;
                for (int z = 0; z < 3; z++) {
                    float f = z == 0 ? fr : z == 1 ? fg : fb, old = c[n + z] * shade;
                    float now = c[n + z] * 0.72f + 0.016f + film * (0.17f + 0.40f * f) + rim * (z == 2 ? 1 : 0.93f);
                    c[n + z] = old + (now - old) * m;
                }
            }
        }
    }

}
