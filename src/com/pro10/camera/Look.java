package com.pro10.camera;

/** One filter: how the camera shoots (exposure, white balance, long exposure) and how the picture is graded. */
final class Look {
    // indices into p[], same order as the #defines in grade.frag
    static final int EV = 0, TEMP = 1, TINT = 2, CONTRAST = 3, HILITE = 4, SHADE = 5, WHITE = 6, BLACK = 7, FADE = 8,
            SAT = 9, VIB = 10, CLARITY = 11, SHARP = 12, GRAIN = 13, VIGN = 14, GLOW = 15, SKIN = 16, COUNT = 17;
    // colour bands
    static final int RED = 0, ORANGE = 1, YELLOW = 2, GREEN = 3, AQUA = 4, BLUE = 5, PURPLE = 6, MAGENTA = 7;
    // values of CaptureRequest.CONTROL_AWB_MODE
    static final int AWB_AUTO = 1;
    static final int BLUR_OFF = 0, BLUR_PERSON = 1, BLUR_OBJECT = 2;
    /** the filter a new installation starts with */
    static final int START = 3;

    final String name, note;
    final int accent;
    /** camera side */
    float cameraEv = 0f;
    int awb = AWB_AUTO;
    int exposeMs = 0;         // long exposure merged from many frames, 0 = one ordinary photo
    boolean crisp = true;     // in-camera edge enhancement
    int blur = BLUR_OFF;
    float blurAmt = .55f;
    /** grade side */
    boolean toon = false;     // redraw the picture in flat colours with ink lines first
    float auto = 0;           // how much of the corrections AutoTone measured to add, 0..1
    final float[] p = new float[COUNT];
    final float[] band = new float[24];
    float[] shadow = {0, 0, 0}, high = {0, 0, 0}, glow = {1, .9f, .8f};

    private Look(String name, String note, int accent) {
        this.name = name; this.note = note; this.accent = accent;
        p[WHITE] = 1f;
    }

    private Look s(int k, double v) { p[k] = (float) v; return this; }
    private Look b(int band, double hue, double sat, double lum) {
        this.band[band * 3] = (float) hue; this.band[band * 3 + 1] = (float) sat; this.band[band * 3 + 2] = (float) lum;
        return this;
    }
    private Look split(double sr, double sg, double sb, double hr, double hg, double hb) {
        shadow = new float[]{(float) sr, (float) sg, (float) sb};
        high = new float[]{(float) hr, (float) hg, (float) hb};
        return this;
    }

    static Look[] all() {
        Look anime = new Look("Anime", "Drawn by AI after the photo is taken", 0xFFFF7EB6)
                .s(EV, .20).s(HILITE, -.10).s(SHADE, .75).s(CONTRAST, -.06).s(FADE, .045).s(SAT, .02).s(VIB, .22).s(GLOW, .20)
                .b(RED, 0, -.02, .06).b(ORANGE, -2, -.06, .10).b(YELLOW, -3, 0, .08).b(GREEN, 4, .02, .14)
                .b(AQUA, 6, .06, .10).b(BLUE, -8, .04, .16).b(PURPLE, 4, -.04, .12).b(MAGENTA, 2, -.02, .10)
                .split(.010, .006, .024, .010, .006, .002);
        anime.crisp = false; anime.toon = true; anime.auto = .6f; anime.glow = new float[]{1f, .95f, .90f};

        Look pastel = new Look("Pastel", "+0.3 EV, soft light, powder colours", 0xFFFFB9C9)
                .s(EV, .52).s(HILITE, -.48).s(SHADE, 1.25).s(CONTRAST, -.26).s(FADE, .16).s(SAT, -.10).s(VIB, .46).s(CLARITY, -.12)
                .s(GLOW, .14).s(SKIN, .40)
                .b(RED, -10, -.20, .20).b(ORANGE, -3, -.12, .12).b(YELLOW, -4, -.14, .10).b(GREEN, 38, -.24, .30)
                .b(AQUA, 4, -.14, .16).b(BLUE, -8, -.12, .22).b(PURPLE, 6, -.06, .20).b(MAGENTA, 8, -.10, .18)
                .split(.046, .014, .062, .014, .000, .008);
        pastel.cameraEv = .3f; pastel.crisp = false; pastel.auto = .4f; pastel.glow = new float[]{1f, .90f, .94f};

        Look nd = new Look("ND Filter", "2.5 s long exposure, hold still", 0xFF6FC3FF)
                .s(HILITE, -.30).s(SHADE, .16).s(CONTRAST, .16).s(VIB, .14).s(CLARITY, .14).s(SHARP, .20)
                .b(BLUE, 0, .06, -.05).b(AQUA, 0, .04, -.03);
        nd.cameraEv = -.3f; nd.exposeMs = 2500;

        Look auto = new Look("Auto Tone", "Balances light and colour by itself", 0xFFEDE8DC)
                .s(CLARITY, .10).s(SHARP, .22);
        auto.auto = 1;

        Look mist = new Look("Mist Glow", "Glowing lights, soft skin, blurred background", 0xFFFFC36B)
                .s(TEMP, .05).s(HILITE, -.26).s(SHADE, .20).s(CONTRAST, .12).s(FADE, .03).s(VIB, .10).s(CLARITY, -.34)
                .s(GLOW, .52).s(SKIN, .50).s(GRAIN, .012).s(VIGN, .12)
                .b(RED, 3, 0, .02).b(ORANGE, -1, -.02, .05).b(GREEN, 12, -.20, -.02).b(BLUE, -8, -.06, -.02)
                .split(-.010, .004, .020, .024, .008, -.016);
        mist.cameraEv = -.3f; mist.crisp = false; mist.blur = BLUR_PERSON; mist.blurAmt = .4f; mist.glow = new float[]{1f, .80f, .60f};

        return new Look[]{anime, pastel, nd, auto, mist};
    }
}
