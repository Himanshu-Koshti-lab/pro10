package com.pro10.camera;

/** Everything decided at the moment the shutter is pressed. */
final class Shot {
    Look look;
    int blur;
    float blurAmt;
    float spotX = .5f, spotY = .5f;   // display coordinates
    boolean spotSet;
    float spotR = .18f;
    int deviceDeg;
    boolean front;
    int flash;
    long time;
    /** the look was chosen this instant, so let exposure and colour settle first */
    boolean settle;
    /** the blur came with the filter, nobody asked for a person */
    boolean blurAuto;

    // frames, counted by CameraEngine: one for a photo, many for a long exposure
    int sent, out, got;
    long begun, until;
}
