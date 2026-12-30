# Optibooth

Offline photo booth `de.optibooth`: Sony PTP/USB · CameraX · Ktor LAN share. Repo language EN (code, docs, commits, PRs).

## Languages
- App texts: `res/values` (EN, default) + `res/values-de`. Guest web pages: `assets/web/i18n/{en,de}.json`. Always add both; no texts in Kotlin/JS (`SourceLanguageTest`, `WebTextsTest`, lint).
- Errors the operator reads: `LocalizedException` (EN message for logs, string resource for the UI).

## Invariants
- New invariant → test with an actionable failure message, not here.
- Persisted = API: never rename/remove enum entries or `@Serializable` field names (pinned by tests).
- Files (photos, MP4, derivatives) only via `storage/PhotoStorage`; writes via `AtomicFiles`.
- `OptiboothViewModel` orchestrates; state lives in slice controllers (`ui/UiState.kt`). No I/O on Main (`DispatcherProvider`).
- USB cameras: lookup model → vendor → generic PTP (`camera/driver/CameraDrivers`). Bodies differ only by profile data (`driver/sony/SonyProfile.kt`), chosen by the protocol version they report; driver code never asks for a model or version (`SonyProfileTest`). New model = one `Model(...)` entry in `driver/<vendor>/<Vendor>Vendor.kt` (`tested = true` only after a real hardware run); new vendor = `CameraVendor` + `CameraDriver` in `driver/<vendor>/`, listed in `CameraDrivers.VENDORS`. No vendor code outside `driver/<vendor>/`.
- Packages: `camera/ ptp/ usb/` hardware · `render/` image/frames/collage · `collage/` editor models · `storage/ io/` files · `share/` LAN server · `ui/` Compose+slices · `core/` base. Layering: `PackageDependencyTest`. Non-UI model in Compose → `app/compose-stability.conf`.
- Collage = `Arrangement` (where photos and title go, `render/CollageTemplates`) × `StyleSpec` (paper, edges, lettering, `render/CollageStyles`), both plain data; renderer and layout never ask for a `CaptureMode` (`CollageTemplatesTest`). New template = enum entry + `Arrangement` + `Occasion.motifs` or `CollageChoice` + screenshot baseline. Look at all of them: `scripts/pad-uitest.sh --class de.optibooth.render.CollagePrintRenderTest`.
- Event profile = data in `settings/EventProfiles` (`BuiltInProfiles`).
- Frame of the app = data: `assets/frames/designs.json` + one SVG per format, both built by `store/frames/build.py` (new frame: function in a group there + id in `collection.json`, 10 to 15 per event; no Kotlin). Colors: `store/frames/tints.py`; the chosen one travels in the frame id (`design_x@NIGHT`, `FrameDesigns.wear`), look at them with `build.py --colors DIR`. Its `window` is the opening the photo is cropped to: every surface asks `FramePlan`. Uploads: PNG/SVG with a closed opening work the same way (`OpeningFinder`), others adapt as anchored layers (`FrameDecomposer`). Look at all of them: `scripts/pad-uitest.sh --class de.optibooth.render.FrameDesignRenderTest`.
- UX: native OS mechanisms, icons instead of bare text, no workaround prose in the UI.

## Tests
- Iterate: `./gradlew testDebugUnitTest --tests '<FQCN>'`; full suite + `lintDebug` once before a PR.
- Failed CI runs mail the user: run `testDebugUnitTest lintDebug` locally before pushing or dispatching CI. On the proot host, `export LD_PRELOAD=$HOME/.local/lib/libprootnet.so` first ("usable wildcard IP" error otherwise).
- Roborazzi runs in CI only (excluded on arm64 Linux). New baseline: `gh workflow run ci.yml --ref <branch> -f record=true`, commit the `screenshots` artifact.
- Touch: `performTouchInput { down(); moveBy(); up() }`, not `click()` (adb taps without MOVE hide bugs).
- On-device tests: start `MainActivity` in `@Before` (Honor PowerGenie freezes the app otherwise).

## Git
- `main` via PR only, mergeable once CI is green (ruleset; required check = job name in `ci.yml`). Releases only via tag `vX.Y.Z`.

## Booth tablet (only if `adb` is connected)
- Deploy: `scripts/pad-deploy.sh [--no-build] [--usb] [--logs s]`; never `adb install`/`am start` by hand.
- Automation only inside `scripts/pad-session.sh run LABEL -- cmd | begin LABEL … end`; never bare `adb-unlock`.
- Camera changes: `scripts/pad-camera-check.py` (camera attached; runs only the checks covering the files changed since `origin/main`, `--since REF` for merged work, `--list` shows the selection). `--all` (~7 min) only before a release or an event.
- UI tests: `scripts/pad-uitest.sh --class FQCN`; never `connectedDebugAndroidTest` (deletes photos).
- USB replug → `adb-grant-usb de.optibooth`. Gradle via `perf-wrap -n <label>`.
- Baseline profile: `scripts/pad-baseline.sh` (`generateBaselineProfile`/`BaselineProfileRule` hang on Honor).
