package com.pro10.camera;

import android.opengl.GLES11Ext;
import android.opengl.GLES30;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.HashMap;

/** The shader passes shared by the live preview and the saved photo. All calls need a current GL context. */
final class Pipeline {
    /** Reads a text file from assets/gl. */
    interface Shaders { String load(String name); }

    static final class Target {
        int tex, fbo, w, h;
    }

    /** Everything that describes one frame apart from the look. */
    static final class Frame {
        int tex, w, h;                 // mipmapped source
        float[] up = {1, 0, 0, 0, 1, 0, 0, 0, 1};
        int blur;                      // Look.BLUR_*
        float blurAmt;
        final float[] spot = {.5f, .5f, .18f, .75f};
        int mask;                      // guided filter coefficients, 0 = none
        int seed;
        final float[] auto = new float[Look.COUNT];   // what AutoTone added, used by looks that ask for it
    }

    /** Buffers of the anime drawing for one size. */
    private static final class Toon { Target flow1, flow2, paint, ink; }

    static final float[] ID = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    static final float[] FLIP_Y = {1, 0, 0, 0, 0, -1, 0, 0, 0, 0, 1, 0, 0, 1, 0, 1};

    private static final class Prog {
        int id;
        final HashMap<String, Integer> loc = new HashMap<String, Integer>();
        int at(String n) {
            Integer i = loc.get(n);
            if (i == null) { i = GLES30.glGetUniformLocation(id, n); loc.put(n, i); }
            return i;
        }
    }

    private final Shaders shaders;
    private final HashMap<String, Prog> progs = new HashMap<String, Prog>();
    private Target soft1, soft2, pre, bok, fill;
    private Toon[] toons = new Toon[2];
    private final float[] params = new float[Look.COUNT];
    private int emptyMask, forW, forH;

    Pipeline(Shaders s) { shaders = s; }

    /** Call after a new GL context was created: every old id is gone. */
    void reset() {
        progs.clear();
        soft1 = soft2 = pre = bok = fill = null;
        toons = new Toon[2];
        emptyMask = forW = forH = 0;
        GLES30.glDisable(GLES30.GL_BLEND);
        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        GLES30.glDisable(GLES30.GL_DITHER);
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1);
        GLES30.glPixelStorei(GLES30.GL_PACK_ALIGNMENT, 1);
    }

    private static int shader(int type, String src, String name) {
        int s = GLES30.glCreateShader(type);
        GLES30.glShaderSource(s, src);
        GLES30.glCompileShader(s);
        int[] ok = new int[1];
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException(name + ": " + GLES30.glGetShaderInfoLog(s));
        return s;
    }

    static int link(String vert, String frag, String name) {
        int v = shader(GLES30.GL_VERTEX_SHADER, vert, "quad"), f = shader(GLES30.GL_FRAGMENT_SHADER, frag, name), id = GLES30.glCreateProgram();
        GLES30.glAttachShader(id, v);
        GLES30.glAttachShader(id, f);
        GLES30.glLinkProgram(id);
        int[] ok = new int[1];
        GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException(name + ": " + GLES30.glGetProgramInfoLog(id));
        GLES30.glDeleteShader(v);
        GLES30.glDeleteShader(f);
        return id;
    }

    private Prog use(String name) {
        Prog p = progs.get(name);
        if (p == null) {
            p = new Prog();
            boolean oes = name.equals("oes");
            String head = "#version 300 es\n" + (oes ? "#extension GL_OES_EGL_image_external_essl3 : require\n" : "");
            String body = oes
                    ? "precision highp float;\nin vec2 vUv;\nout vec4 frag;\nuniform samplerExternalOES uSrc;\nvoid main(){ frag = vec4(texture(uSrc, vUv).rgb, 1.); }\n"
                    : shaders.load("common.glsl") + shaders.load(name + ".frag");
            p.id = link("#version 300 es\n" + shaders.load("quad.vert"), head + body, name);
            progs.put(name, p);
        }
        GLES30.glUseProgram(p.id);
        return p;
    }

    static int texture(int w, int h, int internal, int format, int type, boolean mips, java.nio.Buffer data) {
        int[] t = new int[1];
        GLES30.glGenTextures(1, t, 0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t[0]);
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, internal, w, h, 0, format, type, data);
        if (mips) GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D);
        params(GLES30.GL_TEXTURE_2D, mips);
        return t[0];
    }

    static void params(int target, boolean mips) {
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MIN_FILTER, mips ? GLES30.GL_LINEAR_MIPMAP_LINEAR : GLES30.GL_LINEAR);
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
    }

    static Target target(int w, int h, boolean half, boolean mips) {
        Target t = new Target();
        t.w = w; t.h = h;
        t.tex = half ? texture(w, h, GLES30.GL_RGBA16F, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, mips, null)
                : texture(w, h, GLES30.GL_RGBA8, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, mips, null);
        int[] f = new int[1];
        GLES30.glGenFramebuffers(1, f, 0);
        t.fbo = f[0];
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, t.fbo);
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, t.tex, 0);
        int st = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER);
        if (st != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            free(t);
            if (half) return target(w, h, false, mips);
            throw new RuntimeException("framebuffer " + w + "x" + h + " 0x" + Integer.toHexString(st));
        }
        return t;
    }

    static void free(Target t) {
        if (t == null) return;
        GLES30.glDeleteFramebuffers(1, new int[]{t.fbo}, 0);
        GLES30.glDeleteTextures(1, new int[]{t.tex}, 0);
    }

    /** Uploads the guided-filter coefficients; returns the texture (new when old == 0). */
    static int uploadMask(int old, FloatBuffer ab, int n) {
        if (old == 0) return texture(n, n, GLES30.GL_RG16F, GLES30.GL_RG, GLES30.GL_FLOAT, false, ab);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, old);
        GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, n, n, GLES30.GL_RG, GLES30.GL_FLOAT, ab);
        return old;
    }

    static FloatBuffer floats(float[] v) {
        FloatBuffer b = ByteBuffer.allocateDirect(v.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        b.put(v);
        b.position(0);
        return b;
    }

    static void mipmap(int tex) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex);
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D);
    }

    private static void into(Target t) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, t.fbo);
        GLES30.glViewport(0, 0, t.w, t.h);
    }

    private static void bind(Prog p, String name, int unit, int tex) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex);
        GLES30.glUniform1i(p.at(name), unit);
    }

    private static void quad(Prog p, float[] tex) {
        GLES30.glUniformMatrix4fv(p.at("uTex"), 1, false, tex, 0);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
    }

    private void common(Prog p, Frame f) {
        if (emptyMask == 0) emptyMask = uploadMask(0, floats(new float[]{0, 1}), 1);
        GLES30.glUniformMatrix3fv(p.at("uUp"), 1, false, f.up, 0);
        GLES30.glUniform2f(p.at("uSize"), f.w, f.h);
        GLES30.glUniform1i(p.at("uBlurMode"), f.blur);
        GLES30.glUniform1f(p.at("uBlurAmt"), f.blurAmt);
        GLES30.glUniform4f(p.at("uSpot"), f.spot[0], f.spot[1], f.spot[2], f.spot[3]);
        bind(p, "uMask", 3, f.mask != 0 ? f.mask : emptyMask);
    }

    /** Camera texture -> upright RGB target. */
    void fromCamera(int oesTex, float[] matrix, Target dst) {
        Prog p = use("oes");
        into(dst);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex);
        GLES30.glUniform1i(p.at("uSrc"), 0);
        quad(p, matrix);
    }

    void copy(int tex, float[] matrix, Target dst) {
        Prog p = use("copy");
        into(dst);
        bind(p, "uSrc", 0, tex);
        quad(p, matrix);
    }

    // ---------------------------------------------------------------- long exposure

    /** Adds a frame to a long exposure. weight = share of the new frame in the result, 1 starts over. */
    void expose(int tex, float[] matrix, Target sum, float weight) {
        Prog p = use("lin");
        into(sum);
        bind(p, "uSrc", 0, tex);
        if (weight < 1) {
            GLES30.glEnable(GLES30.GL_BLEND);
            GLES30.glBlendColor(0, 0, 0, weight);
            GLES30.glBlendFunc(GLES30.GL_CONSTANT_ALPHA, GLES30.GL_ONE_MINUS_CONSTANT_ALPHA);
        }
        quad(p, matrix);
        GLES30.glDisable(GLES30.GL_BLEND);
    }

    /** Turns the collected light back into an ordinary picture. */
    void reveal(Target sum, float[] matrix, Target dst) {
        Prog p = use("perc");
        into(dst);
        bind(p, "uSrc", 0, sum.tex);
        quad(p, matrix);
    }

    // ---------------------------------------------------------------- anime

    /** Redraws the frame as a cartoon, "side" pixels on its short side. Slot 0 = picture, 1 = tile. Returns a mipmapped texture. */
    int toon(Frame f, int side, int slot) {
        float s = Math.min(1f, (float) side / Math.min(f.w, f.h));
        int w = Math.round(f.w * s), h = Math.round(f.h * s);
        Toon t = buffers(w, h, slot);
        float step = Math.min(w, h) / 900f, x = step / w, y = step / h;
        flow(f.tex, t, x, y);
        paint(f.tex, t, t.paint, x, y, 5f, Math.min(f.w, f.h) / 900f);
        mipmap(t.paint.tex);
        paint(t.paint.tex, t, t.ink, x, y, 3f, step);
        flow(t.ink.tex, t, x, y);
        // the last pass reads the painted copy and draws the lines over it
        copy(t.ink.tex, ID, t.paint);
        Prog p = use("ink");
        into(t.ink);
        bind(p, "uSrc", 0, t.paint.tex);
        mipmap(t.paint.tex);
        bind(p, "uTensor", 1, t.flow1.tex);
        GLES30.glUniform2f(p.at("uStep"), x, y);
        GLES30.glUniform1f(p.at("uLod"), (float) Math.max(1.5, Math.log(step * 2.8) / Math.log(2)));
        quad(p, ID);
        mipmap(t.ink.tex);
        return t.ink.tex;
    }

    private Toon buffers(int w, int h, int slot) {
        Toon t = toons[slot];
        if (t == null || t.ink.w != w || t.ink.h != h) {
            if (t != null) { free(t.flow1); free(t.flow2); free(t.paint); free(t.ink); }
            t = toons[slot] = new Toon();
            t.flow1 = target(w / 2, h / 2, true, false);
            t.flow2 = target(w / 2, h / 2, true, false);
            t.paint = target(w, h, false, true);
            t.ink = target(w, h, false, true);
        }
        return t;
    }

    /** Enlarges a finished drawing to w x h and sharpens its lines. Returns a mipmapped texture. */
    int enlarge(Target small, int w, int h) {
        Toon t = buffers(w, h, 0);
        Prog p = use("enlarge");
        into(t.paint);
        bind(p, "uSrc", 0, small.tex);
        quad(p, ID);
        float x = 1f / small.w, y = 1f / small.h;
        for (int i = 0; i < 2; i++) {
            Target from = i == 0 ? t.paint : t.ink, to = i == 0 ? t.ink : t.paint;
            mipmap(from.tex);
            flow(from.tex, t, x * .7f, y * .7f);
            p = use("crisp");
            into(to);
            bind(p, "uSrc", 0, from.tex);
            bind(p, "uTensor", 1, t.flow1.tex);
            GLES30.glUniform2f(p.at("uStep"), x, y);
            quad(p, ID);
        }
        mipmap(t.paint.tex);
        return t.paint.tex;
    }

    private void flow(int tex, Toon t, float x, float y) {
        Prog p = use("tensor");
        into(t.flow1);
        bind(p, "uSrc", 0, tex);
        GLES30.glUniform2f(p.at("uStep"), x, y);
        quad(p, ID);
        p = use("gauss");
        into(t.flow2);
        bind(p, "uSrc", 0, t.flow1.tex);
        GLES30.glUniform2f(p.at("uDir"), x, 0);
        quad(p, ID);
        into(t.flow1);
        bind(p, "uSrc", 0, t.flow2.tex);
        GLES30.glUniform2f(p.at("uDir"), 0, y);
        quad(p, ID);
    }

    private void paint(int tex, Toon t, Target dst, float x, float y, float radius, float texelsPerStep) {
        Prog p = use("paint");
        into(dst);
        bind(p, "uSrc", 0, tex);
        bind(p, "uTensor", 1, t.flow1.tex);
        GLES30.glUniform2f(p.at("uStep"), x, y);
        GLES30.glUniform1f(p.at("uRadius"), radius);
        GLES30.glUniform1f(p.at("uLod"), (float) Math.max(0, Math.log(radius * .25f * texelsPerStep) / Math.log(2)));
        quad(p, ID);
    }

    // ---------------------------------------------------------------- blur and colour

    private void ensure(int w, int h) {
        if (forW == w && forH == h) return;
        free(soft1); free(soft2); free(pre); free(bok); free(fill);
        pre = bok = fill = null;
        float s = 480f / Math.min(w, h);
        int sw = Math.round(w * s), sh = Math.round(h * s);
        soft1 = target(sw, sh, false, false);
        soft2 = target(sw, sh, false, false);
        forW = w; forH = h;
    }

    /** Passes that depend on the picture but not on the look. */
    void prepare(Frame f) {
        ensure(f.w, f.h);
        Prog p = use("soft");
        into(soft1);
        bind(p, "uSrc", 0, f.tex);
        GLES30.glUniform1f(p.at("uLod"), (float) Math.max(0, Math.log(Math.min(f.w, f.h) / 480.0) / Math.log(2)));
        quad(p, ID);
        p = use("gauss");
        for (int i = 1; i <= 3; i++) {
            float r = i * 1.4f;
            into(soft2);
            bind(p, "uSrc", 0, soft1.tex);
            GLES30.glUniform2f(p.at("uDir"), r / soft1.w, 0);
            quad(p, ID);
            into(soft1);
            bind(p, "uSrc", 0, soft2.tex);
            GLES30.glUniform2f(p.at("uDir"), 0, r / soft1.h);
            quad(p, ID);
        }
        if (f.blur != Look.BLUR_OFF) blurBackground(f);
    }

    private void blurBackground(Frame f) {
        if (pre == null) {
            int bw = f.w / 2, bh = f.h / 2;
            pre = target(bw, bh, true, true);
            bok = target(bw, bh, true, false);
            fill = target(bw, bh, false, false);
        }
        Prog p = use("pre");
        common(p, f);
        into(pre);
        bind(p, "uSrc", 0, f.tex);
        quad(p, ID);
        mipmap(pre.tex);

        p = use("bokeh");
        common(p, f);
        into(bok);
        bind(p, "uSrc", 0, pre.tex);
        bind(p, "uFull", 1, f.tex);
        GLES30.glUniform2f(p.at("uBSize"), pre.w, pre.h);
        quad(p, ID);

        p = use("fill");
        common(p, f);
        into(fill);
        bind(p, "uSrc", 0, bok.tex);
        GLES30.glUniform2f(p.at("uBSize"), pre.w, pre.h);
        quad(p, ID);
    }

    /** Applies the look; draws into the currently bound framebuffer and viewport. */
    void grade(Frame f, Look k, float[] matrix) {
        Prog p = use("grade");
        common(p, f);
        bind(p, "uSrc", 0, f.tex);
        bind(p, "uSoft", 1, soft1.tex);
        bind(p, "uBokeh", 2, f.blur != Look.BLUR_OFF && fill != null ? fill.tex : soft1.tex);
        for (int i = 0; i < Look.COUNT; i++) params[i] = k.p[i] + k.auto * f.auto[i];
        GLES30.glUniform1fv(p.at("uP[0]"), Look.COUNT, params, 0);
        GLES30.glUniform3fv(p.at("uBand[0]"), 8, k.band, 0);
        GLES30.glUniform3fv(p.at("uShadow"), 1, k.shadow, 0);
        GLES30.glUniform3fv(p.at("uHigh"), 1, k.high, 0);
        GLES30.glUniform3fv(p.at("uGlow"), 1, k.glow, 0);
        GLES30.glUniform1f(p.at("uSeed"), f.seed);
        quad(p, matrix);
    }

    static void check(String where) {
        int e = GLES30.glGetError();
        if (e != 0) throw new RuntimeException(where + ": GL error 0x" + Integer.toHexString(e));
    }
}
