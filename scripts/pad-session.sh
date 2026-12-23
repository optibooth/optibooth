#!/usr/bin/env bash
# Automation session on the tablet: unlock -> in-app banner -> restore lock state.
#
#   pad-session.sh run LABEL -- CMD...   wrap one command (EXIT/INT/TERM-safe)
#   pad-session.sh begin LABEL           multi-step automation (separate adb calls) ...
#   pad-session.sh end                   ... always pair with end
#   pad-session.sh status
#
# Banner: `debug.optibooth.automation=<LABEL>` (debuggable app builds; reset on reboot).
# Re-lock: only if the tablet was locked before (KEYCODE_SLEEP; lock_screen_lock_after_timeout=0).
# Nested sessions (e.g. pad-deploy --logs inside `begin`) reuse the outer one and leave it alone.
# Sourceable: defines pad_session_begin / pad_session_end.

# App id from the build (single source of truth for all pad-*.sh scripts).
PAD_APP_ID="$(sed -n 's/^ *applicationId = "\(.*\)"/\1/p' "$(dirname "${BASH_SOURCE[0]}")/../app/build.gradle.kts")"
: "${PAD_APP_ID:?applicationId not found in app/build.gradle.kts}"
PAD_SESSION_PROP="debug.optibooth.automation"
PAD_SESSION_STATE="${XDG_RUNTIME_DIR:-${TMPDIR:-/tmp}}/pad-session.state"
_PAD_SESSION_OWNED=false
# Manual sessions (`begin` without an owner process) expire: a forgotten `end` must not make
# every later script silently "join" it (and never clean it up).
PAD_SESSION_MAX_AGE="${PAD_SESSION_MAX_AGE:-7200}"

_pad_state_get() { sed -n "s/^$1=//p" "$PAD_SESSION_STATE" 2>/dev/null | head -n1; }

# Active = state file whose owner is alive (run) or manual (begin), and the prop is still set
# (a reboot clears the prop -> stale state).
_pad_session_active() {
  [[ -f "$PAD_SESSION_STATE" ]] || return 1
  local pid prop
  pid="$(_pad_state_get pid)"
  if [[ -n "$pid" ]] && ! kill -0 "$pid" 2>/dev/null; then return 1; fi
  if [[ -z "$pid" ]] && _pad_session_expired; then return 1; fi
  prop="$(adb shell getprop "$PAD_SESSION_PROP" 2>/dev/null | tr -d '\r')"
  [[ -n "$prop" ]]
}

_pad_session_expired() {
  local started
  started="$(_pad_state_get started)"
  [[ -z "$started" ]] && return 0   # pre-expiry state files: treat as stale
  (( $(date +%s) - started > PAD_SESSION_MAX_AGE ))
}

# pad_session_begin LABEL [OWNER_PID]
pad_session_begin() {
  local label="$1" owner="${2:-}" out relock=0 inherited=0
  if _pad_session_active; then
    echo "pad-session: joined active session '$(_pad_state_get label)'" >&2
    return 0
  fi
  if [[ -f "$PAD_SESSION_STATE" ]]; then
    # Stale (owner gone, expired or rebooted): take it over, keep its promise to re-lock.
    echo "pad-session: replacing stale session '$(_pad_state_get label)'" >&2
    [[ "$(_pad_state_get relock)" == 1 ]] && inherited=1
  fi
  [[ "$label" =~ ^[A-Za-z0-9._-]{1,24}$ ]] || { echo "pad-session: LABEL must match [A-Za-z0-9._-]{1,24}" >&2; return 2; }
  # From deep sleep (throttled CPU) the PIN can be typed before the bouncer is up: retry once.
  out="$(adb-unlock 2>&1)" || { sleep 1; out="$(adb-unlock 2>&1)"; } || { echo "$out" >&2; return 1; }
  [[ "$out" == *"ALREADY_UNLOCKED"* ]] || relock=1
  (( inherited )) && relock=1
  adb shell setprop "$PAD_SESSION_PROP" "$label"
  printf 'label=%s\nrelock=%s\npid=%s\nstarted=%s\n' "$label" "$relock" "$owner" "$(date +%s)" > "$PAD_SESSION_STATE"
  _PAD_SESSION_OWNED=true
  echo "pad-session: '$label' started (relock after: $([[ $relock == 1 ]] && echo yes || echo no))" >&2
}

pad_session_end() {
  [[ -f "$PAD_SESSION_STATE" ]] || return 0
  local relock
  relock="$(_pad_state_get relock)"
  adb shell setprop "$PAD_SESSION_PROP" "''" 2>/dev/null || true
  if [[ "$relock" == 1 ]]; then
    adb shell input keyevent KEYCODE_SLEEP 2>/dev/null || true
  fi
  rm -f "$PAD_SESSION_STATE"
  _PAD_SESSION_OWNED=false
  echo "pad-session: ended$([[ $relock == 1 ]] && echo ', tablet re-locked')" >&2
}

# For sourcing scripts: end only a session this process started.
pad_session_end_if_owned() { if $_PAD_SESSION_OWNED; then pad_session_end; fi; }

if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
  set -euo pipefail
  case "${1:-}" in
    begin) [[ $# -eq 2 ]] || { echo "Usage: $0 begin LABEL" >&2; exit 2; }; pad_session_begin "$2" ;;
    end) pad_session_end ;;
    status)
      if _pad_session_active; then echo "ACTIVE label=$(_pad_state_get label) relock=$(_pad_state_get relock)"
      else echo "INACTIVE"; fi
      ;;
    run)
      [[ $# -ge 4 && "$3" == "--" ]] || { echo "Usage: $0 run LABEL -- CMD..." >&2; exit 2; }
      label="$2"; shift 3
      trap pad_session_end_if_owned EXIT
      trap 'exit 130' INT
      trap 'exit 143' TERM
      pad_session_begin "$label" "$$"
      "$@"
      ;;
    *) sed -n '2,13p' "$0" | sed 's/^# \{0,1\}//'; exit 2 ;;
  esac
fi
