package com.pro10.camera;

/**
 * All the turning and mirroring in one place.
 * "Display" = what the portrait viewfinder shows, x right, y down, 0..1.
 * "Upright" = the photo as you would look at it, for the way the phone is held (deg = clockwise turn of the phone).
 */
final class Rot {
    static float[] displayToUpright(float x, float y, int deg) {
        switch (deg) {
            case 90: return new float[]{1 - y, x};
            case 180: return new float[]{1 - x, 1 - y};
            case 270: return new float[]{y, 1 - x};
            default: return new float[]{x, y};
        }
    }

    /** GL texture coordinates of the live frame (v up) -> upright, column-major 3x3. */
    static float[] liveUvToUpright(int deg) {
        switch (deg) {
            case 90: return new float[]{0, 1, 0, 1, 0, 0, 0, 0, 1};
            case 180: return new float[]{-1, 0, 0, 0, 1, 0, 1, 0, 1};
            case 270: return new float[]{0, -1, 0, -1, 0, 0, 1, 1, 1};
            default: return new float[]{1, 0, 0, 0, -1, 0, 0, 1, 1};
        }
    }

    /** Upright (first row = top) -> GL texture coordinates of the live frame, column-major 4x4. */
    static float[] uprightToLiveUv(int deg) {
        switch (deg) {
            case 90: return new float[]{0, 1, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
            case 180: return new float[]{-1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 1, 0, 0, 1};
            case 270: return new float[]{0, -1, 0, 0, -1, 0, 0, 0, 0, 0, 1, 0, 1, 1, 0, 1};
            default: return new float[]{1, 0, 0, 0, 0, -1, 0, 0, 0, 0, 1, 0, 0, 1, 0, 1};
        }
    }

    /** Output pixel of a JPEG that must be turned clockwise by deg -> stored pixel, column-major 4x4. */
    static float[] turnJpeg(int deg) {
        switch (deg) {
            case 90: return new float[]{0, -1, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0, 0, 1, 0, 1};
            case 180: return new float[]{-1, 0, 0, 0, 0, -1, 0, 0, 0, 0, 1, 0, 1, 1, 0, 1};
            case 270: return new float[]{0, 1, 0, 0, -1, 0, 0, 0, 0, 0, 1, 0, 1, 0, 0, 1};
            default: return Pipeline.ID;
        }
    }

    /** Display point -> sensor image point (x right, y down on the unrotated sensor). */
    static float[] displayToSensor(float x, float y, int sensorOrientation, boolean front) {
        if (front) x = 1 - x;
        switch (sensorOrientation) {
            case 90: return new float[]{y, 1 - x};
            case 180: return new float[]{1 - x, 1 - y};
            case 270: return new float[]{1 - y, x};
            default: return new float[]{x, y};
        }
    }

    static int jpegOrientation(int sensorOrientation, int deviceDeg, boolean front) {
        return ((sensorOrientation + (front ? -deviceDeg : deviceDeg)) % 360 + 360) % 360;
    }
}
