#!/usr/bin/env bash
# On-device instrumentation tests inside a pad-session (unlock -> banner -> restore lock state).
#
#   scripts/pad-uitest.sh [--no-build] [--class FQCN[#method]]...
#
# Installs app + test APK with `install -r` and runs `am instrument` directly instead of
# `connectedDebugAndroidTest`: AGP's runner uninstalls the app afterwards (wipes photos/settings)
# and starts extra JVMs (RAM).
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/.."
# shellcheck source=pad-session.sh
source scripts/pad-session.sh

PKG="$PAD_APP_ID"
RUNNER="${PKG}.test/androidx.test.runner.AndroidJUnitRunner"
BUILD=true
CLASSES=()

while [[ $# -gt 0 ]]; do
  case "$1" in
    --no-build) BUILD=false; shift ;;
    --class) [[ $# -ge 2 ]] || { echo "--class needs a value" >&2; exit 2; }; CLASSES+=("$2"); shift 2 ;;
    -h|--help) sed -n '2,8p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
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
  perf-wrap -n pb-uitest ./gradlew assembleDebug assembleDebugAndroidTest "${ABI_ARGS[@]}"
fi
adb install -r -t app/build/outputs/apk/debug/app-debug.apk >/dev/null
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk >/dev/null

trap pad_session_end_if_owned EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
pad_session_begin "UI-Tests" "$$"

ARGS=()
if [[ ${#CLASSES[@]} -gt 0 ]]; then
  ARGS=(-e class "$(IFS=,; echo "${CLASSES[*]}")")
fi
OUT="$(adb shell am instrument -w "${ARGS[@]}" "$RUNNER" 2>&1 | tr -d '\r' | tee /dev/stderr)"
# am instrument exits 0 even on failures; JUnit's summary line is the verdict.
grep -qE '^OK \([0-9]+ tests?\)' <<< "$OUT"
