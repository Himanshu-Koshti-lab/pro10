package com.pro10.camera;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Runs the MediaPipe Selfie Segmentation network (Apache-2.0 weights) in plain Java,
 * so the app needs no native libraries and no internet. Input 256x256 RGB, output 256x256 person mask.
 */
final class Segmenter {
    static final int SIZE = 256;
    private static final int CONV = 1, DW = 2, GAP = 3, MUL = 4, ADD = 5, RESIZE = 6, TCONV = 7, ACT = 8;

    private static final class Op {
        int type, a, b, o, ci, hi, co, ho, k, s, act;
        float[] w, bias;
    }

    private final Op[] ops;
    private final float[][] buf;
    private final int threads;
    private final ExecutorService pool;

    Segmenter(InputStream in, int threads) throws IOException {
        DataInputStream d = new DataInputStream(new java.io.BufferedInputStream(in, 1 << 16));
        if (d.readInt() != 0x53454731) throw new IOException("bad model");
        buf = new float[d.readInt()][];
        for (int i = 0; i < buf.length; i++) buf[i] = new float[d.readInt()];
        ops = new Op[d.readInt()];
        for (int i = 0; i < ops.length; i++) {
            Op p = ops[i] = new Op();
            p.type = d.readInt(); p.a = d.readInt(); p.b = d.readInt(); p.o = d.readInt();
            p.ci = d.readInt(); p.hi = d.readInt(); p.co = d.readInt(); p.ho = d.readInt();
            p.k = d.readInt(); p.s = d.readInt(); p.act = d.readInt();
            if (p.type == CONV || p.type == DW || p.type == TCONV) {
                p.w = new float[d.readInt()];
                p.bias = new float[d.readInt()];
                for (int j = 0; j < p.w.length; j++) p.w[j] = half(d.readShort());
                for (int j = 0; j < p.bias.length; j++) p.bias[j] = half(d.readShort());
            }
        }
        d.close();
        this.threads = Math.max(1, threads);
        pool = this.threads == 1 ? null : Executors.newFixedThreadPool(this.threads - 1, new ThreadFactory() {
            @Override public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "seg");
                t.setDaemon(true);
                return t;
            }
        });
    }

    void close() { if (pool != null) pool.shutdown(); }

    static float half(short h) {
        int s = (h >> 15) & 1, e = (h >> 10) & 31, m = h & 1023;
        float v;
        if (e == 0) v = m * (1f / 16777216f);
        else if (e == 31) v = m == 0 ? Float.POSITIVE_INFINITY : Float.NaN;
        else v = Float.intBitsToFloat(((e + 112) << 23) | (m << 13));
        return s == 0 ? v : -v;
    }

    /** rgba: 256*256*4 bytes, top row first. out: 256*256 person probability 0..1. */
    synchronized void run(byte[] rgba, float[] out) {
        float[] in = buf[0];
        int n = SIZE * SIZE;
        for (int i = 0, j = 0; i < n; i++, j += 4) {
            in[i] = (rgba[j] & 255) * (1f / 255f);
            in[n + i] = (rgba[j + 1] & 255) * (1f / 255f);
            in[2 * n + i] = (rgba[j + 2] & 255) * (1f / 255f);
        }
        for (Op p : ops) exec(p);
        System.arraycopy(buf[ops[ops.length - 1].o], 0, out, 0, n);
    }

    private void exec(final Op p) {
        if (pool == null || p.co < 2 || p.ho < 16) { part(p, 0, p.co); return; }
        final int parts = Math.min(threads, p.co);
        final CountDownLatch latch = new CountDownLatch(parts - 1);
        for (int t = 1; t < parts; t++) {
            final int from = p.co * t / parts, to = p.co * (t + 1) / parts;
            pool.execute(new Runnable() {
                @Override public void run() {
                    try { part(p, from, to); } finally { latch.countDown(); }
                }
            });
        }
        part(p, 0, p.co / parts);
        try { latch.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    private void part(Op p, int from, int to) {
        float[] a = buf[p.a], o = buf[p.o];
        int ni = p.hi * p.hi, no = p.ho * p.ho;
        for (int c = from; c < to; c++) {
            int oo = c * no;
            switch (p.type) {
                case CONV:
                    fill(o, oo, no, p.bias[c]);
                    if (p.k == 1) point(a, ni, o, oo, p.w, c * p.ci, p.ci);
                    else for (int i = 0; i < p.ci; i++)
                        spatial(a, i * ni, p.hi, o, oo, p.ho, p.w, c * p.k * p.k * p.ci + i, p.ci, p.k, p.s);
                    break;
                case DW:
                    fill(o, oo, no, p.bias[c]);
                    spatial(a, c * ni, p.hi, o, oo, p.ho, p.w, c, p.ci, p.k, p.s);
                    break;
                case GAP: {
                    float s = 0;
                    for (int i = c * ni, e = i + ni; i < e; i++) s += a[i];
                    o[c] = s / ni;
                    break;
                }
                case MUL: scale(a, c * ni, o, oo, no, buf[p.b][c]); break;
                case ADD: add(a, c * ni, buf[p.b], c * ni, o, oo, no); break;
                case RESIZE: resize(a, c * ni, p.hi, o, oo, p.ho, p.k); break;
                case TCONV:
                    fill(o, oo, no, p.bias[0]);
                    for (int i = 0; i < p.ci; i++) {
                        float w00 = p.w[i], w01 = p.w[p.ci + i], w10 = p.w[2 * p.ci + i], w11 = p.w[3 * p.ci + i];
                        for (int y = 0; y < p.hi; y++) {
                            int s = i * ni + y * p.hi, r0 = oo + 2 * y * p.ho, r1 = r0 + p.ho;
                            for (int x = 0; x < p.hi; x++) {
                                float v = a[s + x];
                                o[r0 + 2 * x] += v * w00; o[r0 + 2 * x + 1] += v * w01;
                                o[r1 + 2 * x] += v * w10; o[r1 + 2 * x + 1] += v * w11;
                            }
                        }
                    }
                    break;
                case ACT: System.arraycopy(a, c * ni, o, oo, no); break;
            }
            if (p.act == 1) relu(o, oo, no);
            else if (p.act == 2) hswish(o, oo, no);
            else if (p.act == 3) for (int i = oo; i < oo + no; i++) o[i] = (float) (1.0 / (1.0 + Math.exp(-o[i])));
        }
    }

    // Small flat loops: the runtime turns these into SIMD.
    private static void fill(float[] o, int oo, int n, float v) { for (int i = 0; i < n; i++) o[oo + i] = v; }
    private static void scale(float[] a, int ao, float[] o, int oo, int n, float s) { for (int i = 0; i < n; i++) o[oo + i] = a[ao + i] * s; }
    private static void add(float[] a, int ao, float[] b, int bo, float[] o, int oo, int n) { for (int i = 0; i < n; i++) o[oo + i] = a[ao + i] + b[bo + i]; }
    private static void relu(float[] o, int oo, int n) { for (int i = 0; i < n; i++) o[oo + i] = Math.max(o[oo + i], 0f); }
    private static void hswish(float[] o, int oo, int n) {
        for (int i = 0; i < n; i++) { float v = o[oo + i]; o[oo + i] = v * Math.min(Math.max(v + 3f, 0f), 6f) * (1f / 6f); }
    }
    private static void axpy(float[] a, int ao, float[] o, int oo, int n, float w) { for (int i = 0; i < n; i++) o[oo + i] += a[ao + i] * w; }
    private static void axpy4(float[] a, int a0, int a1, int a2, int a3, float[] o, int oo, int n, float w0, float w1, float w2, float w3) {
        for (int i = 0; i < n; i++) o[oo + i] += a[a0 + i] * w0 + a[a1 + i] * w1 + a[a2 + i] * w2 + a[a3 + i] * w3;
    }

    private static void point(float[] a, int n, float[] o, int oo, float[] w, int wo, int ci) {
        // work in 4k blocks so inputs stay in L1/L2
        for (int b = 0; b < n; b += 4096) {
            int len = Math.min(4096, n - b), i = 0;
            for (; i + 3 < ci; i += 4)
                axpy4(a, i * n + b, (i + 1) * n + b, (i + 2) * n + b, (i + 3) * n + b, o, oo + b, len, w[wo + i], w[wo + i + 1], w[wo + i + 2], w[wo + i + 3]);
            for (; i < ci; i++) axpy(a, i * n + b, o, oo + b, len, w[wo + i]);
        }
    }

    /** One input plane, k x k filter with TensorFlow SAME padding. Weight (ky,kx) at wo + (ky*k+kx)*wstep. */
    private static void spatial(float[] a, int ao, int hi, float[] o, int oo, int ho, float[] w, int wo, int wstep, int k, int s) {
        int pad = Math.max((ho - 1) * s + k - hi, 0) / 2;
        for (int ky = 0; ky < k; ky++) for (int kx = 0; kx < k; kx++) {
            float wv = w[wo + (ky * k + kx) * wstep];
            int dx = kx - pad;
            int x0 = dx < 0 ? (-dx + s - 1) / s : 0;
            int x1 = Math.min(ho, (hi - 1 - dx) / s + 1);
            for (int y = 0; y < ho; y++) {
                int sy = y * s + ky - pad;
                if (sy < 0 || sy >= hi) continue;
                int ip = ao + sy * hi + dx, op = oo + y * ho;
                if (s == 1) axpy(a, ip + x0, o, op + x0, x1 - x0, wv);
                else for (int x = x0; x < x1; x++) o[op + x] += a[ip + x * s] * wv;
            }
        }
    }

    /** mode 0: legacy corners, 1: half-pixel centres, 2: align corners. */
    private static void resize(float[] a, int ao, int hi, float[] o, int oo, int ho, int mode) {
        float r = mode == 2 ? (hi - 1f) / (ho - 1f) : (float) hi / ho;
        for (int y = 0; y < ho; y++) {
            float fy = mode == 1 ? Math.max((y + .5f) * r - .5f, 0) : y * r;
            int y0 = Math.min((int) fy, hi - 1), y1 = Math.min(y0 + 1, hi - 1);
            float ty = fy - y0;
            for (int x = 0; x < ho; x++) {
                float fx = mode == 1 ? Math.max((x + .5f) * r - .5f, 0) : x * r;
                int x0 = Math.min((int) fx, hi - 1), x1 = Math.min(x0 + 1, hi - 1);
                float tx = fx - x0;
                float t = a[ao + y0 * hi + x0] * (1 - tx) + a[ao + y0 * hi + x1] * tx;
                float u = a[ao + y1 * hi + x0] * (1 - tx) + a[ao + y1 * hi + x1] * tx;
                o[oo + y * ho + x] = t * (1 - ty) + u * ty;
            }
        }
    }
}
