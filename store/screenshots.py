#!/usr/bin/env python3
"""Builds the store screenshots: captures of the app with a headline, in the 9:16 Google Play asks for.

Usage: python3 store/screenshots.py tablet|phone CAPTURES      (needs Pillow)

CAPTURES/<locale>/01_liveview.png ... (those to be renewed) are screenshots of the debug build with the demo camera
(DemoCameraProvider): 1920 x 3000 for the tablet; 1296 x 2808 for the phone, made on the tablet with
`wm size 1296x2808` and `wm density 528`. Writes fastlane/metadata/android/<locale>/images/.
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
    "03_templates": ("Your collage, live", "Eure Collage, live"),
    "04_cropguide": ("Everybody fits in", "Alle passen ins Bild"),
    "05_collage": ("Four styles, even after the photo", "Vier Stile, auch nach dem Foto"),
    "06_story": ("Ready to share", "Fertig zum Teilen"),
    "07_qr": ("Scan and keep, without internet", "Scannen und behalten, ohne Internet"),
    "08_settings_event": ("Ready for every occasion", "Für jeden Anlass bereit"),
}
PHONE_HEADLINES = HEADLINES | {"01_liveview": ("Your phone is the photo booth", "Dein Handy ist die Fotobox")}
LOCALES = ("en-US", "de-DE")

PHONE_SIZE, PHONE_CAPTURE = (1440, 2560), (1296, 2808)
PHONE_WIDTH, PHONE_TOP, PHONE_RADIUS = 1010, 320, 64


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
    if name not in ("03_templates", "05_collage"):  # fill the screen and show nothing of the tablet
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


def two_lines(text):
    """The most even split."""
    words = text.split()
    return min(("\n".join((" ".join(words[:i]), " ".join(words[i:]))) for i in range(1, len(words))),
               key=lambda t: max(map(len, t.split("\n"))))


def build_phone(source, target, name, headline):
    """The whole screen of a phone with rounded corners below the headline: it is too long to fill 9:16."""
    capture = Image.open(source).convert("RGB")
    if capture.size != PHONE_CAPTURE:
        sys.exit(f"{source}: {capture.size}, expected {PHONE_CAPTURE}")
    if name == "07_qr":  # a sheet brings the status bar of the tablet back
        ImageDraw.Draw(capture).rectangle((0, 0, 1296, 110), fill=capture.getpixel((648, 125)))
    height = round(PHONE_CAPTURE[1] * PHONE_WIDTH / PHONE_CAPTURE[0])
    capture = capture.resize((PHONE_WIDTH, height), Image.LANCZOS)
    mask = Image.new("L", (PHONE_WIDTH * 2, height * 2))
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, PHONE_WIDTH * 2 - 1, height * 2 - 1), PHONE_RADIUS * 2, fill=255)
    canvas = Image.new("RGB", PHONE_SIZE, DARK)
    left = (PHONE_SIZE[0] - PHONE_WIDTH) // 2
    draw = ImageDraw.Draw(canvas)
    draw.rounded_rectangle((left - 6, PHONE_TOP - 6, left + PHONE_WIDTH + 5, PHONE_TOP + height + 5), PHONE_RADIUS + 6, fill="#4A4438")
    canvas.paste(capture, (left, PHONE_TOP), mask.resize(capture.size, Image.LANCZOS))
    font = ImageFont.truetype(str(FONT), 100)
    text = headline if font.getlength(headline) <= PHONE_SIZE[0] - 160 else two_lines(headline)
    draw.multiline_text((PHONE_SIZE[0] / 2, PHONE_TOP / 2), text, font=font, fill=GOLD, anchor="mm", align="center", spacing=14)
    target.parent.mkdir(parents=True, exist_ok=True)
    canvas.save(target, quality=90, optimize=True)


KINDS = {
    "tablet": (build, HEADLINES, "tenInchScreenshots"),
    "phone": (build_phone, PHONE_HEADLINES, "phoneScreenshots"),
}


def main():
    if len(sys.argv) != 3 or sys.argv[1] not in KINDS:
        sys.exit(__doc__)
    make, headlines, folder = KINDS[sys.argv[1]]
    with ProcessPoolExecutor() as pool:
        jobs = [
            pool.submit(make, Path(sys.argv[2]) / locale / f"{name}.png",
                        ROOT / f"fastlane/metadata/android/{locale}/images/{folder}/{name}.jpg", name, texts[i])
            for i, locale in enumerate(LOCALES) for name, texts in headlines.items()
            if (Path(sys.argv[2]) / locale / f"{name}.png").exists()
        ]
        for job in jobs:
            job.result()


if __name__ == "__main__":
    main()
