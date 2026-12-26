package com.pro10.camera;

/** One pro preset: how the camera shoots (exposure, white balance, shutter, noise) and how the picture is graded. */
final class Look {
    // indices into p[], same order as the #defines in grade.frag
    static final int EV = 0, TEMP = 1, TINT = 2, CONTRAST = 3, HILITE = 4, SHADE = 5, WHITE = 6, BLACK = 7, FADE = 8,
            SAT = 9, VIB = 10, CLARITY = 11, SHARP = 12, GRAIN = 13, VIGN = 14, GLOW = 15, SKIN = 16, MONO = 17, COUNT = 18;
    // colour bands
    static final int RED = 0, ORANGE = 1, YELLOW = 2, GREEN = 3, AQUA = 4, BLUE = 5, PURPLE = 6, MAGENTA = 7;
    // values of CaptureRequest.CONTROL_AWB_MODE
    static final int AWB_AUTO = 1, AWB_DAYLIGHT = 5;
    static final int BLUR_OFF = 0, BLUR_PERSON = 1, BLUR_OBJECT = 2;

    final String name, note;
    final int accent;
    /** camera side */
    float cameraEv = 0f;
    int awb = AWB_AUTO;
    long shutterNs = 0;       // 0 = automatic
    boolean crisp = true;     // in-camera edge enhancement
    int blur = BLUR_OFF;
    float blurAmt = .55f;
    /** grade side */
    final float[] p = new float[COUNT];
    final float[] band = new float[24];
    float[] shadow = {0, 0, 0}, high = {0, 0, 0}, mono = {.3f, .59f, .11f}, glow = {1, .9f, .8f};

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
        Look natural = new Look("Natural", "True colour, clean detail", 0xFFEDE8DC)
                .s(HILITE, -.12).s(SHADE, .12).s(CONTRAST, .08).s(VIB, .08).s(CLARITY, .18).s(SHARP, .25);

        Look portrait = new Look("Portrait", "+0.3 EV, soft skin, blurred background", 0xFFFF9C86)
                .s(TEMP, .10).s(TINT, .04).s(HILITE, -.22).s(SHADE, .28).s(CONTRAST, .06).s(VIB, .10).s(SKIN, .62)
                .s(GLOW, .10).s(VIGN, .10).s(FADE, .012)
                .b(RED, 4, -.06, .04).b(ORANGE, -1, -.05, .10).b(YELLOW, -8, -.18, .02).b(GREEN, 10, -.30, -.04)
                .split(.004, -.002, .008, .020, .006, -.014);
        portrait.cameraEv = .3f; portrait.crisp = false; portrait.blur = BLUR_PERSON;

        Look golden = new Look("Golden Hour", "Daylight white balance, -0.3 EV, warm glow", 0xFFFFB340)
                .s(TEMP, .30).s(TINT, .05).s(HILITE, -.25).s(SHADE, .30).s(CONTRAST, .20).s(VIB, .18).s(CLARITY, .10)
                .s(GLOW, .28).s(VIGN, .14)
                .b(RED, 6, .06, .02).b(ORANGE, 2, .10, .06).b(YELLOW, -8, .10, .04).b(GREEN, -18, -.18, 0).b(BLUE, -6, -.12, -.04)
                .split(.018, -.004, -.016, .040, .016, -.040);
        golden.cameraEv = -.3f; golden.awb = AWB_DAYLIGHT; golden.glow = new float[]{1f, .72f, .38f};

        Look night = new Look("Night City", "-0.7 EV holds the lights, neon colour", 0xFF8C7BFF)
                .s(TEMP, -.16).s(TINT, .10).s(HILITE, -.40).s(SHADE, .55).s(CONTRAST, .30).s(BLACK, .02).s(VIB, .28).s(CLARITY, .22)
                .s(GLOW, .42).s(VIGN, .18)
                .b(RED, -4, -.02, .02).b(ORANGE, -4, -.10, -.02).b(YELLOW, -12, -.22, 0).b(GREEN, 30, -.20, 0)
                .b(AQUA, 6, .18, .04).b(BLUE, 8, .22, .06).b(PURPLE, 6, .20, .06).b(MAGENTA, 0, .22, .06)
                .split(-.018, .000, .048, .018, -.006, .012);
        night.cameraEv = -.7f; night.glow = new float[]{1f, .55f, .75f};

        Look cinema = new Look("Cinema", "-0.3 EV, teal shadows, warm skin", 0xFF27C2B4)
                .s(HILITE, -.32).s(SHADE, .10).s(CONTRAST, .34).s(FADE, .035).s(SAT, -.10).s(VIB, .06).s(CLARITY, .12)
                .s(GLOW, .18).s(GRAIN, .030).s(VIGN, .22)
                .b(RED, 8, .04, 0).b(ORANGE, -2, .12, .05).b(YELLOW, -14, -.12, 0).b(GREEN, 42, -.38, -.06)
                .b(AQUA, 2, .06, -.04).b(BLUE, -20, -.02, -.06).b(PURPLE, -20, -.25, 0)
                .split(-.050, .012, .036, .038, .010, -.034);
        cinema.cameraEv = -.3f; cinema.crisp = false; cinema.glow = new float[]{1f, .62f, .40f};

        Look land = new Look("Landscape", "Deep skies, vivid greens, extra detail", 0xFF46A6FF)
                .s(HILITE, -.45).s(SHADE, .32).s(CONTRAST, .20).s(SAT, .06).s(VIB, .32).s(CLARITY, .36).s(SHARP, .35).s(VIGN, .06)
                .b(RED, 0, .06, 0).b(ORANGE, 0, .04, .02).b(YELLOW, 6, .10, .02).b(GREEN, 8, .16, -.05)
                .b(AQUA, 6, .14, -.08).b(BLUE, -3, .16, -.14).b(PURPLE, -6, .04, 0)
                .split(-.004, .002, .010, .010, .004, -.008);
        land.cameraEv = -.3f;

        Look retro = new Look("Retro Film", "Faded blacks, warm light, fine grain", 0xFFE0935A)
                .s(TEMP, .12).s(TINT, -.05).s(HILITE, -.30).s(SHADE, .16).s(CONTRAST, .16).s(WHITE, 1.03).s(FADE, .085).s(SAT, -.14)
                .s(GRAIN, .075).s(GLOW, .26).s(VIGN, .20)
                .b(RED, 8, .06, -.02).b(ORANGE, 2, .02, .02).b(YELLOW, -6, .02, 0).b(GREEN, -14, -.26, -.03)
                .b(AQUA, 10, -.20, 0).b(BLUE, -16, -.20, .02).b(PURPLE, 0, -.25, 0)
                .split(-.010, .014, .014, .040, .018, -.040);
        retro.crisp = false; retro.glow = new float[]{1f, .45f, .22f};

        Look street = new Look("Street B&W", "Red-filter contrast, real grain", 0xFFB9BEC6)
                .s(MONO, 1).s(HILITE, -.22).s(SHADE, .06).s(CONTRAST, .62).s(BLACK, .022).s(CLARITY, .50).s(SHARP, .40)
                .s(GRAIN, .085).s(VIGN, .24);
        street.cameraEv = -.3f; street.mono = new float[]{.52f, .40f, .08f};

        Look food = new Look("Food", "+0.3 EV, rich reds, clean whites", 0xFFFF5F52)
                .s(TEMP, .07).s(TINT, .03).s(HILITE, -.15).s(SHADE, .34).s(CONTRAST, .20).s(WHITE, .985).s(SAT, .05).s(VIB, .22)
                .s(CLARITY, .26).s(SHARP, .40).s(VIGN, .08)
                .b(RED, 3, .16, .03).b(ORANGE, -1, .14, .06).b(YELLOW, -4, .12, .05).b(GREEN, 6, .08, .02)
                .b(AQUA, 0, -.20, 0).b(BLUE, 0, -.28, 0)
                .split(.010, .000, -.008, .010, .005, -.010);
        food.cameraEv = .3f;

        Look action = new Look("Action", "1/1000 s shutter freezes movement", 0xFFC3F03A)
                .s(HILITE, -.20).s(SHADE, .24).s(CONTRAST, .30).s(BLACK, .012).s(SAT, .04).s(VIB, .22).s(CLARITY, .36).s(SHARP, .50)
                .b(ORANGE, 0, .02, .02).b(GREEN, 4, .06, 0).b(BLUE, -2, .10, -.05);
        action.shutterNs = 1000000L;

        return new Look[]{natural, portrait, golden, night, cinema, land, retro, street, food, action};
    }
}
