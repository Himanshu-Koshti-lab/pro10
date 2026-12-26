package com.pro10.camera;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.hardware.camera2.CameraManager;
import android.media.MediaActionSound;
import android.net.Uri;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.OrientationEventListener;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

public final class MainActivity extends Activity implements HudView.Actions, CameraEngine.Host, LiveView.Host, PhotoSaver.Host {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Look[] looks = Look.all();
    private SharedPreferences prefs;
    private GLSurfaceView gl;
    private LiveView live;
    private HudView view;
    private Hud hud;
    private CameraEngine camera;
    private PhotoSaver saver;
    private OrientationEventListener tilt;
    private MediaActionSound sound;
    private int deviceDeg;
    private Uri last;
    private boolean spotSet, asked, amountTouched, broken;
    private int personState = -1;

    // ---------------------------------------------------------------- life cycle

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        try {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            WindowManager.LayoutParams.class.getField("layoutInDisplayCutoutMode").setInt(lp, 1);   // use the area around the camera hole
            getWindow().setAttributes(lp);
        } catch (Exception e) { /* older Android */ }
        prefs = getSharedPreferences("pro10", MODE_PRIVATE);

        Pipeline.Shaders shaders = new Pipeline.Shaders() { @Override public String load(String n) { return asset("gl/" + n); } };
        Segmenter liveSeg, stillSeg;
        try {
            int cores = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 2));
            liveSeg = new Segmenter(getAssets().open("seg.bin"), Math.min(3, cores));
            stillSeg = new Segmenter(getAssets().open("seg.bin"), cores);
        } catch (IOException e) { throw new RuntimeException(e); }

        live = new LiveView(this, looks, shaders, liveSeg);
        gl = new GLSurfaceView(this);
        gl.setEGLContextClientVersion(3);
        gl.setPreserveEGLContextOnPause(true);
        gl.setRenderer(live);
        gl.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);

        view = new HudView(this, this);
        hud = view.hud;
        hud.looks = looks;
        hud.look = Math.max(0, Math.min(looks.length - 1, prefs.getInt("filter", Look.START)));
        hud.flash = prefs.getInt("flash", 0);
        hud.timer = prefs.getInt("timer", 0);
        hud.tapShoots = prefs.getBoolean("tapShoots", true);
        hud.blurChoice = prefs.getInt("blurChoice", 0);
        amountTouched = prefs.contains("blurAmt");
        hud.blurAmt = prefs.getFloat("blurAmt", .55f);

        final FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Hud.BG);
        root.addView(gl, new FrameLayout.LayoutParams(1, 1));
        root.addView(view, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        view.onLaidOut = new Runnable() {
            @Override public void run() {
                final FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.round(hud.finder.width()), Math.round(hud.finder.height()));
                lp.leftMargin = Math.round(hud.finder.left);
                lp.topMargin = Math.round(hud.finder.top);
                FrameLayout.LayoutParams old = (FrameLayout.LayoutParams) gl.getLayoutParams();
                if (old.width != lp.width || old.height != lp.height || old.topMargin != lp.topMargin)
                    ui.post(new Runnable() { @Override public void run() { gl.setLayoutParams(lp); } });
            }
        };
        view.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets i) {
                view.insets(i.getStableInsetTop(), i.getStableInsetBottom());
                return i;
            }
        });

        HandlerThread th = new HandlerThread("camera");
        th.start();
        camera = new CameraEngine((CameraManager) getSystemService(CAMERA_SERVICE), new Handler(th.getLooper()), this, looks[hud.look]);
        camera.setFlashQuiet(hud.flash);
        saver = new PhotoSaver(getApplicationContext(), this, new StillRenderer(shaders, stillSeg, new Painter(new Painter.Source() {
            @Override public java.io.InputStream open() throws java.io.IOException { return getAssets().open("draw.bin"); }
        }, shaders)));
        sound = new MediaActionSound();
        sound.load(MediaActionSound.SHUTTER_CLICK);
        tilt = new OrientationEventListener(this) {
            @Override public void onOrientationChanged(int o) {
                if (o == ORIENTATION_UNKNOWN) return;
                int away = Math.abs(o - deviceDeg);
                if (Math.min(away, 360 - away) < 55) return;       // some stickiness around 45 degrees
                deviceDeg = ((o + 45) / 90 * 90) % 360;
                live.deviceDeg = deviceDeg;
                view.turnIcons(deviceDeg);
            }
        };
        applyLook(false);
    }

    @Override protected void onResume() {
        super.onResume();
        fullScreen();
        gl.onResume();
        tilt.enable();
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) begin();
        else if (!asked) { asked = true; requestPermissions(new String[]{Manifest.permission.CAMERA}, 1); }
        else needPermission();
    }

    @Override protected void onPause() {
        cancelCountdown();
        camera.stop();
        tilt.disable();
        gl.onPause();
        super.onPause();
    }

    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) fullScreen(); }

    private void fullScreen() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] g) {
        if (g.length > 0 && g[0] == PackageManager.PERMISSION_GRANTED) begin(); else needPermission();
    }

    private void needPermission() { say("Pro10 needs the camera to take photos.", "Allow camera"); }

    private void begin() {
        if (broken) return;
        say(null, null);
        camera.start();
        int seen = prefs.getInt("seen", 0);
        if (seen < 3) {
            prefs.edit().putInt("seen", seen + 1).apply();
            view.toast(hud.tapShoots ? "Tap a filter to shoot with it. Swipe the picture to preview filters first." : "Tap a filter, then press the shutter.", 5000);
        }
    }

    private void say(String text, String button) { hud.message = text; hud.messageButton = button; view.invalidate(); }

    @Override public void message() {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) { begin(); return; }
        if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) requestPermissions(new String[]{Manifest.permission.CAMERA}, 1);
        else startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
    }

    private String asset(String name) {
        try {
            AssetManager a = getAssets();
            InputStream i = a.open(name);
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = i.read(b)) > 0; ) o.write(b, 0, n);
            i.close();
            return o.toString("UTF-8");
        } catch (IOException e) { throw new RuntimeException(e); }
    }

    // ---------------------------------------------------------------- looks and blur

    private int effectiveBlur() {
        switch (hud.blurChoice) {
            case 1: return Look.BLUR_OFF;
            case 2: return Look.BLUR_PERSON;
            case 3: return Look.BLUR_OBJECT;
            default: return looks[hud.look].blur;
        }
    }

    private void applyBlur() {
        hud.blurNow = effectiveBlur();
        if (!amountTouched) hud.blurAmt = looks[hud.look].blurAmt;
        hud.spotShown = !spotSet || hud.panel;
        live.blurAmt = hud.blurAmt;
        live.blurAuto = hud.blurChoice == 0;
        live.blur = hud.blurNow;
        view.invalidate();
    }

    private void applyLook(boolean show) {
        live.look = looks[hud.look];
        camera.setLook(looks[hud.look]);
        applyBlur();
        prefs.edit().putInt("filter", hud.look).apply();
        if (show) { view.banner(); view.announceForAccessibility(looks[hud.look].name); }
    }

    @Override public void tile(int i) {
        boolean change = i != hud.look;
        hud.look = i;
        applyLook(change || !hud.tapShoots);
        if (hud.tapShoots) press(change);
    }

    @Override public void swipe(int dir) {
        hud.look = (hud.look + dir + looks.length) % looks.length;
        applyLook(true);
    }

    @Override public void blurChoice(int i) {
        hud.blurChoice = i;
        prefs.edit().putInt("blurChoice", i).apply();
        applyBlur();
        if (i == 3 && !spotSet) view.toast("Touch the object that should stay sharp.", 2600);
    }

    @Override public void blurAmount(float v) {
        amountTouched = true;
        hud.blurAmt = v;
        prefs.edit().putFloat("blurAmt", v).apply();
        applyBlur();
    }

    @Override public void top(int i) {
        if (i == 0) { hud.flash = (hud.flash + 1) % 3; prefs.edit().putInt("flash", hud.flash).apply(); camera.setFlash(hud.flash); }
        else if (i == 1) { hud.timer = hud.timer == 0 ? 3 : hud.timer == 3 ? 10 : 0; prefs.edit().putInt("timer", hud.timer).apply(); }
        else if (i == 2) { hud.panel = !hud.panel; applyBlur(); }
        else {
            hud.tapShoots = !hud.tapShoots;
            prefs.edit().putBoolean("tapShoots", hud.tapShoots).apply();
            view.toast(hud.tapShoots ? "Tapping a filter now takes the photo." : "Tapping a filter now only previews it.", 2200);
        }
        view.invalidate();
    }

    // ---------------------------------------------------------------- shooting

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            hud.countdown--;
            view.invalidate();
            if (hud.countdown <= 0) fire(false); else ui.postDelayed(this, 1000);
        }
    };

    private void cancelCountdown() { ui.removeCallbacks(tick); hud.countdown = 0; view.invalidate(); }

    @Override public void shutter() { press(false); }

    private void press(boolean settle) {
        if (hud.message != null) return;
        if (hud.countdown > 0) { cancelCountdown(); return; }
        if (hud.timer > 0) { hud.countdown = hud.timer; ui.postDelayed(tick, 1000); view.invalidate(); }
        else fire(settle);
    }

    private volatile boolean drawing, waiting;

    private void fire(boolean settle) {
        if (hud.pending >= 3) { view.toast("Still saving the last photos.", 1500); return; }
        Shot s = new Shot();
        s.look = looks[hud.look];
        s.blur = hud.blurNow;
        s.blurAmt = hud.blurAmt;
        s.blurAuto = hud.blurChoice == 0;
        s.spotX = live.spotX; s.spotY = live.spotY; s.spotR = live.spotR; s.spotSet = spotSet;
        s.deviceDeg = deviceDeg;
        s.settle = settle;
        hud.pending++;
        view.invalidate();
        camera.shoot(s);
    }

    private void finished() {
        hud.pending = Math.max(0, hud.pending - 1);
        if (hud.pending == 0) drawing = false;
        view.invalidate();
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_CAMERA) {
            if (e.getRepeatCount() == 0) press(false);
            return true;
        }
        return super.onKeyDown(code, e);
    }
    @Override public boolean onKeyUp(int code, KeyEvent e) {
        return code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_UP || super.onKeyUp(code, e);
    }

    // ---------------------------------------------------------------- lens, focus, brightness

    @Override public void flip() { camera.flip(); }
    @Override public void lens(int i) { camera.selectLens(i); }
    @Override public void pinch(float f) { camera.pinch(f); }

    @Override public void focus(float x, float y, boolean lock) {
        live.spotX = x; live.spotY = y;
        hud.spotX = x; hud.spotY = y;
        spotSet = true;
        hud.ev = 0;
        camera.setEv(0);
        camera.focusAt(x, y, lock);
        applyBlur();
    }

    @Override public void ev(float delta) {
        hud.ev = Math.max(-2, Math.min(2, hud.ev + delta));
        camera.setEv(hud.ev);
        view.evChanged();
    }

    @Override public void openLast() {
        Intent i = last != null ? new Intent(Intent.ACTION_VIEW).setDataAndType(last, "image/jpeg").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                : new Intent(Intent.ACTION_VIEW).setType("vnd.android.cursor.dir/image");
        try { startActivity(i); } catch (RuntimeException e) { view.toast("Your photos are in the Gallery, album Pro10.", 2500); }
    }

    // ---------------------------------------------------------------- news from the camera (any thread)

    @Override public void surface(int w, int h, LiveView.SurfaceReady cb) { live.newSurface(w, h, cb); }

    @Override public void lenses(final Lens.Set set, final boolean front, final int index, final float label) {
        ui.post(new Runnable() {
            @Override public void run() {
                List<Lens> l = set.side(front);
                String[] t = new String[l.size()];
                for (int i = 0; i < t.length; i++) t[i] = Lens.text(l.get(i).label);
                boolean same = java.util.Arrays.equals(t, hud.lensText) && front == hud.front;
                hud.lensText = t; hud.lens = index; hud.front = front; hud.zoomLabel = label;
                hud.zoomExact = Math.abs(label - l.get(index).label) < .02f;
                if (!same) { hud.lensRow(); spotSet = false; live.spotX = live.spotY = hud.spotX = hud.spotY = .5f; applyBlur(); }
                view.invalidate();
            }
        });
    }

    @Override public void info(final String s) { ui.post(new Runnable() { @Override public void run() { hud.info = s; view.invalidate(); } }); }
    @Override public void focus(final int s) { ui.post(new Runnable() { @Override public void run() { view.focusState(s); } }); }

    @Override public void shutter(final Shot s) {
        sound.play(MediaActionSound.SHUTTER_CLICK);
        ui.post(new Runnable() {
            @Override public void run() {
                if (s.look.exposeMs == 0) {
                    view.blink();
                    if (s.look.toon) { drawing = true; view.toast("Drawing your photo", 45000); }
                    return;
                }
                view.expose(s.look.exposeMs);
                view.toast("Hold still", s.look.exposeMs);
            }
        });
    }

    @Override public void jpeg(byte[] data, Shot s, boolean last) { saver.develop(data, s, last); }

    @Override public void shotFailed(final String why) {
        ui.post(new Runnable() { @Override public void run() { finished(); if (why != null) view.toast(why, 3000); else view.hush(); } });
    }

    @Override public void cameraError(final String why) {
        ui.post(new Runnable() { @Override public void run() { say(why, "Try again"); } });
    }

    @Override public void saved(final Uri u, final Bitmap thumb, final Bitmap done, final Shot s, final String note) {
        ui.post(new Runnable() {
            @Override public void run() {
                finished();
                last = u;
                if (thumb != null) hud.thumb = thumb;
                if (done != null) view.show(done, s.deviceDeg);
                view.toast(note != null ? note : s.look.name + " photo saved", note != null ? 4500 : 1300);
            }
        });
    }

    @Override public void saveFailed(final String why) {
        ui.post(new Runnable() { @Override public void run() { finished(); view.toast(why, 5000); } });
    }

    /** While a photo is being drawn the preview runs at about ten pictures a second and leaves the graphics chip to it. */
    @Override public void redraw() {
        if (!drawing) { gl.requestRender(); return; }
        if (waiting) return;
        waiting = true;
        ui.postDelayed(new Runnable() { @Override public void run() { waiting = false; gl.requestRender(); } }, 90);
    }

    @Override public void tile(final int i, final Bitmap b) {
        ui.post(new Runnable() { @Override public void run() { hud.tiles[i] = b; view.invalidate(); } });
    }

    @Override public void person(final int state) {
        ui.post(new Runnable() {
            @Override public void run() {
                if (state == 0 && personState != 0 && hud.blurChoice == 2) view.toast("Looking for a person. For things, choose Object.", 2600);
                personState = state;
            }
        });
    }

    @Override public void glFailed(final String why) {
        ui.post(new Runnable() { @Override public void run() { broken = true; camera.stop(); say("The live filters could not start: " + why, null); } });
    }
}
