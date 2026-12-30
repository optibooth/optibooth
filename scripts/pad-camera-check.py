#!/usr/bin/env python3
"""Hardware regression check of the Sony USB camera path on the booth tablet.

Runs only the checks that cover the files changed since origin/main (or --since REF); --all runs
everything. Drives the installed debug build (never builds, installs or deletes photos), reads its log and
prints PASS/FAIL/SKIP with evidence. Stops at the first FAIL (--keep-going: runs the rest too) and
as soon as the camera is gone from USB. Exit code: 0 no FAIL, 1 FAIL or unconfirmed restore,
2 setup error, 130 interrupted.

Privacy: no screenshots; photos stay on the tablet, only JPEG markers and dimensions are read.
Settings: a snapshot inside the app's private directory is put back at the end; only the
whitelisted fields in `setting()` ever leave the tablet.
"""
import argparse
import collections
import re
import secrets
import signal
import subprocess
import sys
import threading
import time
import xml.etree.ElementTree as ET
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parent
RES = SCRIPTS.parent / "app/src/main/res"
PKG = re.search(r'applicationId = "(.+?)"', (SCRIPTS.parent / "app/build.gradle.kts").read_text())[1]
LABEL_PROP, LEVEL_PROP = "debug.optibooth.automation", "log.tag.Optibooth"
STORE = "files/datastore/optibooth_datastore.preferences_pb"
SNAPSHOT = "files/pad-camera-check.snapshot"
DUMP = "/data/local/tmp/pad-camera-check.xml"
CAM = "(?:CAM|SONY)"  # log prefix: CAM_ since the vendor drivers, SONY_ before
USB_TROUBLE = (rf"PTP_TRANSPORT_FAIL|PTP_DRAINED_STALE_IN|{CAM}_SESSION_ERR|{CAM}_PTP_RESET|CONNECTING_STALL"
               r"|CAM_DRIVER_FALLBACK")
RAW_FORMAT = "fmt=0xb101"  # body set to RAW+JPEG: its RAW files are dropped on purpose
SESSION_ERROR = "CAM_SESSION_ERR"
MAX_SESSION_ERRORS = 5  # in one wait; the app retries every 1.5 s, so more waiting does not help
LOST_AFTER_S = 15  # a mode change or replug brings the camera back within seconds
CAPTURE_TROUBLE = USB_TROUBLE + r"|PTP_NOT_JPEG|PTP_STALE_OBJECT_DRAIN|PTP_SKIP_NON_JPEG|PTP_CAPTURE_REFUSED"


class Fail(Exception):
    """The check failed; the message is the evidence."""


class Skip(Exception):
    """The check does not apply to this booth or run."""


# ---------------------------------------------------------------- adb

def adb(*args, timeout=30):
    return subprocess.run(["adb", *args], capture_output=True, text=True, errors="replace", timeout=timeout)


def sh(cmd, timeout=30, check=True):
    r = adb("shell", cmd, timeout=timeout)
    if check and r.returncode:
        raise Fail(f"adb shell failed ({r.returncode}): {cmd[:60]} {r.stderr.strip()[:120]}")
    return r.stdout.strip()


def app(cmd, check=True):
    """Runs one command as the app's user inside its data directory."""
    return sh(f"run-as {PKG} {cmd}", check=check)


def app_pid():
    return sh(f"pidof -s {PKG}", check=False)


def set_prop(name, value):
    sh(f"setprop {name} '{value}'")
    if sh(f"getprop {name}") != value:
        raise Fail(f"setprop {name} had no effect")


def setting(key):
    """One non-secret field of the live settings; the rest of the file is filtered on the tablet."""
    if key == "adminPinHash":
        raise ValueError("secret: use has_pin()")
    # Nested objects (operatorStyle) repeat field names like captureMode: cut them out first.
    out = sh(f"run-as {PKG} grep -aoE '\"countdownSec\":([^{{}}]|[{{][^{{}}]*[}}])*\"adminPinHash\":[^{{}}]*' {STORE}"
             f" | sed 's/{{[^{{}}]*}}/0/g' | grep -oE '\"{key}\":(\"[A-Za-z0-9_]*\"|[a-z0-9]+)' | sort -u", check=False).splitlines()
    if len(out) != 1:
        raise Fail(f"cannot read setting {key} ({len(out)} values)")
    return out[0].split(":", 1)[1].strip('"')


def has_pin():
    n = sh(f"run-as {PKG} grep -ao '\"adminPinHash\":null' {STORE} | wc -l", check=False)
    return n == "0"


def wait_for(what, probe, timeout, every=0.3):
    end = time.monotonic() + timeout
    while True:
        value = probe()
        if value:
            return value
        camera_alive()
        if time.monotonic() > end:
            raise Fail(f"{what}: not within {timeout} s")
        time.sleep(every)


# ---------------------------------------------------------------- log

Line = collections.namedtuple("Line", "pid tag msg raw")


class Log(threading.Thread):
    """Continuous logcat. Reconnects after adb hiccups and replays from the last timestamp."""
    FORMAT = re.compile(r"(\d\d-\d\d [\d:.]+)\s+(\d+)\s+\d+ \w (.+?)\s*: (.*)")

    def __init__(self, copy_to=None):
        super().__init__(daemon=True)
        self.lines, self.cond, self.proc = [], threading.Condition(), None
        self.copy, self.stopped, self.marks = copy_to, False, 0

    def run(self):
        last = ""
        while not self.stopped:
            recent = {l.raw for l in self.lines[-200:]}
            self.proc = subprocess.Popen(
                ["adb", "logcat", "-v", "threadtime", "-T", last or "1", "-s", "Optibooth:V", "AndroidRuntime:E"],
                stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True, errors="replace", start_new_session=True)
            for raw in self.proc.stdout:
                raw = raw.rstrip()
                m = self.FORMAT.match(raw)
                if not m or raw in recent:
                    continue
                last = m[1]
                with self.cond:
                    self.lines.append(Line(m[2], m[3], m[4], raw))
                    self.cond.notify_all()
                if self.copy:
                    self.copy.write(raw + "\n")
            self.proc.wait()
            time.sleep(0.5)

    def stop(self):
        self.stopped = True
        if self.proc:
            self.proc.terminate()
        self.join(5)

    def mark(self):
        """Position in the log. The marker must arrive: proves that capture and log level work."""
        self.marks += 1
        text = f"PAD_CHECK_MARK {id(self):x}-{self.marks}"
        start = len(self.lines)
        sh(f"log -p i -t Optibooth '{text}'")
        return self.wait(re.escape(text), start, 10, "log marker (logcat or log level broken)")[0] + 1

    def wait(self, regex, since, timeout, what=None):
        """First match after `since` as (index, match)."""
        end, i, pattern = time.monotonic() + timeout, since, re.compile(regex)
        with self.cond:
            while True:
                while i < len(self.lines):
                    m = pattern.search(self.lines[i].msg)
                    if m:
                        return i, m
                    i += 1
                camera_alive()
                errors = [l.msg for l in self.lines[since:] if f"{SESSION_ERROR}:" in l.msg]
                if len(errors) >= MAX_SESSION_ERRORS and not Run.errors_expected:
                    raise Fail(f"{what or regex}: gave up after {len(errors)} failed sessions, last: {errors[-1][:110]}")
                left = end - time.monotonic()
                if left <= 0:
                    tail = [l.msg for l in self.lines[since:] if "PAD_CHECK_MARK" not in l.msg][-1:]
                    raise Fail(f"{what or regex}: not within {timeout} s (last log: {tail[0][:110] if tail else 'none'})")
                self.cond.wait(min(left, 1))

    def find(self, regex, since=0):
        return [m for m in (re.search(regex, l.msg) for l in self.lines[since:]) if m]


# ---------------------------------------------------------------- UI

class Strings:
    """App texts by resource name in the app's current language."""

    def __init__(self):
        loc = re.search(r"\[([\w-]+)", sh(f"cmd locale get-app-locales {PKG}", check=False))
        self.locale = loc[1] if loc else sh("getprop persist.sys.locale") or sh("getprop ro.product.locale")
        self.table = self._load("values") | self._load(f"values-{self.locale.split('-')[0]}")

    @staticmethod
    def _load(folder):
        path = RES / folder / "strings.xml"
        if not path.exists():
            return {}
        return {e.get("name"): re.sub(r"\\(.)", lambda m: "\n" if m[1] == "n" else m[1], "".join(e.itertext()))
                for e in ET.parse(path).getroot().iter("string")}

    def __call__(self, name, *args):
        text = self.table[name]
        for i, a in enumerate(args, 1):
            text = re.sub(rf"%{i}\$[sd]", lambda _: str(a), text)
        return text


class Node:
    def __init__(self, e):
        self.text, self.desc = e.get("text", ""), e.get("content-desc", "")
        x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", e.get("bounds")))
        self.x, self.y = (x1 + x2) // 2, (y1 + y2) // 2


def screen():
    """Labelled nodes of all windows (a dialog must not hide what is going on behind it)."""
    for _ in range(4):  # another uiautomator client may be connected for a moment
        out = sh(f"rm -f {DUMP}; uiautomator dump --windows {DUMP} >/dev/null 2>&1; cat {DUMP}; rm -f {DUMP}", check=False)
        if out.endswith("</displays>"):
            nodes = [Node(e) for e in ET.fromstring(out).iter("node") if e.get("package") == PKG]
            return [n for n in nodes if n.text or n.desc]
        time.sleep(0.5)
    raise Fail("no UI dump from uiautomator")


def find(nodes, label, prefix=False):
    for n in nodes:
        for t in (n.text, n.desc):
            if t == label or (prefix and t.startswith(label)):
                return n
    return None


def swipe(x, y, dx=2, dy=2, ms=60):
    sh(f"input swipe {x} {y} {x + dx} {y + dy} {ms}")  # a tap needs a small move


def tap(label, prefix=False, timeout=8, where=lambda n, nodes: True):
    """Waits for the label, then taps it."""
    def probe():
        nodes = screen()
        hits = [n for n in nodes if find([n], label, prefix) and where(n, nodes)]
        return hits[-1] if hits else None
    n = wait_for(f'"{label}" on screen', probe, timeout)
    swipe(n.x, n.y)


def wait_label(label, timeout=8, prefix=False):
    return wait_for(f'"{label}" on screen', lambda: find(screen(), label, prefix), timeout)


# ---------------------------------------------------------------- app control

class Run:
    """State of this run."""
    log = S = None
    label = "camera-check"
    stopped_pids = set()    # processes ended by this script, everything else is a crash
    attract_after = None    # seconds until attract mode started in the live view (positive control)
    pin = None
    gone = None             # time the camera left USB for good
    camera_optional = False  # unplugged on purpose, or not needed any more
    errors_expected = False  # failed sessions are part of the check
    live_view = True        # False: body without live view over USB (e.g. ILCE-6000)


def shutter(nodes):
    """Shutter button of the live view with the Sony camera active, else None."""
    onboard = {Run.S("camera_front"), Run.S("camera_back")}
    return None if any(n.text in onboard for n in nodes) else find(nodes, Run.S("cd_shutter_capture", "").rstrip(")"), prefix=True)


def stop_app():
    pid = app_pid()
    if pid:
        Run.stopped_pids.add(pid)
        sh(f"am force-stop {PKG}")
        wait_for("app stopped", lambda: not app_pid(), 5)


def wait_session(since, timeout=45):  # older bodies need > 10 s to switch to remote control
    """Session ready with the Sony driver, followed by a plausible live view frame header."""
    i, m = Run.log.wait(rf"{CAM}_SESSION_READY model=(.+)", since, timeout)
    if "driver=" in m[1] and not re.search(r"driver=sony\b", m[1]):
        raise Fail(f"session without the Sony driver: {m[1]}")
    Run.live_view = "liveView=false" not in m[1]
    if not Run.live_view:
        return f"{m[1]} ready"
    _, h = Run.log.wait(r"PTP_LV_HDR rawSize=(\d+) off=\d+ sz=(\d+)", i, 10)
    if not 1000 < int(h[2]) < int(h[1]):
        raise Fail(f"implausible live view header: {h[0]}")
    return f"{m[1]} ready, live view frame {h[2]} bytes"


def launch():
    """Fresh app start with the Sony camera; returns the evidence of the session."""
    stop_app()
    mark = Run.log.mark()
    r = subprocess.run([SCRIPTS / "pad-deploy.sh", "--no-build"], capture_output=True, text=True, timeout=60)
    if r.returncode:
        raise Fail(f"pad-deploy.sh --no-build: {r.stderr.strip()[-150:]}")
    _, first = Run.log.wait(rf"{CAM}_SESSION_READY|CAMERAX_BOUND", mark, 50, "camera session after app start")
    if first[0] == "CAMERAX_BOUND":  # the booth was left on a tablet camera
        mark = Run.log.mark()
        pick_usb_camera()
    return wait_session(mark)


def pick_usb_camera():
    """Picks the camera that is not one of the tablet: its name depends on the build."""
    S = Run.S
    names = open_camera_choice()
    usb = [n for n in names if n not in (S("camera_front"), S("camera_back"))]
    if not usb:
        raise Fail(f"no USB camera in the camera menu: {', '.join(names)}")
    tap(usb[0])


def open_camera_choice():
    """Opens the camera drop-down of the quick menu; returns the names in it, top to bottom."""
    S = Run.S
    tap(S("cd_camera_menu"))
    wait_label(S("common_supported_devices"))
    closed = {(n.text, n.y) for n in screen()}
    tap(S("common_camera"))

    def options():
        fresh = [n for n in screen() if n.text and (n.text, n.y) not in closed]
        return [n.text for n in sorted(fresh, key=lambda n: n.y)] if len(fresh) > 1 else None
    return wait_for("camera drop-down", options, 8)


def ready():
    """Live view in front with the Sony camera; restarts the app if it is anywhere else."""
    set_prop(LABEL_PROP, Run.label)
    for retry in (False, True):
        if retry:
            print("  (app not on the live view: restarting it)", flush=True)
            launch()
        try:
            button = wait_for("live view with the Sony camera", lambda: shutter(screen()), 15)
            Run.live_view = not find(screen(), Run.S("capture_look_at_camera"))
            return button
        except Fail:
            if retry:
                raise


def open_settings():
    if has_pin():
        raise Skip("admin PIN is set: settings are not reachable for the script")
    tap(Run.S("common_settings"))
    wait_label(Run.S("common_done"))


def close_settings():
    tap(Run.S("common_done"))


def pick_template(label):
    """Taps a template of the open picker; its row scrolls sideways and starts at the current one."""
    tile = Run.S("cd_settings_template").split("%1$s")[0]

    def row():
        return [n for n in screen() if n.desc.startswith(tile)]
    wait_for("template row", row, 8)
    for direction in (1, -1):  # towards the end, then back to the start
        seen = None
        while True:
            tiles = row()
            if find(tiles, label, prefix=True):
                time.sleep(0.5)  # the row may still move
                return tap(label, prefix=True)
            shown = [n.desc for n in tiles]
            if not tiles or shown == seen:
                break
            seen = shown
            left, right = min(n.x for n in tiles), max(n.x for n in tiles)
            start, end = (right, left) if direction > 0 else (left, right)
            swipe(start, tiles[0].y, (end - start) * 3 // 4, 0, 500)
            time.sleep(0.5)
    raise Fail(f'"{label}" is not in the template row')


def want(quality=None, mode="SINGLE"):
    """Photo quality and template through the UI; confirmed by the persisted settings."""
    S = Run.S
    ready()
    if quality and setting("photoQuality") != quality:
        mark = Run.log.mark()
        open_settings()
        tap(S("settings_tab_capture"))

        def in_photo_section(n, nodes):  # other settings have the same labels; the next section may be off screen
            top, bottom = find(nodes, S("settings_camera_photo_quality")), find(nodes, S("settings_camera_file_format"))
            return top and top.y < n.y and (not bottom or n.y < bottom.y)
        tap(S(f"quality_{quality.lower()}"), where=in_photo_section)
        close_settings()
        wait_for(f"photoQuality={quality} saved", lambda: setting("photoQuality") == quality, 5)
        value = 2 if quality == "LOW" else 1
        if Run.live_view:  # older bodies have no such property and always send the full size
            Run.log.wait(rf"SET_EXT_PROP_U8 code=0xd268 val={value} rc=0x2001", mark, 5, f"camera image size {quality}")
    if mode and setting("captureMode") != mode:
        ready()
        tap(S("cd_shutter_template", ""), prefix=True)
        pick_template(S("cd_settings_template", S(f"mode_{mode.lower()}"), ""))
        wait_for(f"captureMode={mode} saved", lambda: setting("captureMode") == mode, 5)
        tap(S("common_close"))
    return ready()


# ---------------------------------------------------------------- photos

def list_files():
    return set(app("find files/photos files/sources -type f", check=False).splitlines())


def jpeg_size(path, size):
    """(width, height) from the header; the file must have `size` bytes, SOI and EOI."""
    def read(offset, n):
        return bytes.fromhex(app(f"xxd -s {offset} -l {n} -p {path}").replace("\n", ""))
    stored = int(app(f"stat -c %s {path}"))
    if stored != size:
        raise Fail(f"{path}: {stored} bytes stored, {size} expected")
    if read(0, 2) != b"\xff\xd8" or read(size - 2, 2) != b"\xff\xd9":
        raise Fail(f"{path}: JPEG start or end marker missing")
    i = 2
    while i < size - 9:
        b = read(i, 9)
        if b[0] != 0xFF:
            break
        if b[1] in (0xC0, 0xC1, 0xC2):
            return int.from_bytes(b[7:9], "big"), int.from_bytes(b[5:7], "big")
        i += 2 + int.from_bytes(b[2:4], "big")
    raise Fail(f"{path}: no JPEG frame header")


def check_dims(what, dims, min_mp, max_mp):
    w, h = dims
    if not (min_mp <= w * h / 1e6 <= max_mp and max(w, h) <= 2 * min(w, h)):
        raise Fail(f"{what} has implausible dimensions {w}x{h} (expected {min_mp}-{max_mp} MP)")


def shoot(trigger, quality, shots=1, timeout=30):
    """Triggers a capture and verifies downloads, camera originals and the saved file."""
    log = Run.log
    mark = log.mark()
    trigger()
    _, saved = log.wait(r"MVP_PHOTO_SAVED provider=(\S+) file=(\S+) bytes=(\d+) fmt=(\S+) .*qual=(\S+)", mark, timeout)
    if saved[1] != "sony_ptp" or saved[5] != quality:
        raise Fail(f"unexpected capture: provider={saved[1]} qual={saved[5]}, expected sony_ptp {quality}")
    trouble = [t for t in log.find(rf"({CAPTURE_TROUBLE}).*", mark) if RAW_FORMAT not in t[0]]
    if trouble:
        raise Fail(f"camera trouble during the capture: {trouble[0][0][:150]}")
    downloads = [(int(m[1]), int(m[2])) for m in log.find(r"PTP_PHOTO_DOWNLOAD \S+ comp=(\d+) actual=(\d+)", mark)]
    if len(downloads) != shots or any(c != a or not a for c, a in downloads):
        raise Fail(f"{shots} complete download(s) expected, comp/actual: {downloads}")
    triggers = log.find(r"PTP_TRIGGER locked=.*", mark)
    if setting("afBeforeShutter") == "true" and len(triggers) != shots:
        raise Fail(f"{len(triggers)} PTP_TRIGGER lines for {shots} shot(s)")
    refused = [m[0] for m in triggers if re.search(r"rc\w+=0x(?!2001\b)", m[0])]
    if refused:
        raise Fail(f"camera refused a control: {refused[0]}")
    if saved[4] != "JPEG":
        raise Skip(f"output format is {saved[4]}, stored file not checked")
    # The recipe names the untouched camera files of this photo, in shot order.
    recipe = f"files/recipes/{Path(saved[2]).stem}.json"
    sources = wait_for("recipe with the camera originals",
                       lambda: app(f"grep -ao 'src_[0-9a-f]*[.]jpg' {recipe}", check=False).splitlines(), 5)
    if len(sources) != shots:
        raise Fail(f"{len(sources)} camera originals stored for {shots} shot(s)")
    small, medium, large = (1, 4), (4.01, 10), (10.01, 100)  # MP
    for name, (_, actual) in zip(sources, downloads):
        source = jpeg_size(f"files/sources/{name}", actual)
        check_dims("camera original", source, *(small if quality == "LOW" and Run.live_view else large))
    out = jpeg_size(f"files/photos/{saved[2]}", int(saved[3]))
    check_dims("saved photo", out, *{"LOW": small, "MEDIUM": medium, "FULL": large}[quality])
    unlocked = sum("locked=false" in m[0] for m in triggers)
    return (f"{'+'.join(str(a) for _, a in downloads)} bytes complete, camera {source[0]}x{source[1]}, "
            f"saved {saved[2]} {out[0]}x{out[1]}" + (f", {unlocked} without AF lock" if unlocked else ""))


# ---------------------------------------------------------------- checks

CHECKS = collections.OrderedDict()


def check(name, doc):
    def register(fn):
        CHECKS[name] = (doc, fn)
        return fn
    return register


@check("session", "app start reaches a Sony session with live view frames")
def _():
    evidence = launch()
    ready()
    return evidence


@check("photo-low", "single photo at LOW")
def _():
    button = want("LOW")
    return shoot(lambda: swipe(button.x, button.y), "LOW")


@check("photo-full", "single photo at FULL (large transfer)")
def _():
    button = want("FULL")
    return shoot(lambda: swipe(button.x, button.y), "FULL")


@check("collage", "4-photo collage at FULL")
def _():
    button = want("FULL", "POLAROID_4")
    return shoot(lambda: swipe(button.x, button.y), "FULL", shots=4, timeout=75)


@check("autofocus", "a tap in the live view focuses there, the point is gone after the next photo")
def _():
    ready()
    if not Run.live_view:
        raise Skip("no live view: nothing to tap on")
    button, mark = want(), Run.log.mark()
    size = re.search(r"cur=(\d+)x(\d+)", sh("dumpsys window displays"))
    swipe(int(size[1]) // 2, int(size[2]) * 2 // 5)
    Run.log.wait(r"REMOTE_TOUCH_AF_D2E4 .*rc=0x2001", mark, 5, "focus point after a tap in the live view")
    _, m = Run.log.wait(r"AF_ONLY locked=(\w+) (.+)", mark, 8)
    if re.search(r"0x(?!2001\b)", m[2]):
        raise Fail(f"camera refused an AF control: {m[0]}")
    # The body keeps the point until it is cancelled: without this photo the check would leave it behind.
    photo = shoot(lambda: swipe(button.x, button.y), setting("photoQuality"))
    _, end = Run.log.wait(r"REMOTE_TOUCH_CANCEL rc=0x(\w+)", mark, 5, "focus point cancelled after the photo")
    if end[1] != "2001":
        raise Fail(f"camera refused to drop the focus point: rc=0x{end[1]}")
    return f"{m[0]}; {photo}; focus point cancelled"


@check("volume-key", "volume key fires the shutter and does not change the volume")
def _():
    if setting("remoteShutterKeysEnabled") != "true":
        raise Skip("remote shutter keys are off in the settings")
    want()

    def volume():
        return re.search(r"volume is (\d+)", sh("cmd media_session volume --stream 3 --get"))[1]
    before = volume()
    try:
        evidence = shoot(lambda: sh("input keyevent KEYCODE_VOLUME_UP"), setting("photoQuality"))
    finally:
        after = volume()
        if after != before:
            sh(f"cmd media_session volume --stream 3 --set {before}")
    if after != before:
        raise Fail(f"the key changed the volume {before} -> {after} (restored)")
    return evidence


@check("background", "5x background/foreground: clean reconnect")
def _():
    if setting("kioskModeEnabled") == "true":
        raise Skip("kiosk mode pins the app")
    ready()
    trouble, rounds = [], 5  # a transfer is only hit in some rounds
    for _ in range(rounds):
        mark = Run.log.mark()
        sh("input keyevent KEYCODE_HOME")
        Run.log.wait("USB_CLOSED", mark, 10, "USB_CLOSED after HOME (inconclusive)")
        time.sleep(1.5)
        sh(f"am start -n {PKG}/.MainActivity")  # pad-deploy.sh would restart the process
        evidence = wait_session(mark)
        trouble += [m[0][:130] for m in Run.log.find(rf"({USB_TROUBLE}).*", mark)]
    if trouble:
        kinds = collections.Counter(re.match(r"\w+", t)[0] for t in trouble)
        raise Fail(f"reconnected {rounds}/{rounds}, but " + ", ".join(f"{n}x {k}" for k, n in kinds.items())
                   + f"; first: {trouble[0]}")
    return f"{rounds}/{rounds} clean, last: {evidence}"


@check("reconnect", "manual reconnect from the camera menu")
def _():
    ready()
    mark = Run.log.mark()
    tap(Run.S("cd_camera_menu"))
    tap(Run.S("common_reconnect"))
    Run.log.wait(f"{CAM}_RENEW_SESSION userInitiated=true", mark, 5)
    evidence = wait_session(mark)
    trouble = Run.log.find(rf"({USB_TROUBLE}).*", mark)
    if trouble:
        raise Fail(f"reconnected, but {trouble[0][0][:150]}")
    return evidence


@check("front-camera", "switch to the front camera and back")
def _():
    ready()
    mark = Run.log.mark()
    open_camera_choice()
    tap(Run.S("camera_front"))
    Run.log.wait("CAMERAX_BOUND id=onboard_front", mark, 15)
    back = Run.log.mark()
    pick_usb_camera()
    Run.log.wait("CAMERA_PROVIDER_SWITCHED id=sony_ptp", back, 10)
    evidence = wait_session(back)
    ready()
    notes = Run.log.find(rf"({USB_TROUBLE})", mark)
    return f"front camera ready; back: {evidence}" + (f"; note: {', '.join(m[0] for m in notes)}" if notes else "")


@check("kill-af", "app killed while AF is held, next photo after a restart is fine")
def _():
    Run.errors_expected = True  # the body may need up to a minute after the kill
    quality = setting("photoQuality")
    for attempt in range(1, 4):
        button = want()
        mark, pid = Run.log.mark(), app_pid()
        # The kill runs on the tablet: adb is too slow for the ~130 ms between AF lock and release.
        killer = subprocess.Popen(
            ["adb", "shell", f"logcat -v brief -T 1 --pid={pid} -s Optibooth:I | run-as {PKG} sh -c "
             f"'while read -r l; do case \"$l\" in *AF_LOCK*) kill -9 {pid}; break;; esac; done'"],
            stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, start_new_session=True)
        try:
            time.sleep(0.5)
            Run.stopped_pids.add(pid)
            swipe(button.x, button.y)
            i, _ = Run.log.wait("AF_LOCK(ED|_TIMEOUT)", mark, 15)
            wait_for("app killed", lambda: app_pid() != pid, 5, every=0.1)
        finally:
            killer.kill()
        time.sleep(0.5)
        late = Run.log.find("PTP_TRIGGER|AF_ONLY", i)
        session = launch()
        if late:
            continue  # AF was already released: proves nothing
        button = ready()
        photo = shoot(lambda: swipe(button.x, button.y), quality)
        return f"killed before AF release (attempt {attempt}); {session}; {photo}"
    raise Fail("inconclusive: the kill came after the AF release 3 times")


# ---------------------------------------------------------------- attract mode

def attract_visible(nodes):
    return find(nodes, Run.S("attract_cta")) is not None


def need_attract():
    if setting("attractModeEnabled") != "true":
        raise Skip("attract mode is off in the settings")
    if Run.attract_after is None:
        raise Fail("inconclusive: attract mode did not start in the live view in this run")


@check("attract-live", "attract mode starts in the live view (positive control)")
def _():
    if setting("attractModeEnabled") != "true":
        raise Skip("attract mode is off in the settings")
    ready()
    idle = int(setting("attractIdleSec"))
    if attract_visible(screen()):
        raise Fail("attract mode is on screen while the automation label is set")
    set_prop(LABEL_PROP, "")
    start = time.monotonic()
    try:
        wait_for("attract mode in the live view", lambda: attract_visible(screen()), idle + 20)
        after = time.monotonic() - start
    finally:
        set_prop(LABEL_PROP, Run.label)
    if after < idle - 2:
        raise Fail(f"attract mode started after {after:.0f} s, {idle} s expected")
    wait_for("attract mode gone with the automation label", lambda: not attract_visible(screen()), 8)
    Run.attract_after = after
    return f"started after {after:.0f} s (idle {idle} s)"


def stays_out(where, marker, close=None):
    """Waits longer than attract mode needed in the live view; `marker` must stay on screen.

    `close`: button of a dialog. Android hides the window behind a dialog from uiautomator, so the
    verdict comes from closing it: attract mode that started behind it would still be running.
    """
    wait_label(marker)
    pid, limit = app_pid(), Run.attract_after + 8
    set_prop(LABEL_PROP, "")
    start, looks = time.monotonic(), 0
    try:
        while time.monotonic() - start < limit:
            nodes = screen()
            looks += 1
            if attract_visible(nodes):
                raise Fail(f"attract mode covers {where} after {time.monotonic() - start:.0f} s")
            if not find(nodes, marker):
                raise Fail(f"inconclusive: {where} left the screen")
            time.sleep(1)
        if close:
            tap(close)  # label still cleared: setting it would stop attract mode and hide the bug
            nodes = wait_for(f"{where} closed", lambda: (lambda n: n if not find(n, marker) else None)(screen()), 8)
            if attract_visible(nodes):
                raise Fail(f"attract mode started behind {where}")
            if not shutter(nodes):
                raise Fail(f"inconclusive: no live view after closing {where}")
        if sh(f"getprop {LABEL_PROP}") or app_pid() != pid:
            raise Fail("inconclusive: automation label set by someone else or app restarted")
    finally:
        set_prop(LABEL_PROP, Run.label)
    time.sleep(1.5)  # the app polls the label every second
    return f"not shown for {limit:.0f} s in {where} ({looks} looks; live view: {Run.attract_after:.0f} s)"


@check("attract-settings", "attract mode stays out of the settings")
def _():
    need_attract()
    ready()
    open_settings()
    evidence = stays_out("the settings", Run.S("common_done"))
    close_settings()
    return evidence


@check("attract-gallery", "attract mode stays out of the gallery")
def _():
    need_attract()
    ready()
    photos = [f for f in list_files() if f.startswith("files/photos/")]
    if not photos:
        raise Skip("no photos: the gallery button is hidden")
    count = str(len(photos))  # the gallery pill is labelled with the photo count
    mirror = wait_label(Run.S("common_mirror"))
    tap(count, where=lambda n, _: abs(n.y - mirror.y) < 60)
    evidence = stays_out("the gallery", Run.S("common_gallery_count", count))
    tap(Run.S("common_close"))
    return evidence


@check("attract-pin", "attract mode stays out of the PIN prompt")
def _():
    S = Run.S
    if has_pin():
        raise Skip("the app already has an admin PIN")
    need_attract()
    ready()
    open_settings()
    tap(S("settings_tab_system"))
    for _ in range(8):
        nodes = screen()
        if find(nodes, S("settings_capture_pin_set")):
            break
        title = find(nodes, S("common_settings"))
        swipe(title.x + 1200 if title else 1500, 1400, 0, -900, 400)
    Run.pin = f"{secrets.randbelow(10 ** 6):06d}"
    print(f"  temporary admin PIN: {Run.pin} (removed after this check)", flush=True)
    try:
        tap(S("settings_capture_pin_set"))
        wait_label(S("settings_capture_pin_new"))
        sh(f"input text {Run.pin}")
        tap(S("common_next"))
        wait_label(S("settings_capture_pin_repeat"))
        sh(f"input text {Run.pin}")
        tap(S("common_save"))
        wait_for("PIN saved", has_pin, 8)
        close_settings()
        tap(S("common_settings"))
        evidence = stays_out("the PIN prompt", S("booth_pin_prompt_title"), close=S("common_cancel"))
    finally:
        restore_settings()
        Run.pin = None
    launch()
    return evidence + "; PIN removed"


# ---------------------------------------------------------------- unplug / replug

@check("replug", "unplug and replug by hand (needs --replug)")
def _():
    if not Run.replug:
        raise Skip("interactive, run with --replug")
    need_attract()
    ready()
    Run.camera_optional = True
    mark = Run.log.mark()
    print("\a  >>> UNPLUG the camera now (USB cable), then leave the tablet alone", flush=True)
    Run.log.wait(f"{CAM}_USB_DETACHED", mark, 120, "unplug")
    evidence = stays_out("the connection screen", Run.S("booth_disconnected_usb"))
    mark = Run.log.mark()
    print("\a  >>> PLUG the camera back in", flush=True)
    Run.log.wait("USB_ATTACHED|USB_OK|USB_PERMISSION_REQUEST", mark, 120, "replug")
    granted = ""
    try:
        Run.log.wait(f"{CAM}_SESSION_READY", mark, 10)
    except Fail:  # Android asks for the USB permission again after a replug
        subprocess.run(["adb-grant-usb", PKG], capture_output=True, timeout=60, check=True)
        granted = " (USB permission granted by the script)"
    session = wait_session(mark, 30)
    ready()
    return f"{evidence}; back: {session}{granted}"


@check("health", "whole run: no live view stall, no crash, no unexpected process end")
def _():
    Run.camera_optional = True
    Run.log.mark()  # the log must still be alive, otherwise "nothing found" proves nothing
    bad = [m[0] for m in Run.log.find(r"(LIVE_VIEW_STALL|CONNECTING_STALL).*", Run.first)]
    bad += [l.raw for l in Run.log.lines[Run.first:] if l.tag == "AndroidRuntime" and f"Process: {PKG}" in l.msg]
    exits = re.findall(r"timestamp=(\S+ \S+) pid=(\d+).*?reason=(\d+) \((.*?)\)",
                       sh(f"dumpsys activity exit-info {PKG}"), re.S)
    ours = [e for e in exits if e[0] >= Run.device_start]
    for when, pid, code, reason in ours:
        # 10 = force-stop, 2 = signal (kill-af); anything else, or any other process, is unexpected
        if pid not in Run.stopped_pids or code not in ("10", "2"):
            bad.append(f"process {pid} ended {when}: {reason}")
    if bad:
        raise Fail("; ".join(b[:150] for b in bad))
    if Run.stopped_pids and not ours:
        raise Fail("inconclusive: exit-info does not list the restarts of this run")
    return f"{len(Run.log.lines) - Run.first} log lines, {len(ours)} process ends, all by this script"


# ---------------------------------------------------------------- selection

SOURCES = "app/src/main/java/de/optibooth/"
# Changed file (regex below SOURCES) -> checks that exercise it. "session" and "health" always run.
COVERAGE = (
    (r"(ptp|usb)/", "photo-full reconnect background kill-af"),
    (r"camera/driver/", "collage autofocus"),  # collage: four full-size transfers with AF
    (r"camera/UsbCameraProvider", "collage autofocus reconnect"),
    (r"camera/Camera(Repository|Controller|Provider)", "collage autofocus"),
    (r"camera/OnboardCameraProvider", "front-camera"),
    (r"camera/DeviceAvailabilityMonitor", "reconnect front-camera"),
    (r"(render|storage|io)/|ui/CaptureSessionController|ui/components/(Immersive|LiveView|FocusMarks)", "collage"),
    (r"settings/", "photo-low"),
    (r"MainActivity|ui/OptiboothViewModel", "background volume-key"),
    (r"ui/(attract|powersave)/", "attract"),
)


def git(*args):
    r = subprocess.run(["git", "-C", str(SCRIPTS.parent), *args], capture_output=True, text=True)
    if r.returncode:
        raise ValueError(r.stderr.strip())
    return r.stdout.split()


def covering(files):
    """Names of the checks that exercise these changed files."""
    names = set()
    for f in files:
        if f.startswith(SOURCES):
            names |= {n for regex, checks in COVERAGE if re.match(regex, f[len(SOURCES):]) for n in checks.split()}
    return names


def changed_files(since):
    base = since or git("merge-base", "HEAD", "origin/main")[0]
    return git("diff", "--name-only", base, "--") + git("ls-files", "--others", "--exclude-standard")


# ---------------------------------------------------------------- setup / teardown

def sha(path):
    return app(f"sha256sum {path}").split()[0]


def restore_settings():
    """Puts the settings file back byte for byte (the app must not run meanwhile)."""
    stop_app()
    app(f"cp -p {SNAPSHOT} {STORE}.restore")
    app(f"mv {STORE}.restore {STORE}")
    if sha(STORE) != sha(SNAPSHOT):
        raise Fail("settings file differs from the snapshot")


class SetupError(Exception):
    pass


def session_script(*args):
    r = subprocess.run([SCRIPTS / "pad-session.sh", *args], capture_output=True, text=True, timeout=90)
    if r.returncode:
        raise SetupError(f"pad-session.sh {args[0]}: {r.stderr.strip()}")
    return r.stdout.strip()


def camera_lost():
    """When the Sony left the USB bus for good (Android's connect history), else None."""
    present, lost = set(), None
    for address, mode, when, rest in re.findall(
            r"device_address=(\S+)\s+mode=(-?\d+)\s+timestamp=(\d+)(.*?)(?=device_address=|\Z)", sh("dumpsys usb"), re.S):
        if mode == "0" and re.match(r"\s+manufacturer=1356\b", rest):
            present.add(address)
        elif mode == "-1" and address in present:
            present.discard(address)
            lost = time.strftime("%H:%M:%S", time.localtime(int(when) / 1000))
    return None if present else lost


def power():
    """What the charger offers the tablet; hub and camera live on what is left."""
    out = sh("dumpsys battery", check=False)
    amps, volts = (re.search(rf"Max charging {k}: (\d+)", out) for k in ("current", "voltage"))
    if not amps or not volts or volts[1] == "0":
        return "no charger"
    return f"charger {int(volts[1]) / 1e6:.0f} V / {int(amps[1]) / 1e6:.1f} A"


def watch_camera():
    """Sets [Run.gone] once the camera stays away from USB; ends every wait at once."""
    since = None
    while not Run.gone:
        time.sleep(3)
        try:
            lost = None if Run.camera_optional else camera_lost()
        except Exception:  # adb hiccup: says nothing about the camera
            continue
        since = (since or time.monotonic()) if lost else None
        if since and time.monotonic() - since > LOST_AFTER_S:
            Run.gone = f"{lost} ({power()})"


def camera_alive():
    if Run.gone and not Run.camera_optional:
        raise Fail(f"camera gone from USB since {Run.gone}: check cable, hub and camera, then run again")


def execute(names, results, keep_going):
    failed = None
    for name in names:
        if name != "health" and failed and (Run.gone or not keep_going):
            results.append((name, "SKIP", 0, f"not run: {failed} failed"))
            continue
        print(f"[{name}] {CHECKS[name][0]}", flush=True)
        start = time.monotonic()
        try:
            result, evidence = "PASS", CHECKS[name][1]()
        except Skip as e:
            result, evidence = "SKIP", str(e)
        except Exception as e:  # an unexpected error must never look like a pass
            result, evidence = "FAIL", str(e) if isinstance(e, Fail) else f"{type(e).__name__}: {e}"
        if result == "FAIL":
            failed = failed or name
        Run.errors_expected = Run.camera_optional = False
        results.append((name, result, time.monotonic() - start, evidence))
        print(f"  {result}: {evidence}", flush=True)


def run(names, args, results):
    problems, undo = [], []

    def interrupt(*_):
        raise KeyboardInterrupt
    for s in (signal.SIGTERM, signal.SIGHUP):
        signal.signal(s, interrupt)
    try:
        if adb("get-state").stdout.strip() != "device":
            raise SetupError("no adb device")
        if sh(f"run-as {PKG} id", check=False).find("uid=") < 0:
            raise SetupError(f"{PKG} is not installed as a debug build")
        if app(f"ls {SNAPSHOT}", check=False):
            raise SetupError(
                f"a killed run left the original settings in {SNAPSHOT}. Put them back with\n"
                f"  adb shell am force-stop {PKG}; adb shell run-as {PKG} mv {SNAPSHOT} {STORE}\n"
                f"or discard them with\n  adb shell run-as {PKG} rm {SNAPSHOT}")

        was_running = bool(app_pid())
        if session_script("status").startswith("ACTIVE"):
            Run.label = sh(f"getprop {LABEL_PROP}")  # joined: the owner ends it
            undo.append(("automation label", lambda: set_prop(LABEL_PROP, Run.label)))
        else:
            undo.append(("pad-session", end_session))
            session_script("begin", Run.label)

        level = sh(f"getprop {LEVEL_PROP}")
        undo.append(("log level", lambda: set_prop(LEVEL_PROP, level)))
        set_prop(LEVEL_PROP, "VERBOSE")

        Run.device_start = sh("date '+%Y-%m-%d %H:%M:%S'")
        Run.log = Log(args.log)
        Run.log.start()
        undo.append(("log capture", Run.log.stop))
        Run.first = Run.log.mark()
        Run.S = Strings()
        files = list_files()
        undo.append(("file list", lambda: report_files(files)))
        undo.append(("settings", lambda: finish_settings(was_running)))
        app(f"cp -p {STORE} {SNAPSHOT}.tmp")
        app(f"mv {SNAPSHOT}.tmp {SNAPSHOT}")
        if sha(STORE) != sha(SNAPSHOT):
            raise SetupError("settings snapshot failed")
        version = re.search(r"versionName=(\S+)", sh(f"dumpsys package {PKG}"))
        print(f"{PKG} {version[1] if version else '?'}, language {Run.S.locale}, {Run.device_start}, {power()}", flush=True)
        threading.Thread(target=watch_camera, daemon=True).start()
        execute(names, results, args.keep_going)
    finally:
        for s in (signal.SIGINT, signal.SIGTERM, signal.SIGHUP):
            signal.signal(s, signal.SIG_IGN)
        print("Restoring the tablet ...", flush=True)
        for what, step in reversed(undo):
            try:
                step()
            except Exception as e:
                problems.append(f"{what}: {e}")
        for p in problems:
            print(f"WARNING: RESTORE NOT CONFIRMED - {p}", flush=True)
    return problems


def end_session():
    session_script("end")
    if sh(f"getprop {LABEL_PROP}"):
        raise Fail("automation label is still set")


def finish_settings(was_running):
    Run.errors_expected = False
    if not app(f"ls {SNAPSHOT}", check=False):
        return
    set_prop(LABEL_PROP, Run.label)
    try:
        restore_settings()
    except Exception as e:
        pin = f"; the temporary admin PIN {Run.pin} may still be set" if Run.pin else ""
        raise Fail(f"{e}; original settings kept in {SNAPSHOT}{pin}")
    app(f"rm {SNAPSHOT}")
    print("  settings restored (checksum matches)")
    if was_running and (Run.gone or camera_lost()):
        sh(f"am start -n {PKG}/.MainActivity")
        print("  app restarted, not waiting for the lost camera")
    elif was_running:
        print(f"  app restarted: {launch()}")


def report_files(before):
    new = sorted(list_files() - before)
    gone = before - list_files()
    print(f"Files created by this run (kept, under files/ of {PKG}; photos may also be in Pictures/Optibooth):")
    print("\n".join(f"  {f[6:]}" for f in new) or "  none")
    if gone:
        raise Fail(f"{len(gone)} earlier photo files are gone")


def main():
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    which = p.add_mutually_exclusive_group()
    which.add_argument("--all", action="store_true", help="run every check (~7 min): before a release or an event")
    which.add_argument("--since", metavar="REF", help="checks for the files changed since REF (default: origin/main)")
    which.add_argument("--only", metavar="NAME[,NAME]", help="run only these checks (a group like 'attract' works too)")
    p.add_argument("--skip", metavar="NAME[,NAME]", action="append", default=[], help="leave these checks out")
    p.add_argument("--keep-going", action="store_true", help="run the remaining checks after a FAIL")
    p.add_argument("--list", action="store_true", help="list the checks, * = would run")
    p.add_argument("--replug", action="store_true", help="include the interactive unplug/replug check")
    p.add_argument("--log", metavar="FILE", type=argparse.FileType("w", bufsize=1), help="save the captured app log")
    args = p.parse_args()
    def select(names):
        chosen = set()
        for name in filter(None, names.split(",")):
            hits = {c for c in CHECKS if c == name or c.startswith(name + "-")}
            if not hits:
                p.error(f"unknown check: {name} (see --list)")
            chosen |= hits
        return chosen
    if args.all:
        chosen = set(CHECKS) - {"replug"}
    elif args.only:
        chosen = select(args.only)
    else:
        try:
            chosen = {"session"} | select(",".join(covering(changed_files(args.since))))
        except ValueError as e:
            p.error(f"cannot read the changes ({e}); use --all or --only")
    if args.replug:
        chosen.add("replug")
        if not args.list and not sys.stdin.isatty():
            p.error("--replug needs an operator at a terminal")
    if any(c.startswith("attract-") for c in chosen) or args.replug:
        chosen.add("attract-live")  # positive control
    chosen.add("health")
    chosen -= select(",".join(args.skip))
    Run.replug = args.replug
    if args.list:
        print("\n".join(f"{'*' if n in chosen else ' '} {n:17} {doc}" for n, (doc, _) in CHECKS.items()))
        return 0
    print("Checks:", " ".join(c for c in CHECKS if c in chosen), flush=True)

    started, results, problems, code = time.monotonic(), [], [], 0
    try:
        problems = run([c for c in CHECKS if c in chosen], args, results)
    except (SetupError, Fail, subprocess.TimeoutExpired) as e:
        print(f"SETUP ERROR: {e}", file=sys.stderr)
        code = 2
    except KeyboardInterrupt:
        print("INTERRUPTED: the result is incomplete")
        code = 130
    if results:
        print(f"\n{'CHECK':17} {'RESULT':6} {'TIME':>5}  EVIDENCE")
        for name, result, seconds, evidence in results:
            print(f"{name:17} {result:6} {seconds:4.0f}s  {evidence}")
        print(f"Run time {time.monotonic() - started:.0f} s")
    return code or int(bool(problems) or any(r[1] == "FAIL" for r in results))


if __name__ == "__main__":
    sys.exit(main())
