#!/usr/bin/env bash
set -euo pipefail

# shellcheck source=pad-session.sh
source "$(dirname "${BASH_SOURCE[0]}")/pad-session.sh"

PKG="$PAD_APP_ID"
ACTIVITY="${PKG}/.MainActivity"
BUILD=true
USB_ARG=""
GRANT_USB=false
LOGS=false
LOGS_SECONDS=10
LOGS_FOLLOW=false

while [[ $# -gt 0 ]]; do
  case "$1" in
    --no-build) BUILD=false; shift ;;
    --usb)
      GRANT_USB=true
      if [[ $# -gt 1 && "$2" != --* ]]; then
        USB_ARG="$2"; shift 2
      else
        shift
      fi
      ;;
    --logs)
      LOGS=true
      if [[ $# -gt 1 && "$2" != --* && "$2" =~ ^[0-9]+$ ]]; then
        LOGS_SECONDS="$2"; shift 2
      else
        shift
      fi
      ;;
    --follow) LOGS=true; LOGS_FOLLOW=true; shift ;;
    -h|--help)
      cat <<EOF
Usage: $0 [--no-build] [--usb [vid:pid]] [--logs [seconds]] [--follow]

  --logs [seconds]  Unlock, tail logcat for N seconds (default: 10), restore lock state.
  --follow          Like --logs, but stream until Ctrl-C.

Without --logs/--follow the lock state is left alone: a locked tablet shows the new
build after the next unlock. Multi-step UI checks: scripts/pad-session.sh begin/end.
EOF
      exit 0
      ;;
    *) echo "Unknown option: $1" >&2; exit 1 ;;
  esac
done

adb get-state >/dev/null 2>&1 || { echo "No ADB device connected" >&2; exit 1; }

if $BUILD; then
  if [[ -f $HOME/.local/lib/libprootnet.so && ":${LD_PRELOAD:-}:" != *":$HOME/.local/lib/libprootnet.so:"* ]]; then
    export LD_PRELOAD="$HOME/.local/lib/libprootnet.so${LD_PRELOAD:+:$LD_PRELOAD}"
  fi
  # Package only the tablet's ABI (~10 MB less to push).
  DEVICE_ABI="$(adb shell getprop ro.product.cpu.abi | tr -d '\r')"
  ABI_ARGS=()
  [[ "$DEVICE_ABI" == arm64-v8a || "$DEVICE_ABI" == x86_64 ]] && ABI_ARGS=(-Poptibooth.deviceAbi="$DEVICE_ABI")
  perf-wrap -n pb-deploy ./gradlew assembleDebug "${ABI_ARGS[@]}"
  adb install -r -t app/build/outputs/apk/debug/app-debug.apk
fi

if $LOGS; then
  trap pad_session_end_if_owned EXIT
  trap 'exit 130' INT
  trap 'exit 143' TERM
  pad_session_begin "Deploy-Check" "$$"
fi

if $GRANT_USB; then
  if [[ -n "$USB_ARG" ]]; then
    adb-grant-usb "$PKG" "$USB_ARG"
  else
    adb-grant-usb "$PKG"
  fi
fi

adb shell am start -S -n "$ACTIVITY"

if $LOGS; then
  PID=""
  for _ in {1..10}; do
    PID="$(adb shell pidof -s "$PKG" 2>/dev/null | tr -d '\r' || true)"
    [[ -n "$PID" ]] && break
    sleep 0.3
  done
  if [[ -z "$PID" ]]; then
    echo "App PID not found for logcat" >&2
    exit 1
  fi
  if $LOGS_FOLLOW; then
    adb logcat --pid="$PID" || true   # no exec: the EXIT trap must restore the lock state
    exit 0
  fi
  timeout --preserve-status -s INT "${LOGS_SECONDS}" adb logcat --pid="$PID" || true
  exit 0
fi
