package com.pro10.camera;

import android.opengl.GLES30;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.HashMap;

/**
 * Redraws a photo as an anime picture with the AnimeGANv2 network. Runs on the graphics chip with ordinary
 * OpenGL ES 3.0 passes, so the app needs no native libraries and no internet. All calls need a current GL context.
 */
final class Painter {
    /** Opens assets/draw.bin. */
    interface Source { InputStream open() throws IOException; }

    private static final int UP = 1, ACT = 2, KEEP = 4, ADD = 8, NORM = 16, TANH = 32;
    private static final int ARRAY = GLES30.GL_TEXTURE_2D_ARRAY, CELL = 8;
    /** multiplications per draw call: small steps keep the preview moving and slow chips from being reset */
    private static final double STEP = 6e8;

    private static final class Layer {
        int flags, in, out, k, stride, tex, buf, tw, th;
        boolean depthwise;
        float[] scale, gamma, beta, bias;
        byte[] w;
    }

    private static final class Tensor { int tex, w, h, n; }

    private final Source source;
    private final Pipeline.Shaders shaders;
    private Layer[] net;
    private final HashMap<String, Integer> progs = new HashMap<String, Integer>();
    private final ArrayList<Tensor> live = new ArrayList<Tensor>();
    private int fbo, prog;
    private int block;                  // largest block of constants this chip takes, in bytes
    private long begun;
    private double done, total;         // multiplications
    /** a drawing that takes longer than this is given up */
    int limitMs = 15000;
    /** false = always read the weights from textures */
    boolean constants = true;

    Painter(Source source, Pipeline.Shaders shaders) { this.source = source; this.shaders = shaders; }

    /** Call after a new GL context was created. */
    void reset() {
        progs.clear();
        live.clear();
        fbo = 0;
        if (net != null) for (Layer l : net) l.tex = l.buf = 0;
    }

    private void load() throws IOException {
        if (net != null) return;
        DataInputStream d = new DataInputStream(new BufferedInputStream(source.open(), 1 << 16));
        try {
            if (d.readInt() != 0x44524157) throw new IOException("bad drawing model");
            Layer[] l = new Layer[d.readInt()];
            for (int i = 0; i < l.length; i++) {
                Layer a = l[i] = new Layer();
                a.flags = d.readInt(); a.in = d.readInt(); a.out = d.readInt(); a.k = d.readInt(); a.stride = d.readInt();
                a.depthwise = d.readInt() != 0;
                a.scale = floats(d, a.out); a.gamma = floats(d, a.out); a.beta = floats(d, a.out); a.bias = floats(d, a.out);
                a.tw = d.readInt(); a.th = d.readInt();
                a.w = new byte[a.tw * a.th * 4];
                d.readFully(a.w);
            }
            net = l;
        } finally {
            d.close();
        }
    }

    /** n values, padded to whole groups of sixteen so that any four slices can be passed on */
    private static float[] floats(DataInputStream d, int n) throws IOException {
        float[] v = new float[(n + 15) / 16 * 16];
        for (int i = 0; i < n; i++) v[i] = d.readFloat();
        return v;
    }

    private static int slices(int channels) { return (channels + 3) / 4; }

    /** Draws the mipmapped picture tex (w x h) again with "side" pixels on its short side. The caller frees the result. */
    Pipeline.Target paint(int tex, int w, int h, int side) throws IOException {
        load();
        float f = (float) side / Math.min(w, h);
        int pw = Math.max(4, Math.round(w * f / 4)) * 4, ph = Math.max(4, Math.round(h * f / 4)) * 4;
        int[] b = new int[1];
        GLES30.glGetIntegerv(GLES30.GL_MAX_UNIFORM_BLOCK_SIZE, b, 0);
        block = constants ? b[0] : 0;
        done = total = 0;
        double area = (double) pw * ph;
        for (Layer l : net) {
            if ((l.flags & UP) != 0) area *= 4;
            area /= l.stride * l.stride;
            total += area * l.k * l.k * (l.depthwise ? 1 : l.in) * l.out;
        }
        begun = System.nanoTime();
        GLES30.glGenFramebuffers(1, b, 0);
        fbo = b[0];
        GLES30.glEnable(GLES30.GL_SCISSOR_TEST);
        try {
            Tensor x = tensor(pw, ph, 1), kept = null;
            use("FEED", 1);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex);
            GLES30.glUniform1i(at("uPhoto"), 0);
            GLES30.glUniform1f(at("uLod"), (float) Math.max(0, Math.log((double) w / pw / 4) / Math.log(2)));
            GLES30.glUniform2i(at("uN"), pw, ph);
            into(x, 0, 1);
            draw(x.w, x.h, 1);
            for (Layer l : net) {
                if ((l.flags & KEEP) != 0) kept = x;
                Tensor y = convolve(l, x);
                if (x != kept) free(x);
                if ((l.flags & NORM) != 0) {
                    boolean add = (l.flags & ADD) != 0;
                    x = normalise(l, y, add ? kept : null);
                    free(y);
                    if (add) { free(kept); kept = null; }
                } else x = y;
            }
            Pipeline.Target t = Pipeline.target(pw, ph, false, true);
            use("SHOW", 1);
            array("uSrc", 0, x.tex);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, t.fbo);
            draw(pw, ph, 1);
            Pipeline.mipmap(t.tex);
            Pipeline.check("draw");
            return t;
        } finally {
            GLES30.glDisable(GLES30.GL_SCISSOR_TEST);
            while (!live.isEmpty()) free(live.get(0));
            GLES30.glDeleteFramebuffers(1, b, 0);
        }
    }

    private Tensor convolve(Layer l, Tensor x) {
        boolean up = (l.flags & UP) != 0;
        int w = up ? x.w * 2 : x.w, h = up ? x.h * 2 : x.h, n = slices(l.out);
        Tensor y = tensor(w / l.stride, h / l.stride, n);
        // weights as constants are several times faster; a texture works where the chip takes too few of them
        int cells = l.k * l.k * slices(l.in) * 4, most = l.depthwise ? 0 : Math.min(4, block / (cells * 16));
        if (most > 0) { if (l.buf == 0) l.buf = constants(l, cells); }
        else if (l.tex == 0) {
            ByteBuffer d = ByteBuffer.allocateDirect(l.w.length);
            d.put(l.w).position(0);
            l.tex = Pipeline.texture(l.tw, l.th, GLES30.GL_RGBA8_SNORM, GLES30.GL_RGBA, GLES30.GL_BYTE, false, d);
        }
        String kind = l.depthwise ? "DEPTHWISE\n#define K " + l.k + "\n#define PAD " + l.k / 2
                : "CONV\n#define K " + l.k + "\n#define PAD " + (l.stride > 1 ? 0 : l.k / 2) + "\n#define STRIDE " + l.stride
                + "\n#define INS " + slices(l.in) + (up ? "\n#define UP" : "") + ((l.flags & TANH) != 0 ? "\n#define TANH" : "") + (most > 0 ? "\n#define CONSTANTS" : "");
        for (int i = 0, outs; i < n; i += outs) {
            outs = Math.min(most > 0 ? most : 4, n - i);
            use(kind, outs);
            array("uSrc", 0, x.tex);
            if (most > 0) {
                GLES30.glUniformBlockBinding(prog, GLES30.glGetUniformBlockIndex(prog, "Weights"), 0);
                GLES30.glBindBufferRange(GLES30.GL_UNIFORM_BUFFER, 0, l.buf, i * stride(cells), outs * stride(cells));
            } else {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, l.tex);
                GLES30.glUniform1i(at("uW"), 1);
            }
            GLES30.glUniform2i(at("uN"), w, h);
            GLES30.glUniform1i(at("uFirst"), i);
            GLES30.glUniform4fv(at("uScale[0]"), outs, l.scale, i * 4);
            GLES30.glUniform4fv(at("uBias[0]"), outs, l.bias, i * 4);
            into(y, i, outs);
            double cost = (double) l.k * l.k * (l.depthwise ? 1 : slices(l.in) * 4) * outs * 4;
            draw(y.w, y.h, cost);
            done += cost * y.w * y.h;
        }
        return y;
    }

    /** bytes of constants for one output slice, rounded up so that a block may start at any of them */
    private static int stride(int cells) { return (cells * 16 + 255) / 256 * 256; }

    /** The weights of a layer as floats, one output slice after the other. */
    private static int constants(Layer l, int cells) {
        int n = slices(l.out), kk = l.k * l.k, step = stride(cells) / 4;
        ByteBuffer b = ByteBuffer.allocateDirect(n * stride(cells)).order(ByteOrder.nativeOrder());
        FloatBuffer f = b.asFloatBuffer();
        for (int o = 0; o < n; o++) for (int k = 0; k < kk; k++) for (int c = 0; c < l.tw; c++) for (int j = 0; j < 4; j++)
            f.put(o * step + (k * l.tw + c) * 4 + j, l.w[((o * kk + k) * l.tw + c) * 4 + j] / 127f * l.scale[o * 4 + j]);
        int[] id = new int[1];
        GLES30.glGenBuffers(1, id, 0);
        GLES30.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, id[0]);
        GLES30.glBufferData(GLES30.GL_UNIFORM_BUFFER, b.capacity(), b, GLES30.GL_STATIC_DRAW);
        return id[0];
    }

    /** Layer normalisation over the whole picture and all channels, then the bend and the shortcut. */
    private Tensor normalise(Layer l, Tensor x, Tensor add) {
        int gw = (x.w + CELL - 1) / CELL, gh = (x.h + CELL - 1) / CELL;
        Pipeline.Target g = Pipeline.target(gw, gh, true, false);
        FloatBuffer b = ByteBuffer.allocateDirect(gw * gh * 16).order(ByteOrder.nativeOrder()).asFloatBuffer();
        use("STATS", 1);
        array("uSrc", 0, x.tex);
        GLES30.glUniform2i(at("uN"), x.w, x.h);
        GLES30.glUniform1i(at("uSlices"), x.n);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, g.fbo);
        draw(gw, gh, 1);
        GLES30.glReadPixels(0, 0, gw, gh, GLES30.GL_RGBA, GLES30.GL_FLOAT, b);      // waits for the chip
        Pipeline.free(g);
        Pipeline.check("measure");
        double m = 0, q = 0;
        for (int j = 0, i = 0; j < gh; j++) for (int k = 0; k < gw; k++, i += 4) {
            double area = Math.min(CELL, x.w - k * CELL) * Math.min(CELL, x.h - j * CELL), r = b.get(i + 1);
            m += area * b.get(i);
            q += area * r * r;
        }
        m /= (double) x.w * x.h;
        q = q / ((double) x.w * x.h) - m * m;
        if (Double.isNaN(q) || Double.isInfinite(q)) throw new RuntimeException("the drawing went wrong");
        double ms = (System.nanoTime() - begun) / 1e6;
        if (ms > limitMs || done > total * .1 && ms * total / done > limitMs) throw new RuntimeException("the drawing would take too long");

        Tensor y = tensor(x.w, x.h, x.n);
        String kind = "NORM" + ((l.flags & ACT) != 0 ? "\n#define ACT" : "") + (add != null ? "\n#define ADD" : "");
        for (int i = 0; i < x.n; i += 4) {
            int outs = Math.min(4, x.n - i);
            use(kind, outs);
            array("uSrc", 0, x.tex);
            if (add != null) array("uKept", 1, add.tex);
            GLES30.glUniform1i(at("uFirst"), i);
            GLES30.glUniform1f(at("uMean"), (float) m);
            GLES30.glUniform1f(at("uInv"), (float) (1 / Math.sqrt(Math.max(0, q) + 1e-5)));
            GLES30.glUniform4fv(at("uGamma[0]"), outs, l.gamma, i * 4);
            GLES30.glUniform4fv(at("uBeta[0]"), outs, l.beta, i * 4);
            into(y, i, outs);
            draw(y.w, y.h, outs);
        }
        return y;
    }

    // ---------------------------------------------------------------- GL

    private void use(String kind, int outs) {
        String head = "#version 300 es\n#define OUTS " + outs + "\n#define " + kind + "\n";
        Integer p = progs.get(head);
        if (p == null) {
            p = Pipeline.link("#version 300 es\n" + shaders.load("quad.vert"), head + shaders.load("net.frag"), "net " + kind.replace("\n#define", ","));
            progs.put(head, p);
        }
        prog = p;
        GLES30.glUseProgram(prog);
    }

    private int at(String name) { return GLES30.glGetUniformLocation(prog, name); }

    private void array(String name, int unit, int tex) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit);
        GLES30.glBindTexture(ARRAY, tex);
        GLES30.glUniform1i(at(name), unit);
    }

    private Tensor tensor(int w, int h, int n) {
        Tensor t = new Tensor();
        int[] b = new int[1];
        GLES30.glGenTextures(1, b, 0);
        t.tex = b[0]; t.w = w; t.h = h; t.n = n;
        live.add(t);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(ARRAY, t.tex);
        GLES30.glTexStorage3D(ARRAY, 1, GLES30.GL_RGBA16F, w, h, n);
        Pipeline.params(ARRAY, false);
        return t;
    }

    private void free(Tensor t) {
        if (live.remove(t)) GLES30.glDeleteTextures(1, new int[]{t.tex}, 0);
    }

    private void into(Tensor t, int first, int n) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo);
        int[] on = new int[n];
        for (int i = 0; i < 4; i++) {
            int at = GLES30.GL_COLOR_ATTACHMENT0 + i;
            if (i < n) { GLES30.glFramebufferTextureLayer(GLES30.GL_FRAMEBUFFER, at, t.tex, 0, first + i); on[i] = at; }
            else GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, at, GLES30.GL_TEXTURE_2D, 0, 0);     // some drivers refuse to take off a layer
        }
        GLES30.glDrawBuffers(n, on, 0);
        if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE)
            throw new RuntimeException("this phone cannot run the drawing model");
    }

    /** Fills the bound framebuffer in strips, cost = multiplications per pixel. */
    private void draw(int w, int h, double cost) {
        GLES30.glViewport(0, 0, w, h);
        int rows = (int) Math.max(4, Math.min(h, STEP / (cost * w)));
        for (int y = 0; y < h; y += rows) {
            GLES30.glScissor(0, y, w, rows);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
            if (rows < h) GLES30.glFlush();
        }
    }
}
