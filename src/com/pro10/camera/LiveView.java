package com.pro10.camera;

import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.opengl.GLES11Ext;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.ConcurrentLinkedQueue;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** Draws the camera live with the chosen look, keeps the filter tiles moving and finds the person for the blur. */
final class LiveView implements GLSurfaceView.Renderer, SurfaceTexture.OnFrameAvailableListener {
    interface Host {
        void redraw();
        void tile(int look, Bitmap b);
        /** -1 = not looking for a person, 0 = nobody, 1 = found */
        void person(int state);
        void glFailed(String why);
    }
    interface SurfaceReady { void ready(SurfaceTexture st); }

    static final int TILE_W = 156, TILE_H = 208;
    private static final int TOON = 900, TOON_TILE = 312;
    /** share of each new frame in the ND preview: about half a second of trail */
    private static final float TRAIL = .06f;

    private final Host host;
    private final Look[] looks;
    private final Pipeline pipe;
    private final Segmenter seg;
    private final ConcurrentLinkedQueue<Runnable> tasks = new ConcurrentLinkedQueue<Runnable>();

    // written by the UI
    volatile Look look;
    volatile int blur;
    volatile boolean blurAuto;
    volatile float blurAmt = .5f, spotX = .5f, spotY = .5f, spotR = .18f;
    volatile int deviceDeg;

    // GL thread
    private SurfaceTexture st;
    private int oes, viewW, viewH, frameNo;
    private volatile boolean hasFrame;
    private boolean dead;
    private final float[] stm = new float[16];
    private int camW, camH;
    private Pipeline.Target full, tile, tiny, stat, trail;
    private boolean trailing, measured;
    private final Pipeline.Frame frame = new Pipeline.Frame();
    private int maskTex, maskDeg, nextTile;
    private float fade;                 // blur strength eases in and out as a person appears
    private ByteBuffer tileBuf, tinyBuf, statBuf;

    // segmentation worker
    private Thread worker;
    private final Object lock = new Object();
    private byte[] want;
    private int wantDeg;
    private boolean busy;
    private volatile Result done;
    private int personState = -1;

    private static final class Result { FloatBuffer ab; int deg; boolean found; }

    LiveView(Host h, Look[] looks, Pipeline.Shaders s, Segmenter seg) {
        host = h; this.looks = looks; pipe = new Pipeline(s); this.seg = seg;
        look = looks[0];
    }

    /** Creates a fresh camera surface on the GL thread. */
    void newSurface(final int w, final int h, final SurfaceReady cb) {
        tasks.add(new Runnable() {
            @Override public void run() {
                if (st != null) { st.release(); st = null; }
                if (oes != 0) GLES30.glDeleteTextures(1, new int[]{oes}, 0);
                int[] t = new int[1];
                GLES30.glGenTextures(1, t, 0);
                oes = t[0];
                GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oes);
                Pipeline.params(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, false);
                st = new SurfaceTexture(oes);
                st.setDefaultBufferSize(w, h);
                st.setOnFrameAvailableListener(LiveView.this);
                camW = Math.min(w, h);
                camH = Math.max(w, h);
                hasFrame = trailing = measured = false;
                cb.ready(st);
            }
        });
        host.redraw();
    }

    @Override public void onFrameAvailable(SurfaceTexture s) { hasFrame = true; host.redraw(); }

    @Override public void onSurfaceCreated(GL10 g, EGLConfig c) {
        pipe.reset();
        if (st != null) { st.release(); st = null; }
        oes = maskTex = 0;
        full = tile = tiny = stat = trail = null;
        hasFrame = dead = trailing = measured = false;
        done = null;
    }

    @Override public void onSurfaceChanged(GL10 g, int w, int h) { viewW = w; viewH = h; }

    @Override public void onDrawFrame(GL10 g) {
        try {
            for (Runnable r; (r = tasks.poll()) != null; ) r.run();
            if (dead) return;
            if (st == null || !hasFrame) {
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
                GLES30.glClearColor(.043f, .047f, .055f, 1);
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
                return;
            }
            st.updateTexImage();
            st.getTransformMatrix(stm);
            if (full == null || full.w != camW || full.h != camH) {
                Pipeline.free(full);
                full = Pipeline.target(camW, camH, false, true);
            }
            pipe.fromCamera(oes, stm, full);
            draw();
        } catch (RuntimeException e) {
            dead = true;
            host.glFailed(String.valueOf(e.getMessage()));
        }
    }

    /** Everything after the camera frame has landed in "full". */
    void draw() {
        Look k = look;
        if (k.exposeMs > 0) smear(); else trailing = false;
        Pipeline.mipmap(full.tex);
        frameNo++;
        int mode = blur, deg = deviceDeg;
        Pipeline.Frame f = frame;
        f.tex = full.tex; f.w = full.w; f.h = full.h;
        f.seed = frameNo % 61;
        f.blur = mode;
        f.blurAmt = blurAmt;
        if (mode == Look.BLUR_PERSON) {
            findPerson(deg);
            fade += ((personState == 1 ? 1f : 0f) - fade) * .25f;
            f.blurAmt = blurAmt * fade;
            f.mask = maskTex;
            deg = maskDeg;
            if (maskTex == 0 || fade < .04f) f.blur = Look.BLUR_OFF;
        } else {
            fade = 0;
            person(-1);
        }
        f.up = Rot.liveUvToUpright(deg);
        float[] c = Rot.displayToUpright(spotX, spotY, deg);
        f.spot[0] = c[0]; f.spot[1] = c[1]; f.spot[2] = spotR;
        f.spot[3] = deg % 180 == 0 ? (float) f.w / f.h : (float) f.h / f.w;

        if (!measured || frameNo % 8 == 0) measure(f);
        if (k.toon) f.tex = pipe.toon(f, TOON, 0);
        pipe.prepare(f);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glViewport(0, 0, viewW, viewH);
        pipe.grade(f, k, Pipeline.ID);
        f.tex = full.tex;

        if (frameNo % 3 == 0) drawTile(f);
        if (frameNo < 4) Pipeline.check("preview");
    }

    /** ND preview: moving things leave a trail, as they will in the photo. */
    private void smear() {
        if (trail == null || trail.w != full.w || trail.h != full.h) {
            Pipeline.free(trail);
            trail = Pipeline.target(full.w, full.h, true, false);
            trailing = false;
        }
        pipe.expose(full.tex, Pipeline.ID, trail, trailing ? TRAIL : 1);
        pipe.reveal(trail, Pipeline.ID, full);
        trailing = true;
    }

    private void measure(Pipeline.Frame f) {
        if (stat == null) {
            stat = Pipeline.target(AutoTone.W, AutoTone.H, false, false);
            statBuf = ByteBuffer.allocateDirect(AutoTone.W * AutoTone.H * 4).order(ByteOrder.nativeOrder());
        }
        pipe.copy(f.tex, Pipeline.ID, stat);
        statBuf.position(0);
        GLES30.glReadPixels(0, 0, AutoTone.W, AutoTone.H, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, statBuf);
        byte[] a = new byte[AutoTone.W * AutoTone.H * 4];
        statBuf.position(0);
        statBuf.get(a);
        AutoTone.ease(f.auto, AutoTone.measure(a), measured ? .35f : 1);
        measured = true;
    }

    void setTestSize(int vw, int vh, int cw, int ch) {
        viewW = vw; viewH = vh; camW = cw; camH = ch;
        full = Pipeline.target(cw, ch, false, true);
    }
    Pipeline pipe() { return pipe; }
    Pipeline.Target fullTarget() { return full; }

    private void drawTile(Pipeline.Frame f) {
        if (tile == null) {
            tile = Pipeline.target(TILE_W, TILE_H, false, false);
            tileBuf = ByteBuffer.allocateDirect(TILE_W * TILE_H * 4).order(ByteOrder.nativeOrder());
        }
        int i = nextTile;
        nextTile = (nextTile + 1) % looks.length;
        int keep = f.blur;
        f.blur = Look.BLUR_OFF;
        if (looks[i].toon) f.tex = pipe.toon(f, TOON_TILE, 1);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, tile.fbo);
        GLES30.glViewport(0, 0, TILE_W, TILE_H);
        // centre crop of the portrait frame, first row = top
        float part = (float) f.w * TILE_H / TILE_W / f.h;
        float[] m = {1, 0, 0, 0, 0, -part, 0, 0, 0, 0, 1, 0, 0, .5f + part / 2, 0, 1};
        pipe.grade(f, looks[i], m);
        f.blur = keep;
        f.tex = full.tex;
        tileBuf.position(0);
        GLES30.glReadPixels(0, 0, TILE_W, TILE_H, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, tileBuf);
        tileBuf.position(0);
        Bitmap b = Bitmap.createBitmap(TILE_W, TILE_H, Bitmap.Config.ARGB_8888);
        b.copyPixelsFromBuffer(tileBuf);
        host.tile(i, b);
    }

    private void person(int state) {
        if (state != personState) { personState = state; host.person(state); }
    }

    private void findPerson(int deg) {
        Result r = done;
        if (r != null) {
            done = null;
            maskTex = Pipeline.uploadMask(maskTex, r.ab, Segmenter.SIZE);
            maskDeg = r.deg;
            person(r.found ? 1 : 0);
        }
        synchronized (lock) { if (busy) return; }
        int n = Segmenter.SIZE;
        if (tiny == null) {
            tiny = Pipeline.target(n, n, false, false);
            tinyBuf = ByteBuffer.allocateDirect(n * n * 4).order(ByteOrder.nativeOrder());
        }
        pipe.copy(full.tex, Rot.uprightToLiveUv(deg), tiny);
        tinyBuf.position(0);
        GLES30.glReadPixels(0, 0, n, n, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, tinyBuf);
        byte[] a = new byte[n * n * 4];
        tinyBuf.position(0);
        tinyBuf.get(a);
        synchronized (lock) {
            want = a; wantDeg = deg; busy = true;
            if (worker == null) {
                worker = new Thread(new Runnable() { @Override public void run() { work(); } }, "person");
                worker.setDaemon(true);
                worker.start();
            }
            lock.notifyAll();
        }
    }

    private void work() {
        int n = Segmenter.SIZE;
        float[] m = new float[n * n], keep = new float[n * n], luma = new float[n * n], p = new float[n * n];
        GuidedMask gm = new GuidedMask(n);
        int lastDeg = -1;
        while (true) {
            byte[] a; int deg;
            synchronized (lock) {
                while (want == null) {
                    try { lock.wait(); } catch (InterruptedException e) { return; }
                }
                a = want; deg = wantDeg; want = null;
            }
            try {
                seg.run(a, m);
                // steady the outline between frames, but follow real movement at once
                boolean fresh = deg != lastDeg;
                for (int i = 0; i < m.length; i++) {
                    float d = Math.abs(m[i] - keep[i]);
                    float k = fresh ? 1 : .45f + .55f * Math.min(1, d * 1.5f);
                    keep[i] += (m[i] - keep[i]) * k;
                }
                lastDeg = deg;
                MaskMath.prepare(keep, a, n, luma, p);
                gm.compute(luma, p, MaskMath.radius(n), MaskMath.EPS);
                Result r = new Result();
                r.ab = Pipeline.floats(gm.ab);
                r.deg = deg;
                r.found = MaskMath.coverage(keep) >= MaskMath.enough(blurAuto);
                done = r;
            } finally {
                synchronized (lock) { busy = false; }
            }
        }
    }
}
