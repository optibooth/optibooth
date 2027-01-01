#!/usr/bin/env python3
"""Cuts the film and the moving banner of the README from one screen recording.

Usage: python3 store/github/film.py TAKE.mp4 FILM.mp4      (needs Pillow, ffmpeg)

TAKE is one recording of the debug build with the demo camera (DemoCameraProvider), 1280 x 2000, without a break:
attract mode, frames, collages, a collage shot inside its balloons, its other looks, the QR code. SCENES says when.
The film is calm on purpose: every movement keeps its speed, ends and rests before the next one begins; what
follows the recording dissolves, and nothing is cut while it moves.
Writes FILM.mp4 for the store listing and docs/images/banner.webp. The README takes a smaller one, attached by
hand, GitHub allows 10 MB: ffmpeg -i FILM.mp4 -c:v libx264 -preset slow -crf 26 -pix_fmt yuv420p -movflags +faststart WEB.mp4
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
SCREEN, BEZEL = (604, 944), 18  # the tablet as a whole
ZOOM = 1.6  # the tablet close up
LARGE = (round(SCREEN[0] * ZOOM), round(SCREEN[1] * ZOOM))

# from, to (seconds of the take, one after the other), headline, line below
SCENES = (
    (1.0, 11.2, "Your tablet is\nthe photo booth", "Floating photos invite your guests over"),
    (11.2, 15.1, "Smile,\nyou're live", "Tablet camera or Sony Alpha"),
    (15.1, 22.5, "Choose\na frame", "With your title and the date"),
    (22.5, 29.7, "Or a\ncollage", "In your colors, live while you choose"),
    (29.7, 38.0, "Strike\na pose", "The picture grows in front of you"),
    (38.0, 45.0, "And here\nit is", "Three photos, one collage"),
    (45.0, 58.2, "Change\nthe look", "Even after the photo"),
    (58.2, 63.0, "Scan it.\nKeep it.", "Over the booth's own Wi-Fi, no internet"),
)
# Seconds of the take, place on a screen of 1920 x 3000
TAPS = ((11.05, 960, 1900), (15.05, 960, 2615), (17.75, 220, 2566), (20.1, 1600, 2566), (22.42, 1187, 2105), (24.85, 1160, 2685),
        (27.2, 163, 2105), (29.6, 1010, 2860), (45.1, 1060, 1704), (47.65, 760, 1704), (50.4, 1245, 1604), (52.9, 1260, 1704), (55.58, 841, 1604))
# When the view sets out, how long it travels, then: size of the tablet, its center
VIEWS = ((0.0, 0.0, 1.0, 1420, 540), (39.6, 2.4, ZOOM, 1370, 826), (57.9, 2.6, ZOOM, 1370, 254))
BANNER = ((11.7, 13.3), (29.9, 40.0), (45.0, 53.0))

PARTIES = (  # headline, line below, prints: name, width, center, angle
    ("For your\nwedding", "Rings, hearts and roses",
     (("rings", 610, (1180, 315), -4), ("heart-green", 430, (1290, 780), 4), ("frame-roses", 350, (1690, 520), 3))),
    ("For every\nbirthday", "Balloons, stars and a touch of gold",
     (("stars-mia", 490, (1130, 325), -4), ("balloons-mia", 400, (1360, 750), 3), ("frame-gold", 350, (1700, 430), 4))),
    ("For\nChristmas", "A tree, baubles and a snowy village",
     (("baubles", 480, (1130, 325), -3), ("tree", 400, (1330, 770), 4), ("frame-village", 350, (1690, 460), 3))),
    ("For New\nYear's Eve", "Three, two, one",
     (("newyear", 680, (1230, 300), -3), ("stars-2027", 430, (1210, 780), 3), ("frame-disco", 350, (1680, 640), 4))),
    ("For any\nparty", "47 frames, four styles, nine colors",
     (("polaroids", 600, (1190, 310), -4), ("mosaic", 430, (1260, 780), 3), ("frame-neon", 350, (1690, 540), 4))),
)
PARTY_TIME, END_TIME, DISSOLVE, TAP_TIME = 5.2, 4.5, 0.8, 0.6  # seconds


def ease(x):
    x = min(1.0, max(0.0, x))
    return 1 - (1 - x) ** 3


def glide(x):
    """Sets out and arrives softly."""
    x = min(1.0, max(0.0, x))
    return x * x * x * (x * (6 * x - 15) + 10)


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
    picture = source(f"print-{name}", width)
    side = round((picture.width ** 2 + picture.height ** 2) ** 0.5 / SS) + 110
    im = Image.new("RGBA", (side * SS, side * SS))
    paste(im, round_corners(picture, 8 * SS), (side / 2, side / 2), angle, shadow=16, strength=170)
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


def tablet(zoom):
    """The empty tablet with its shadow, and where its screen is."""
    k = zoom * SS
    w, h = round((SCREEN[0] + 2 * BEZEL) * k), round((SCREEN[1] + 2 * BEZEL) * k)
    body = round_corners(Image.new("RGBA", (w, h), "#07080B"), round(40 * k))
    ImageDraw.Draw(body).rounded_rectangle((0, 0, w - 1, h - 1), round(40 * k), outline="#3A404C", width=SS)
    pad = round(100 * zoom)
    im = Image.new("RGBA", (w + 2 * pad * SS, h + 2 * pad * SS))
    paste(im, body, (im.width / SS / 2, im.height / SS / 2), shadow=26 * zoom, strength=190)
    im = shrink(im)
    size = SCREEN if zoom == 1 else LARGE
    return im, ((im.width - size[0]) // 2, (im.height - size[1]) // 2)


def read_take(take, start, end, size, fps, target):
    """Frames of one part as raw RGB."""
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-ss", str(start), "-i", take, "-t", str(end - start),
                    "-vf", f"fps={fps},scale={size[0]}:{size[1]}:flags=lanczos",
                    "-pix_fmt", "rgb24", "-f", "rawvideo", str(target)], check=True)
    return target.stat().st_size // (size[0] * size[1] * 3)


def frame_of(path, index, size):
    length = size[0] * size[1] * 3
    with open(path, "rb") as f:
        f.seek(index * length)
        return Image.frombytes("RGB", size, f.read(length))


def is_close(at):
    return at >= VIEWS[1][0]


def stream(take, start, count, size):
    """The next [count] frames of the take, one after the other."""
    length = size[0] * size[1] * 3
    with subprocess.Popen(["ffmpeg", "-v", "error", "-ss", f"{start:.4f}", "-i", take, "-frames:v", str(count),
                           "-vf", f"fps={FPS},scale={size[0]}:{size[1]}:flags=lanczos",
                           "-pix_fmt", "rgb24", "-f", "rawvideo", "-"], stdout=subprocess.PIPE) as reader:
        for _ in range(count):
            data = reader.stdout.read(length)
            if len(data) < length:
                sys.exit(f"The take ends before {start + count / FPS:.1f} s")
            yield data


L = {}


def prepare():
    """Layers every process needs, drawn once."""
    L["stage"] = shrink(background(W, H, (1420, 540))).convert("RGB")
    L["plain"] = shrink(background(W, H, (W / 2, H / 2))).convert("RGB")
    L["tablet"], L["close"], L["end"] = tablet(1), tablet(ZOOM), end_card()
    L["screen"], L["large"] = mask(SCREEN, 22), mask(LARGE, round(22 * ZOOM))
    L["captions"] = [caption(*s[2:]) for s in SCENES]
    L["parties"] = [(caption(*p[:2]), [(card(n, w, a), at) for n, w, at, a in p[2]]) for p in PARTIES]


def show_caption(im, text, t, duration, first=False):
    """[t]: seconds since it came."""
    if first:  # the player shows the first frame until somebody presses play
        t += 1
        duration += 1
    alpha = min(glide(t / 0.7), glide((duration - t) / 0.4))
    if alpha > 0:
        text = faded(text, alpha)
        im.paste(text, (120, 360 + round(18 * (1 - ease(t / 0.9)))), text)


def show_taps(shot, at):
    """A ring where the screen was touched."""
    zoom = shot.width / SCREEN[0]
    for t, x, y in TAPS:
        p = (at - t) / TAP_TIME
        if 0 <= p < 1:
            half = round(60 * zoom)
            k, x, y = 4, x * shot.width / 1920, y * shot.height / 3000
            layer = Image.new("RGBA", (2 * half * k, 2 * half * k))
            d, c, r = ImageDraw.Draw(layer), half * k, (10 + 30 * ease(p)) * zoom * k
            d.ellipse((c - r, c - r, c + r, c + r), fill=(255, 255, 255, round(90 * (1 - p))), outline=(255, 255, 255, round(255 * (1 - p))), width=3 * k)
            layer = layer.resize((2 * half, 2 * half), Image.LANCZOS)
            shot.paste(layer, (round(x) - half, round(y) - half), layer)


def view(at):
    """Size and center of the tablet."""
    now = VIEWS[0][2:]
    for start, duration, *there in VIEWS[1:]:
        p = glide((at - start) / duration)
        now = [a + (b - a) * p for a, b in zip(now, there)]
    return now


def scene(at, data):
    """The recording at second [at] of the take."""
    im = L["stage"].copy()
    zoom, x, y = view(at)
    close = is_close(at)
    shot = Image.frombytes("RGB", LARGE if close else SCREEN, data)
    show_taps(shot, at)
    body, screen = L["close" if close else "tablet"]
    if not close:
        left, top = round(x - body.width / 2), round(y - body.height / 2)
        im.paste(body, (left, top), body)
        im.paste(shot, (left + screen[0], top + screen[1]), L["screen"])
    else:
        body = body.copy()
        body.paste(shot, screen, L["large"])
        k = ZOOM / zoom
        layer = body.transform((W, H), Image.AFFINE, (k, 0, body.width / 2 - x * k, 0, k, body.height / 2 - y * k), Image.BICUBIC)
        im.paste(layer, (0, 0), layer)
    for n, (start, end, *_) in enumerate(SCENES):
        if start <= at < end:
            show_caption(im, L["captions"][n], at - start, end - start, first=n == 0)
    return im


def party(n, t):
    """Three prints come one after the other and then drift, hardly visible."""
    im = L["plain"].copy()
    text, prints = L["parties"][n]
    for i, (picture, (x, y)) in enumerate(prints):
        p = (t - 0.15 - 0.45 * i) / 1.3
        if p > 0:
            x, y = x - picture.width / 2, y - picture.height / 2 + 46 * (1 - ease(p)) - (5 + 2 * i) * t
            left, top = int(x // 1), int(y // 1)
            moved = picture.transform((picture.width + 1, picture.height + 1), Image.AFFINE, (1, 0, left - x, 0, 1, top - y), Image.BILINEAR)
            moved = faded(moved, glide(p * 1.4))
            im.paste(moved, (left, top), moved)
    show_caption(im, text, t, PARTY_TIME)
    return im


def end(t):
    im = L["plain"].copy()
    card = faded(L["end"], glide((t - 0.3) / 1.2))
    im.paste(card, (0, 0), card)
    return im


DRAW = {"scene": scene, "party": party, "end": end}


def render(job):
    """One picture, or two with the share of the second."""
    (kind, *args), *rest = job
    im = DRAW[kind](*args)
    if rest:
        (kind, *args), share = rest
        im = Image.blend(im, DRAW[kind](*args), share)
    return im.tobytes()


def recording(take):
    """The take from the first scene to the end of the last one, and on for a dissolve."""
    start, near, stop = SCENES[0][0], VIEWS[1][0], SCENES[-1][1] + DISSOLVE
    for a, b, size in ((start, near, SCREEN), (near, stop, LARGE)):
        for i, data in enumerate(stream(take, a, round((b - a) * FPS), size)):
            yield ("scene", a + (i + 0.5) / FPS, data)


def jobs(take):
    """What every frame of the film shows, in order. A part goes on below the next one while that dissolves in."""
    def drawn(what, seconds):
        return ((*what, i / FPS) for i in range(round(seconds * FPS)))

    parts = [(SCENES[-1][1] - SCENES[0][0], recording(take))]
    parts += [(PARTY_TIME, drawn(("party", n), PARTY_TIME + DISSOLVE)) for n in range(len(PARTIES))]
    parts += [(END_TIME, drawn(("end",), END_TIME))]
    below = None
    for seconds, part in parts:
        for i in range(round(seconds * FPS)):
            now, old = next(part), next(below, None) if below else None
            yield (old, now, glide((i + 1) / (DISSOLVE * FPS + 1))) if old else (now,)
        below = part


def film(take, target):
    encoder = subprocess.Popen(
        ["ffmpeg", "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-",
         "-c:v", "libx264", "-preset", "medium", "-crf", "21", "-pix_fmt", "yuv420p", "-movflags", "+faststart", target],
        stdin=subprocess.PIPE)
    count, waiting = 0, deque()
    with ProcessPoolExecutor(6, initializer=prepare) as pool:
        for job in jobs(take):
            waiting.append(pool.submit(render, job))
            count += 1
            if len(waiting) > 24:  # the take is larger than the memory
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
