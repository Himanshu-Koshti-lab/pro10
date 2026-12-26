package com.pro10.camera;

import android.graphics.Bitmap;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES30;
import android.opengl.GLUtils;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Applies look and blur to a full-resolution photo, or to a long exposure merged from many. Own GL context, one thread only. */
final class StillRenderer {
    static final int GUIDE = 512;
    private static final int DRAW = 768, DRAW_SMALL = 576, SLOW_MS = 5000, TOON = 2000, ALIGN_W = 384, ALIGN_H = 512;
    private final Pipeline pipe;
    private final Segmenter seg;
    private final Painter painter;
    private EGLDisplay dpy;
    private EGLContext ctx;
    private EGLSurface surf;
    private int maxTex;
    /** set after render(): the requested person blur found nobody */
    boolean nobody;
    /** set after render(): why the anime picture was drawn the simple way instead of by the model, or null */
    String undrawn;
    /** short side of the model's drawing; smaller on slow phones, 0 = this phone cannot run it */
    int side = DRAW;

    // long exposure in progress
    private Pipeline.Target sum;
    private Align align;
    private int merged;
    private float margin;

    StillRenderer(Pipeline.Shaders s, Segmenter seg, Painter painter) { pipe = new Pipeline(s); this.seg = seg; this.painter = painter; }

    private void init() {
        if (ctx != null) return;
        dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] v = new int[2];
        if (!EGL14.eglInitialize(dpy, v, 0, v, 1)) throw new RuntimeException("eglInitialize");
        int[] attr = {EGL14.EGL_RENDERABLE_TYPE, 0x40, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE};
        EGLConfig[] cfg = new EGLConfig[1];
        int[] n = new int[1];
        if (!EGL14.eglChooseConfig(dpy, attr, 0, cfg, 0, 1, n, 0) || n[0] == 0) throw new RuntimeException("eglChooseConfig");
        EGLContext c = EGL14.eglCreateContext(dpy, cfg[0], EGL14.EGL_NO_CONTEXT, new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE}, 0);
        surf = EGL14.eglCreatePbufferSurface(dpy, cfg[0], new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
        if (!EGL14.eglMakeCurrent(dpy, surf, surf, c)) throw new RuntimeException("eglMakeCurrent 0x" + Integer.toHexString(EGL14.eglGetError()));
        ctx = c;
        int[] m = new int[1];
        GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, m, 0);
        maxTex = m[0];
        pipe.reset();
        painter.reset();
    }

    int maxSize() { init(); return maxTex; }

    private byte[] small(int tex, int n) { return small(tex, n, n); }

    private byte[] small(int tex, int w, int h) {
        Pipeline.Target t = Pipeline.target(w, h, false, false);
        pipe.copy(tex, Pipeline.ID, t);
        ByteBuffer b = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
        GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, b);
        Pipeline.free(t);
        byte[] a = new byte[w * h * 4];
        b.position(0);
        b.get(a);
        return a;
    }

    /** in is recycled. turn = clockwise degrees needed to make the stored picture upright. */
    Bitmap render(Bitmap in, int turn, Shot s) {
        init();
        return develop(upright(in, turn), s);
    }

    /** Adds one frame to the long exposure, lined up with the first. A frame that does not fit is left out. */
    void add(Bitmap in, int turn) {
        init();
        Pipeline.Target up = upright(in, turn);
        try {
            boolean wide = up.w > up.h;
            int w = wide ? ALIGN_H : ALIGN_W, h = wide ? ALIGN_W : ALIGN_H;
            byte[] a = small(up.tex, w, h);
            float[] luma = new float[w * h];
            for (int i = 0; i < luma.length; i++) luma[i] = ((a[i * 4] & 255) * .299f + (a[i * 4 + 1] & 255) * .587f + (a[i * 4 + 2] & 255) * .114f) / 255f;
            float[] m = Pipeline.ID;
            if (sum == null) {
                sum = Pipeline.target(up.w, up.h, true, false);
                align = new Align(w, h);
                align.reference(luma);
                merged = 0;
                margin = 0;
            } else {
                float[] move = up.w == sum.w && up.h == sum.h ? align.find(luma) : null;
                if (move == null) return;
                margin = Math.max(margin, align.margin(move));
                m = align.matrix(move);
            }
            pipe.expose(up.tex, m, sum, 1f / ++merged);
            Pipeline.check("expose");
        } finally {
            Pipeline.free(up);
        }
    }

    /** Develops the frames collected by add(). */
    Bitmap finish(Shot s) {
        if (sum == null) throw new IllegalStateException("no frames");
        Pipeline.Target up = Pipeline.target(sum.w, sum.h, false, true);
        float k = 1 - 2 * margin;                 // cut the edges that not every frame reached
        pipe.reveal(sum, new float[]{k, 0, 0, 0, 0, k, 0, 0, 0, 0, 1, 0, margin, margin, 0, 1}, up);
        Pipeline.mipmap(up.tex);
        drop();
        return develop(up, s);
    }

    /** Forgets an unfinished long exposure. */
    void drop() { Pipeline.free(sum); sum = null; align = null; }

    private Pipeline.Target upright(Bitmap in, int turn) {
        boolean swap = turn == 90 || turn == 270;
        int w = swap ? in.getHeight() : in.getWidth(), h = swap ? in.getWidth() : in.getHeight();
        int[] raw = new int[1];
        try {
            GLES30.glGenTextures(1, raw, 0);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, raw[0]);
            Pipeline.params(GLES30.GL_TEXTURE_2D, false);
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, in, 0);
            in.recycle();
            Pipeline.Target up = Pipeline.target(w, h, false, true);
            pipe.copy(raw[0], Rot.turnJpeg(turn), up);
            Pipeline.mipmap(up.tex);
            return up;
        } finally {
            GLES30.glDeleteTextures(1, raw, 0);
        }
    }

    /** The anime picture: drawn by the model, or in the preview's simple way when this phone cannot run it. */
    private int draw(Pipeline.Frame f) {
        undrawn = side == 0 ? "this phone cannot run the drawing model" : null;
        while (side > 0) {
            Pipeline.Target t = null;
            try {
                long begun = System.nanoTime();
                t = painter.paint(f.tex, f.w, f.h, side);
                if ((System.nanoTime() - begun) / 1000000 > SLOW_MS) side = Math.min(side, DRAW_SMALL);
                undrawn = null;
                float k = Math.min(1f, (float) TOON / Math.min(f.w, f.h));
                return pipe.enlarge(t, Math.round(f.w * k), Math.round(f.h * k));
            } catch (Exception e) {
                undrawn = String.valueOf(e.getMessage());
                for (int i = 0; i < 16 && GLES30.glGetError() != 0; i++) { }
                side = side > DRAW_SMALL ? DRAW_SMALL : 0;
            } finally {
                Pipeline.free(t);
            }
        }
        return pipe.toon(f, TOON, 0);
    }

    /** up is freed. */
    private Bitmap develop(Pipeline.Target up, Shot s) {
        nobody = false;
        int w = up.w, h = up.h, mask = 0;
        Pipeline.Target out = null;
        try {
            Pipeline.Frame f = new Pipeline.Frame();
            f.tex = up.tex; f.w = w; f.h = h;
            f.blur = s.blur; f.blurAmt = s.blurAmt;
            f.seed = (int) (s.time % 9973);
            float[] c = Rot.displayToUpright(s.spotX, s.spotY, s.deviceDeg);
            f.spot[0] = s.front ? 1 - c[0] : c[0];
            f.spot[1] = c[1];
            f.spot[2] = s.spotR;
            f.spot[3] = (float) w / h;

            if (f.blur == Look.BLUR_PERSON) {
                float[] m = new float[Segmenter.SIZE * Segmenter.SIZE];
                seg.run(small(up.tex, Segmenter.SIZE), m);
                if (MaskMath.coverage(m) < MaskMath.enough(s.blurAuto)) {
                    nobody = true;
                    f.blur = s.spotSet ? Look.BLUR_OBJECT : Look.BLUR_OFF;
                } else {
                    int g = GUIDE;
                    float[] luma = new float[g * g], p = new float[g * g];
                    MaskMath.prepare(m, small(up.tex, g), g, luma, p);
                    GuidedMask gm = new GuidedMask(g);
                    gm.compute(luma, p, MaskMath.radius(g), MaskMath.EPS);
                    mask = f.mask = Pipeline.uploadMask(0, Pipeline.floats(gm.ab), g);
                }
            }
            int judge = up.tex;
            if (s.look.toon) {
                f.tex = draw(f);
                if (undrawn == null) judge = f.tex;      // the model changes the light, so correct its drawing, not the photo
            }
            if (s.look.auto > 0) System.arraycopy(AutoTone.measure(small(judge, AutoTone.W, AutoTone.H)), 0, f.auto, 0, Look.COUNT);
            pipe.prepare(f);
            out = Pipeline.target(w, h, false, false);
            GLES30.glViewport(0, 0, w, h);
            pipe.grade(f, s.look, Pipeline.ID);
            Pipeline.check("grade");

            Bitmap res = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            ByteBuffer b = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
            GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, b);
            Pipeline.check("read");
            b.position(0);
            res.copyPixelsFromBuffer(b);
            return res;
        } finally {
            if (mask != 0) GLES30.glDeleteTextures(1, new int[]{mask}, 0);
            Pipeline.free(up);
            Pipeline.free(out);
        }
    }
}
