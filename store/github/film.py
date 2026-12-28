#!/usr/bin/env python3
"""Cuts the film and the moving banner of the README from one screen recording.

Usage: python3 store/github/film.py TAKE.mp4 FILM.mp4      (needs Pillow, ffmpeg)

TAKE is a recording of the debug build with the demo camera (DemoCameraProvider), 1280 x 2000:
template picker, a collage shot inside its frame, the QR code of the Wi-Fi. CUTS says when.
Writes FILM.mp4 (attached to the README by hand, GitHub takes up to 10 MB) and
docs/images/hero-animated.webp.
"""
import subprocess
import sys
import tempfile
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

from PIL import Image, ImageDraw, ImageStat

from build import GOLD, MUTED, OUT, SS, WHITE, background, font, hero_canvas, logo, paste, round_corners, source

FPS, W, H = 30, 1920, 1080
SCREEN, BEZEL, CENTER = (604, 944), 18, (1420, 540)

# from, to (seconds of the take), speed, headline, line below
CUTS = (
    (0.6, 2.9, 1.0, "Your tablet is\nthe photo booth", "Tablet camera or Sony Alpha"),
    (2.9, 9.5, 1.5, "Pick a\ntemplate", "20 collages, or a single photo"),
    (9.5, 16.2, 1.0, "Strike\na pose", "The picture grows in front of you"),
    (16.2, 19.3, 1.0, "And here\nit is", "With your names on it"),
    (21.75, 24.7, 1.0, "Scan it.\nKeep it.", "Over the booth's own Wi-Fi, no internet"),
)
QR = 4  # the only cut that shows Android's status bar
CARDS = (  # print, width, center, angle
    ("recap-year-6", 620, (1230, 330), -5), ("strip-double", 360, (1660, 420), 6), ("new-year-4", 560, (1180, 760), 4),
    ("shape-heart", 420, (1610, 770), -6), ("story-3", 300, (990, 520), -4), ("polaroid-fan-3", 680, (1380, 540), 2),
)
DEAL, CARD_TIME, END_TIME = 13, 4.6, 4.0  # frames between two cards, seconds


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
    d.text((4 * SS, 292 * SS), line, font=font("Lato-Bold", 36), fill=GOLD)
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
        (630, "The offline photo booth for your event", "Lato-Bold", 44, GOLD),
        (770, "Free for private use  ·  github.com/optibooth", "Lato-Bold", 32, MUTED),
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


def read_take(take, start, end, speed, size, fps, target):
    """Frames of one cut as raw RGB."""
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-ss", str(start), "-i", take, "-t", str((end - start) / speed),
                    "-vf", f"setpts=(PTS-STARTPTS)/{speed},fps={fps},scale={size[0]}:{size[1]}:flags=lanczos",
                    "-pix_fmt", "rgb24", "-f", "rawvideo", str(target)], check=True)
    return target.stat().st_size // (size[0] * size[1] * 3)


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
    L["captions"] = [caption(*cut[3:]) for cut in CUTS]
    L["cards_caption"] = caption("Made for\nevery party", "Weddings, birthdays, Christmas, New Year")
    L["cards"] = [(card(n, w, a), at) for n, w, at, a in CARDS]


def show_caption(im, text, i, count, first=False):
    if first:  # the player shows the first frame until somebody presses play
        i += 20
        count += 20
    alpha = min(ease(i / 12), ease((count - i) / 7))
    im.paste(faded(text, alpha), (120, 360 + round(26 * (1 - ease(i / 14)))), faded(text, alpha))


def render(job):
    kind, i, count, path, cut = job
    if kind == "cut":
        im = L["stage"].copy()
        shot = frame_of(path, i, SCREEN)
        if cut == QR:
            ImageDraw.Draw(shot).rectangle((0, 0, SCREEN[0], 25), fill="#000000")
        im.paste(shot, (CENTER[0] - SCREEN[0] // 2, CENTER[1] - SCREEN[1] // 2), L["screen"])
        show_caption(im, L["captions"][cut], i, count, first=cut == 0)
    elif kind == "cards":
        im = L["plain"].copy()
        for n, (picture, at) in enumerate(L["cards"]):
            t = ease((i - n * DEAL) / 14)
            if t > 0:
                size = round(picture.width * (1.25 - 0.25 * t))
                p = faded(picture if t >= 1 else picture.resize((size, size), Image.BILINEAR), min(1, t * 1.3))
                im.paste(p, (at[0] - p.width // 2, at[1] - p.height // 2), p)
        show_caption(im, L["cards_caption"], i, count)
        im = Image.blend(im, L["plain"], 1 - ease((count - i) / 10))
    else:
        im = L["plain"].copy()
        end = faded(L["end"], ease(i / 18))
        im.paste(end, (0, round(20 * (1 - ease(i / 20)))), end)
    return im.tobytes()


def film(take, target, tmp):
    jobs = []
    for n, (start, end, speed, *_) in enumerate(CUTS):
        path = tmp / f"cut{n}.raw"
        count = read_take(take, start, end, speed, SCREEN, FPS, path)
        jobs += [("cut", i, count, path, n) for i in range(count)]
    jobs += [("cards", i, round(CARD_TIME * FPS), None, None) for i in range(round(CARD_TIME * FPS))]
    jobs += [("end", i, round(END_TIME * FPS), None, None) for i in range(round(END_TIME * FPS))]
    encoder = subprocess.Popen(
        ["ffmpeg", "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-",
         "-c:v", "libx264", "-preset", "slow", "-crf", "20", "-pix_fmt", "yuv420p", "-movflags", "+faststart", target],
        stdin=subprocess.PIPE)
    with ProcessPoolExecutor(6, initializer=prepare) as pool:
        for data in pool.map(render, jobs, chunksize=4):
            encoder.stdin.write(data)
    encoder.stdin.close()
    if encoder.wait():
        sys.exit("ffmpeg failed")
    print(f"{target}  {len(jobs) / FPS:.1f} s  {Path(target).stat().st_size / 1024 / 1024:.1f} MB")


def soft_flashes(frames, limit=110, flash=200):
    """The app turns the screen white for every photo: too harsh in an endless loop, but without it nobody
    sees that a photo is taken. So the picture lights up briefly and fades into the next one."""
    level = [ImageStat.Stat(frame.convert("L")).mean[0] for frame in frames]
    white = Image.new("RGB", frames[0].size, "#FFFFFF")
    calm, i = list(frames), 0
    while i < len(frames):
        end = i
        while end < len(frames) and level[end] > limit:
            end += 1
        if 0 < i < end < len(frames) and max(level[i:end]) > flash:
            for n in range(i, end):
                part = (n - i) / (end - i)
                calm[n] = Image.blend(Image.blend(frames[i - 1], frames[end], part), white, 0.5 * (1 - part) ** 1.5)
        i = end + 1
    return calm


def moving_banner(take, tmp):
    """hero.webp with the recording on the screen of its tablet."""
    fps, size, at, scale = 12, (451, 705), (1010, 73), 0.75  # place of the screen in hero.webp
    still = shrink(hero_canvas())
    frames = []
    for n, (start, end, speed) in enumerate(((1.0, 2.6, 1.0), (8.7, 18.7, 1.0))):
        path = tmp / f"hero{n}.raw"
        frames += [frame_of(path, i, size) for i in range(read_take(take, start, end, speed, size, fps, path))]
    frames = soft_flashes(frames)
    for i in range(5):  # soft way back to the start
        frames.append(Image.blend(frames[-1 - i], frames[0], (i + 1) / 6))
    corners = mask(size, 13)
    small = (round(still.width * scale), round(still.height * scale))
    done = []
    for shot in frames:
        im = still.copy()
        im.paste(shot, at, corners)
        done.append(im.resize(small, Image.LANCZOS))
    target = OUT / "hero-animated.webp"
    done[0].save(target, save_all=True, append_images=done[1:], duration=round(1000 / fps), loop=0, quality=72, method=4)
    print(f"{target.name}  {len(done) / fps:.1f} s  {target.stat().st_size / 1024 / 1024:.1f} MB")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    with tempfile.TemporaryDirectory() as folder:
        moving_banner(sys.argv[1], Path(folder))
        film(sys.argv[1], sys.argv[2], Path(folder))
