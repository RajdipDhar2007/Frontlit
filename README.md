<div align="center">

<img src="docs/images/icon.svg" width="96" alt="">

# Frontlit

**A selfie camera for Android with a proper photo timer, film looks, a screen flash and slow motion.**

[Download the APK](https://github.com/RajdipDhar2007/Frontlit/releases/latest) · [Privacy](PRIVACY.md) · [Build it yourself](#build-it-yourself)

[![Build](https://github.com/RajdipDhar2007/Frontlit/actions/workflows/build.yml/badge.svg)](https://github.com/RajdipDhar2007/Frontlit/actions/workflows/build.yml)

<img src="docs/images/screens.jpg" alt="Five screens: the viewfinder with a four-photo plan, the timer, the looks tray, and the screen lit up around the face during a countdown, and slow motion recording">

</div>

Prop the phone up, say how many photos you want and how far apart, press once, and pose. Frontlit takes them on the beat, lights your face with the screen before each one, and saves them at full quality.

## What it does

### Timer
Choose **1 to 100 photos**, **1 to 300 seconds apart**, with a wait of **up to 60 seconds** before the first. The timer draws your plan as a line and tells you when it will finish. While it runs there is a large countdown, ticks you can hear from across the room, and a ring that fills with each photo. Press stop at any moment and everything taken so far is kept.

### Looks
Thirteen of them, all shown live on your own face before you choose. Swipe the viewfinder to change look, hold it to compare with the original, and set the strength from 0 to 100%.

<img src="docs/images/looks.jpg" alt="The same portrait in all thirteen looks">

These are built the way film behaves, not as a colour laid on top. Each look has its own contrast curve per colour layer, tints in the shadows and highlights, and shifts to particular hues that leave skin alone. Grain is strongest in the midtones, bright edges glow red where film would, and highlights roll off gently.

### Screen flash
Selfie cameras rarely have a flash, so Frontlit uses the screen. It goes to full brightness and lights up around your face, giving your eyes and the exposure a moment to settle. Then the whole screen turns white as the photo is taken. In a series it does this for every photo. Choose white, warm or rose light, or leave it on automatic for dim rooms.

### Slow motion
Slow down selfie video 2 or 4 times, or 8 times on phones whose selfie camera films at 60 frames a second. When the camera cannot capture enough frames, Frontlit follows the movement between them and draws the missing ones, so the result plays at a smooth 30 frames a second. Looks and the screen light work here too.

### Everything else
- Photos from the full sensor at the highest resolution the camera gives apps, in 3:4, 9:16 or 1:1
- Tap to set exposure and fine-tune it, pinch to zoom, grid lines
- Volume buttons work as a shutter
- Photos save the way you see them, or flipped if you prefer
- Built-in gallery with zoom, playback, sharing and multi-select delete
- Works held sideways and on tablets and with large text, with every control labelled for screen readers
- No ads, no account, no internet access

## Install

1. On your phone, open the [latest release](https://github.com/RajdipDhar2007/Frontlit/releases/latest) and download the APK.
2. Open the file. Android will ask you to allow installs from your browser the first time.
3. Open Frontlit and allow the camera.

Needs Android 10 or newer and a selfie camera.

## Good to know

- Photo quality depends on what your phone's selfie camera offers other apps. Some makers keep their highest resolution or extra processing for their own camera app.
- Drawn-in slow motion is best with steady movement. Very fast hands or hair can smear a little. More real frames, on a 60 fps camera, always look better.
- Version 1.0.0 was tested on an Android emulator, whose camera films at 30 frames a second. If something looks off on your phone, please [open an issue](https://github.com/RajdipDhar2007/Frontlit/issues) with the model name.
- Clips are up to 30 seconds of filming and have no sound.
- After reinstalling, older photos are still in your phone's gallery, but Android no longer shows them to Frontlit.

## Build it yourself

You need JDK 21 and the Android SDK.

```sh
git clone https://github.com/RajdipDhar2007/Frontlit.git
cd Frontlit
./gradlew assembleDebug
```

| Task | Command |
| --- | --- |
| Unit tests | `./gradlew testDebugUnitTest` |
| Tests on a phone or emulator | `./gradlew connectedDebugAndroidTest` |
| Lint, where any warning fails the build | `./gradlew lintDebug` |
| Release build | `./gradlew assembleRelease` |

The release build is unsigned unless there is a `keystore.properties` in the project root with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Git ignores that file.

## How it works

Kotlin, Jetpack Compose and CameraX, with the picture itself handled by OpenGL ES 3.

```mermaid
flowchart LR
    C[Selfie camera] -->|live frames| F[Film shader]
    F --> V[Viewfinder]
    F --> E[Video encoder]
    E --> M[Motion interpolation] --> G[(Gallery)]
    C -->|full-size JPEG| P[Film shader,<br>tile by tile] --> G
```

| Package | What is in it |
| --- | --- |
| [`film`](app/src/main/java/com/rajdipdhar/frontlit/film) | The looks, and the baker that turns each into a 33×33×33 colour table worked out in OKLab |
| [`gl`](app/src/main/java/com/rajdipdhar/frontlit/gl) | Shaders, the live viewfinder, full-resolution photo developing, motion interpolation |
| [`camera`](app/src/main/java/com/rajdipdhar/frontlit/camera) | CameraX setup, the screen light, the dim-room check |
| [`capture`](app/src/main/java/com/rajdipdhar/frontlit/capture) | The photo plan, the runner that keeps it on the beat, saving |
| [`video`](app/src/main/java/com/rajdipdhar/frontlit/video) | Recording, slowing down, and picking up unfinished clips |
| [`data`](app/src/main/java/com/rajdipdhar/frontlit/data) | Settings and the gallery |
| [`ui`](app/src/main/java/com/rajdipdhar/frontlit/ui) | Screens and controls |

The viewfinder and the saved photo go through the same shader, so what you see is what you get.

## Licence

[MIT](LICENSE) © 2026 Rajdip Dhar.

The typeface is [Instrument Sans](https://github.com/Instrument/instrument-sans), under the [SIL Open Font License](licenses/InstrumentSans-OFL.txt). The portrait in the pictures is Vermeer's _Girl with a Pearl Earring_, which is in the public domain.
