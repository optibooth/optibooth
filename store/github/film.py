#!/usr/bin/env python3
"""Cuts the film and the moving banner of the README from one screen recording.

Usage: python3 store/github/film.py TAKE.mp4 FILM.mp4      (needs Pillow, ffmpeg)

TAKE is a recording of the debug build with the demo camera (DemoCameraProvider), 1280 x 2000:
attract mode, template picker, a collage shot inside its frame, the finished collage with its QR code.
SCENES and BANNER say when.
Movements keep their speed, all 60 frames per second. Where the take is not continuous, one rest dissolves into the
next: never cut while something moves.
Writes FILM.mp4 (attached to the README by hand, GitHub takes up to 10 MB; also the video of the store listing) and
docs/images/banner.webp.
"""
import subprocess
import sys
import tempfile
from collections import deque
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

from PIL import Image, ImageDraw

from build import GOLD, OUT, SS, WHITE, background, font, hero_canvas, logo, paste, round_corners, source

FPS, W, H = 60, 1920, 1080
SCREEN, BEZEL, CENTER = (604, 944), 18, (1420, 540)

# from, to (seconds of the take), headline, line below
SCENES = (
    (0.0, 8.8, "Your tablet is\nthe photo booth", "Floating photos invite your guests over"),
    (9.7, 11.9, "Smile,\nyou're live", "Tablet camera or Sony Alpha"),
    (11.9, 15.8, "Pick a\ntemplate", "Collages, frames and boomerangs"),
    (15.8, 22.2, "Strike\na pose", "The picture grows in front of you"),
    (22.2, 23.9, "And here\nit is", "With your title on it"),
    (23.9, 27.4, "Scan it.\nKeep it.", "Over the booth's own Wi-Fi, no internet"),
)
TAPS = ((11.8, 960, 2615), (13.65, 919, 2105), (15.7, 1010, 2860))  # seconds of the take, place on a screen of 1920 x 3000
BANNER = ((9.7, 11.6), (15.8, 26.6))
CARDS = (  # print, width, center, angle
    ("hero", 600, (1180, 290), -5), ("film", 150, (1700, 380), 6), ("rings", 540, (1150, 790), 4),
    ("heart", 400, (1640, 790), -6), ("story", 250, (1040, 540), -4), ("newyear", 700, (1400, 520), 2),
)
DEAL, CARD_TIME, END_TIME, DISSOLVE, TAP_TIME = 0.43, 4.6, 4.0, 0.6, 0.5  # seconds


def ease(x):
    x = min(1.0, max(0.0, x))
    return 1 - (1 - x) ** 3


def shrink(im):
    return im.resize((im.width // SS, im.height // SS), Image.LANCZOS)


def faded(im, amount):
    if amount >= 1:
        return im
    im = im.copy()
    im.putalpha(im.getchannel("A").point(lambda a: int(a * max(0, amount))))
    return im


def mask(size, radius):
    im = Image.new("L", (size[0] * 4, size[1] * 4))
    ImageDraw.Draw(im).rounded_rectangle((0, 0, im.width - 1, im.height - 1), radius * 4, fill=255)
    return im.resize(size, Image.LANCZOS)


def caption(headline, line):
    im = Image.new("RGBA", (900 * SS, 420 * SS))
    d = ImageDraw.Draw(im)
    d.multiline_text((0, 0), headline, font=font("DMSerifDisplay-Regular", 112), fill=WHITE, spacing=4 * SS)
    d.text((4 * SS, 292 * SS), line, font=font("Jost-Medium", 36), fill=GOLD)
    return shrink(im)


def card(name, width, angle):
    side = round(width * 1.75)
    im = Image.new("RGBA", (side * SS, side * SS))
    paste(im, round_corners(source(f"print-{name}", width), 6 * SS), (side / 2, side / 2), angle, shadow=16, strength=170)
    return shrink(im)


def end_card():
    im = Image.new("RGBA", (W * SS, H * SS))
    d = ImageDraw.Draw(im)
    mark = logo(150)
    im.alpha_composite(mark, ((im.width - mark.width) // 2, 250 * SS))
    for y, text, name, size, fill in (
        (500, "Optibooth", "DMSerifDisplay-Regular", 150, WHITE),
        (630, "The offline photo booth for your event", "Jost-Medium", 44, GOLD),
    ):
        d.text((im.width / 2, y * SS), text, font=font(name, size), fill=fill, anchor="mm")
    return shrink(im)


def stage():
    """Background with the empty tablet."""
    c = background(W, H, CENTER)
    w, h = SCREEN[0] + 2 * BEZEL, SCREEN[1] + 2 * BEZEL
    body = round_corners(Image.new("RGBA", (w * SS, h * SS), "#07080B"), 40 * SS)
    ImageDraw.Draw(body).rounded_rectangle((0, 0, w * SS - 1, h * SS - 1), 40 * SS, outline="#3A404C", width=SS)
    paste(c, body, CENTER, shadow=26, strength=190)
    return shrink(c).convert("RGB")


def read_take(take, start, end, size, fps, target):
    """Frames of one part as raw RGB."""
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-ss", str(start), "-i", take, "-t", str(end - start),
                    "-vf", f"fps={fps},scale={size[0]}:{size[1]}:flags=lanczos",
                    "-pix_fmt", "rgb24", "-f", "rawvideo", str(target)], check=True)
    return target.stat().st_size // (size[0] * size[1] * 3)


def stream(take, start, count):
    """The next [count] frames of the take for the screen, one after the other."""
    size = SCREEN[0] * SCREEN[1] * 3
    with subprocess.Popen(["ffmpeg", "-v", "error", "-ss", str(start), "-i", take, "-frames:v", str(count),
                           "-vf", f"fps={FPS},scale={SCREEN[0]}:{SCREEN[1]}:flags=lanczos",
                           "-pix_fmt", "rgb24", "-f", "rawvideo", "-"], stdout=subprocess.PIPE) as reader:
        for _ in range(count):
            data = reader.stdout.read(size)
            if len(data) < size:
                sys.exit(f"The take ends before {start + count / FPS:.1f} s")
            yield data


def frame_of(path, index, size):
    length = size[0] * size[1] * 3
    with open(path, "rb") as f:
        f.seek(index * length)
        return Image.frombytes("RGB", size, f.read(length))


L = {}


def prepare():
    """Layers every process needs, drawn once."""
    L["stage"], L["plain"] = stage(), shrink(background(W, H, (W / 2, H / 2))).convert("RGB")
    L["screen"], L["end"] = mask(SCREEN, 22), end_card()
    L["captions"] = [caption(*cut[2:]) for cut in SCENES]
    L["cards_caption"] = caption("Made for\nevery party", "Weddings, birthdays, Christmas, New Year")
    L["cards"] = [(card(n, w, a), at) for n, w, at, a in CARDS]


def show_caption(im, text, t, duration, first=False):
    """[t]: seconds since it came."""
    if first:  # the player shows the first frame until somebody presses play
        t += 0.7
        duration += 0.7
    alpha = min(ease(t / 0.4), ease((duration - t) / 0.24))
    im.paste(faded(text, alpha), (120, 360 + round(26 * (1 - ease(t / 0.47)))), faded(text, alpha))


def show_taps(shot, at):
    """A ring where the screen was touched."""
    for t, x, y in TAPS:
        p = (at - t) / TAP_TIME
        if 0 <= p < 1:
            k, x, y = 4, x * SCREEN[0] / 1920, y * SCREEN[1] / 3000
            layer = Image.new("RGBA", (120 * k, 120 * k))
            d, c, r = ImageDraw.Draw(layer), 60 * k, (10 + 34 * ease(p)) * k
            d.ellipse((c - r, c - r, c + r, c + r), fill=(255, 255, 255, round(90 * (1 - p))), outline=(255, 255, 255, round(255 * (1 - p))), width=3 * k)
            layer = layer.resize((120, 120), Image.LANCZOS)
            shot.paste(layer, (round(x) - 60, round(y) - 60), layer)


def scene(n, t, data):
    """Scene [n], [t] seconds after its start; later than its end: only what moves on, for a dissolve."""
    start, end = SCENES[n][:2]
    im, shot = L["stage"].copy(), Image.frombytes("RGB", SCREEN, data)
    show_taps(shot, start + t)
    im.paste(shot, (CENTER[0] - SCREEN[0] // 2, CENTER[1] - SCREEN[1] // 2), L["screen"])
    if t < end - start:
        show_caption(im, L["captions"][n], t, end - start, first=n == 0)
    return im


def cards(t):
    im = L["plain"].copy()
    for n, (picture, at) in enumerate(L["cards"]):
        p = ease((t - n * DEAL) / 0.47)
        if p > 0:
            size = round(picture.width * (1.25 - 0.25 * p))
            card = faded(picture if p >= 1 else picture.resize((size, size), Image.BILINEAR), min(1, p * 1.3))
            im.paste(card, (at[0] - card.width // 2, at[1] - card.height // 2), card)
    show_caption(im, L["cards_caption"], t, CARD_TIME)
    return Image.blend(im, L["plain"], 1 - ease((CARD_TIME - t) / 0.33))


def end(t):
    im = L["plain"].copy()
    card = faded(L["end"], ease(t / 0.6))
    im.paste(card, (0, round(20 * (1 - ease(t / 0.67)))), card)
    return im


DRAW = {"scene": scene, "cards": cards, "end": end}


def render(job):
    """One picture, or two with the share of the second."""
    (kind, *args), *rest = job
    im = DRAW[kind](*args)
    if rest:
        (kind, *args), share = rest
        im = Image.blend(im, DRAW[kind](*args), share)
    return im.tobytes()


def jobs(take):
    """What every frame of the film shows, in order."""
    fade = round(DISSOLVE * FPS)
    tail = None  # the scene before, as long as it goes on below the new one
    for n, (start, stop, *_) in enumerate(SCENES):
        count = round((stop - start) * FPS)
        cuts = n + 1 == len(SCENES) or SCENES[n + 1][0] != stop
        frames = stream(take, start, count + (fade if cuts else 0))
        for i in range(count):
            now = ("scene", n, i / FPS, next(frames))
            below = next(tail, None) if tail else None
            yield (below, now, (i + 1) / (fade + 1)) if below else (now,)
        tail = (lambda m=n, c=count, f=frames: (("scene", m, (c + i) / FPS, data) for i, data in enumerate(f)))() if cuts else None
    for i in range(round(CARD_TIME * FPS)):
        now, below = ("cards", i / FPS), next(tail, None)
        yield (below, now, (i + 1) / (fade + 1)) if below else (now,)
    yield from ((("end", i / FPS),) for i in range(round(END_TIME * FPS)))


def film(take, target):
    encoder = subprocess.Popen(
        ["ffmpeg", "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-",
         "-c:v", "libx264", "-preset", "medium", "-crf", "20", "-pix_fmt", "yuv420p", "-movflags", "+faststart", target],
        stdin=subprocess.PIPE)
    count, waiting = 0, deque()
    with ProcessPoolExecutor(6, initializer=prepare) as pool:
        for job in jobs(take):
            waiting.append(pool.submit(render, job))
            count += 1
            if len(waiting) > 36:  # the take is larger than the memory
                encoder.stdin.write(waiting.popleft().result())
        while waiting:
            encoder.stdin.write(waiting.popleft().result())
    encoder.stdin.close()
    if encoder.wait():
        sys.exit("ffmpeg failed")
    print(f"{target}  {count / FPS:.1f} s  {Path(target).stat().st_size / 1024 / 1024:.1f} MB")


def moving_banner(take, tmp):
    """hero.webp with the recording on the screen of its tablet."""
    fps, size, at, scale = 20, (451, 705), (1010, 73), 0.75  # place of the screen in hero.webp
    still = shrink(hero_canvas())
    soft, frames = 8, []
    for n, (start, end) in enumerate(BANNER):
        path = tmp / f"hero{n}.raw"
        part = [frame_of(path, i, size) for i in range(read_take(take, start, end, size, fps, path))]
        for i in range(soft if frames else 0):
            part[i] = Image.blend(frames[i - soft], part[i], (i + 1) / (soft + 1))
        frames = frames[:-soft] + part
    for i in range(soft):  # soft way back to the start
        frames[i - soft] = Image.blend(frames[i - soft], frames[0], (i + 1) / (soft + 1))
    corners = mask(size, 13)
    small = (round(still.width * scale), round(still.height * scale))
    done = []
    for shot in frames:
        im = still.copy()
        im.paste(shot, at, corners)
        done.append(im.resize(small, Image.LANCZOS))
    target = OUT / "banner.webp"
    done[0].save(target, save_all=True, append_images=done[1:], duration=round(1000 / fps), loop=0, quality=70, method=4)
    print(f"{target.name}  {len(done) / fps:.1f} s  {target.stat().st_size / 1024 / 1024:.1f} MB")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    with tempfile.TemporaryDirectory() as folder:
        moving_banner(sys.argv[1], Path(folder))
    film(sys.argv[1], sys.argv[2])
