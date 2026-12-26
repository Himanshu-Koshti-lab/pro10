# Pro10 Camera

An Android camera app with five one-tap filters. Tap one and it sets the camera, applies the look and takes the photo.
Made for the Galaxy S24 Ultra; needs Android 10 or later.

![Pro10 Camera](docs/preview.jpg)

**Install:** download [`release/Pro10-Camera.apk`](release/Pro10-Camera.apk) on the phone and open it.

> Version 2.1 has been tested on an Android 17 emulator, not yet on a real phone. It installs over 2.0. If you still have 1.0, uninstall that first, because it was signed with another key. Your photos stay in the Gallery.

## What it does

- **Five filters:**
  - **Anime** lets a small AI model draw the picture again, on the phone itself. The preview shows a simple version; the finished drawing appears after the shot. On a phone that is too slow for the model, the photo keeps the simple version.
  - **Pastel** gives soft light and powder colours.
  - **ND Filter** takes a 2.5 second long exposure, even in daylight: water turns smooth and traffic blurs. Hold the phone still; small hand movements are evened out.
  - **Auto Tone** measures each picture and corrects exposure, contrast and colour cast.
  - **Mist Glow** makes lights glow and skin soft, and blurs the background behind a person.
- **All cameras:** .6x, 1x, 2x, 3x, 5x, 10x and front, plus pinch zoom
- **Touch autofocus:** touch an object to focus and meter there, hold to lock
- **Background blur:** Person or Object, live and in the saved photo, with a strength slider
- **Private:** asks only for the camera permission and has no internet access

## Build

With the Android SDK (build-tools and a platform) in `~/Android/Sdk` or `ANDROID_HOME`:

```
KEYSTORE_PASS=your-password ./build.sh
```

On Ubuntu it also works without the SDK, with JDK 9 to 21:

```
sudo apt install aapt apksigner zipalign dalvik-exchange android-sdk-platform-23
```

The result is `out/Pro10-Camera.apk`. The signing key, `pro10.keystore`, is not in this repo. An update installs over an existing copy only when it is signed with the same key, so `build.sh` stops when the key is missing. `NEW_KEY=1` makes a new one.

## Where things are

- `src/`: Java source. Every filter and its settings are in `Look.java`; `AutoTone.java` measures the picture and `Align.java` lines up the frames of a long exposure.
- `assets/gl/`: shaders for the filters and the blur
- `assets/seg.bin`: person detection model, converted by `tools/convert_model.py` from MediaPipe Selfie Segmentation (Apache License 2.0)
- `assets/draw.bin`: the anime drawing model, converted by `tools/convert_draw.py` from [animegan2-pytorch](https://github.com/bryandlee/animegan2-pytorch) (`face_paint_512_v2`, MIT License). `Painter.java` runs it with the shader `net.frag`.
- `test/`: desktop tests that run the app's code against stand-ins for Android

The photos in the preview are from Unsplash, by [Roberto Nickson](https://unsplash.com/photos/7BjmDICVloE), [Andrew Coelho](https://unsplash.com/photos/VB-w_3dnyvI) and [Matthew Wiebe](https://unsplash.com/photos/2Ts5HnA67k8).

## Licences of the models

The person detection model is under the Apache License 2.0. The drawing model is under the MIT License, but it builds on [AnimeGANv2](https://github.com/TachibanaYoshino/AnimeGANv2), which is free for **non-commercial use only**. Do not sell the app or show ads in it while it contains `draw.bin`. See [`assets/NOTICE.txt`](assets/NOTICE.txt).
