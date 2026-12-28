#!/usr/bin/env python3
"""Builds the store screenshots: captures of the tablet with a headline, in the 9:16 Google Play asks for.

Usage: python3 store/screenshots.py CAPTURES      (needs Pillow)

CAPTURES/<locale>/01_liveview.png ... are screenshots of the debug build with the demo camera
(DemoCameraProvider), 1920 x 3000. Writes fastlane/metadata/android/<locale>/images/tenInchScreenshots/.
"""
import sys
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
FONT = ROOT / "app/src/main/assets/fonts/DMSerifDisplay-Regular.ttf"
SIZE, CAPTURE = (1920, 3413), (1920, 3000)
DARK, GOLD = "#121419", "#E8CFA0"

HEADLINES = {
    "01_liveview": ("Your tablet is the photo booth", "Dein Tablet ist die Fotobox"),
    "02_countdown": ("Three, two, one, smile!", "Drei, zwei, eins, lächeln!"),
    "03_templates": ("20 collage templates", "20 Collage-Vorlagen"),
    "04_cropguide": ("Everybody fits in", "Alle passen ins Bild"),
    "05_collage": ("Your names on the collage", "Eure Namen auf der Collage"),
    "06_story": ("Ready to share", "Fertig zum Teilen"),
    "07_qr": ("Scan and keep, without internet", "Scannen und behalten, ohne Internet"),
    "08_settings_event": ("Ready for every occasion", "Für jeden Anlass bereit"),
}
LOCALES = ("en-US", "de-DE")


def clean(im, name):
    """Takes out what belongs to the tablet, not to the app: privacy dot, status bar, network address."""
    d = ImageDraw.Draw(im)
    if name == "07_qr":
        d.rectangle((0, 0, 1920, 80), fill=im.getpixel((960, 100)))
    else:
        im.paste(im.crop((1845, 25, 1878, 60)), (1885, 25))
    if name == "08_settings_event":
        d.rectangle((60, 2735, 1000, 2800), fill=im.getpixel((1200, 2765)))


def build(source, target, name, headline):
    capture = Image.open(source).convert("RGB")
    if capture.size != CAPTURE:
        sys.exit(f"{source}: {capture.size}, expected {CAPTURE}")
    clean(capture, name)
    top = SIZE[1] - CAPTURE[1]
    canvas = Image.new("RGB", SIZE, DARK)
    canvas.paste(capture, (0, top))
    size = 128
    while (font := ImageFont.truetype(str(FONT), size)).getlength(headline) > SIZE[0] - 200:
        size -= 2
    ImageDraw.Draw(canvas).text((SIZE[0] / 2, top / 2), headline, font=font, fill=GOLD, anchor="mm")
    target.parent.mkdir(parents=True, exist_ok=True)
    canvas.save(target, quality=90, optimize=True)


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    with ProcessPoolExecutor() as pool:
        jobs = [
            pool.submit(build, Path(sys.argv[1]) / locale / f"{name}.png",
                        ROOT / f"fastlane/metadata/android/{locale}/images/tenInchScreenshots/{name}.jpg", name, texts[i])
            for i, locale in enumerate(LOCALES) for name, texts in HEADLINES.items()
        ]
        for job in jobs:
            job.result()


if __name__ == "__main__":
    main()
