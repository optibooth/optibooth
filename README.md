# Optibooth

An offline-first Android photo booth for events. A tablet drives a **Sony Alpha over USB (PTP)** – or its own camera – shows a live view, counts down, shoots single photos, collages and boomerang clips, and hands every guest their picture via QR code over the local network. No cloud, no accounts, no internet required.

Built for an Android tablet + Sony α7 IV at a Christmas party, written to survive a long night without an operator.

**Why Optibooth?** I vibecoded this app for Christmas because every existing photo booth option I found was either not guaranteed to be compatible with my setup, didn't fit my requirements, or was simply too expensive. Since the result turned out so well, I wanted to share it: you can get it **for free directly from GitHub** for private use, or grab it from the **Google Play Store for a one-time €4.99** if you want automatic updates, want to support my work, or use it commercially.

| Event settings | Guest Wi-Fi | Exposure |
| --- | --- | --- |
| ![Event settings](app/src/test/screenshots/settings_tab_event.png) | ![Guest Wi-Fi](app/src/test/screenshots/settings_guest_wifi.png) | ![Exposure](app/src/test/screenshots/settings_exposure.png) |

> Screenshots are the Roborazzi baselines (`app/src/test/screenshots`), verified in CI.

## Features

**Capture**
- Sony Alpha via pure-Kotlin PTP/USB (live view, tap-to-focus, AF + shutter, JPEG download, RAW+JPEG safe) or the device's front/back camera (CameraX, full resolution, Ultra HDR photos where the device offers them).
- **Camera health** (Sony): battery, temperature, memory card and save destination, with warnings in the app and on the operator's web remote. The camera clock follows the tablet, and a refused photo names its reason (movie mode, card, focus …).
- **Looks of the camera** (Sony Creative Looks) next to those of the app, plus its soft skin effect.
- **Exposure control**: aperture, shutter, ISO, exposure bias, white balance and flash for the Sony (values the mode dial dictates are shown locked); exposure compensation for device cameras.
- 20 fixed collage templates (film strips, polaroids, photo mosaics, recap layouts), adaptive frames that re-layout for every format (ten frames ship with the app: Christmas, New Year's Eve, wedding, birthday, own PNG/SVG frames can be added), AGSL photo looks, face-aware smart crop.
- **Boomerang**: ~2 s of burst photos (Sony, 10 per second, nothing stays on the card) or of live view become a forward/backward looping MP4 with the same mirror, look and frame as a photo.
- Countdown with pause and retake, hardware shutter keys (Bluetooth remotes, volume keys) and a phone **web remote**: it also ends blackout and slideshow and, if the operator allows it, chooses template, frame and look. In its Wi-Fi the booth also answers to `http://optibooth.local:8080`.

**Guests**
- **QR download** per photo from the built-in HTTP server (capability links, same-subnet peers only), with a two-step card when a **guest Wi-Fi** is configured: ① join the network (`WIFI:` QR), ② load the photo. The Wi-Fi is either entered manually (tablet hotspot, venue router) or opened by the app itself (local-only hotspot).
- Share page with download, native iOS “Add to Photos” flow, looping video for boomerangs; optional live guest gallery.
- **Photo wall** (`/wall`): fullscreen slideshow for a TV or laptop browser, new photos pushed live via Server-Sent Events.
- **Attract mode**: an idle booth turns into a slideshow of recent photos with a big “tap for your photo” button.

**Operator**
- **Event profiles**: the event part of the settings (template, frames, title, look, timing, attract mode) as named profiles. *Party* (the neutral default), *Christmas*, *New Year's Eve*, *Wedding* and *Birthday* ship built in; own profiles can be exported/imported as `.optibooth.zip` including their frames. Device, PIN, Wi-Fi and sharing settings (guest gallery, photo wall) never leave the tablet.
- Collage editor, frame editor, gallery, admin PIN (settings, deleting, sharing, importing, choice of the camera), kiosk mode (lock task / device owner), power saver.
- **Self-healing**: live-view watchdog reconnects a stalled camera, sessions refuse to start on a full disk, a local crash journal can be shared from *Settings → System*.

## Requirements

- Android 8.0+ (minSdk 26), built against SDK 37. Developed and tested on an arm64 Android tablet.
- Optional: Sony Alpha with PC remote over USB-C (tested: ILCE-7M4; ILCE-6000 without live view, its USB port offers none); set the camera to *PC Remote* and JPEG or RAW+JPEG. Other PTP cameras work without live view as long as they support remote release (untested).

## Build & run

```bash
./gradlew assembleDebug                       # debug APK
./gradlew testDebugUnitTest                   # JVM unit tests (incl. local share server)
./gradlew lintDebug
./gradlew recordRoborazziDebug                # (re)record screenshot baselines – x86_64/macOS hosts
./gradlew verifyRoborazziDebug                # compare against app/src/test/screenshots
```

Tests run on a Java 21 toolchain (Robolectric's Android 16+ sandboxes); the build itself works with JDK 17 or 21. On arm64 Linux hosts the screenshot tests are skipped automatically (Robolectric's native graphics are not available there) and left to CI.

Install on a device with `./gradlew installDebug`. Avoid `connectedDebugAndroidTest` on the event tablet: it uninstalls the app together with its photos.

### Baseline profile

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

## Architecture

```
MainActivity ─ OptiboothScreen (Compose)                        ui/
      │
OptiboothViewModel ── orchestrator; each controller owns a slice of OptiboothUiState
  ├─ CaptureSessionController   countdown → shots / boomerang → review
  ├─ GalleryController          gallery + per-photo QR
  ├─ CollageEditorController    collage editor
  ├─ FrameEditorController      adaptive frame corrections
  ├─ EventProfileController     profiles, export/import
  └─ GuestWifiController        manual network / app hotspot → WIFI: QR
      │
CameraController · PhotoLibrary · CollageService   (one CameraRepository behind all three)
  ├─ camera/ ptp/ usb/   UsbCameraProvider (PTP over USB) · driver/ (camera plugins) · OnboardCameraProvider (CameraX) · BoomerangEncoder
  ├─ render/             OverlayRenderer / CollageRenderer / GpuEffectsRenderer; render/frame/ adaptive frames
  ├─ collage/            editor models, clean sources + recipes
  └─ storage/ io/        PhotoStorage (photos, sources, thumbnails, MediaStore copy – deleted together), AtomicFiles
share/   LocalPhotoServer (Ktor CIO): /share /photo /thumb /gallery /wall /remote /frames
```

**Camera drivers** (`camera/driver/`): `CameraDrivers` looks a USB camera up by model → vendor → standard PTP. A vendor plugin is a `CameraVendor` (USB ids, model profiles as plain data) plus a `CameraDriver` (its protocol). A new model of a known vendor is one `Model(...)` entry, and only if it deviates from the vendor defaults. What differs between Sony generations is data in `SonyProfile`; the protocol version a body reports selects it, and the driver is made of building blocks the profile picks and parametrizes. *Settings → Camera → Live view & diagnostics* lists everything needed to write a profile for an unknown body. Known Sony codes with values and sources: `driver/sony/SonyCodes.tsv`.

### Adding a camera

1. Connect the camera over USB and open *Settings → Camera → Live view & diagnostics* to inspect USB IDs, PTP operations, and properties.
2. **Known vendor** (e.g. Sony): add a `Model(...)` entry in `app/src/main/java/de/optibooth/camera/driver/<vendor>/<Vendor>Vendor.kt` (keep `tested = false` until verified on real hardware).
3. **New vendor**: implement `CameraVendor` and `CameraDriver` under `camera/driver/<vendor>/` and register it in `CameraDrivers.VENDORS`.
4. Open a PR with the diagnostics output if you want support added or verified.

Layering (no package cycles, Compose only in `ui/`) is enforced by `PackageDependencyTest`.

App texts live in `res/values` (English, default) and `res/values-de`; the guest web pages use `assets/web/i18n/` and follow the language of the guest's browser.

Persisted enum names are API: never rename entries of `CaptureMode`, `PhotoLook`, … (pinned by tests).

## Privacy

Photos stay on the tablet. What the share server enforces:

- **Same subnet only**: a request is served only if the peer is inside the subnet of the interface it arrived on (hotspot, Wi-Fi, USB tethering); cellular and VPN interfaces are never served, forwarding headers are ignored.
- **Capability links**: every guest link is an unguessable HMAC token for exactly one photo; gallery, wall and remote have their own tokens. Links survive an app restart (key in the no-backup storage) until the operator revokes all of them; switching the guest gallery off (or the remote away from “everyone”) revokes its links for good. Guest gallery, photo wall and web remote are off by default.
- **Operator access**: frame management and operator gallery each have their own token, which stays in the address bar so the page can be passed on to a computer; no cookies. The frames link opens no photos and can be renewed.
- **Open access**: one switch turns the tokens off for all enabled pages (off by default, for trusted networks; event profiles never change it). Subnet check and feature switches still apply, and requests triggered by foreign websites are refused.
- **Browser hardening**: no inline script (CSP `script-src 'self'`), no framing, no referrers; uploaded SVG frames are sanitized and previewed sandboxed.
- **Limits**: remote trigger cooldown per device, capped guest gallery, limited live-wall connections per device.

Deleting a photo in the app also deletes its thumbnails, sources and the public gallery copy; the single shots of a collage stay in the public gallery until all photos are deleted. Crash reports contain stack traces and versions only and are shared manually.

## CI & releases

- **CI** (`.github/workflows/ci.yml`): unit + screenshot tests, lint and a debug APK on every pull request and push to `main` (~10 min per run, superseded runs are cancelled, docs-only changes skip the build; `main` accepts a pull request only once it is green – well within the 2,000 free minutes of a private repo).
- **Releases** (`.github/workflows/release.yml`): pushing a tag `vX.Y.Z` builds a signed AAB (Google Play) and APK (sideloading) (`versionName` X.Y.Z, `versionCode` X·10000 + Y·100 + Z) and attaches them with SHA-256 checksums to a **draft** GitHub release with generated notes. A maintainer reviews and publishes the draft. The AAB is uploaded to the internal testing track on Google Play at the same time, with the release notes from `fastlane/metadata/android/<locale>/changelogs/default.txt`; closed test and production are promoted by hand in the Play Console. Needs the repository variable `PRIVACY_POLICY_URL` (shown in the app).
- **Main builds** (same workflow): every push to `main` (changes to docs, store texts and graphics only are skipped, ~8 min) builds a signed APK and publishes it directly as pre-release `main-<version>`, e.g. `main-1.2.0-31-gfbf7f07` (31 commits after `v1.2.0`). They keep the `versionCode` of the last tag, so they install over it and over each other. Versioned releases still come from tags only.

### One-time signing setup

To create a keystore from scratch (keep it and its passwords safe – losing it means users must uninstall to update):

```bash
keytool -genkeypair -v -keystore optibooth-release.jks -alias optibooth \
  -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 optibooth-release.jks > keystore.b64
```

Add these repository secrets (*Settings → Secrets and variables → Actions*):

| Secret | Value |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | contents of `keystore.b64` |
| `SIGNING_STORE_PASSWORD` | keystore password |
| `SIGNING_KEY_ALIAS` | alias used with `keytool` (`optibooth` above) |
| `SIGNING_KEY_PASSWORD` | key password; for a keystore created as above (PKCS12) the same as the keystore password |

### One-time Google Play setup

The workflow signs in with GitHub's own identity (Workload Identity Federation), so no Google key is stored anywhere. The app must already exist in the Play Console. In the [Google Cloud Shell](https://shell.cloud.google.com):

```bash
PROJECT_ID=optibooth-play-$RANDOM   # must be unique worldwide
gcloud projects create "$PROJECT_ID" && gcloud config set project "$PROJECT_ID"
gcloud services enable androidpublisher.googleapis.com iamcredentials.googleapis.com sts.googleapis.com
gcloud iam service-accounts create play-upload
gcloud iam workload-identity-pools create github --location=global
# Only the environment `google-play` of this repository, only version tags (IDs: `gh api repos/OWNER/REPO`)
gcloud iam workload-identity-pools providers create-oidc optibooth \
  --location=global --workload-identity-pool=github \
  --issuer-uri=https://token.actions.githubusercontent.com \
  --attribute-mapping="google.subject=assertion.sub,attribute.repository_id=assertion.repository_id" \
  --attribute-condition="assertion.repository_id=='1509155548' && assertion.repository_owner_id=='372510385' && assertion.environment=='google-play' && assertion.ref.startsWith('refs/tags/v')"
POOL=projects/$(gcloud projects describe "$PROJECT_ID" --format='value(projectNumber)')/locations/global/workloadIdentityPools/github
ACCOUNT=play-upload@$PROJECT_ID.iam.gserviceaccount.com
gcloud iam service-accounts add-iam-policy-binding "$ACCOUNT" --role=roles/iam.workloadIdentityUser \
  --member="principalSet://iam.googleapis.com/$POOL/attribute.repository_id/1509155548"
echo "PLAY_WORKLOAD_IDENTITY_PROVIDER=$POOL/providers/optibooth"
echo "PLAY_SERVICE_ACCOUNT=$ACCOUNT"
```

1. Save the two printed values as repository **variables** (*Settings → Secrets and variables → Actions → Variables*).
2. Play Console → *Users and permissions* → invite the service account's address, for this app only, with *Release apps to testing tracks*. It does not need production access.
3. GitHub → *Settings → Environments* → `google-play`: allow deployments from tags `v*` only.

### Publish a version

```bash
git tag vX.Y.Z && git push origin vX.Y.Z
```

Note: an APK signed with the release key cannot be installed over a debug build – uninstall first (this deletes the photos on the device).

## License

Free for private use ([PolyForm Strict 1.0.0](LICENSE)); companies and commercial users need the Google Play version. The code may be read, but not reused or passed on. Details: [LICENSING.md](LICENSING.md). Third-party libraries keep their own licenses (Apache 2.0: AndroidX, Kotlin, Ktor, Coil, Hilt, ZXing, Roborazzi; MIT: Robolectric; androidsvg: Apache 2.0; ML Kit: Google APIs Terms).
