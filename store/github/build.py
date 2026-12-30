#!/usr/bin/env python3
"""Builds the pictures of the GitHub page (README, social preview), of the website (docs/site) and the banner
of the store listing from the captures in src/.

Usage: python3 store/github/build.py [site]   (needs Pillow with WebP; writes docs/images/, docs/site/img/ and
featureGraphic.png; `site` builds only the pictures of the website)

src/screen-*, live-de: screenshots of the debug build with the demo camera (DemoCameraProvider), addresses
of the local network painted over. src/print-*: files the app saved, scaled down. The people are
AI-generated (Google Gemini image model, 2026-12-28); nobody in the pictures exists.
"""
import sys
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
OUT = ROOT / "docs/images"
FONTS = ROOT / "app/src/main/assets/fonts"

GOLD, WHITE, MUTED = "#E8CFA0", "#FFFFFF", "#B9BDC7"
DARK, GLOW, BODY = (18, 20, 25), (52, 60, 76), "#07080B"
SS = 2  # everything is drawn twice as large and scaled down: smooth edges


def font(name, size):
    return ImageFont.truetype(str(FONTS / f"{name}.ttf"), round(size * SS))


def source(name, width=None):
    im = Image.open(HERE / "src" / f"{name}.webp").convert("RGBA")
    if width:
        w = round(width * SS)
        im = im.resize((w, round(im.height * w / im.width)), Image.LANCZOS)
    return im


def round_corners(im, radius):
    mask = Image.new("L", im.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, im.width - 1, im.height - 1), radius, fill=255)
    im.putalpha(ImageChops.multiply(im.getchannel("A"), mask))
    return im


def tablet(name, width):
    """A screenshot in a plain tablet body."""
    bezel = round(width * SS * 0.028)
    screen = round_corners(source(name, width - 2 * bezel / SS), bezel)
    body = Image.new("RGBA", (screen.width + 2 * bezel, screen.height + 2 * bezel), BODY)
    round_corners(body, round(bezel * 2))
    body.alpha_composite(screen, (bezel, bezel))
    ImageDraw.Draw(body).rounded_rectangle(
        (0, 0, body.width - 1, body.height - 1), round(bezel * 2), outline="#3A404C", width=SS)
    return body


def composite(canvas, im, x, y):
    """alpha_composite that lets pictures run over the edge."""
    left, top = max(0, -x), max(0, -y)
    part = im.crop((left, top, min(im.width, canvas.width - x), min(im.height, canvas.height - y)))
    canvas.alpha_composite(part, (x + left, y + top))


def paste(canvas, im, center, angle=0, shadow=14, strength=150):
    """Rotated around its center, with a soft shadow. Position in final pixels."""
    if angle:
        # The transparent margin gives the rotation something to blend the edge with.
        margin = Image.new("RGBA", (im.width + 8, im.height + 8), im.getpixel((im.width // 2, 2))[:3] + (0,))
        margin.paste(im, (4, 4))
        im = margin.rotate(angle, Image.BICUBIC, expand=True)
    pad = round(shadow * SS * 3)
    soft = Image.new("L", (im.width + 2 * pad, im.height + 2 * pad), 0)
    soft.paste(im.getchannel("A").point(lambda a: a * strength // 255), (pad, pad))
    soft = soft.filter(ImageFilter.GaussianBlur(shadow * SS))
    black = Image.new("RGBA", soft.size, (0, 0, 0, 255))
    black.putalpha(soft)
    x, y = round(center[0] * SS - im.width / 2), round(center[1] * SS - im.height / 2)
    composite(canvas, black, x - pad, y - pad + round(shadow * SS * 0.6))
    composite(canvas, im, x, y)


def background(w, h, glow_at):
    """The dark tone of the app icon with a soft light."""
    light = Image.new("L", (w // 4, h // 4), 0)
    cx, cy, r = glow_at[0] / 4, glow_at[1] / 4, h * 0.62 / 4
    ImageDraw.Draw(light).ellipse((cx - r, cy - r, cx + r, cy + r), fill=255)
    light = light.filter(ImageFilter.GaussianBlur(h * 0.22 / 4)).resize((w * SS, h * SS), Image.BICUBIC)
    base = Image.new("RGB", light.size, DARK)
    base.paste(Image.new("RGB", light.size, GLOW), (0, 0), light)
    return base.convert("RGBA")


def logo(size):
    """Camera of the launcher icon (store/icon.svg), drawn in its 72-unit view box."""
    k = size * SS / 52
    im = Image.new("RGBA", (round(52 * k), round(41 * k)))
    d = ImageDraw.Draw(im)
    p = lambda *v: [round((c - (28 if i % 2 == 0 else 33)) * k) for i, c in enumerate(v)]
    d.polygon(p(42, 38.2, 45, 33, 63, 33, 66, 38.2), fill=GOLD)
    d.rounded_rectangle(p(28, 38, 80, 74), 6 * k, fill=GOLD)
    d.ellipse(p(41, 43, 67, 69), fill=DARK)
    d.ellipse(p(47, 49, 61, 63), fill=GOLD)
    d.ellipse(p(68.5, 41.5, 73.5, 46.5), fill=DARK)
    return im


def title(canvas, x, y, scale, lines, chips):
    d = ImageDraw.Draw(canvas)
    canvas.alpha_composite(logo(74 * scale), (round(x * SS), round(y * SS)))
    y += 78 * scale
    d.text((x * SS, y * SS), "Optibooth", font=font("DMSerifDisplay-Regular", 104 * scale), fill=WHITE)
    y += 142 * scale
    for line in lines:
        d.text((x * SS, y * SS), line, font=font("Jost-Medium", 33 * scale), fill=GOLD)
        y += 45 * scale
    y += 26 * scale
    f, cx = font("Jost-Medium", 19 * scale), x * SS
    for chip in chips:
        w, h = d.textlength(chip, font=f) + 34 * scale * SS, 42 * scale * SS
        d.rounded_rectangle((cx, y * SS, cx + w, y * SS + h), h / 2, outline="#565D6B", width=round(1.5 * SS))
        d.text((cx + w / 2, y * SS + h / 2), chip, font=f, fill=MUTED, anchor="mm")
        cx += w + 12 * scale * SS


def save(canvas, name, **options):
    im = canvas.resize((canvas.width // SS, canvas.height // SS), Image.LANCZOS)
    path = OUT / name
    (im if path.suffix == ".webp" else im.convert("RGB")).save(path, **options)
    print(f"{path.relative_to(ROOT)}  {im.width}x{im.height}  {path.stat().st_size // 1024} KB")


LINES = ("The offline photo booth", "for your event")
CHIPS = ("Sony Alpha or tablet camera", "Collages", "QR download")
FEATURES = (
    ("en-US", "screen-live", LINES, ("Sony Alpha", "Collages", "QR download")),
    ("de-DE", "live-de", ("Die Offline-Fotobox", "für dein Event"), ("Sony Alpha", "Collagen", "QR-Download")),
)


def hero_canvas():
    w, h = 1680, 840
    c = background(w, h, (1210, 400))
    paste(c, source("print-story", 250), (1550, 330), -9)
    paste(c, source("print-hero", 400), (925, 205), 7)
    paste(c, source("print-film", 128), (905, 640), -7)
    paste(c, source("print-stars", 270), (1500, 690), 7)
    paste(c, tablet("screen-live", 478), (1235, 425), shadow=24, strength=190)
    title(c, 90, 215, 1.0, LINES, CHIPS)
    return round_corners(c, 28 * SS)


def hero():
    save(hero_canvas(), "hero.webp", quality=88, method=6)


def social():
    """1280x640 is what GitHub asks for; other sites cut the edges, so they stay free of text."""
    w, h = 1280, 640
    c = background(w, h, (960, 310))
    paste(c, source("print-hero", 290), (770, 160), 7)
    paste(c, source("print-film", 96), (745, 470), -7)
    paste(c, source("print-story", 185), (1185, 330), -8)
    paste(c, tablet("screen-live", 356), (985, 325), shadow=20, strength=190)
    title(c, 78, 150, 0.80, LINES, ("Sony Alpha", "Collages", "QR download"))
    save(c, "social-preview.jpg", quality=90, optimize=True)


def feature(locale, live, lines, chips):
    """Banner of the store listing. Google Play wants 1024x500 without transparency."""
    c = background(1024, 500, (760, 245))
    paste(c, source("print-hero", 230), (600, 118), 7)
    paste(c, source("print-film", 78), (585, 372), -7)
    paste(c, source("print-story", 150), (962, 250), -8)
    paste(c, tablet(live, 286), (780, 258), shadow=16, strength=190)
    title(c, 56, 104, 0.68, lines, chips)
    save(c, ROOT / f"fastlane/metadata/android/{locale}/images/featureGraphic.png", optimize=True)


def prints():
    """Rows of equal height, as wide as the page."""
    rows = [("fan", "stars", "hero"), ("story", "rings", "film", "baubles")]
    w, gap = 1680, 28
    sized = []
    for row in rows:
        ims = [source(f"print-{n}") for n in row]
        height = (w - gap * (len(row) + 1)) / sum(i.width / i.height for i in ims)
        sized.append((height, [source(f"print-{n}", height * i.width / i.height) for n, i in zip(row, ims)]))
    c = Image.new("RGBA", (w * SS, round((sum(r[0] for r in sized) + gap * (len(rows) + 1)) * SS)))
    y = gap
    for height, ims in sized:
        x = gap
        for im in ims:
            iw = im.width / SS
            paste(c, round_corners(im, 8 * SS), (x + iw / 2, y + height / 2), shadow=7, strength=110)
            x += iw + gap
        y += height + gap
    save(c, "prints.webp", quality=86, method=6)


def screen(name):
    save(tablet(name, 640), f"{name}.webp", quality=84, method=6)


def site():
    """Plain captures, only smaller: the page draws tablet, paper edge and shadow itself."""
    out = ROOT / "docs/site/img"
    out.mkdir(parents=True, exist_ok=True)
    screens = ("templates", "immersive", "finished", "qr", "live", "settings-event")
    for path in (*(HERE / "src" / f"screen-{n}.webp" for n in screens), HERE / "src/live-de.webp",
                 *sorted((HERE / "src").glob("print-*.webp"))):
        im = Image.open(path).convert("RGB")
        width = 360 if path.stem == "print-film" else 720
        im = im.resize((width, round(im.height * width / im.width)), Image.LANCZOS)
        im.save(out / path.name, quality=80, method=6)
        print(f"docs/site/img/{path.name}  {im.width}x{im.height}  {(out / path.name).stat().st_size // 1024} KB")


if __name__ == "__main__":
    if sys.argv[1:] == ["site"]:
        sys.exit(site())
    OUT.mkdir(parents=True, exist_ok=True)
    with ProcessPoolExecutor() as pool:
        jobs = [pool.submit(job) for job in (hero, social, prints, site)]
        jobs += [pool.submit(feature, *banner) for banner in FEATURES]
        jobs += [pool.submit(screen, p.stem) for p in sorted((HERE / "src").glob("screen-*.webp"))]
        for job in jobs:
            job.result()
