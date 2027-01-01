#!/usr/bin/env python3
"""Cuts the film and the moving banner of the README from one screen recording.

Usage: python3 store/github/film.py TAKE.mp4 FILM.mp4      (needs Pillow, ffmpeg)

TAKE is a recording of the debug build with the demo camera (DemoCameraProvider), 1280 x 2000:
attract mode, template picker, a collage shot inside its frame, the finished collage with its QR code.
CUTS and BANNER say when.
Writes FILM.mp4 (attached to the README by hand, GitHub takes up to 10 MB; also the video of the store listing) and
docs/images/banner.webp.
"""
import subprocess
import sys
import tempfile
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

from PIL import Image, ImageDraw

from build import GOLD, OUT, SS, WHITE, background, font, hero_canvas, logo, paste, round_corners, source

FPS, W, H = 30, 1920, 1080
SCREEN, BEZEL, CENTER = (604, 944), 18, (1420, 540)

# from, to (seconds of the take), speed, headline, line below
CUTS = (
    (0.0, 10.4, 1.6, "Your tablet is\nthe photo booth", "Floating photos invite your guests over"),
    (10.4, 12.8, 1.0, "Smile,\nyou're live", "Tablet camera or Sony Alpha"),
    (12.9, 17.0, 1.1, "Pick a\ntemplate", "Collages, frames and boomerangs"),
    (17.1, 23.7, 1.0, "Strike\na pose", "The picture grows in front of you"),
    (23.7, 25.0, 0.65, "And here\nit is", "With your title on it"),
    (25.0, 28.4, 1.0, "Scan it.\nKeep it.", "Over the booth's own Wi-Fi, no internet"),
)
BANNER = ((10.7, 12.6, 1.0), (17.1, 27.2, 1.0))
CARDS = (  # print, width, center, angle
    ("hero", 600, (1180, 290), -5), ("film", 150, (1700, 380), 6), ("rings", 540, (1150, 790), 4),
    ("heart", 400, (1640, 790), -6), ("story", 250, (1040, 540), -4), ("newyear", 700, (1400, 520), 2),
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


def moving_banner(take, tmp):
    """hero.webp with the recording on the screen of its tablet."""
    fps, size, at, scale = 20, (451, 705), (1010, 73), 0.75  # place of the screen in hero.webp
    still = shrink(hero_canvas())
    frames = []
    for n, (start, end, speed) in enumerate(BANNER):
        path = tmp / f"hero{n}.raw"
        frames += [frame_of(path, i, size) for i in range(read_take(take, start, end, speed, size, fps, path))]
    for i in range(8):  # soft way back to the start
        frames.append(Image.blend(frames[-1 - i], frames[0], (i + 1) / 9))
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
        film(sys.argv[1], sys.argv[2], Path(folder))
