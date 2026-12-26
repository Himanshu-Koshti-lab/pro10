package com.pro10.camera;

/**
 * Turns the coarse person mask into edge-following coefficients (guided filter).
 * The shader then computes alpha = a * luma + b at full resolution, so hair and shoulders keep crisp edges.
 */
final class GuidedMask {
    final int n;
    /** interleaved a,b pairs, n*n*2 */
    final float[] ab;
    private final float[] sum, tmp, mI, mP, mIP, mII;

    GuidedMask(int n) {
        this.n = n;
        ab = new float[n * n * 2];
        sum = new float[n + 1];
        tmp = new float[n * n];
        mI = new float[n * n]; mP = new float[n * n]; mIP = new float[n * n]; mII = new float[n * n];
    }

    static float luma(int r, int g, int b) { return (r * .299f + g * .587f + b * .114f) * (1f / 255f); }

    void compute(float[] I, float[] p, int r, float eps) {
        int m = n * n;
        for (int i = 0; i < m; i++) { mI[i] = I[i]; mP[i] = p[i]; mIP[i] = I[i] * p[i]; mII[i] = I[i] * I[i]; }
        box(mI, r); box(mP, r); box(mIP, r); box(mII, r);
        for (int i = 0; i < m; i++) {
            float a = (mIP[i] - mI[i] * mP[i]) / (mII[i] - mI[i] * mI[i] + eps);
            float b = mP[i] - a * mI[i];
            mIP[i] = a; mII[i] = b;
        }
        box(mIP, r); box(mII, r);
        for (int i = 0; i < m; i++) { ab[2 * i] = mIP[i]; ab[2 * i + 1] = mII[i]; }
    }

    private void box(float[] v, int r) {
        for (int y = 0; y < n; y++) {
            int o = y * n;
            sum[0] = 0;
            for (int x = 0; x < n; x++) sum[x + 1] = sum[x] + v[o + x];
            for (int x = 0; x < n; x++) {
                int a = Math.max(0, x - r), b = Math.min(n, x + r + 1);
                tmp[x * n + y] = (sum[b] - sum[a]) / (b - a);
            }
        }
        for (int x = 0; x < n; x++) {
            int o = x * n;
            sum[0] = 0;
            for (int y = 0; y < n; y++) sum[y + 1] = sum[y] + tmp[o + y];
            for (int y = 0; y < n; y++) {
                int a = Math.max(0, y - r), b = Math.min(n, y + r + 1);
                v[y * n + x] = (sum[b] - sum[a]) / (b - a);
            }
        }
    }
}
