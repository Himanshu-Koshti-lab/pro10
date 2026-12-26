package com.pro10.camera;

/** Measures a small copy of the picture and works out the corrections an editor would make: exposure, levels, contrast, colour cast. */
final class AutoTone {
    static final int W = 48, H = 64;

    private AutoTone() {}

    private static float clamp(double v, double lo, double hi) { return (float) Math.max(lo, Math.min(hi, v)); }

    /** rgba = W x H pixels. Returns what to add to Look.p. */
    static float[] measure(byte[] rgba) {
        int n = rgba.length / 4;
        int[] hist = new int[256];
        double sat = 0, nr = 0, ng = 0, nb = 0, nw = 0;
        for (int i = 0; i < n; i++) {
            float r = (rgba[i * 4] & 255) / 255f, g = (rgba[i * 4 + 1] & 255) / 255f, b = (rgba[i * 4 + 2] & 255) / 255f;
            float l = .299f * r + .587f * g + .114f * b, mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b));
            float s = mx < .02f ? 0 : (mx - mn) / mx;
            hist[Math.min(255, Math.round(l * 255))]++;
            sat += s;
            // only greyish, well lit pixels say anything about the colour of the light
            double w = Math.max(0, 1 - s / .32) * Math.max(0, 1 - Math.abs(l - .58) / .40);
            nr += w * Math.pow(r, 2.2); ng += w * Math.pow(g, 2.2); nb += w * Math.pow(b, 2.2); nw += w;
        }
        sat /= n;
        float lo = at(hist, n, .005), q1 = at(hist, n, .25), mid = at(hist, n, .5), q3 = at(hist, n, .75), hi = at(hist, n, .995);
        float[] a = new float[Look.COUNT];

        // brightness: half way towards a normal middle, never pushing the lights over the edge. Night stays night.
        double ev = 2.2 * Math.log(.47 / Math.max(mid, .06)) / Math.log(2) * .37;
        double room = 2.2 * Math.log(1.04 / Math.max(hi, .2)) / Math.log(2);
        ev = clamp(ev, -.6, Math.min(1.1, Math.max(.12, room)));
        a[Look.EV] = (float) ev;
        double gain = Math.pow(2, ev / 2.2);

        // levels: use the whole range from black to white
        a[Look.BLACK] = clamp((lo * gain - .012) * .75, 0, .10);
        a[Look.WHITE] = clamp(hi * gain + .015, .78, 1) - 1;

        // open the shadows and hold the lights where there is a lot of either
        a[Look.SHADE] = clamp((.34 - q1 * gain) * 1.7, 0, .55);
        a[Look.HILITE] = -clamp((q3 * gain - .66) * 1.5, .06, .45);
        a[Look.CONTRAST] = clamp(.38 - (q3 - q1) * gain * 1.05, .02, .24);
        a[Look.VIB] = clamp((.42 - sat) * .8, .04, .28);

        // colour cast: two thirds of the way back to neutral grey
        double sure = clamp(nw / n / .10, 0, 1);
        if (nw > 0) {
            double q = nr / Math.max(nb, 1e-6);
            double temp = clamp((1 - q) / (.26 + .22 * q), -.60, .60) * .66;
            double r = nr * (1 + .22 * temp), b = nb * (1 - .26 * temp);
            double tint = clamp((1 - (r + b) / 2 / Math.max(ng, 1e-6)) / .10, -1, 1) * .66;
            a[Look.TEMP] = (float) (temp * sure);
            a[Look.TINT] = (float) (tint * sure);
        }
        return a;
    }

    private static float at(int[] hist, int n, double share) {
        int sum = 0, want = (int) Math.round(n * share);
        for (int i = 0; i < 256; i++) { sum += hist[i]; if (sum > want) return i / 255f; }
        return 1;
    }

    /** Moves the live corrections gently, so the preview never jumps. */
    static void ease(float[] now, float[] next, float k) { for (int i = 0; i < now.length; i++) now[i] += (next[i] - now[i]) * k; }
}
