#!/usr/bin/env bash
# Baseline profile on the tablet inside a pad-session (unlock -> banner -> restore lock state).
#
#   scripts/pad-baseline.sh [--no-build] [--iterations N]
#
# Neither `./gradlew :app:generateBaselineProfile` (AGP calls the SDK's x86-64 adb) nor the
# :baselineprofile generator via `am instrument` (BaselineProfileRule blocks before the first
# journey on the booth tablet's ROM) work here. So this does what the benchmark library does on
# non-rooted devices, directly over adb: reset the app's profile, run the critical journeys,
# let ProfileInstaller flush the JIT profile, `pm dump-profiles`, store it as the app's
# baseline profile. Installs the non-minified release variant (same debug key, data kept) and
# switches back to the debug build afterwards (the in-app automation banner only shows in
# debuggable builds, so it is absent while the release variant runs).
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/.."
# shellcheck source=pad-session.sh
source scripts/pad-session.sh

PKG="$PAD_APP_ID"
DEST="app/src/release/generated/baselineProfiles"
BUILD=true
ITERATIONS=3

while [[ $# -gt 0 ]]; do
  case "$1" in
    --no-build) BUILD=false; shift ;;
    --iterations) ITERATIONS="${2:?}"; shift 2 ;;
    -h|--help) sed -n '2,13p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "Unknown option: $1" >&2; exit 2 ;;
  esac
done

adb get-state >/dev/null 2>&1 || { echo "No ADB device connected" >&2; exit 1; }

if $BUILD; then
  if [[ -f $HOME/.local/lib/libprootnet.so && ":${LD_PRELOAD:-}:" != *":$HOME/.local/lib/libprootnet.so:"* ]]; then
    export LD_PRELOAD="$HOME/.local/lib/libprootnet.so${LD_PRELOAD:+:$LD_PRELOAD}"
  fi
  DEVICE_ABI="$(adb shell getprop ro.product.cpu.abi | tr -d '\r')"
  ABI_ARGS=()
  [[ "$DEVICE_ABI" == arm64-v8a || "$DEVICE_ABI" == x86_64 ]] && ABI_ARGS=(-Poptibooth.deviceAbi="$DEVICE_ABI")
  perf-wrap -n pb-baseline ./gradlew :app:assembleNonMinifiedRelease "${ABI_ARGS[@]}"
fi
APK="app/build/outputs/apk/nonMinifiedRelease/app-nonMinifiedRelease.apk"
[[ -f "$APK" ]] || { echo "Missing $APK (run without --no-build)" >&2; exit 1; }

pad_session_begin baseline "$$"
restore() {
  # Full deploy: with --no-build pad-deploy only restarts the app and installs nothing.
  scripts/pad-deploy.sh >/dev/null 2>&1 || echo "Run scripts/pad-deploy.sh to restore the debug app" >&2
  pad_session_end_if_owned
}
trap restore EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

# Never uninstall here: that deletes the photos on the tablet.
if ! OUT="$(adb install -r -t "$APK" 2>&1)"; then
  echo "$OUT" >&2
  echo "Install failed, nothing was changed. Other signing key: back up the photos, then uninstall $PKG by hand" >&2
  exit 1
fi

# Screen-relative tap (fractions of width/height): content-desc lookups via `uiautomator dump`
# never settle on the constantly redrawing live view.
# Current (rotated) size from a screenshot header; `wm size` reports the natural portrait size.
read -r W H < <(adb exec-out screencap -p | python3 -c 'import struct,sys; d=sys.stdin.buffer.read(24); print(*struct.unpack(">II", d[16:24]))')
tap() { adb shell input tap "$(awk -v f="$1" -v w="$W" 'BEGIN{printf "%d", f*w}')" "$(awk -v f="$2" -v h="$H" 'BEGIN{printf "%d", f*h}')"; }

adb shell cmd package compile --reset "$PKG" >/dev/null
for i in $(seq 1 "$ITERATIONS"); do
  echo "Journey $i/$ITERATIONS" >&2
  adb shell am force-stop "$PKG"
  adb shell am start -W -n "$PKG/.MainActivity" >/dev/null
  sleep 5
  tap 0.964 0.047; sleep 3; adb shell input keyevent BACK; sleep 2   # settings
  tap 0.860 0.047; sleep 3; adb shell input keyevent BACK; sleep 2   # gallery
  tap 0.500 0.797; sleep 2; adb shell input keyevent BACK; sleep 1   # template picker
  adb shell am broadcast -a androidx.profileinstaller.action.SAVE_PROFILE \
    -n "$PKG/androidx.profileinstaller.ProfileInstallReceiver" >/dev/null
  sleep 2
done

adb shell pm dump-profiles --dump-classes-and-methods "$PKG" >/dev/null
NEW="app/build/baseline-prof.txt"   # checked first, so a bad dump never replaces the committed profile
adb shell cat "/data/misc/profman/$PKG-primary.prof.txt" | tr -d '\r' > "$NEW"
RULES="$(wc -l < "$NEW")"
APP_RULES="$(grep -c "L${PKG//.//}/" "$NEW" || true)"
(( RULES > 1000 && APP_RULES > 100 )) || { echo "Profile looks empty ($RULES rules, $APP_RULES app rules)" >&2; exit 1; }
mkdir -p "$DEST"
mv "$NEW" "$DEST/baseline-prof.txt"
echo "Profile: $RULES rules ($APP_RULES app) -> $DEST/baseline-prof.txt (commit it)"
