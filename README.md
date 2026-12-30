<div align="center">

<a href="https://github.com/RajdipDhar2007/Frontlit/releases/latest"><picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/art/hero-still.webp"><img src="docs/art/hero.webp" width="100%" alt="The name Frontlit in large letters on a dark table with a phone standing between FRONT and LIT. The phone counts down from three, its screen turns white, and its light falls on the letters and on a line of prints hanging behind them."></picture></a>

### The selfie camera that brings its own light.

Prop the phone up, say how many photos you want and how far apart, press once, and pose.<br>
Frontlit takes them on the beat and lights your face with the screen before each one.

<a href="https://github.com/RajdipDhar2007/Frontlit/releases/latest"><img src="docs/art/download.svg" width="330" alt="Download the APK. Free, for Android 10 and newer"></a>

[![Release](https://img.shields.io/github/v/release/RajdipDhar2007/Frontlit?style=for-the-badge&label=release&color=FFCF87&labelColor=161618)](https://github.com/RajdipDhar2007/Frontlit/releases/latest)
[![Build](https://img.shields.io/github/actions/workflow/status/RajdipDhar2007/Frontlit/build.yml?branch=main&style=for-the-badge&label=build&labelColor=161618)](https://github.com/RajdipDhar2007/Frontlit/actions/workflows/build.yml)
[![Kotlin and Compose](https://img.shields.io/badge/Kotlin-Compose-FFCF87?style=for-the-badge&logo=kotlin&logoColor=FFCF87&labelColor=161618)](#how-it-works)
[![OpenGL ES 3](https://img.shields.io/badge/OpenGL%20ES-3-FFCF87?style=for-the-badge&logo=opengl&logoColor=FFCF87&labelColor=161618)](#how-it-works)
[![MIT licence](https://img.shields.io/badge/licence-MIT-FFCF87?style=for-the-badge&labelColor=161618)](LICENSE)

**[Features](#four-things-it-does-that-your-camera-app-may-not)** · **[Looks](#thirteen-film-looks)** · **[Face filters](#sixteen-face-filters)** · **[Install](#install)** · **[How it works](#how-it-works)** · **[Build it yourself](#build-it-yourself)** · **[Privacy](PRIVACY.md)**

<img src="docs/art/numbers.svg" width="100%" alt="Up to 100 photos from one press, 13 film looks, 16 face filters, up to 8 times slower, 0 bytes sent anywhere">

</div>

<a name="see-it"></a>
<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/art/title-see-still.webp"><img src="docs/art/title-see.webp" width="100%" alt="See it"></picture>

<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/art/show-still.webp"><img src="docs/art/show.webp" width="100%" alt="A phone on a dark table plays real Frontlit screens. Its light flashes, and prints of Girl with a Pearl Earring in the app's film looks circle around it"></picture>

<img src="docs/images/screens.jpg" width="100%" alt="Five screens: the viewfinder with a four-photo plan, the timer, the looks tray, the screen lit up around the face during a countdown, and slow motion recording">

<div align="center"><sub>The viewfinder · the timer · the looks · the screen flash · slow motion</sub></div>

<a name="four-things-it-does-that-your-camera-app-may-not"></a>
<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/art/title-four-still.webp"><img src="docs/art/title-four.webp" width="100%" alt="Four tricks: Four things it does that your camera app may not"></picture>

<table>
<tr>
<td width="50%" valign="top">
<img src="docs/art/timer.svg" width="100%" alt="The timer taking four photos in real time, one every three seconds after a two second wait, each one landing above its dot on the line">

### A proper photo timer

**1 to 100 photos, 1 to 300 seconds apart**, with up to 60 seconds to get into place. The timer draws your plan as a line and tells you when it will finish.

A large countdown, ticks you can hear from across the room, and a ring that fills with each photo. Press stop at any moment and everything taken so far is kept.

</td>
<td width="50%" valign="top">
<img src="docs/art/flash.svg" width="100%" alt="The screen lighting up around the face in white, then warm, then rose, and turning fully bright as each photo is taken">

### A flash made of screen

Selfie cameras rarely have a flash, so the screen becomes one. It goes to full brightness around your face, gives your eyes and the exposure a moment to settle, then turns completely white as the photo is taken.

It does this for every photo in a series, in **white, warm or rose**. Leave it on automatic and it wakes up in dim rooms.

</td>
</tr>
<tr>
<td width="50%" valign="top">
<img src="docs/art/portrait.svg" width="100%" alt="An illustration of Portrait mode: as the slider moves up, the city lights behind the sitter open into soft discs while she stays sharp">

### Portrait blur, live

Blurs what is behind you the way a wide lens does, in the viewfinder and in the saved photo. One slider goes from none to a lot.

The cut-out is refined against the colours of the full-size photo, so it follows hair and glasses closely. Works for single photos and series, with any look or filter on top.

</td>
<td width="50%" valign="top">
<img src="docs/art/slowmo.svg" width="100%" alt="An illustration of slow motion with a swinging pearl: as filmed it jumps between a few positions, and with the missing frames drawn in it glides">

### Slow motion that glides

**2 or 4 times slower**, or 8 on phones whose selfie camera films at 60 frames a second.

When the camera cannot capture enough frames, Frontlit follows the movement between them and draws the missing ones, so the result plays at a smooth 30 frames a second.

</td>
</tr>
</table>

<a name="thirteen-film-looks"></a>
<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/art/title-looks-still.webp"><img src="docs/art/title-looks.webp" width="100%" alt="13 film looks: Thirteen film looks"></picture>

<img src="docs/art/looks.svg" width="100%" alt="The same portrait in all thirteen looks, passing by on a strip of film">

All shown live on your own face before you choose. **Swipe** the viewfinder to change look, **hold** it to compare with the original, and set the strength from 0 to 100%.

These are built the way film behaves, not as a colour laid on top:

- **Curves.** Each look has its own contrast curve for red, green and blue.
- **Tints.** Shadows and highlights lean in different directions, and shifts to particular hues leave skin alone.
- **Grain.** Strongest in the midtones, close to absent in clear highlights and solid black.
- **Halation.** Bright edges glow red where film would, and highlights roll off gently.

<details>
<summary><b>See all thirteen side by side</b></summary>
<br>
<img src="docs/images/looks.jpg" width="100%" alt="The same portrait in Original, Honey, Daylight, Rosé, Slide, Matinee, Neon, Faded, Instant, Seventies, Silver, Noir and Platinum">
</details>

<a name="sixteen-face-filters"></a>
<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/art/title-faces-still.webp"><img src="docs/art/title-faces.webp" width="100%" alt="16 face filters: Sixteen face filters"></picture>

<img src="docs/art/faces.svg" width="100%" alt="The same portrait trying on all sixteen face filters, from puppy ears and a flower crown to heart glasses and a crown">

They follow up to **three faces at once**, turn with your head in 3D, pass behind it where they should, and take on the light in the room. Open your mouth as the puppy and see what happens.

Tap the looks button, then **Face filters**. They work in photos, series and slow motion, with any film look on top. Faces are found on the phone itself: nothing is uploaded and nobody is identified.

<a name="the-rest-of-the-camera"></a>
<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/art/title-rest-still.webp"><img src="docs/art/title-rest.webp" width="100%" alt="The camera: The rest of the camera"></picture>

<table>
<tr>
<td width="50%" valign="top">

### In poor light

- **The maker's own night mode**, on phones that let other apps use it for the selfie camera. This gives by far the best photos in ordinary indoor light.
- **Dim-light merging** on phones without that. Up to five photos are taken in a row, lined up and merged into one with less noise and more detail. Anything that moved comes from a single photo.
- **Dim-light clean-up.** The noise in each photo is measured and removed before the look goes on. Photos that do not need it are left alone.

</td>
<td width="50%" valign="top">

### In your hand

- The highest resolution the camera gives apps, in 3:4, 9:16 or 1:1
- Focuses on your face before a photo, on selfie cameras that can focus
- Tap to set exposure and fine-tune it, pinch to zoom, grid lines
- Volume buttons work as a shutter
- Photos save the way you see them, or flipped if you prefer
- Built-in gallery with zoom, playback, sharing and multi-select delete
- Works held sideways, on tablets and with large text, with every control labelled for screen readers

</td>
</tr>
</table>

> [!NOTE]
> **No ads, no account, no internet access.** Frontlit does not ask Android for the internet permission, so it cannot send your photos anywhere. The [privacy policy](PRIVACY.md) is short.

<a name="install"></a>
<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/art/title-install-still.webp"><img src="docs/art/title-install.webp" width="100%" alt="Install"></picture>

1. On your phone, open the [latest release](https://github.com/RajdipDhar2007/Frontlit/releases/latest) and download the APK.
2. Open the file. Android will ask you to allow installs from your browser the first time.
3. Open Frontlit and allow the camera.

Needs Android 10 or newer and a selfie camera.

> [!TIP]
> Light matters more than anything else. In a dim room, leave the flash on automatic so the screen can light your face.

<details>
<summary><b>Good to know before you start</b></summary>

- Photo quality depends on what your phone's selfie camera offers other apps. Some makers keep their highest resolution or extra processing for their own camera app.
- With the maker's night mode a photo takes 2 to 3 seconds, so hold still. Series with less than 3 seconds between photos use the faster normal camera.
- Portrait works from the picture alone, not from depth. The finest stray hairs can soften, and it needs a person in view.
- Face filters need most of your face in view. Photos with a filter are saved at up to 6144 pixels on the long side.
- Drawn-in slow motion is best with steady movement. Very fast hands or hair can smear a little. More real frames, on a 60 fps camera, always look better.
- Clips are up to 30 seconds of filming and have no sound.
- After reinstalling, older photos are still in your phone's gallery, but Android no longer shows them to Frontlit.
- Version 1.1.0 was tested on one real phone and on an Android emulator. If something looks off on your phone, please [open an issue](https://github.com/RajdipDhar2007/Frontlit/issues) with the model name.

</details>

<a name="how-it-works"></a>
<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/art/title-works-still.webp"><img src="docs/art/title-works.webp" width="100%" alt="How it works"></picture>

Kotlin, Jetpack Compose and CameraX, with the picture itself handled by OpenGL ES 3. **The viewfinder and the saved photo go through the same shader, so what you see is what you get.**

```mermaid
flowchart LR
    C([Selfie camera]) -->|live frames| B[Portrait blur] --> T[Face filters] --> F[Film shader]
    F --> V([Viewfinder])
    F --> E[Video encoder]
    E --> M[Motion interpolation] --> G[(Gallery)]
    C -->|full-size JPEG| D[Portrait blur] --> Q[Face filters] --> P[Film shader,<br>tile by tile] --> G
    G ~~~ S["·&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;·"]
    classDef lamp fill:#FFCF87,stroke:#E5A344,color:#1B1710
    classDef dark fill:#252528,stroke:#6b665d,color:#F6F2EA
    classDef space fill:none,stroke:none,color:transparent
    class S space
    class C,V,G lamp
    class B,T,F,E,M,D,Q,P dark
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

<details>
<summary><b>How a face-tracking app stays offline</b></summary>
<br>

Faces are tracked, and people told from background, by Google's [MediaPipe](https://github.com/google-ai-edge/mediapipe), running on the phone. That library normally reports usage statistics to Google. Frontlit leaves its reporting code out and puts an [empty stand-in](app/src/main/java/com/google/android/datatransport) in its place, and a test checks that no library has added internet access.

</details>

<a name="build-it-yourself"></a>
<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/art/title-build-still.webp"><img src="docs/art/title-build.webp" width="100%" alt="Build it: Build it yourself"></picture>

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

Found a bug, or have an idea for a look or a filter? [Open an issue](https://github.com/RajdipDhar2007/Frontlit/issues).

<a name="licence-and-credits"></a>
<picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/art/title-credits-still.webp"><img src="docs/art/title-credits.webp" width="100%" alt="Credits: Licence and credits"></picture>

[MIT](LICENSE) © 2026 [Rajdip Dhar](https://github.com/RajdipDhar2007).

- **Face tracking and the person cut-out** are by [MediaPipe](https://github.com/google-ai-edge/mediapipe), under the [Apache License 2.0](licenses/MediaPipe-Apache-2.0.txt), which also covers its two bundled models. The face filters are original artwork.
- **The typeface** is [Instrument Sans](https://github.com/Instrument/instrument-sans), under the [SIL Open Font License](licenses/InstrumentSans-OFL.txt).
- **The sitter** is Vermeer's _Girl with a Pearl Earring_, which is in the public domain. The looks and face filters on this page are the app's own output. The Portrait and slow motion animations are illustrations.

<a href="https://github.com/RajdipDhar2007/Frontlit"><img src="docs/art/footer.svg" width="100%" alt="Go find your light. If Frontlit found it for you, leave a star."></a>

<div align="center">

<a href="https://github.com/RajdipDhar2007/Frontlit/stargazers"><picture><source media="(prefers-reduced-motion: reduce)" srcset="docs/art/foot-still.webp"><img src="docs/art/foot.webp" width="100%" alt="Flash a star: cream letters on a dark table, lit each time the star flashes"></picture></a>

<sub>The films on this page are 3D scenes built and path traced in Blender for this README. The phone plays the app's real screens, and the prints around it are the app's own looks. Models and textures from <a href="https://polyhaven.com">Poly Haven</a> (CC0).</sub>

</div>
