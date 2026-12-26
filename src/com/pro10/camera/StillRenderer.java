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

/** Applies look and blur to a full-resolution photo on its own GL context. One thread only. */
final class StillRenderer {
    static final int GUIDE = 512;
    private final Pipeline pipe;
    private final Segmenter seg;
    private EGLDisplay dpy;
    private EGLContext ctx;
    private EGLSurface surf;
    private int maxTex;
    /** set after render(): the requested person blur found nobody */
    boolean nobody;

    StillRenderer(Pipeline.Shaders s, Segmenter seg) { pipe = new Pipeline(s); this.seg = seg; }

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
    }

    int maxSize() { init(); return maxTex; }

    private byte[] small(int tex, int n) {
        Pipeline.Target t = Pipeline.target(n, n, false, false);
        pipe.copy(tex, Pipeline.ID, t);
        ByteBuffer b = ByteBuffer.allocateDirect(n * n * 4).order(ByteOrder.nativeOrder());
        GLES30.glReadPixels(0, 0, n, n, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, b);
        Pipeline.free(t);
        byte[] a = new byte[n * n * 4];
        b.position(0);
        b.get(a);
        return a;
    }

    /** in is recycled. turn = clockwise degrees needed to make the stored picture upright. */
    Bitmap render(Bitmap in, int turn, Shot s) {
        init();
        nobody = false;
        boolean swap = turn == 90 || turn == 270;
        int w = swap ? in.getHeight() : in.getWidth(), h = swap ? in.getWidth() : in.getHeight();
        int[] raw = new int[1];
        Pipeline.Target up = null, out = null;
        int mask = 0;
        try {
            GLES30.glGenTextures(1, raw, 0);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, raw[0]);
            Pipeline.params(GLES30.GL_TEXTURE_2D, false);
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, in, 0);
            in.recycle();
            up = Pipeline.target(w, h, false, true);
            pipe.copy(raw[0], Rot.turnJpeg(turn), up);
            GLES30.glDeleteTextures(1, raw, 0);
            raw[0] = 0;
            Pipeline.mipmap(up.tex);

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
                if (MaskMath.coverage(m) < MaskMath.MIN_PERSON) {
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
            if (raw[0] != 0) GLES30.glDeleteTextures(1, raw, 0);
            if (mask != 0) GLES30.glDeleteTextures(1, new int[]{mask}, 0);
            Pipeline.free(up);
            Pipeline.free(out);
        }
    }
}
