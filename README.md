# Pro10 Camera

An Android camera app with five one-tap filters. Tap one and it sets the camera, applies the look and takes the photo.
Made for the Galaxy S24 Ultra; needs Android 10 or later.

![Pro10 Camera](docs/preview.jpg)

**Install:** download [`release/Pro10-Camera.apk`](release/Pro10-Camera.apk) on the phone and open it.

> Version 1.0 has been tested on a desktop against a simulated phone, not yet on a real device.

## What it does

- **Five filters:**
  - **Anime** redraws the picture in flat colours with ink lines and bright skies.
  - **Pastel** gives soft light and powder colours.
  - **ND Filter** takes a 2.5 second long exposure, even in daylight: water turns smooth and traffic blurs. Hold the phone still; small hand movements are evened out.
  - **Auto Tone** measures each picture and corrects exposure, contrast and colour cast.
  - **Mist Glow** makes lights glow and skin soft, and blurs the background behind a person.
- **All cameras:** .6x, 1x, 2x, 3x, 5x, 10x and front, plus pinch zoom
- **Touch autofocus:** touch an object to focus and meter there, hold to lock
- **Background blur:** Person or Object, live and in the saved photo, with a strength slider
- **Private:** asks only for the camera permission and has no internet access

## Build

On Ubuntu, with JDK 9 to 21:

```
sudo apt install aapt apksigner zipalign dalvik-exchange android-sdk-platform-23
KEYSTORE_PASS=your-password ./build.sh
```

The result is `out/Pro10-Camera.apk`. The signing key is not in this repo. An update installs over an existing copy only when it is signed with the same key.

## Where things are

- `src/`: Java source. Every filter and its settings are in `Look.java`; `AutoTone.java` measures the picture and `Align.java` lines up the frames of a long exposure.
- `assets/gl/`: shaders for the filters and the blur
- `assets/seg.bin`: person detection model, converted by `tools/convert_model.py` from MediaPipe Selfie Segmentation (Apache License 2.0)
- `test/`: desktop tests that run the app's code against stand-ins for Android

The photos in the preview are from Unsplash, by [Rachel Davis](https://unsplash.com/photos/tn2rBnvIl9I), [Andrew Coelho](https://unsplash.com/photos/VB-w_3dnyvI) and [Matthew Wiebe](https://unsplash.com/photos/2Ts5HnA67k8).
