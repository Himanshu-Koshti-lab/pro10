package com.pro10.camera;

/** Shared helpers between the live preview and the saved photo so both cut the background the same way. */
final class MaskMath {
    static final float EPS = .0009f;
    /** less of the frame than this counts as "nobody there" */
    static final float MIN_PERSON = .012f;
    /** when the filter chose the blur by itself, only a person the photo is about counts: not a walker in a landscape */
    static final float MIN_PORTRAIT = .10f;
    static float enough(boolean auto) { return auto ? MIN_PORTRAIT : MIN_PERSON; }
    static int radius(int n) { return Math.max(3, n / 48); }

    /** fraction of the frame that is a person */
    static float coverage(float[] m) {
        int c = 0;
        for (float v : m) if (v > .6f) c++;
        return (float) c / m.length;
    }

    /** guide image (n x n RGBA) -> luma, and the 256 mask resampled to n x n */
    static void prepare(float[] mask, byte[] rgba, int n, float[] luma, float[] p) {
        int s = Segmenter.SIZE;
        for (int y = 0, i = 0; y < n; y++) {
            float fy = Math.max(0, Math.min(s - 1.001f, (y + .5f) * s / n - .5f));
            int y0 = (int) fy; float ty = fy - y0;
            for (int x = 0; x < n; x++, i++) {
                luma[i] = GuidedMask.luma(rgba[4 * i] & 255, rgba[4 * i + 1] & 255, rgba[4 * i + 2] & 255);
                float fx = Math.max(0, Math.min(s - 1.001f, (x + .5f) * s / n - .5f));
                int x0 = (int) fx; float tx = fx - x0;
                int k = y0 * s + x0;
                p[i] = (mask[k] * (1 - tx) + mask[k + 1] * tx) * (1 - ty) + (mask[k + s] * (1 - tx) + mask[k + s + 1] * tx) * ty;
            }
        }
    }
}
