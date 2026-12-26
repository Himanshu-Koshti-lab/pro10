package com.pro10.camera;

import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureFailure;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.MeteringRectangle;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.util.Range;
import android.util.Rational;
import android.util.Size;
import android.view.Surface;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Talks to the phone's cameras. Every method may be called from any thread; the work happens on one handler. */
final class CameraEngine {
    interface Host {
        void surface(int w, int h, LiveView.SurfaceReady cb);
        void lenses(Lens.Set set, boolean front, int index, float zoomLabel);
        void info(String text);
        /** 0 searching, 1 focused, 2 could not focus, 3 back to automatic, 4 locked */
        void focus(int state);
        void shutter(Shot s);
        /** A long exposure comes in many frames; data is null when the last one was lost. */
        void jpeg(byte[] data, Shot s, boolean last);
        void shotFailed(String why);
        void cameraError(String why);
    }

    static final int FLASH_OFF = 0, FLASH_AUTO = 1, FLASH_ON = 2;
    private static final int IDLE = 0, SETTLE = 1, PRECAPTURE = 2, EXPOSE = 3;
    /** long exposure: at most and at least this many frames, each open for this long at most */
    private static final int FRAMES = 24, MIN_FRAMES = 6;
    private static final long FRAME_NS = 80000000L;

    private final CameraManager manager;
    private final Handler h;
    private final Host host;

    private Lens.Set set;
    private boolean front;
    private int index = -1;
    private float zoom = 1;

    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader reader;
    private Surface preview;
    private String openId;
    private CameraCharacteristics info;
    private boolean running, opening;
    private int generation, retries;

    private Look look;
    private int flash;
    private float userEv;

    // touch focus
    private MeteringRectangle[] region;
    private boolean touchActive, touchDone, lockWanted, aeLocked;
    private long touchAt;

    // shot in progress
    private int stage = IDLE;
    private Shot want;
    private long earliest, deadline;
    private boolean sawPre;
    private final ArrayDeque<Shot> inFlight = new ArrayDeque<Shot>();
    private Shot exposing;              // long exposure in progress
    private CaptureRequest frame;

    // latest measurements
    private long lastExp;
    private int lastIso, lastBoost = 100, lastAe = -1, frames;

    @SuppressWarnings("unchecked")
    private static final CaptureRequest.Key<Float> ZOOM = (CaptureRequest.Key<Float>) Api.key(CaptureRequest.class, "CONTROL_ZOOM_RATIO");
    @SuppressWarnings("unchecked")
    private static final CaptureRequest.Key<Integer> BOOST = (CaptureRequest.Key<Integer>) Api.key(CaptureRequest.class, "CONTROL_POST_RAW_SENSITIVITY_BOOST");
    @SuppressWarnings("unchecked")
    private static final CaptureResult.Key<Integer> R_BOOST = (CaptureResult.Key<Integer>) Api.key(CaptureResult.class, "CONTROL_POST_RAW_SENSITIVITY_BOOST");
    @SuppressWarnings("unchecked")
    private static final CaptureResult.Key<String> R_ACTIVE = (CaptureResult.Key<String>) Api.key(CaptureResult.class, "LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID");

    CameraEngine(CameraManager m, Handler h, Host host, Look look) { manager = m; this.h = h; this.host = host; this.look = look; }

    // ---------------------------------------------------------------- opening and closing

    void start() {
        h.removeCallbacks(lateClose);
        h.post(new Runnable() { @Override public void run() { close(); running = true; retries = 0; open(); } });
    }

    /** Lets a photo that is being taken finish before letting go of the camera. */
    void stop() {
        h.post(new Runnable() {
            @Override public void run() {
                running = false;
                if (stage == SETTLE || stage == PRECAPTURE) fire();          // the shutter was already pressed: take it now
                cutShort();
                if (inFlight.isEmpty()) close(); else h.postDelayed(lateClose, 900);
            }
        });
    }
    private final Runnable lateClose = new Runnable() { @Override public void run() { if (!running) close(); } };

    private void open() {
        if (!running || opening) return;
        try {
            if (set == null) {
                set = Lens.discover(manager);
                if (set.back.isEmpty() && set.front.isEmpty()) { set = null; throw new IllegalStateException("No camera found"); }
                front = set.back.isEmpty();
                index = set.home(front);
                zoom = lens().zoom;
            }
            openId = lens().id;
            info = set.info.get(openId);
            StreamConfigurationMap map = info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            final Size live = pick(map.getOutputSizes(SurfaceTexture.class), 1440 * 1080);
            Size still = pick(map.getOutputSizes(ImageFormat.JPEG), 17000000);
            reader = ImageReader.newInstance(still.getWidth(), still.getHeight(), ImageFormat.JPEG, 3);
            reader.setOnImageAvailableListener(onImage, h);
            opening = true;
            final int gen = ++generation;
            announce();
            host.surface(live.getWidth(), live.getHeight(), new LiveView.SurfaceReady() {
                @Override public void ready(final SurfaceTexture st) {
                    h.post(new Runnable() { @Override public void run() { connect(gen, st); } });
                }
            });
        } catch (Exception e) {
            fail("The camera did not start. " + word(e));
        }
    }

    private void connect(final int gen, SurfaceTexture st) {
        if (gen != generation || !running) return;
        try {
            preview = new Surface(st);
            manager.openCamera(openId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) {
                    if (gen != generation || !running) { d.close(); return; }
                    device = d;
                    configure(gen);
                }
                @Override public void onDisconnected(CameraDevice d) {
                    d.close();
                    if (gen == generation) { close(); if (running) fail("Another app is using the camera."); }
                }
                @Override public void onError(CameraDevice d, int code) {
                    d.close();
                    if (gen == generation) retry("Camera error " + code);
                }
            }, h);
        } catch (SecurityException e) {
            fail("Camera permission is off.");
        } catch (Exception e) {
            retry(word(e));
        }
    }

    private void configure(final int gen) {
        try {
            device.createCaptureSession(Arrays.asList(preview, reader.getSurface()), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) {
                    if (gen != generation || device == null) return;
                    session = s;
                    opening = false;
                    frames = 0;
                    lastAe = -1;
                    repeat();
                }
                @Override public void onConfigureFailed(CameraCaptureSession s) {
                    if (gen == generation) retry("This lens refused to start.");
                }
            }, h);
        } catch (Exception e) {
            retry(word(e));
        }
    }

    private void retry(String why) {
        close();
        if (!running) return;
        if (retries++ < 2) h.postDelayed(new Runnable() { @Override public void run() { if (running && device == null) open(); } }, 400L * retries);
        else fail(why);
    }

    private void fail(String why) { opening = false; host.cameraError(why); }

    private void close() {
        generation++;
        opening = false;
        if (stage == SETTLE || stage == PRECAPTURE) { stage = IDLE; want = null; host.shotFailed(null); }
        clearTouch();
        if (session != null) { try { session.close(); } catch (RuntimeException e) { /* already gone */ } session = null; }
        if (device != null) { device.close(); device = null; }
        if (reader != null) { reader.close(); reader = null; }
        if (preview != null) { preview.release(); preview = null; }
        cutShort();
        for (Shot s; (s = inFlight.poll()) != null; ) arrived(s, null, null);
    }

    private static String word(Exception e) { return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(); }

    /** Largest 4:3 size within the pixel budget. */
    static Size pick(Size[] all, int maxPixels) {
        Size best = null, any = all[0];
        for (Size s : all) {
            long px = (long) s.getWidth() * s.getHeight();
            boolean fits = px <= maxPixels, ratio = Math.abs((float) s.getWidth() / s.getHeight() - 4f / 3) < .02f;
            if (fits && ratio && (best == null || px > (long) best.getWidth() * best.getHeight())) best = s;
            if (fits && px > (long) any.getWidth() * any.getHeight()) any = s;
        }
        return best != null ? best : any;
    }

    // ---------------------------------------------------------------- lenses and zoom

    private Lens lens() { return set.side(front).get(index); }

    private void announce() {
        Lens l = lens();
        host.lenses(set, front, index, l.label * zoom / l.zoom);
    }

    void selectLens(final int i) {
        h.post(new Runnable() {
            @Override public void run() {
                if (set == null || i < 0 || i >= set.side(front).size() || stage != IDLE) return;
                index = i;
                moveTo(lens().zoom);
            }
        });
    }

    void flip() {
        h.post(new Runnable() {
            @Override public void run() {
                if (set == null || stage != IDLE || set.side(!front).isEmpty()) return;
                front = !front;
                index = set.home(front);
                moveTo(lens().zoom);
            }
        });
    }

    /** Pinch: factor since the last call. */
    void pinch(final float factor) {
        h.post(new Runnable() {
            @Override public void run() {
                if (set == null || session == null || stage == EXPOSE) return;
                float[] r = set.range.get(lens().id);
                float z = Math.max(r[0], Math.min(r[1], zoom * factor));
                // light up the button whose lens is in use
                List<Lens> all = set.side(front);
                String id = lens().id;
                int best = index;
                float bz = -1;
                for (int i = 0; i < all.size(); i++) {
                    Lens l = all.get(i);
                    if (l.id.equals(id) && l.zoom <= z + .001f && l.zoom > bz) { best = i; bz = l.zoom; }
                }
                index = best;
                moveTo(z);
            }
        });
    }

    private void moveTo(float z) {
        zoom = z;
        if (device == null || !lens().id.equals(openId)) {
            close();
            retries = 0;
            open();
            return;
        }
        if (touchActive) { clearTouch(); host.focus(3); }
        announce();
        repeat();
    }

    // ---------------------------------------------------------------- requests

    void setLook(final Look l) { h.post(new Runnable() { @Override public void run() { look = l; repeat(); } }); }
    void setFlash(final int f) { h.post(new Runnable() { @Override public void run() { flash = f; repeat(); } }); }
    /** before start(): just remember it */
    void setFlashQuiet(int f) { flash = f; }
    void setEv(final float ev) { h.post(new Runnable() { @Override public void run() { userEv = ev; repeat(); } }); }

    private boolean has(CameraCharacteristics.Key<int[]> k, int v) {
        int[] a = info.get(k);
        if (a != null) for (int x : a) if (x == v) return true;
        return false;
    }
    private boolean hasFlash() { return Boolean.TRUE.equals(info.get(CameraCharacteristics.FLASH_INFO_AVAILABLE)); }

    private void apply(CaptureRequest.Builder b) {
        b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
        int ae = CaptureRequest.CONTROL_AE_MODE_ON;
        if (hasFlash() && flash == FLASH_AUTO) ae = CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH;
        if (hasFlash() && flash == FLASH_ON) ae = CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH;
        b.set(CaptureRequest.CONTROL_AE_MODE, ae);
        Range<Integer> er = info.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
        Rational step = info.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP);
        if (er != null && step != null && step.floatValue() > 0) {
            int steps = Math.round((look.cameraEv + userEv) / step.floatValue());
            b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, Math.max(er.getLower(), Math.min(er.getUpper(), steps)));
        }
        b.set(CaptureRequest.CONTROL_AE_LOCK, aeLocked || exposing != null);
        b.set(CaptureRequest.CONTROL_AWB_LOCK, exposing != null);
        b.set(CaptureRequest.CONTROL_AWB_MODE, has(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES, look.awb) ? look.awb : Look.AWB_AUTO);
        int af = CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE;
        if (touchActive && canTouchFocus()) af = CaptureRequest.CONTROL_AF_MODE_AUTO;
        if (!has(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES, af)) af = CaptureRequest.CONTROL_AF_MODE_OFF;
        b.set(CaptureRequest.CONTROL_AF_MODE, af);
        if (touchActive) {
            if (canTouchFocus()) b.set(CaptureRequest.CONTROL_AF_REGIONS, region);
            if (count(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) > 0) b.set(CaptureRequest.CONTROL_AE_REGIONS, region);
        }
        float[] r = set.range.get(openId);
        if (r[2] == 1 && ZOOM != null) b.set(ZOOM, zoom);
        else b.set(CaptureRequest.SCALER_CROP_REGION, crop());
    }

    private Rect crop() {
        Rect a = info.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        float z = set.range.get(openId)[2] == 1 ? 1 : zoom;
        int w = Math.round(a.width() / z), hh = Math.round(a.height() / z), x = (a.width() - w) / 2, y = (a.height() - hh) / 2;
        return new Rect(x, y, x + w, y + hh);
    }

    private int count(CameraCharacteristics.Key<Integer> k) { Integer i = info.get(k); return i == null ? 0 : i; }
    private boolean canTouchFocus() {
        return count(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) > 0 && has(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES, CaptureRequest.CONTROL_AF_MODE_AUTO);
    }

    private CaptureRequest.Builder liveRequest() throws Exception {
        CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
        b.addTarget(preview);
        apply(b);
        return b;
    }

    private void repeat() {
        if (session == null || device == null) return;
        try { session.setRepeatingRequest(liveRequest().build(), live, h); }
        catch (Exception e) { retry(word(e)); }
    }

    private void once(CaptureRequest.Key<Integer> trigger, int value) throws Exception {
        CaptureRequest.Builder b = liveRequest();
        b.set(trigger, value);
        session.capture(b.build(), live, h);
    }

    // ---------------------------------------------------------------- touch focus

    /** x, y in viewfinder coordinates 0..1. lock keeps focus and exposure until the next touch. */
    void focusAt(final float x, final float y, final boolean lock) {
        h.post(new Runnable() {
            @Override public void run() {
                if (session == null || stage != IDLE) return;
                Integer so = info.get(CameraCharacteristics.SENSOR_ORIENTATION);
                float[] p = Rot.displayToSensor(x, y, so == null ? 90 : so, front);
                Rect c = crop();
                // the 4:3 picture is a centred part of the sensor
                float cw = Math.min(c.width(), c.height() * 4f / 3), ch = Math.min(c.height(), c.width() * 3f / 4);
                float cx = c.centerX() + (p[0] - .5f) * cw, cy = c.centerY() + (p[1] - .5f) * ch;
                int half = Math.round(Math.min(cw, ch) * .06f);
                int l = clamp(Math.round(cx) - half, c.left, c.right - 2 * half), t = clamp(Math.round(cy) - half, c.top, c.bottom - 2 * half);
                region = new MeteringRectangle[]{new MeteringRectangle(new Rect(l, t, l + 2 * half, t + 2 * half), 1000)};
                h.removeCallbacks(release);
                aeLocked = false;
                touchActive = true;
                touchDone = false;
                lockWanted = lock;
                touchAt = now();
                host.focus(0);
                try {
                    if (canTouchFocus()) {
                        once(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_CANCEL);
                        repeat();
                        once(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START);
                    } else repeat();                 // fixed-focus lens: set the exposure there
                } catch (Exception e) {
                    focusDone(false);
                }
            }
        });
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    private void focusDone(boolean ok) {
        touchDone = true;
        if (lockWanted) {
            aeLocked = true;
            repeat();
            host.focus(ok ? 4 : 2);
        } else {
            host.focus(ok ? 1 : 2);
            h.postDelayed(release, 10000);
        }
    }

    private final Runnable release = new Runnable() {
        @Override public void run() {
            if (!touchActive || lockWanted) return;
            if (stage != IDLE) { h.postDelayed(this, 1500); return; }
            autoFocus();
        }
    };

    /** Back to continuous autofocus over the whole picture. */
    private void autoFocus() {
        boolean had = canTouchFocus();
        try { if (session != null && had) once(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_CANCEL); } catch (Exception e) { /* repeat() below recovers */ }
        clearTouch();
        repeat();
        host.focus(3);
    }

    private void clearTouch() {
        h.removeCallbacks(release);
        touchActive = touchDone = lockWanted = aeLocked = false;
        region = null;
    }

    // ---------------------------------------------------------------- taking the photo

    void shoot(final Shot s) {
        h.post(new Runnable() {
            @Override public void run() {
                if (session == null || stage != IDLE) { host.shotFailed(session == null ? "The camera is still starting." : stage == EXPOSE ? "Still taking the long exposure." : null); return; }
                want = s;
                look = s.look;
                s.flash = flash;
                stage = SETTLE;
                earliest = now() + (s.settle ? 380 : 0);
                deadline = now() + (s.settle ? 1500 : 900);
                repeat();
                final Shot mine = s;
                h.postDelayed(new Runnable() { @Override public void run() { if (want == mine) fire(); } }, 4000);   // whatever happens, take it
            }
        });
    }

    private final CameraCaptureSession.CaptureCallback live = new CameraCaptureSession.CaptureCallback() {
        @Override public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest rq, TotalCaptureResult r) {
            if (s != session) return;
            Long e = r.get(CaptureResult.SENSOR_EXPOSURE_TIME);
            Integer iso = r.get(CaptureResult.SENSOR_SENSITIVITY), ae = r.get(CaptureResult.CONTROL_AE_STATE), af = r.get(CaptureResult.CONTROL_AF_STATE);
            Integer boost = R_BOOST == null ? null : r.get(R_BOOST);
            if (e != null) lastExp = e;
            if (iso != null) lastIso = iso;
            lastBoost = boost == null ? 100 : boost;
            lastAe = ae == null ? -1 : ae;
            retries = 0;
            if (frames++ % 10 == 0) host.info(describe(r));

            if (touchActive && !touchDone) {
                long age = now() - touchAt;
                if (!canTouchFocus()) { if (age > 500) focusDone(true); }
                else if (af != null && age > 80 && af == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED) focusDone(true);
                else if (af != null && age > 80 && af == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED) focusDone(false);
                else if (age > 2500) focusDone(false);
            }
            if (stage == SETTLE) {
                boolean aeOk = lastAe != CaptureResult.CONTROL_AE_STATE_SEARCHING && lastAe != CaptureResult.CONTROL_AE_STATE_PRECAPTURE;
                boolean afOk = touchActive ? touchDone : af == null || (af != CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN && af != CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN);
                long t = now();
                if (t >= earliest && ((aeOk && afOk) || t >= deadline)) {
                    boolean fl = want.look.exposeMs == 0 && hasFlash() && (flash == FLASH_ON || (flash == FLASH_AUTO && lastAe == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED));
                    if (!fl) fire();
                    else {
                        stage = PRECAPTURE;
                        sawPre = false;
                        deadline = t + 2500;
                        try { once(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER, CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER_START); }
                        catch (Exception x) { fire(); }
                    }
                }
            } else if (stage == PRECAPTURE) {
                if (lastAe == CaptureResult.CONTROL_AE_STATE_PRECAPTURE) sawPre = true;
                else if (sawPre || now() > deadline || now() > deadline - 1800 && lastAe == CaptureResult.CONTROL_AE_STATE_CONVERGED) fire();
            }
        }
    };

    private void fire() {
        final Shot s = want;
        boolean flashed = stage == PRECAPTURE;
        stage = IDLE;
        want = null;
        if (s == null) return;
        if (session == null || device == null) { host.shotFailed("The camera closed before the photo was taken."); return; }
        if (s.look.exposeMs > 0) { stage = EXPOSE; exposing = s; repeat(); }      // hold brightness and colour for all frames
        try {
            CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            b.addTarget(reader.getSurface());
            apply(b);
            Integer so = info.get(CameraCharacteristics.SENSOR_ORIENTATION);
            b.set(CaptureRequest.JPEG_ORIENTATION, Rot.jpegOrientation(so == null ? 90 : so, s.deviceDeg, front));
            b.set(CaptureRequest.JPEG_QUALITY, (byte) (exposing == s ? 92 : 98));
            if (has(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES, CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY))
                b.set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY);
            int edge = s.look.crisp ? CaptureRequest.EDGE_MODE_HIGH_QUALITY : CaptureRequest.EDGE_MODE_FAST;
            if (has(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES, edge)) b.set(CaptureRequest.EDGE_MODE, edge);
            if (has(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON))
                b.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON);
            s.time = System.currentTimeMillis();
            s.front = front;
            if (exposing == s) {
                slowShutter(b);
                if (!touchActive) once(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START);   // no refocusing halfway
                frame = b.build();
                s.begun = now();
                s.until = s.begun + s.look.exposeMs;
                nextFrame.run();
            } else send(b.build(), s);
            if (flashed) once(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER, 2 /* CANCEL */);
        } catch (Exception e) {
            if (exposing == s) endExposure();
            if (s.sent > 0) { s.sent--; s.out--; inFlight.remove(s); }
            host.shotFailed("The camera could not take that photo. " + word(e));
        }
    }

    private void send(CaptureRequest q, final Shot s) throws Exception {
        final boolean first = s.sent == 0;
        s.sent++; s.out++;
        inFlight.add(s);
        session.capture(q, new CameraCaptureSession.CaptureCallback() {
            @Override public void onCaptureStarted(CameraCaptureSession cs, CaptureRequest rq, long ts, long no) { if (first) host.shutter(s); }
            @Override public void onCaptureFailed(CameraCaptureSession cs, CaptureRequest rq, CaptureFailure f) {
                if (inFlight.remove(s)) arrived(s, null, "The camera could not take that photo. Try again.");
            }
        }, h);
    }

    /** One picture of a shot came back, or was lost (data = null). */
    private void arrived(Shot s, byte[] data, String why) {
        s.out--;
        if (data != null) s.got++;
        if (s == exposing && wantsMore(s)) {
            if (data != null) host.jpeg(data, s, false);
            nextFrame.run();
            return;
        }
        boolean last = s.out == 0;
        if (last && s == exposing) endExposure();
        if (data != null) host.jpeg(data, s, last);
        else if (last && s.got > 0) host.jpeg(null, s, true);
        else if (last) host.shotFailed(why);
    }

    // ---------------------------------------------------------------- long exposure

    /*
     * A phone has no filter to put in front of the lens, and a shutter that stays open for seconds would turn a bright
     * scene white. So the time is split into many frames of normal brightness, which StillRenderer adds up.
     */

    private static boolean wantsMore(Shot s) { return s.sent < FRAMES && (s.sent < MIN_FRAMES || now() < s.until); }

    /** Keeps three frames on their way and spreads them evenly over the time. */
    private final Runnable nextFrame = new Runnable() {
        @Override public void run() {
            h.removeCallbacks(this);
            Shot s = exposing;
            if (s == null) return;
            try {
                while (wantsMore(s) && s.out < 3) {
                    long wait = s.begun + (long) s.sent * s.look.exposeMs / FRAMES - now();
                    if (wait > 0) { h.postDelayed(this, wait); return; }
                    send(frame, s);
                }
            } catch (Exception e) {
                if (inFlight.remove(s)) s.out--;
                s.sent = FRAMES;                    // the camera is in trouble: finish with what is there
            }
            if (s.out == 0 && !wantsMore(s)) finishExposure(s);
        }
    };

    private void finishExposure(Shot s) {
        endExposure();
        if (s.got > 0) host.jpeg(null, s, true); else host.shotFailed("The camera could not take that photo. Try again.");
    }

    /** No more frames; the photo is made from the ones already taken. */
    private void cutShort() {
        Shot s = exposing;
        if (s == null) return;
        s.sent = FRAMES;
        if (s.out == 0) finishExposure(s);
    }

    private void endExposure() {
        exposing = null;
        frame = null;
        h.removeCallbacks(nextFrame);
        if (stage == EXPOSE) stage = IDLE;
        try { if (session != null && !touchActive) once(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_CANCEL); } catch (Exception e) { /* repeat() below recovers */ }
        repeat();
    }

    /** Lowest ISO and the longest time that keep the brightness: smoother movement, less noise. */
    private void slowShutter(CaptureRequest.Builder b) {
        b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);       // never the flash
        if (lastExp <= 0 || lastIso <= 0 || !has(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES, 1 /* MANUAL_SENSOR */)) return;
        Range<Integer> ir = info.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
        if (ir == null) return;
        long[] v = slowPlan(lastExp, lastIso, ir.getLower(), FRAME_NS);
        b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF);
        b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, v[0]);
        b.set(CaptureRequest.SENSOR_SENSITIVITY, (int) v[1]);
        if (BOOST != null && lastBoost != 100) b.set(BOOST, lastBoost);
    }

    /** Same brightness, longer time. Returns {exposure ns, iso}. */
    static long[] slowPlan(long exp, int iso, int minIso, long maxExp) {
        double light = (double) exp * iso;
        long t = Math.max(exp, Math.min(maxExp, Math.round(light / minIso)));
        return new long[]{t, Math.max(minIso, Math.round(light / t))};
    }

    private final ImageReader.OnImageAvailableListener onImage = new ImageReader.OnImageAvailableListener() {
        @Override public void onImageAvailable(ImageReader r) {
            Image im = null;
            byte[] data = null;
            try {
                im = r.acquireNextImage();
                if (im == null) return;
                ByteBuffer b = im.getPlanes()[0].getBuffer();
                data = new byte[b.remaining()];
                b.get(data);
            } catch (RuntimeException e) {
                data = null;
            } finally {
                if (im != null) im.close();
            }
            Shot s = inFlight.poll();
            if (s != null) arrived(s, data, "The photo could not be read.");
            if (!running && inFlight.isEmpty()) { h.removeCallbacks(lateClose); close(); }
        }
    };

    private String describe(TotalCaptureResult r) {
        StringBuilder b = new StringBuilder();
        String active = R_ACTIVE == null ? null : r.get(R_ACTIVE);
        Float eq = set.eq.get(active != null && set.eq.containsKey(active) ? active : openId);
        if (eq != null && eq > 0) b.append(Math.round(eq)).append(" mm lens");
        Float f = r.get(CaptureResult.LENS_APERTURE);
        if (f != null && f > 0) b.append(b.length() > 0 ? "   " : "").append(String.format(Locale.US, "f/%.1f", f));
        if (lastExp > 0) b.append("   ").append(lastExp >= 400000000L ? String.format(Locale.US, "%.1f s", lastExp / 1e9) : "1/" + Math.round(1e9 / lastExp));
        if (lastIso > 0) b.append("   ISO ").append(Math.round(lastIso * lastBoost / 100f));
        return b.toString();
    }

    private static long now() { return android.os.SystemClock.uptimeMillis(); }
}
