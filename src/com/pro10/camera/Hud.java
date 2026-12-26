package com.pro10.camera;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import java.util.ArrayList;
import java.util.List;

/** State, layout and drawing of the controls. No Android views in here, so it can be drawn anywhere. */
final class Hud {
    static final int NONE = 0, FINDER = 1, TILE = 100, LENS = 200, TOP = 300, BLURSEG = 400, SLIDER = 500, SHUTTER = 501, FLIP = 502, THUMB = 503, PANEL = 504, MESSAGE = 505;
    static final int BG = 0xFF0B0C0E, TEXT = 0xFFF4F1EA, DIM = 0xFFA3A5AC, SURFACE = 0xFF1B1D21, OK = 0xFF8BF0A4, BAD = 0xFFFF7466;
    static final String[] BLUR_NAMES = {"Auto", "Off", "Person", "Object"};
    static final int TILES = 5;

    // ---- state
    Look[] looks;
    int look, flash, timer, blurChoice;      // blurChoice: 0 auto, 1 off, 2 person, 3 object
    int blurNow;                             // Look.BLUR_* in effect
    float blurAmt = .5f;
    boolean tapShoots = true, panel, front;
    String[] lensText = {};
    int lens;
    float zoomLabel = 1;
    boolean zoomExact = true;
    Bitmap[] tiles = new Bitmap[TILES];
    Bitmap thumb, drawn;                     // drawn: the finished anime picture, shown over the finder for a moment
    float drawnA;
    int drawnDeg;                            // how the phone was held, clockwise
    int pending;
    String info = "", message, messageButton, toast;
    float toastA, bannerA, blink, press, spin, iconDeg;
    float expose;                            // long exposure done so far, 0..1
    float focusX, focusY, focusA, focusT;
    int focusState = 3, countdown, pressedTile = -1;
    float evShow, ev;
    boolean spotShown;
    float spotX, spotY;

    // ---- layout
    int w, h;
    float d = 1;
    final RectF finder = new RectF(), slider = new RectF(), panelBox = new RectF(), shutter = new RectF(), flip = new RectF(), thumbBox = new RectF(), msgBtn = new RectF();
    final RectF[] tile = new RectF[TILES], top = new RectF[4], seg = new RectF[4];
    RectF[] lensBox = {};

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), t = new Paint(Paint.ANTI_ALIAS_FLAG), bmp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    private final Rect src = new Rect();
    private final Typeface bold = Typeface.create("sans-serif-medium", Typeface.NORMAL), plain = Typeface.create("sans-serif", Typeface.NORMAL);

    Hud() {
        for (int i = 0; i < TILES; i++) tile[i] = new RectF();
        for (int i = 0; i < 4; i++) { top[i] = new RectF(); seg[i] = new RectF(); }
    }

    private float dp(float v) { return v * d; }

    void layout(int w, int h, float density, int insetTop, int insetBottom) {
        this.w = w; this.h = h; d = density;
        float y = Math.max(insetTop, dp(24)) + dp(2);
        for (int i = 0; i < 4; i++) top[i].set(w * i / 4f, y, w * (i + 1) / 4f, y + dp(48));
        y += dp(50);
        float bottom = h - Math.max(dp(10), Math.min(insetBottom, dp(24)));
        float fh = w * 4f / 3;
        // everything under the picture needs about 182 dp; on squat screens the picture gives way
        float need = dp(182);
        if (y + fh + need > bottom) fh = Math.max(dp(200), bottom - need - y);
        float fw = Math.min(w, fh * 3 / 4);
        finder.set((w - fw) / 2, y, (w + fw) / 2, y + fh);
        float rowH = dp(82), gap = dp(6), side = dp(8);
        float ty = finder.bottom + dp(8), th = Math.min(dp(96), bottom - rowH - ty - dp(4)), tw = (w - 2 * side - (TILES - 1) * gap) / TILES;
        for (int i = 0; i < TILES; i++) {
            float x = side + i * (tw + gap);
            tile[i].set(x, ty, x + tw, ty + th);
        }
        float cy = (tile[0].bottom + dp(4) + bottom) / 2, sr = dp(36);
        shutter.set(w / 2f - sr, cy - sr, w / 2f + sr, cy + sr);
        float b = dp(24), fx = w * .84f, tx = w * .16f;
        flip.set(fx - b, cy - b, fx + b, cy + b);
        thumbBox.set(tx - b, cy - b, tx + b, cy + b);
        lensRow();
        float pb = finder.bottom - dp(62);
        panelBox.set(finder.left + dp(12), pb - dp(104), finder.right - dp(12), pb);
        float sw = (panelBox.width() - dp(24)) / 4;
        for (int i = 0; i < 4; i++) seg[i].set(panelBox.left + dp(12) + sw * i, panelBox.top + dp(10), panelBox.left + dp(12) + sw * (i + 1), panelBox.top + dp(50));
        slider.set(panelBox.left + dp(28), panelBox.top + dp(58), panelBox.right - dp(64), panelBox.bottom - dp(6));
        msgBtn.set(w / 2f - dp(90), finder.centerY() + dp(30), w / 2f + dp(90), finder.centerY() + dp(78));
    }

    void lensRow() {
        int n = lensText.length;
        lensBox = new RectF[n];
        float s = Math.min(dp(48), (finder.width() - dp(24)) / Math.max(1, n)), x = finder.centerX() - s * n / 2, y = finder.bottom - dp(56);
        for (int i = 0; i < n; i++) lensBox[i] = new RectF(x + s * i, y, x + s * (i + 1), y + dp(48));
    }

    int hit(float x, float y) {
        if (message != null) return messageButton != null && msgBtn.contains(x, y) ? MESSAGE : finder.contains(x, y) ? NONE : hitBars(x, y);
        if (panel && panelBox.contains(x, y)) {
            for (int i = 0; i < 4; i++) if (seg[i].contains(x, y)) return BLURSEG + i;
            return y > slider.top - dp(4) ? SLIDER : PANEL;
        }
        for (int i = 0; i < lensBox.length; i++) if (lensBox.length > 1 && lensBox[i].contains(x, y)) return LENS + i;
        return finder.contains(x, y) ? FINDER : hitBars(x, y);
    }

    private int hitBars(float x, float y) {
        for (int i = 0; i < 4; i++) if (top[i].contains(x, y)) return TOP + i;
        for (int i = 0; i < TILES; i++) if (tile[i].contains(x, y)) return TILE + i;
        if (near(shutter, x, y, 8)) return SHUTTER;
        if (near(flip, x, y, 12)) return FLIP;
        if (near(thumbBox, x, y, 12)) return THUMB;
        return NONE;
    }
    private boolean near(RectF b, float x, float y, float pad) { pad = dp(pad); return x > b.left - pad && x < b.right + pad && y > b.top - pad && y < b.bottom + pad; }

    // ------------------------------------------------------------ drawing

    private static int alpha(int c, float a) { return (c & 0xFFFFFF) | (Math.round(Color.alpha(c) * Math.max(0, Math.min(1, a))) << 24); }
    private Paint fill(int c) { p.setStyle(Paint.Style.FILL); p.setColor(c); return p; }
    private Paint line(int c, float width) {
        p.setStyle(Paint.Style.STROKE); p.setColor(c); p.setStrokeWidth(dp(width));
        p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
        return p;
    }
    private Paint text(int c, float size, boolean strong, Paint.Align a) {
        t.setColor(c); t.setTextSize(dp(size)); t.setTypeface(strong ? bold : plain); t.setTextAlign(a);
        return t;
    }
    private void round(Canvas c, RectF b, float rad, Paint q) { c.drawRoundRect(b, dp(rad), dp(rad), q); }

    void draw(Canvas c) {
        int accent = looks[look].accent;
        // black around the picture; the picture itself shows through
        fill(BG);
        c.drawRect(0, 0, w, finder.top, p);
        c.drawRect(0, finder.bottom, w, h, p);
        if (finder.left > 0) { c.drawRect(0, finder.top, finder.left, finder.bottom, p); c.drawRect(finder.right, finder.top, w, finder.bottom, p); }

        drawTop(c, accent);
        if (message == null) drawFinder(c, accent); else drawMessage(c, accent);
        for (int i = 0; i < TILES; i++) drawTile(c, i);
        drawBottom(c, accent);
    }

    private void drawTop(Canvas c, int accent) {
        String[] cap = {
                "Flash " + new String[]{"off", "auto", "on"}[flash],
                timer == 0 ? "Timer off" : "Timer " + timer + " s",
                "Blur " + (blurChoice == 0 ? (blurNow == Look.BLUR_OFF ? "auto" : "auto: on") : BLUR_NAMES[blurChoice].toLowerCase(java.util.Locale.US)),
                tapShoots ? "Filter tap: shoot" : "Filter tap: view"};
        boolean[] on = {flash != 0, timer != 0, blurNow != Look.BLUR_OFF, tapShoots};
        for (int i = 0; i < 4; i++) {
            float x = top[i].centerX(), y = top[i].top + dp(16);
            int col = on[i] ? accent : TEXT;
            c.save();
            c.translate(x, y);
            c.rotate(iconDeg);
            c.scale(d * .92f, d * .92f);
            icon(c, i, col, on[i]);
            c.restore();
            c.drawText(cap[i], x, top[i].top + dp(43), text(on[i] ? TEXT : DIM, 11, false, Paint.Align.CENTER));
        }
    }

    /** 24-unit icons centred on 0,0. */
    private void icon(Canvas c, int i, int col, boolean on) {
        p.setStyle(Paint.Style.STROKE); p.setColor(col); p.setStrokeWidth(1.8f);
        p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
        path.reset();
        switch (i) {
            case 0:
                path.moveTo(1.5f, -10); path.lineTo(-6.5f, 1.5f); path.lineTo(-1, 1.5f); path.lineTo(-2, 10); path.lineTo(6.5f, -2.5f); path.lineTo(.8f, -2.5f); path.close();
                if (flash == 2) p.setStyle(Paint.Style.FILL_AND_STROKE);
                c.drawPath(path, p);
                if (flash == 0) { p.setColor(BG); p.setStrokeWidth(4.5f); c.drawLine(-8, -8, 8, 8, p); p.setColor(col); p.setStrokeWidth(1.8f); c.drawLine(-8, -8, 8, 8, p); }
                break;
            case 1:
                c.drawCircle(0, 1.5f, 8.5f, p);
                c.drawLine(-2.5f, -10.5f, 2.5f, -10.5f, p);
                c.drawLine(0, 1.5f, 0, -3.5f, p);
                c.drawLine(0, 1.5f, 3.2f, 3.6f, p);
                break;
            case 2:
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(0, 0, 4.2f, p);
                for (int k = 0; k < 10; k++) {
                    double a = k * Math.PI / 5;
                    c.drawCircle((float) Math.cos(a) * 9, (float) Math.sin(a) * 9, on ? 1.5f : 1.0f, p);
                }
                break;
            default:
                r.set(-9, -9, 9, 9);
                c.drawRoundRect(r, 4, 4, p);
                p.setStyle(on ? Paint.Style.FILL : Paint.Style.STROKE);
                c.drawCircle(0, 0, on ? 4.4f : 3.6f, p);
        }
    }

    private void drawFinder(Canvas c, int accent) {
        c.save();
        c.clipRect(finder);
        if (drawn != null && drawnA > 0) {
            c.drawRect(finder, fill(alpha(BG, drawnA)));
            boolean side = drawnDeg % 180 != 0;
            float fw = side ? finder.height() : finder.width(), fh = side ? finder.width() : finder.height();
            float k = Math.min(fw / drawn.getWidth(), fh / drawn.getHeight()), bw = drawn.getWidth() * k / 2, bh = drawn.getHeight() * k / 2;
            c.save();
            c.translate(finder.centerX(), finder.centerY());
            c.rotate(-drawnDeg);
            src.set(0, 0, drawn.getWidth(), drawn.getHeight());
            r.set(-bw, -bh, bw, bh);
            bmp.setAlpha(Math.round(255 * drawnA));
            c.drawBitmap(drawn, src, r, bmp);
            bmp.setAlpha(255);
            c.restore();
        }
        // exposure readout
        if (info.length() > 0) {
            text(TEXT, 11.5f, false, Paint.Align.LEFT);
            float tw = t.measureText(info);
            r.set(finder.left + dp(10), finder.top + dp(10), finder.left + dp(26) + tw, finder.top + dp(34));
            round(c, r, 12, fill(0x73000000));
            c.drawText(info, finder.left + dp(18), finder.top + dp(26.2f), t);
        }
        if (Math.abs(ev) > .04f || evShow > 0) {
            String s = String.format(java.util.Locale.US, "%+.1f EV", ev);
            float a = Math.max(evShow, .75f);
            text(alpha(TEXT, a), 11.5f, true, Paint.Align.RIGHT);
            float tw = t.measureText(s);
            r.set(finder.right - dp(26) - tw, finder.top + dp(10), finder.right - dp(10), finder.top + dp(34));
            round(c, r, 12, fill(0x73000000));
            c.drawText(s, finder.right - dp(18), finder.top + dp(26.2f), t);
        }
        if (spotShown && blurNow == Look.BLUR_OBJECT) {
            float x = finder.left + spotX * finder.width(), y = finder.top + spotY * finder.height();
            line(alpha(TEXT, .35f), 1);
            c.drawCircle(x, y, finder.width() * .18f * 1.6f, p);
        }
        if (focusA > 0) {
            int col = focusState == 1 || focusState == 4 ? OK : focusState == 2 ? BAD : TEXT;
            float x = finder.left + focusX * finder.width(), y = finder.top + focusY * finder.height();
            float rad = dp(focusState == 0 ? 34 + 14 * (1 - focusT) : 32);
            line(alpha(0xFF000000, focusA * .35f), 4);
            c.drawCircle(x, y, rad, p);
            line(alpha(col, focusA), 2);
            c.drawCircle(x, y, rad, p);
            c.drawCircle(x, y, dp(1.5f), fill(alpha(col, focusA)));
            if (focusState == 4 || focusState == 2) {
                String s = focusState == 4 ? "Focus and exposure locked" : "Can't focus here";
                text(alpha(TEXT, focusA), 12, true, Paint.Align.CENTER);
                float tw = t.measureText(s) / 2 + dp(10), yy = y + rad + dp(12), xx = Math.max(finder.left + tw + dp(8), Math.min(finder.right - tw - dp(8), x));
                if (yy + dp(24) > finder.bottom - dp(64)) yy = y - rad - dp(36);
                r.set(xx - tw, yy, xx + tw, yy + dp(24));
                round(c, r, 12, fill(alpha(0xFF000000, focusA * .55f)));
                c.drawText(s, xx, yy + dp(16.4f), t);
            }
        }
        if (toastA > 0 && toast != null) drawToast(c);
        if (bannerA > 0 && !panel) {
            Look k = looks[look];
            float y = finder.bottom - dp(100);
            for (int i = 0; i < 6; i++) {       // soft shade so the name reads on any scene
                r.set(finder.left, finder.bottom - dp(190 - i * 26), finder.right, finder.bottom);
                c.drawRect(r, fill(alpha(0xFF000000, bannerA * .10f)));
            }
            c.drawText(k.name, finder.left + dp(18), y, text(alpha(TEXT, bannerA), 28, true, Paint.Align.LEFT));
            c.drawText(k.note, finder.left + dp(18), y + dp(20), text(alpha(TEXT, bannerA * .85f), 13, false, Paint.Align.LEFT));
        }
        if (lensBox.length > 1) drawLenses(c, accent);
        if (panel) drawPanel(c, accent);
        if (countdown > 0) {
            c.drawCircle(finder.centerX(), finder.centerY(), dp(74), fill(0x73000000));
            text(TEXT, 84, true, Paint.Align.CENTER);
            c.drawText(String.valueOf(countdown), finder.centerX(), finder.centerY() + dp(30), t);
        }
        if (blink > 0) c.drawRect(finder, fill(alpha(0xFF000000, blink)));
        c.restore();
    }

    private void drawLenses(Canvas c, int accent) {
        r.set(lensBox[0].left - dp(3), lensBox[0].top + dp(3), lensBox[lensBox.length - 1].right + dp(3), lensBox[0].bottom - dp(3));
        round(c, r, 24, fill(0x73000000));
        for (int i = 0; i < lensBox.length; i++) {
            float x = lensBox[i].centerX(), y = lensBox[i].centerY();
            boolean on = i == lens;
            String s = on ? (zoomExact ? lensText[i] : Lens.text(zoomLabel)) + "x" : lensText[i];
            c.save();
            c.translate(x, y);
            c.rotate(iconDeg);
            if (on) c.drawCircle(0, 0, dp(19), fill(accent));
            c.drawText(s, 0, dp(4.6f), text(on ? BG : TEXT, on ? 13 : 13.5f, true, Paint.Align.CENTER));
            c.restore();
        }
    }

    private void drawPanel(Canvas c, int accent) {
        round(c, panelBox, 18, fill(0xE6141518));
        for (int i = 0; i < 4; i++) {
            boolean on = i == blurChoice;
            if (on) { r.set(seg[i].left + dp(2), seg[i].top + dp(3), seg[i].right - dp(2), seg[i].bottom - dp(3)); round(c, r, 17, fill(accent)); }
            c.drawText(BLUR_NAMES[i], seg[i].centerX(), seg[i].centerY() + dp(4.8f), text(on ? BG : TEXT, 13.5f, true, Paint.Align.CENTER));
        }
        float y = slider.centerY(), x = slider.left + slider.width() * blurAmt;
        boolean live = blurNow != Look.BLUR_OFF || blurChoice != 1;
        line(0xFF3A3D44, 4); c.drawLine(slider.left, y, slider.right, y, p);
        line(live ? accent : DIM, 4); c.drawLine(slider.left, y, x, y, p);
        c.drawCircle(x, y, dp(10), fill(live ? TEXT : DIM));
        c.drawText(Math.round(blurAmt * 100) + "%", panelBox.right - dp(14), y + dp(4.6f), text(live ? TEXT : DIM, 13, false, Paint.Align.RIGHT));
    }

    private List<String> wrap(String s, float max) {
        List<String> out = new ArrayList<String>();
        StringBuilder b = new StringBuilder();
        for (String word : s.split(" ")) {
            String tryIt = b.length() == 0 ? word : b + " " + word;
            if (t.measureText(tryIt) > max && b.length() > 0) { out.add(b.toString()); b.setLength(0); b.append(word); }
            else { b.setLength(0); b.append(tryIt); }
        }
        out.add(b.toString());
        return out;
    }

    private void drawToast(Canvas c) {
        text(alpha(TEXT, toastA), 13.5f, false, Paint.Align.CENTER);
        List<String> l = wrap(toast, finder.width() - dp(72));
        float mw = 0;
        for (String s : l) mw = Math.max(mw, t.measureText(s));
        float y = finder.top + dp(46);
        r.set(finder.centerX() - mw / 2 - dp(16), y, finder.centerX() + mw / 2 + dp(16), y + dp(18) + l.size() * dp(18));
        round(c, r, 16, fill(alpha(0xFF000000, toastA * .68f)));
        for (int i = 0; i < l.size(); i++) c.drawText(l.get(i), finder.centerX(), y + dp(22) + i * dp(18), t);
    }

    private void drawMessage(Canvas c, int accent) {
        c.drawRect(finder, fill(BG));
        text(TEXT, 16, false, Paint.Align.CENTER);
        List<String> l = wrap(message, finder.width() - dp(72));
        float y = finder.centerY() - l.size() * dp(22);
        for (String s : l) { c.drawText(s, finder.centerX(), y, t); y += dp(22); }
        if (messageButton != null) {
            round(c, msgBtn, 24, fill(accent));
            c.drawText(messageButton, msgBtn.centerX(), msgBtn.centerY() + dp(5.2f), text(BG, 15, true, Paint.Align.CENTER));
        }
    }

    private void drawTile(Canvas c, int i) {
        RectF b = tile[i];
        Look k = looks[i];
        boolean on = i == look;
        c.save();
        if (i == pressedTile) c.scale(.95f, .95f, b.centerX(), b.centerY());
        path.reset();
        path.addRoundRect(b, dp(10), dp(10), Path.Direction.CW);
        c.save();
        c.clipPath(path);
        c.drawRect(b, fill(SURFACE));
        Bitmap m = tiles[i];
        if (m != null) {
            float want = b.width() / b.height(), have = (float) m.getWidth() / m.getHeight();
            int cw = have > want ? Math.round(m.getHeight() * want) : m.getWidth(), ch = have > want ? m.getHeight() : Math.round(m.getWidth() / want);
            src.set((m.getWidth() - cw) / 2, (m.getHeight() - ch) / 2, (m.getWidth() + cw) / 2, (m.getHeight() + ch) / 2);
            c.drawBitmap(m, src, b, bmp);
        } else c.drawRect(b.left, b.top, b.right, b.top + dp(3), fill(k.accent));
        c.drawRect(b.left, b.bottom - dp(20), b.right, b.bottom, fill(on ? k.accent : 0xB3000000));
        c.restore();
        text(on ? BG : TEXT, 11.5f, true, Paint.Align.CENTER);
        float room = b.width() - dp(6), tw = t.measureText(k.name);
        if (tw > room) t.setTextSize(t.getTextSize() * room / tw);
        c.drawText(k.name, b.centerX(), b.bottom - dp(6.2f), t);
        if (on) {
            r.set(b.left + dp(1), b.top + dp(1), b.right - dp(1), b.bottom - dp(1));
            round(c, r, 9.5f, line(k.accent, 2.4f));
        }
        c.restore();
    }

    private void drawBottom(Canvas c, int accent) {
        float x = shutter.centerX(), y = shutter.centerY(), rad = shutter.width() / 2;
        line(expose > 0 ? alpha(accent, .25f) : accent, 3.5f);
        c.drawCircle(x, y, rad - dp(2), p);
        if (expose > 0) {                        // the ring fills while the long exposure runs
            r.set(x - rad + dp(2), y - rad + dp(2), x + rad - dp(2), y + rad - dp(2));
            c.drawArc(r, -90, 360 * expose, false, line(accent, 5));
        }
        c.drawCircle(x, y, (rad - dp(8)) * (1 - .12f * press), fill(countdown > 0 ? BAD : TEXT));

        // last photo
        path.reset();
        path.addCircle(thumbBox.centerX(), thumbBox.centerY(), thumbBox.width() / 2, Path.Direction.CW);
        c.save();
        c.clipPath(path);
        c.drawRect(thumbBox, fill(SURFACE));
        if (thumb != null) {
            c.rotate(iconDeg, thumbBox.centerX(), thumbBox.centerY());
            src.set(0, 0, thumb.getWidth(), thumb.getHeight());
            c.drawBitmap(thumb, src, thumbBox, bmp);
        }
        c.restore();
        if (pending > 0) {
            r.set(thumbBox.left - dp(4), thumbBox.top - dp(4), thumbBox.right + dp(4), thumbBox.bottom + dp(4));
            c.drawArc(r, spin, 100, false, line(accent, 2.5f));
        }

        // front / back
        c.drawCircle(flip.centerX(), flip.centerY(), flip.width() / 2, fill(front ? accent : SURFACE));
        c.save();
        c.translate(flip.centerX(), flip.centerY());
        c.rotate(iconDeg);
        c.scale(d, d);
        p.setStyle(Paint.Style.STROKE); p.setColor(front ? BG : TEXT); p.setStrokeWidth(2);
        r.set(-9, -9, 9, 9);
        c.drawArc(r, 200, 130, false, p);
        c.drawArc(r, 20, 130, false, p);
        head(c, 330);
        head(c, 150);
        c.restore();
    }

    /** arrow head at the end of a clockwise arc of radius 9 */
    private void head(Canvas c, float deg) {
        c.save();
        c.rotate(deg);
        c.translate(9, 0);
        path.reset();
        path.moveTo(-3.6f, -2.6f); path.lineTo(.4f, 1.4f); path.lineTo(3.9f, -3f);
        c.drawPath(path, p);
        c.restore();
    }
}
