package com.pro10.camera;

import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.util.Range;
import android.util.SizeF;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** One button in the lens row: which camera to open and how far to zoom it. */
final class Lens {
    final String id;
    final float zoom;
    /** what the button says, relative to the main camera */
    final float label;
    final boolean front;

    Lens(String id, float zoom, float label, boolean front) { this.id = id; this.zoom = zoom; this.label = label; this.front = front; }

    static String text(float v) {
        if (Math.abs(v - Math.round(v)) < .05f) return String.valueOf(Math.round(v));
        String s = String.format(Locale.US, "%.1f", v);
        return s.startsWith("0") ? s.substring(1) : s;
    }

    /** Finds every camera the phone offers to apps. */
    static final class Set {
        final List<Lens> back = new ArrayList<Lens>(), front = new ArrayList<Lens>();
        /** 35 mm equivalent focal length per camera id, physical ones included */
        final Map<String, Float> eq = new HashMap<String, Float>();
        final Map<String, CameraCharacteristics> info = new HashMap<String, CameraCharacteristics>();
        final Map<String, float[]> range = new HashMap<String, float[]>();

        List<Lens> side(boolean f) { return f ? front : back; }
        int home(boolean f) {
            List<Lens> l = side(f);
            int best = 0;
            for (int i = 0; i < l.size(); i++) if (Math.abs(l.get(i).label - 1) < Math.abs(l.get(best).label - 1)) best = i;
            return best;
        }
    }

    @SuppressWarnings("unchecked")
    static float[] zoomRange(CameraCharacteristics c) {
        Range<Float> r = null;
        CameraCharacteristics.Key<Range<Float>> k = (CameraCharacteristics.Key<Range<Float>>) Api.key(CameraCharacteristics.class, "CONTROL_ZOOM_RATIO_RANGE");
        if (k != null) try { r = c.get(k); } catch (RuntimeException e) { r = null; }
        if (r != null) return new float[]{r.getLower(), r.getUpper(), 1};
        Float d = c.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
        return new float[]{1, d == null ? 1 : Math.max(1, d), 0};
    }

    static float equivalent(CameraCharacteristics c) {
        float[] f = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        SizeF s = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        if (f == null || f.length == 0 || s == null || s.getWidth() <= 0) return 0;
        return (float) (f[0] * 43.27 / Math.sqrt(s.getWidth() * s.getWidth() + s.getHeight() * s.getHeight()));
    }

    static Set discover(CameraManager m) throws Exception {
        Set set = new Set();
        List<String> back = new ArrayList<String>(), front = new ArrayList<String>();
        for (String id : m.getCameraIdList()) {
            CameraCharacteristics c = m.getCameraCharacteristics(id);
            Integer facing = c.get(CameraCharacteristics.LENS_FACING);
            int[] caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
            boolean normal = false;
            if (caps != null) for (int v : caps) if (v == 0) normal = true;
            if (facing == null || !normal) continue;          // depth-only sensors
            set.info.put(id, c);
            set.eq.put(id, equivalent(c));
            set.range.put(id, zoomRange(c));
            if (facing == CameraCharacteristics.LENS_FACING_BACK) back.add(id);
            else if (facing == CameraCharacteristics.LENS_FACING_FRONT) front.add(id);
            for (String p : Api.physicalIds(c)) if (!set.eq.containsKey(p)) {
                try { set.eq.put(p, equivalent(m.getCameraCharacteristics(p))); } catch (Exception e) { /* hidden by the maker */ }
            }
        }
        if (!back.isEmpty()) fill(set, set.back, back, false, new float[]{2, 3, 5, 10});
        if (!front.isEmpty()) fill(set, set.front, front, true, new float[]{2});
        return set;
    }

    private static void fill(Set set, List<Lens> out, Collection<String> ids, boolean front, float[] steps) {
        String main = ids.iterator().next();
        float[] r = set.range.get(main);
        float base = set.eq.get(main);
        // wider than 1x: through the main camera if it can, else a separate ultra-wide camera
        if (r[0] < .95f) out.add(new Lens(main, r[0], r[0], front));
        else {
            Lens wide = null;
            for (String id : ids) {
                float q = set.eq.get(id) / base;
                if (!id.equals(main) && q > .2f && q < .92f && (wide == null || q < wide.label)) wide = new Lens(id, 1, q, front);
            }
            if (wide != null) out.add(wide);
        }
        out.add(new Lens(main, 1, 1, front));
        // longer lenses: the main camera hands over to the 3x and 5x lenses by itself as the zoom goes up
        float reach = 1;
        for (float s : steps) if (s <= r[1] + .01f) { out.add(new Lens(main, s, s, front)); reach = s; }
        for (String id : ids) {
            float q = set.eq.get(id) / base;
            if (!id.equals(main) && q > reach * 1.3f) { out.add(new Lens(id, 1, q, front)); reach = q; }
        }
    }
}
