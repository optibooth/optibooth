# Development

How the code is organized: [architecture.md](architecture.md). What a pull request needs: [CONTRIBUTING.md](../CONTRIBUTING.md).

## Build and test

```bash
./gradlew assembleDebug                       # debug APK
./gradlew testDebugUnitTest                   # JVM unit tests (incl. local share server)
./gradlew lintDebug
./gradlew recordRoborazziDebug                # (re)record screenshot baselines – x86_64/macOS hosts
./gradlew verifyRoborazziDebug                # compare against app/src/test/screenshots
```

Tests run on a Java 21 toolchain (Robolectric's Android 16+ sandboxes); the build itself works with JDK 17 or 21. On arm64 Linux hosts the screenshot tests are skipped automatically (Robolectric's native graphics are not available there) and left to CI.

Install on a device with `./gradlew installDebug`. Avoid `connectedDebugAndroidTest` on the event tablet: it uninstalls the app together with its photos.

App texts live in `res/values` (English, default) and `res/values-de`; the guest web pages use `assets/web/i18n/` and follow the language of the guest's browser. Always add both languages.

## Try it without a camera

Debug builds contain a camera called *Demo pictures*: images in the app's `files/demo/` folder become the live view and the photos, everything behind it (collages, frames, sharing) runs as usual. How to fill the folder is described in [`DemoCameraProvider.kt`](../app/src/debug/java/de/optibooth/camera/DemoCameraProvider.kt).

## Pictures of the README

`python3 store/github/build.py` builds everything in `docs/images/` and the banner of the store listing (`featureGraphic.png`) from the captures in `store/github/src/`. `python3 store/github/film.py TAKE.mp4 FILM.mp4` cuts the film and the moving banner from a screen recording. `social-preview.jpg` is uploaded by hand under *Settings → General → Social preview*.

## Store screenshots

`python3 store/screenshots.py tablet|phone CAPTURES` puts headlines on captures of the app and writes them to `fastlane/metadata/android/`, from where they go to Google Play with the next version ([releasing.md](releasing.md)).

## Baseline profile

The `:baselineprofile` module records startup, settings and gallery journeys on a connected device:

```bash
./gradlew :app:generateBaselineProfile        # reinstalls the app on the device
```

Where the macrobenchmark runner can't be used (some OEM ROMs, e.g. Honor, block `BaselineProfileRule` before the first journey), collect the profile over adb the way the benchmark library does on non-rooted devices. `scripts/pad-baseline.sh` does all of it on the booth tablet; by hand:

```bash
./gradlew :app:assembleNonMinifiedRelease && adb install -r app/build/outputs/apk/nonMinifiedRelease/app-nonMinifiedRelease.apk
adb shell cmd package compile --reset de.optibooth
# run the journeys (start, settings, gallery, template picker) a few times, then flush and dump:
adb shell am broadcast -a androidx.profileinstaller.action.SAVE_PROFILE -n de.optibooth/androidx.profileinstaller.ProfileInstallReceiver
adb shell pm dump-profiles --dump-classes-and-methods de.optibooth
adb shell cat /data/misc/profman/de.optibooth-primary.prof.txt > app/src/release/generated/baselineProfiles/baseline-prof.txt
```

Commit `app/src/release/generated/baselineProfiles/`; R8 rewrites the rules for the minified release APK, which ships them via ProfileInstaller.
