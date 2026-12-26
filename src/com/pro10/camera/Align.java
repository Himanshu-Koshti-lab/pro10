package com.pro10.camera;

/**
 * Finds how far a hand-held phone moved between two frames of a long exposure: a shift and a small turn.
 * Least squares on brightness, coarse to fine. Things that move by themselves (water, cars) count for little.
 */
final class Align {
    /** picture sizes: the first four find the movement, the last (12 x 16) only tells whether it is the same scene */
    private static final int LEVELS = 6, FIND = 4;
    private final int w, h;
    private final float[][] ref = new float[LEVELS][];

    Align(int w, int h) { this.w = w; this.h = h; }

    void reference(float[] luma) {
        ref[0] = luma;
        for (int l = 1; l < LEVELS; l++) ref[l] = half(ref[l - 1], w >> (l - 1), h >> (l - 1));
    }

    private static float[] half(float[] a, int w, int h) {
        int W = w / 2, H = h / 2;
        float[] o = new float[W * H];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            int i = y * 2 * w + x * 2;
            o[y * W + x] = (a[i] + a[i + 1] + a[i + w] + a[i + w + 1]) * .25f;
        }
        return o;
    }

    /** {shift right, shift down (pixels of w x h), turn in radians}, or null when the frame shows something else. */
    float[] find(float[] luma) {
        float[][] cur = new float[LEVELS][];
        cur[0] = luma;
        for (int l = 1; l < LEVELS; l++) cur[l] = half(cur[l - 1], w >> (l - 1), h >> (l - 1));
        double[] m = solve(cur), still = {0, 0, 0};
        // running water can look like a moving phone: only believe a move that clearly fits better than none
        boolean sane = m != null && !Double.isNaN(m[0] + m[1] + m[2]) && Math.abs(m[0]) <= w * .08 && Math.abs(m[1]) <= h * .08 && Math.abs(m[2]) <= .06;
        if (!sane || miss(cur, 1, m, .15) > .94 * miss(cur, 1, still, .15)) m = still;
        if (miss(cur, LEVELS - 1, m, 1) > .08) return null;
        return new float[]{(float) m[0], (float) m[1], (float) m[2]};
    }

    private double[] solve(float[][] cur) {
        double dx = 0, dy = 0, turn = 0;
        for (int l = FIND - 1; l >= 0; l--) {
            int W = w >> l, H = h >> l, skip = l == 0 ? 2 : 1;
            float scale = 1f / (1 << l), cx = (W - 1) / 2f, cy = (H - 1) / 2f;
            float[] a = ref[l], b = cur[l];
            double sigma = .05;
            for (int it = 0; it < (l == 0 ? 6 : 12); it++) {
                double c = Math.cos(turn), s = Math.sin(turn), sx = dx * scale, sy = dy * scale;
                double h00 = 0, h01 = 0, h02 = 0, h11 = 0, h12 = 0, h22 = 0, g0 = 0, g1 = 0, g2 = 0, err = 0;
                int n = 0;
                for (int y = 1; y < H - 1; y += skip) for (int x = 1; x < W - 1; x += skip) {
                    double rx = x - cx, ry = y - cy, px = c * rx - s * ry + cx + sx, py = s * rx + c * ry + cy + sy;
                    int ix = (int) Math.floor(px), iy = (int) Math.floor(py);
                    if (ix < 0 || iy < 0 || ix >= W - 1 || iy >= H - 1) continue;
                    float fx = (float) (px - ix), fy = (float) (py - iy);
                    int j = iy * W + ix, i = y * W + x;
                    float v = (b[j] * (1 - fx) + b[j + 1] * fx) * (1 - fy) + (b[j + W] * (1 - fx) + b[j + W + 1] * fx) * fy;
                    float e = v - a[i], tx = (a[i + 1] - a[i - 1]) * .5f, ty = (a[i + W] - a[i - W]) * .5f;
                    double r = e / sigma, k = 1 / (1 + r * r);
                    double tt = ty * rx - tx * ry;
                    h00 += k * tx * tx; h01 += k * tx * ty; h02 += k * tx * tt; h11 += k * ty * ty; h12 += k * ty * tt; h22 += k * tt * tt;
                    g0 += k * tx * e; g1 += k * ty * e; g2 += k * tt * e;
                    err += Math.abs(e);
                    n++;
                }
                if (n < W * H / (skip * skip) / 3) return null;
                sigma = Math.max(.012, 1.2 * err / n);
                double[] d = solve(h00 + 1e-6, h01, h02, h11 + 1e-6, h12, h22 + 1e-3, g0, g1, g2);
                if (d == null) return null;
                dx -= d[0] / scale; dy -= d[1] / scale; turn -= d[2];
                if (Math.abs(d[0]) + Math.abs(d[1]) < .004 && Math.abs(d[2]) * W < .004) break;
            }
        }
        return new double[]{dx, dy, turn};
    }

    /** Average difference to the first frame at one level, for a given move. Moving things count, but not without limit. */
    private double miss(float[][] cur, int l, double[] m, double limit) {
        int W = w >> l, H = h >> l, n = 0;
        double scale = 1.0 / (1 << l), c = Math.cos(m[2]), s = Math.sin(m[2]), cx = (W - 1) / 2.0, cy = (H - 1) / 2.0, sum = 0;
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            double px = c * (x - cx) - s * (y - cy) + cx + m[0] * scale, py = s * (x - cx) + c * (y - cy) + cy + m[1] * scale;
            int ix = (int) Math.floor(px), iy = (int) Math.floor(py);
            if (ix < 0 || iy < 0 || ix >= W - 1 || iy >= H - 1) continue;
            double fx = px - ix, fy = py - iy;
            int j = iy * W + ix;
            double v = (cur[l][j] * (1 - fx) + cur[l][j + 1] * fx) * (1 - fy) + (cur[l][j + W] * (1 - fx) + cur[l][j + W + 1] * fx) * fy;
            sum += Math.min(limit, Math.abs(v - ref[l][y * W + x]));
            n++;
        }
        return n == 0 ? 1 : sum / n;
    }

    /** Symmetric 3 x 3 system. */
    private static double[] solve(double a, double b, double c, double d, double e, double f, double x, double y, double z) {
        double A = d * f - e * e, B = c * e - b * f, C = b * e - c * d, det = a * A + b * B + c * C;
        if (Math.abs(det) < 1e-18) return null;
        double D = a * f - c * c, E = b * c - a * e, F = a * d - b * b;
        return new double[]{(A * x + B * y + C * z) / det, (B * x + D * y + E * z) / det, (C * x + E * y + F * z) / det};
    }

    /** Texture matrix that draws a moved frame on top of the first one. */
    float[] matrix(float[] m) {
        float c = (float) Math.cos(m[2]), s = (float) Math.sin(m[2]), tall = (float) h / w;
        return new float[]{c, s / tall, 0, 0, -s * tall, c, 0, 0, 0, 0, 1, 0,
                .5f - .5f * c + .5f * s * tall + m[0] / w, .5f - .5f * s / tall - .5f * c + m[1] / h, 0, 1};
    }

    /** Share of the picture that is missing at the edges after the move. */
    float margin(float[] m) {
        float t = Math.abs(m[2]) * .5f;
        return Math.max(Math.abs(m[0]) / w + t * h / w, Math.abs(m[1]) / h + t * w / h);
    }
}
