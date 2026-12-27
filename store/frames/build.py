#!/usr/bin/env python3
"""Builds the frames shipped in app/src/main/assets/frames (4800x3200, transparent PNG).

    python3 store/frames/build.py [NAME ...]   # needs rsvg-convert, Pillow, numpy

Santa and the reindeer are AI-generated originals on magenta (*_raw.png); everything else is
drawn in decor.py. Separate motifs keep a clear gap: the app splits a frame into anchored parts.
"""
import io
import subprocess
import sys
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

sys.dont_write_bytecode = True
HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import decor  # noqa: E402

OUT = HERE.parent.parent / "app/src/main/assets/frames"
W, H = 4800, 3200


def vector(svg, h):
    png = subprocess.run(["rsvg-convert", "-h", str(h)], input=svg.encode(), stdout=subprocess.PIPE, check=True).stdout
    return Image.open(io.BytesIO(png)).convert("RGBA")


def cutout(name, h):
    """Removes the magenta background and scales to height h; edge pixels take the figure's own color."""
    px = np.asarray(Image.open(HERE / f"{name}_raw.png").convert("RGB")).astype(np.float32)
    share = np.clip((np.minimum(px[..., 0], px[..., 2]) - px[..., 1]) / 252, 0, 1)  # magenta in the pixel
    alpha = np.clip((.72 - share) / .6, 0, 1)
    # pull the outline in by half a pixel, then bleed clean interior color outwards (no fringe)
    mask = Image.fromarray((alpha * 255).astype("uint8"))
    alpha = (np.asarray(mask).astype(np.float32) + np.asarray(mask.filter(ImageFilter.MinFilter(3)))) / 510
    clean = np.asarray(Image.fromarray(((share < .3) * 255).astype("uint8")).filter(ImageFilter.MinFilter(5))) > 0
    rgb, known = px * clean[..., None], clean.astype(np.float32)
    for _ in range(5):
        acc, cnt = np.zeros_like(rgb), np.zeros_like(known)
        for dy in (-1, 0, 1):
            for dx in (-1, 0, 1):
                acc += np.roll(rgb, (dy, dx), (0, 1))
                cnt += np.roll(known, (dy, dx), (0, 1))
        grow = (known == 0) & (cnt > 0)
        rgb[grow] = acc[grow] / cnt[grow][:, None]
        known[grow] = 1
    alpha *= known
    pre = np.dstack([rgb * alpha[..., None], alpha * 255]).round().astype("uint8")
    im = Image.fromarray(pre, "RGBA")
    im = im.crop(Image.fromarray((alpha * 255).astype("uint8")).point(lambda v: 255 if v > 24 else 0).getbbox())
    im = Image.frombytes("RGBa", im.size, im.tobytes())
    return im.resize((round(im.width * h / im.height), h), Image.LANCZOS).convert("RGBA")


def mirror(im):
    return im.transpose(Image.Transpose.FLIP_LEFT_RIGHT)


class Frame:
    def __init__(self):
        self.im = Image.new("RGBA", (W, H), (0, 0, 0, 0))

    def put(self, im, x, y):
        self.im.alpha_composite(im, (round(x), round(y)))
        return self

    def save(self, name):
        a = np.asarray(self.im).copy()
        a[a[..., 3] < 6] = 0                                  # no invisible haze: it would join parts
        Image.fromarray(a, "RGBA").save(OUT / name, optimize=True)
        print(name, round((OUT / name).stat().st_size / 1e6, 2), "MB")


def bottom_row(frame, items, margin=60):
    """Spreads the items evenly along the bottom edge."""
    gap = (W - 2 * margin - sum(i.width for i in items)) / (len(items) - 1)
    x = margin
    for im in items:
        frame.put(im, x, H - im.height - 40)
        x += im.width + gap
    return frame


def gingerbread():
    man, garland = vector(decor.gingerbread(), 1150), vector(decor.garland(), 520)
    px, n = np.asarray(garland).astype(int), decor.GARLAND_PERIOD
    assert np.abs(px[:, 200:-n - 200] - px[:, 200 + n:-200]).max() <= 8, "garland is not periodic: seam in portrait photos"
    Frame().put(garland, 0, 0).put(man, 90, H - 1190) \
        .put(mirror(man), W - 90 - man.width, H - 1190).save("gingerbread.png")


def santa():
    santa = cutout("santa", 1700)
    Frame().put(vector(decor.baubles(), 1050), 170, 0).put(santa, W - santa.width, H - santa.height).save("santa.png")


def reindeer():
    deer = cutout("reindeer", 1300)
    Frame().put(deer, 110, H - 1350).put(mirror(deer), W - 110 - deer.width, H - 1350).save("reindeer.png")


def penguin():
    balls = mirror(vector(decor.baubles(), 1050))
    Frame().put(vector(decor.penguin(), 1300), 120, H - 1350).put(balls, W - 170 - balls.width, 0).save("penguin.png")


def presents():
    gifts = [vector(decor.gift(*g), round((g[1] + 90) * 1.75)) for g in decor.GIFTS + decor.GIFTS[:2]]
    bottom_row(Frame(), gifts).save("presents.png")


def christmas_trees():
    sizes = ((1, 700), (0, 920), (2, 640), (1, 820), (0, 980), (2, 760), (1, 900), (2, 680))
    bottom_row(Frame(), [vector(decor.tree(i), h) for i, h in sizes]).save("christmas_trees.png")


def assert_periodic(im, period):
    """The app skips the middle of a band in portrait and square photos; only a repeating one has no seam there."""
    px = np.asarray(im).astype(int)
    assert np.abs(px[:, 200:-period - 200] - px[:, 200 + period:-200]).max() <= 8, "band is not periodic: seam in portrait photos"
    return im


def fireworks():
    """New Year's Eve over the city."""
    def burst(r, *colors, **more):
        return vector(decor.burst(r, *colors, **more), 2 * r + 60)
    city = assert_periodic(vector(decor.skyline(), 470), decor.SKYLINE_PERIOD)
    big, rose = burst(560, decor.GOLD, decor.GOLD_L), burst(330, decor.ROSE, decor.GOLD_L, seed=.2)
    gold = burst(400, decor.GOLD_L, decor.GOLD, seed=.15)
    Frame().put(city, 0, H - 470).put(big, 60, 40).put(rose, 90, 1290) \
        .put(gold, W - 60 - gold.width, 60).put(burst(300, decor.ROSE, decor.GOLD_L), W - 1020 - 660, 70) \
        .put(burst(250, decor.ICE, "#FFFFFF"), W - 90 - 560, 1020).save("fireworks.png")


def midnight():
    glasses, dial = vector(decor.champagne(), 1500), vector(decor.clock(), 900)
    Frame().put(assert_periodic(vector(decor.star_garland(), 430), decor.GARLAND_PERIOD), 0, 0) \
        .put(dial, 110, H - 1010).put(glasses, W - 90 - glasses.width, H - glasses.height - 30).save("midnight.png")


def firework_sticker():
    """Collage sticker; the app recolors the rays (#111111) and tips (#222222)."""
    (OUT.parent / "stickers/firework.svg").write_text(decor.burst(170, "#111111", "#222222"))


def leaves():
    spray = vector(decor.leaves(), 1400)
    Frame().put(spray, 0, 0).put(spray.transpose(Image.Transpose.ROTATE_180), W - spray.width, H - spray.height).save("leaves.png")


def balloons():
    left, right = vector(decor.balloons((0, 1, 2)), 1750), mirror(vector(decor.balloons((3, 4, 1)), 1750))
    Frame().put(assert_periodic(vector(decor.bunting(), 400), decor.GARLAND_PERIOD), 0, 0) \
        .put(left, 60, H - 1750).put(right, W - 60 - right.width, H - 1750).save("balloons.png")


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    frames = (gingerbread, santa, reindeer, penguin, presents, christmas_trees, fireworks, midnight, firework_sticker, leaves, balloons)
    wanted = sys.argv[1:]  # e.g. "fireworks": builds only these
    with ProcessPoolExecutor(3) as pool:
        for job in [pool.submit(f) for f in frames if not wanted or f.__name__ in wanted]:
            job.result()
