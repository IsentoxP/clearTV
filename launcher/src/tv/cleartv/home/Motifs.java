package tv.cleartv.home;

/**
 * Pictures made for the glass: dark and calm, with one large shape of light whose crisp edge runs
 * under the panes, where their rims visibly bend it. Painted on the TV like {@link Skies}, the
 * same every time. {@link Scenes} calls them. Pure Java.
 */
final class Motifs {
    static final String RINGS = "ringe", ECLIPSE = "eklipse", DAWN = "morgenrot";

    private Motifs() {}

    static boolean has(String s) {
        return RINGS.equals(s) || ECLIPSE.equals(s) || DAWN.equals(s);
    }

    static int[] paint(String s, int w, int h) {
        switch (s) {
            case RINGS: return rings(w, h);
            case ECLIPSE: return eclipse(w, h);
            default: return dawn(w, h);
        }
    }

    static float clamp(float v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }

    static float smooth(float t) {
        t = clamp(t);
        return t * t * (3 - 2 * t);
    }

    /**
     * How much of a pixel lies inside an edge, {@code px} pixels away from it (inside > 0). A little
     * wider than one pixel and without corners: a plain ramp still shows steps on flat curves.
     */
    static float cover(float px) {
        return smooth(px / 1.8f + 0.5f);
    }

    /**
     * {@code a} to {@code b} by {@code t} as they look on screen. Blending light that
     * {@link #develop} rolls off afterwards lets the bright side win: the edge turns jagged.
     */
    private static float blend(float a, float b, float t) {
        if (t <= 0) return a;
        if (t >= 1) return b;
        float v = roll(a) + (roll(b) - roll(a)) * t;
        return v <= 0.6f ? v : 0.6f - 0.4f * (float) Math.log(Math.max(1e-4f, 1 - (v - 0.6f) / 0.4f));
    }

    /** The sum of light (three channels per pixel) as a picture, bright parts rolled off softly. */
    static int[] develop(float[] c, int w, int h) {
        int[] out = new int[w * h];
        int seed = 0x3C6EF35F;
        for (int i = 0, n = 0; i < out.length; i++, n += 3) {
            seed = Skies.next(seed);
            out[i] = Skies.rgb(roll(c[n]), roll(c[n + 1]), roll(c[n + 2]), Skies.noise(seed));
        }
        return out;
    }

    private static float roll(float v) {
        return v <= 0.6f ? v : 0.6f + 0.4f * (1 - Pixels.exp(-(v - 0.6f) / 0.4f));
    }

    // ---- Rings: a giant planet and its rings, lit from the left ----

    private static int[] rings(int w, int h) {
        float[] c = new float[w * h * 3];
        final float cx = 1.36f, cy = 0.50f, ball = 0.270f, tilt = 0.27f, turn = -0.30f;
        final float ca = (float) Math.cos(turn), sa = (float) Math.sin(turn), inner = 0.345f, outer = 0.755f;
        // How much light each ring sends back, from the inside out.
        final int n = 2048;
        float[] ice = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            float t = i / (float) n;
            float a = 0.30f + 0.45f * Skies.wave(t * 7f, 511) + 0.30f * (Skies.wave(t * 31f, 512) - 0.5f) + 0.20f * (Skies.wave(t * 90f, 513) - 0.5f);
            a *= smooth(t * 9f) * smooth((1 - t) * 26f);
            a *= 1 - 0.94f * smooth((t - 0.655f) * 60f) * smooth((0.735f - t) * 60f); // the wide gap
            a *= 1 - 0.55f * Pixels.exp(-(t - 0.91f) * (t - 0.91f) * 26000f);
            ice[i] = Math.max(0, a);
        }
        // Running sums: a pixel takes the mean of all the rings it covers. Towards the tips of
        // the ellipse that is many, and picking one of them made steps.
        float[] sum = new float[n + 2];
        for (int i = 0; i <= n; i++) sum[i + 1] = sum[i] + ice[i];
        float s = 1f / h;
        for (int y = 0, o = 0; y < h; y++) {
            for (int x = 0; x < w; x++, o += 3) {
                float u = x * s - cx, v = y * s - cy;
                float px = u * ca - v * sa, py = u * sa + v * ca;
                float r = 0.008f, g = 0.009f, b = 0.014f;
                float d = (float) Math.sqrt(u * u + v * v);
                float in = cover((ball - d) * h), br = 0, bg = 0, bb = 0;
                boolean behind = py < 0;
                if (in > 0) {
                    // the ball: bands along the rings' plane, light from the upper left
                    float nx = u / ball, ny = v / ball, nz = (float) Math.sqrt(Math.max(0, 1 - nx * nx - ny * ny));
                    float lit = Math.max(0, -0.80f * nx - 0.34f * ny + 0.42f * nz);
                    float band = py / ball - 0.26f * nz;
                    float k = 0.80f + 0.20f * Skies.wave(band * 6f + 20f, 521) + 0.08f * Skies.wave(band * 19f + 40f, 522);
                    lit = lit * k;
                    br = r + lit * 0.92f;
                    bg = g + lit * 0.74f;
                    bb = b + lit * 0.56f;
                    if (!behind) {
                        r += (br - r) * in;
                        g += (bg - g) * in;
                        b += (bb - b) * in;
                    }
                }
                float ry = py / tilt, rr = (float) Math.sqrt(px * px + ry * ry);
                float t = (rr - inner) / (outer - inner);
                float steep = (float) Math.sqrt(px * px + ry * ry / (tilt * tilt)) / Math.max(0.001f, rr);
                float half = 0.85f * s * steep / (outer - inner);
                if (t > -half && t < 1 + half && !(behind && in >= 1)) {
                    float a = (upTo(sum, (t + half) * n) - upTo(sum, (t - half) * n)) / (2 * half * n);
                    // The ball's shadow falls on the rings behind it, to the right.
                    float shade = 1;
                    if (px > 0) {
                        float off = Math.abs(ry + 0.42f * px) - ball * 0.98f;
                        shade = 0.05f + 0.95f * smooth(off * 16f + 0.5f);
                    }
                    float light = a * shade * (0.62f + 0.38f * smooth(0.5f - px * 0.8f));
                    float keep = 1 - Math.min(1, a * 1.25f);
                    r = r * keep + 0.98f * light;
                    g = g * keep + 0.84f * light;
                    b = b * keep + 0.70f * light;
                }
                if (behind && in > 0) { // the ball covers them once, or its edge turns dark
                    r += (br - r) * in;
                    g += (bg - g) * in;
                    b += (bb - b) * in;
                }
                c[o] = r;
                c[o + 1] = g;
                c[o + 2] = b;
            }
        }
        return develop(c, w, h);
    }

    /** The running sum {@code sum} up to {@code at}, between its entries. */
    private static float upTo(float[] sum, float at) {
        if (at <= 0) return 0;
        if (at >= sum.length - 1) return sum[sum.length - 1];
        int i = (int) at;
        return sum[i] + (sum[i + 1] - sum[i]) * (at - i);
    }

    // ---- Eclipse: the moon before the sun ----

    private static int[] eclipse(int w, int h) {
        float[] c = new float[w * h * 3];
        final float cx = 1.10f, cy = 0.87f, r0 = 0.40f, s = 1f / h;
        // Streamers by direction, so the inner loop needs no noise.
        final int n = 1440;
        float[] ray = new float[n + 1];
        for (int i = 0; i < n; i++) {
            float a = (float) (2 * Math.PI * i / n);
            float x = (float) Math.cos(a), y = (float) Math.sin(a);
            ray[i] = 0.55f + 0.45f * Scenes.sin(2 * a + 0.6f) * 0.6f
                    + 0.55f * (Skies.wave(30 + 4f * x + 9f * y, 531) - 0.5f) + 0.40f * (Skies.wave(60 + 13f * x - 7f * y, 532) - 0.5f);
        }
        ray[n] = ray[0];
        final float bx = cx - r0 * 0.42f, by = cy - r0 * 0.9075f;
        for (int y = 0, o = 0; y < h; y++) {
            for (int x = 0; x < w; x++, o += 3) {
                float u = x * s - cx, v = y * s - cy, d = (float) Math.sqrt(u * u + v * v) - r0;
                float out = cover(d * h), up = Math.max(0, d);
                float at = (float) (Math.atan2(v, u) / (2 * Math.PI) + 1) % 1 * n;
                int i = (int) at;
                float k = ray[i] + (ray[i + 1] - ray[i]) * (at - i);
                float thin = Pixels.exp(-up * 75f), near = Pixels.exp(-up * 13f) * (0.45f + 0.75f * k), far = Pixels.exp(-up * 3.4f) * k;
                float du = x * s - bx, dv = y * s - by, dd = du * du + dv * dv;
                float bead = Pixels.exp(-dd * 900f) * 1.7f + Pixels.exp(-dd * 60f) * 0.40f + Pixels.exp(-dd * 9f) * 0.12f;
                float dark = 0.05f * Pixels.exp(-Math.max(0, -d) * 26f); // earthshine along the moon's edge
                float r = 0.006f + bead * 0.35f + dark, g = 0.007f + bead * 0.315f + dark, b = 0.014f + bead * 0.28f + dark * 1.4f;
                c[o] = blend(r, r + 0.95f * thin + 0.40f * near + 0.115f * far + bead * 0.65f, out);
                c[o + 1] = blend(g, g + 0.86f * thin + 0.32f * near + 0.125f * far + bead * 0.585f, out);
                c[o + 2] = blend(b, b + 0.80f * thin + 0.33f * near + 0.205f * far + bead * 0.52f, out);
            }
        }
        return develop(c, w, h);
    }

    // ---- Dawn: the sun just over the edge of the world ----

    private static int[] dawn(int w, int h) {
        float[] c = new float[w * h * 3];
        final float cx = 0.62f, top = 0.50f, radius = 3.1f, cy = top + radius, s = 1f / h, sun = 1.18f;
        float du0 = sun - cx;
        final float sy = cy - (float) Math.sqrt(radius * radius - du0 * du0) - 0.006f;
        for (int y = 0, o = 0; y < h; y++) {
            float v = y * s, dy = v - cy;
            for (int x = 0; x < w; x++, o += 3) {
                float u = x * s, dx = u - cx, d = (float) Math.sqrt(dx * dx + dy * dy) - radius;
                float du = u - sun, dv = v - sy, q = du * du + dv * dv;
                float wide = Pixels.exp(-du * du / 0.70f), near = Pixels.exp(-du * du / 0.10f);
                float up = Math.max(0, d), down = Math.max(0, -d), out = cover(d * h);
                float glow = Pixels.exp(-q * 14f), core = Pixels.exp(-q * 900f);
                float red = Pixels.exp(-up * 30f), gold = Pixels.exp(-up * 70f), blue = Pixels.exp(-up * 8f);
                float r = 0.006f + wide * (0.75f * red + 0.35f * gold + 0.10f * blue) + 0.45f * glow + 1.6f * core;
                float g = 0.007f + wide * (0.22f * red + 0.48f * gold + 0.085f * blue) + 0.24f * glow + 1.4f * core;
                float b = 0.016f + wide * (0.14f * red + 0.20f * gold + 0.23f * blue) + 0.13f * glow + 1.1f * core;
                float in = Pixels.exp(-down * 34f), deep = Pixels.exp(-down * 4.5f);
                float gr = 0.008f + wide * (0.34f * in + 0.075f * deep) + near * 0.42f * in + 0.10f * glow;
                float gg = 0.007f + wide * (0.12f * in + 0.028f * deep) + near * 0.20f * in + 0.04f * glow;
                float gb = 0.014f + wide * (0.11f * in + 0.060f * deep) + near * 0.06f * in + 0.02f * glow;
                c[o] = blend(gr, r, out);
                c[o + 1] = blend(gg, g, out);
                c[o + 2] = blend(gb, b, out);
            }
        }
        return develop(c, w, h);
    }
}
