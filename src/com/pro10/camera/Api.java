package com.pro10.camera;

import android.hardware.camera2.CameraCharacteristics;
import java.util.Collection;
import java.util.Collections;

/** Public Android features newer than the SDK this was compiled with, looked up by name. */
final class Api {
    static Object key(Class<?> owner, String name) {
        try { return owner.getField(name).get(null); } catch (Exception e) { return null; }
    }

    @SuppressWarnings("unchecked")
    static Collection<String> physicalIds(CameraCharacteristics c) {
        try { return (Collection<String>) CameraCharacteristics.class.getMethod("getPhysicalCameraIds").invoke(c); }
        catch (Exception e) { return Collections.emptySet(); }
    }
}
