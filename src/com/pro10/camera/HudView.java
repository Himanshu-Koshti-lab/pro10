package com.pro10.camera;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/** Hosts the Hud: touch gestures and small animations. */
@SuppressLint("ViewConstructor")
final class HudView extends View {
    interface Actions {
        void tile(int i);
        void swipe(int dir);
        void shutter();
        void flip();
        void lens(int i);
        void top(int i);
        void blurChoice(int i);
        void blurAmount(float v);
        void focus(float x, float y, boolean lock);
        void pinch(float factor);
        void ev(float delta);
        void openLast();
        void message();
    }

    final Hud hud = new Hud();
    private final Actions act;
    private int insetTop, insetBottom;

    // gesture
    private int down = Hud.NONE, mode;            // mode: 0 undecided, 1 pinch, 2 vertical, 3 horizontal/finished
    private float x0, y0, lastY, span;
    private final Runnable longPress = new Runnable() {
        @Override public void run() {
            if (down == Hud.FINDER && mode == 0) { mode = 3; performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); aim(x0, y0, true); }
        }
    };

    // animation clocks (uptime ms at which each one ends)
    private long bannerEnd, toastEnd, drawnEnd, blinkEnd, evEnd, focusStart, focusEnd, exposeStart;
    private int exposeMs;
    private float iconTarget;

    HudView(Context c, Actions a) { super(c); act = a; }

    void insets(int t, int b) {
        if (t == insetTop && b == insetBottom) return;
        insetTop = t; insetBottom = b;
        relayout();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { relayout(); }

    Runnable onLaidOut;
    private void relayout() {
        if (getWidth() == 0) return;
        hud.layout(getWidth(), getHeight(), getResources().getDisplayMetrics().density, insetTop, insetBottom);
        if (onLaidOut != null) onLaidOut.run();
        invalidate();
    }

    void banner() { bannerEnd = now() + 1700; invalidate(); }
    void toast(String s, int ms) { hud.toast = s; toastEnd = now() + ms; announceForAccessibility(s); invalidate(); }
    void expose(int ms) { exposeStart = now(); exposeMs = ms; invalidate(); }
    void hush() { toastEnd = Math.min(toastEnd, now() + 300); invalidate(); }
    /** Shows a finished picture over the finder; a touch sends it away. */
    void show(android.graphics.Bitmap b, int deviceDeg) { hud.drawn = b; hud.drawnDeg = deviceDeg; drawnEnd = now() + 2800; invalidate(); }
    void blink() { blinkEnd = now() + 180; invalidate(); }
    void evChanged() { evEnd = now() + 1200; invalidate(); }
    void focusState(int s) {
        hud.focusState = s;
        long t = now();
        if (s == 0) { focusStart = t; focusEnd = t + 60000; }
        else if (s == 3) focusEnd = Math.min(focusEnd, t + 250);
        else if (s == 2) focusEnd = t + 1500;
        else focusEnd = t + 60000;
        invalidate();
    }
    void turnIcons(int deviceDeg) {
        float d = -deviceDeg;
        while (d - iconTarget > 180) d -= 360;
        while (d - iconTarget < -180) d += 360;
        iconTarget = d;
        invalidate();
    }

    private static float ease(long end, long now, float len) { return end <= now ? 0 : Math.min(1, (end - now) / len); }

    @Override protected void onDraw(Canvas c) {
        long t = now();
        hud.bannerA = ease(bannerEnd, t, 350);
        hud.toastA = ease(toastEnd, t, 300);
        hud.blink = ease(blinkEnd, t, 180);
        hud.evShow = ease(evEnd, t, 300);
        hud.focusA = ease(focusEnd, t, 250);
        hud.focusT = Math.min(1, (t - focusStart) / 260f);
        hud.expose = exposeMs > 0 && t - exposeStart < exposeMs ? Math.max(.01f, (float) (t - exposeStart) / exposeMs) : 0;
        hud.drawnA = ease(drawnEnd, t, 350);
        if (hud.drawnA == 0) hud.drawn = null;
        hud.spin = (t % 1100) * 360f / 1100;
        boolean turning = Math.abs(iconTarget - hud.iconDeg) > .5f;
        hud.iconDeg = turning ? hud.iconDeg + (iconTarget - hud.iconDeg) * .28f : iconTarget;
        hud.draw(c);
        if (hud.bannerA > 0 || hud.toastA > 0 || hud.drawnA > 0 || hud.blink > 0 || hud.evShow > 0 || hud.expose > 0 || (hud.focusA > 0 && (hud.focusT < 1 || hud.focusA < 1)) || turning || hud.pending > 0)
            postInvalidateOnAnimation();
    }

    private void aim(float x, float y, boolean lock) {
        float fx = (x - hud.finder.left) / hud.finder.width(), fy = (y - hud.finder.top) / hud.finder.height();
        fx = Math.max(0, Math.min(1, fx)); fy = Math.max(0, Math.min(1, fy));
        hud.focusX = fx; hud.focusY = fy;
        act.focus(fx, fy, lock);
    }

    private void slide(float x) {
        float v = (x - hud.slider.left) / hud.slider.width();
        act.blurAmount(Math.max(0, Math.min(1, v)));
    }

    private static float span(MotionEvent e) { return (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)); }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY(), slop = 12 * hud.d;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                x0 = x; y0 = lastY = y; mode = 0;
                down = hud.hit(x, y);
                if (hud.drawn != null) {
                    drawnEnd = Math.min(drawnEnd, now() + 250);
                    if (down == Hud.FINDER) down = Hud.NONE;
                }
                if (down == Hud.FINDER) postDelayed(longPress, 480);
                if (down == Hud.SLIDER) slide(x);
                if (down == Hud.SHUTTER) hud.press = 1;
                if (down >= Hud.TILE && down < Hud.TILE + Hud.TILES) hud.pressedTile = down - Hud.TILE;
                invalidate();
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (down == Hud.FINDER && e.getPointerCount() == 2) { removeCallbacks(longPress); mode = 1; span = span(e); }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (down == Hud.SLIDER) { slide(x); return true; }
                if (down != Hud.FINDER) return true;
                if (mode == 1) {
                    if (e.getPointerCount() >= 2) {
                        float s = span(e);
                        if (span > 0 && Math.abs(s / span - 1) > .012f) { act.pinch(s / span); span = s; }
                    }
                } else if (mode == 0 && Math.hypot(x - x0, y - y0) > slop) {
                    removeCallbacks(longPress);
                    mode = Math.abs(y - y0) > Math.abs(x - x0) ? 2 : 4;
                    lastY = y;
                } else if (mode == 2) {
                    act.ev((lastY - y) / hud.finder.height() * 5);
                    lastY = y;
                }
                return true;
            case MotionEvent.ACTION_UP:
                removeCallbacks(longPress);
                if (down == Hud.FINDER) {
                    if (mode == 0) aim(x, y, false);
                    else if (mode == 4 && Math.abs(x - x0) > 40 * hud.d) act.swipe(x < x0 ? 1 : -1);
                } else if (down != Hud.NONE && hud.hit(x, y) == down) tap(down);
                release();
                return true;
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(longPress);
                release();
                return true;
        }
        return true;
    }

    private void release() { down = Hud.NONE; hud.press = 0; hud.pressedTile = -1; invalidate(); }

    private void tap(int k) {
        if (k != Hud.SLIDER && k != Hud.PANEL) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        if (k >= Hud.TILE && k < Hud.TILE + Hud.TILES) act.tile(k - Hud.TILE);
        else if (k >= Hud.LENS && k < Hud.LENS + 50) act.lens(k - Hud.LENS);
        else if (k >= Hud.TOP && k < Hud.TOP + 4) act.top(k - Hud.TOP);
        else if (k >= Hud.BLURSEG && k < Hud.BLURSEG + 4) act.blurChoice(k - Hud.BLURSEG);
        else if (k == Hud.SHUTTER) act.shutter();
        else if (k == Hud.FLIP) act.flip();
        else if (k == Hud.THUMB) act.openLast();
        else if (k == Hud.MESSAGE) act.message();
    }

    private static long now() { return android.os.SystemClock.uptimeMillis(); }
}
