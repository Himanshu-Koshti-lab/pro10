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
}
