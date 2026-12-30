<div align="center">

<img src="docs/images/icon.svg" width="96" alt="">

# Frontlit

**A selfie camera for Android with a proper photo timer, portrait blur, film looks, face filters, a screen flash and slow motion.**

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

### Face filters
Sixteen of them: puppy, kitten and bunny ears, a flower crown, butterflies, heart glasses, aviators, a halo, horns, a crown, floating hearts, freckles, make-up, big eyes, softer skin and a very big grin. They follow up to three faces at once, turn with your head in 3D, pass behind it where they should, and take on the light in the room. Open your mouth as the puppy and see what happens.

<img src="docs/images/faces.jpg" alt="The same portrait wearing twelve of the face filters">

Tap the looks button, then **Face filters**. They work in photos, series and slow motion, with any film look on top. Faces are found on the phone itself: nothing is uploaded and nobody is identified.

### Portrait
Blurs what is behind you the way a wide lens does, live in the viewfinder and in the saved photo. A slider sets how strong the blur is, from none to a lot. The cut-out is refined against the colours of the full-size photo, so it follows hair and glasses closely. It works for single photos and series, with any look or face filter on top, and nothing leaves the phone.

### Screen flash
Selfie cameras rarely have a flash, so Frontlit uses the screen. It goes to full brightness and lights up around your face, giving your eyes and the exposure a moment to settle. Then the whole screen turns white as the photo is taken. In a series it does this for every photo. Choose white, warm or rose light, or leave it on automatic for dim rooms.

### Slow motion
Slow down selfie video 2 or 4 times, or 8 times on phones whose selfie camera films at 60 frames a second. When the camera cannot capture enough frames, Frontlit follows the movement between them and draws the missing ones, so the result plays at a smooth 30 frames a second. Looks and the screen light work here too.

### Everything else
- Photos from the full sensor at the highest resolution the camera gives apps, in 3:4, 9:16 or 1:1
- The phone maker's own night mode, on phones that let other apps use it for the selfie camera. This gives by far the best photos in ordinary indoor light
- Dim-light merging, on phones without that: when light is short, up to five photos are taken in a row, lined up and merged into one with less noise and more detail. Anything that moved comes from a single photo
- Dim-light clean-up: the noise in each photo is measured and removed before the look goes on, and photos that do not need it are left alone
- Focuses on your face before a photo, on selfie cameras that can focus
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

- Light matters more than anything else. In a dim room, leave the flash on automatic so the screen can light your face.
- Photo quality depends on what your phone's selfie camera offers other apps. Some makers keep their highest resolution or extra processing for their own camera app.
- Drawn-in slow motion is best with steady movement. Very fast hands or hair can smear a little. More real frames, on a 60 fps camera, always look better.
- Face filters need most of your face in view. Photos with a filter are saved at up to 6144 pixels on the long side.
- Portrait works from the picture alone, not from depth. The finest stray hairs can soften, and it needs a person in view.
- With the maker's night mode a photo takes 2 to 3 seconds, so hold still. Series with less than 3 seconds between photos use the faster normal camera.
- Version 1.1.0 was tested on one real phone and on an Android emulator. If something looks off on your phone, please [open an issue](https://github.com/RajdipDhar2007/Frontlit/issues) with the model name.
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
    C[Selfie camera] -->|live frames| B[Portrait blur] --> T[Face filters] --> F[Film shader]
    F --> V[Viewfinder]
    F --> E[Video encoder]
    E --> M[Motion interpolation] --> G[(Gallery)]
    C -->|full-size JPEG| D[Portrait blur] --> Q[Face filters] --> P[Film shader,<br>tile by tile] --> G
```

| Package | What is in it |
| --- | --- |
| [`film`](app/src/main/java/com/rajdipdhar/frontlit/film) | The looks, and the baker that turns each into a 33×33×33 colour table worked out in OKLab |
| [`face`](app/src/main/java/com/rajdipdhar/frontlit/face) | Finding and following faces, the filters, and their artwork, which is all drawn in code |
| [`portrait`](app/src/main/java/com/rajdipdhar/frontlit/portrait) | Telling people from background, and refining the outline around hair |
| [`gl`](app/src/main/java/com/rajdipdhar/frontlit/gl) | Shaders, the live viewfinder, full-resolution photo developing, motion interpolation |
| [`camera`](app/src/main/java/com/rajdipdhar/frontlit/camera) | CameraX setup, the screen light, the dim-room check |
| [`capture`](app/src/main/java/com/rajdipdhar/frontlit/capture) | The photo plan, the runner that keeps it on the beat, saving |
| [`video`](app/src/main/java/com/rajdipdhar/frontlit/video) | Recording, slowing down, and picking up unfinished clips |
| [`data`](app/src/main/java/com/rajdipdhar/frontlit/data) | Settings and the gallery |
| [`ui`](app/src/main/java/com/rajdipdhar/frontlit/ui) | Screens and controls |

Faces are tracked, and people told from background, by Google's [MediaPipe](https://github.com/google-ai-edge/mediapipe), running on the phone. That library normally reports usage statistics to Google. Frontlit leaves its reporting code out and puts an [empty stand-in](app/src/main/java/com/google/android/datatransport) in its place, and a test checks that no library has added internet access.

The viewfinder and the saved photo go through the same shader, so what you see is what you get.

## Licence

[MIT](LICENSE) © 2026 Rajdip Dhar.

Face tracking and the person cut-out are by [MediaPipe](https://github.com/google-ai-edge/mediapipe), under the [Apache License 2.0](licenses/MediaPipe-Apache-2.0.txt), which also covers its two bundled models. The face filters are original artwork.

The typeface is [Instrument Sans](https://github.com/Instrument/instrument-sans), under the [SIL Open Font License](licenses/InstrumentSans-OFL.txt). The portrait in the pictures is Vermeer's _Girl with a Pearl Earring_, which is in the public domain.
