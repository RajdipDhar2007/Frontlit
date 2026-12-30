# Contributing to Frontlit

Thank you for helping. Bug reports, ideas for looks and filters, and code are all welcome, and you don't need to be a programmer to send the first two.

By taking part you agree to the [code of conduct](CODE_OF_CONDUCT.md).

## Report a bug

[Open an issue](https://github.com/RajdipDhar2007/Frontlit/issues/new) and include:

- your phone's model and Android version
- the Frontlit version
- what you did, what you expected and what happened
- which look, face filter or mode was on
- a screenshot or photo, if it helps and you are happy for it to be public

Phones differ a lot in what their selfie camera gives other apps, so the model matters more than anything else.

Found a security problem? Follow the [security policy](SECURITY.md) instead.

## Suggest something

Open an issue and describe what you want to be able to do. For a look, name the film or show the kind of picture you have in mind. For anything large, please ask before you write the code, so your work isn't wasted.

## Send code

1. Fork the repository and make a branch from `main`.
2. Set up the project as described in [Build it yourself](README.md#build-it-yourself). You need JDK 21 and the Android SDK.
3. Make your change. One fix or feature per pull request.
4. Run what the build server runs:

   ```sh
   ./gradlew testDebugUnitTest lintDebug assembleRelease
   ```

5. If you touched the camera, shaders, face filters or screens, also run the device tests on a phone or emulator. The build server doesn't run these.

   ```sh
   ./gradlew connectedDebugAndroidTest
   ```

6. Open a pull request. Say what changed and why, name the phone you tried it on, and add before and after pictures for anything you can see.

### House rules

- **No internet access.** Frontlit must never ask for the internet permission, and that includes any library you add. A device test checks this.
- **No ads, accounts or analytics.**
- **The viewfinder and the saved photo must match.** Both go through the same shader. Keep it that way.
- **Lint warnings fail the build.** Fix them rather than hiding them.
- **Every control needs a label** for screen readers, and has to work with large text.
- **Text people read** belongs in `strings.xml`.
- **Never commit** `keystore.properties`, `local.properties` or a keystore.

### Adding a film look

Looks live in [`FilmLook.kt`](app/src/main/java/com/rajdipdhar/frontlit/film/FilmLook.kt). Add an entry to `FilmLooks.all` and its name to `strings.xml`. The unit tests then check that skin still looks like skin, greys stay smooth, and your look is visibly different from the others.

### Adding a face filter

Filters live in [`FaceFilter.kt`](app/src/main/java/com/rajdipdhar/frontlit/face/FaceFilter.kt), and their artwork is drawn in code in [`Art.kt`](app/src/main/java/com/rajdipdhar/frontlit/face/Art.kt). Artwork must be your own. Please don't copy filters or characters from other apps.

## Licence

Your contribution is released under the project's [MIT licence](LICENSE).
