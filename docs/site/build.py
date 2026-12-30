#!/usr/bin/env python3
"""Builds the website (https://optibooth.github.io/optibooth/) into build/site/.

Usage: python3 docs/site/build.py      (standard library only)

One template, one text file per language: i18n/en.json becomes /, i18n/de.json becomes /de/.
The build fails if a text is missing, left over or if a local link leads nowhere.
"""
import html
import json
import re
import shutil
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
OUT = ROOT / "build/site"
SITE = "https://optibooth.github.io/optibooth/"
ASSETS = ROOT / "app/src/main/assets"
PAGES = {"en": "", "de": "de/"}  # language -> folder

NOT_FOUND = """<!doctype html>
<html lang="en">
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex">
<title>Page not found · Optibooth</title>
<link rel="icon" href="/optibooth/icon.svg" type="image/svg+xml">
<link rel="stylesheet" href="/optibooth/style.css">
<body class="curtain lost">
<h1>Nobody in the picture</h1>
<p class="lead">This page does not exist. <span lang="de">Diese Seite gibt es nicht.</span></p>
<p><a class="button" href="/optibooth/">Optibooth</a></p>
</body>
</html>
"""


def page(template, lang):
    folder = PAGES[lang]
    texts = json.loads((HERE / f"i18n/{lang}.json").read_text(encoding="utf-8"))
    built_in = {
        "lang": lang,
        "site": SITE,
        "canonical": SITE + folder,
        "root": "../" if folder else "",
        "other_url": "../" if folder else "de/",
    }
    used = set(re.findall(r"{{(\w+)}}", template))
    missing, unused = used - texts.keys() - built_in.keys(), texts.keys() - used
    if missing or unused:
        sys.exit(f"docs/site/i18n/{lang}.json: missing {sorted(missing)}, not in template.html {sorted(unused)}")
    values = {key: html.escape(text) for key, text in (texts | built_in).items()}
    return re.sub(r"{{(\w+)}}", lambda m: values[m[1]], template)


def check_links(path):
    for link in re.findall(r'(?:src|href)="([^"]+)"', path.read_text(encoding="utf-8")):
        if link.startswith(("https://", "#")):
            continue
        target = OUT / link.removeprefix("/optibooth/") if link.startswith("/") else path.parent / link
        if not (target / "index.html" if target.is_dir() else target).is_file():
            sys.exit(f"{path.relative_to(ROOT)}: {link} does not exist")


def main():
    shutil.rmtree(OUT, ignore_errors=True)
    OUT.mkdir(parents=True)
    for name in ("style.css", "booth.js"):
        shutil.copy(HERE / name, OUT)
    for name in ("fonts", "img"):
        shutil.copytree(HERE / name, OUT / name)
    shutil.copy(ROOT / "store/icon.svg", OUT)
    shutil.copy(ASSETS / "web/icon-180.png", OUT)
    shutil.copy(ROOT / "docs/images/social-preview.jpg", OUT / "img")
    # The font license has to travel with the fonts.
    (OUT / "fonts/licenses.txt").write_text(
        "\n\n".join((ASSETS / f"licenses/OFL-{font}.txt").read_text(encoding="utf-8") for font in ("DMSerifDisplay", "Jost")),
        encoding="utf-8")

    template = (HERE / "template.html").read_text(encoding="utf-8")
    for lang, folder in PAGES.items():
        (OUT / folder).mkdir(exist_ok=True)
        (OUT / folder / "index.html").write_text(page(template, lang), encoding="utf-8")
    (OUT / "404.html").write_text(NOT_FOUND, encoding="utf-8")
    urls = "".join(f"<url><loc>{SITE}{folder}</loc></url>" for folder in PAGES.values())
    (OUT / "sitemap.xml").write_text(
        f'<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">{urls}</urlset>\n',
        encoding="utf-8")
    for path in OUT.rglob("*.html"):
        check_links(path)
    size = sum(f.stat().st_size for f in OUT.rglob("*") if f.is_file())
    print(f"{OUT.relative_to(ROOT)}: {size // 1024} KB")


if __name__ == "__main__":
    main()
