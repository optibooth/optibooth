#!/usr/bin/env python3
"""Builds the frames of the app: assets/frames/*.svg and designs.json.

    python3 store/frames/build.py                    # all frames
    python3 store/frames/build.py --sheet DIR [ID]   # plus a contact sheet per frame (rsvg-convert, Pillow)

New frame: a function in one of the groups (see kit.py) and its id under its events in collection.json, which also
decides the order in the app. Ids are stored on every tablet: never rename one.
"""
import json, re, subprocess, sys
import kit
from kit import ASSETS, FORMATS, HERE, REG, overlay
import birthday, christmas, neutral, newyear, party, wedding  # noqa: F401  they register their frames

OUT = ASSETS / 'frames'
short = lambda s: re.sub(r'(?<![#\w])-?\d+\.\d{2,}(?!\w)', lambda m: ('%.2f' % float(m[0])).rstrip('0').rstrip('.'), re.sub(r'\s{2,}', ' ', s))

def inside(window, w, h):
    """A photo that reaches beyond the picture would stick out of its print in a collage."""
    x, y, a, b = window; l, t = max(x, 0), max(y, 0)
    return [round(v, 1) for v in (l, t, min(x + a, w) - l, min(y + b, h) - t)]

def main():
    sheet = sys.argv[sys.argv.index('--sheet') + 1:] if '--sheet' in sys.argv else []
    events = json.loads((HERE / 'collection.json').read_text())
    for f in OUT.glob('*.svg'): f.unlink()
    designs = []
    for id in dict.fromkeys(i for ids in events.values() for i in ids):
        layouts = {}
        for name, (w, h) in FORMATS.items():
            f = REG[id](w, h)
            (OUT / f'{id}_{name}.svg').write_text(short(overlay(f, w, h)))
            layouts[name.upper()] = {k: v for k, v in dict(window=inside(f.window, w, h) if f.window else None, texts=f.texts).items() if v}
        designs.append(dict(id=f'design_{id}', labels=REG[id].meta['labels'], occasions=[e for e, ids in events.items() if id in ids], layouts=layouts))
        if sheet and (len(sheet) == 1 or id in sheet[1:]): preview(id, sheet[0])
    (OUT / 'designs.json').write_text('[\n' + ',\n'.join('  ' + json.dumps(d, ensure_ascii=False) for d in designs) + '\n]\n')
    print(len(designs), 'frames,', sum(f.stat().st_size for f in OUT.iterdir()) // 1024, 'KB')

def preview(id, folder):
    """The drawings over a sample photo, without the live text."""
    import io
    from pathlib import Path
    from PIL import Image
    pose = Image.open(ASSETS / 'samples/pose_1.webp').convert('RGB'); S = Image.new('RGB', (1560, 420), '#C9C6C1'); at = 10
    for name, (w, h) in FORMATS.items():
        f = REG[id](w, h); pic = Image.new('RGB', (w, h)); x, y, a, b = map(round, f.window or (0, 0, w, h))
        s = max(a / pose.width, b / pose.height); p = pose.resize((round(pose.width * s) + 1, round(pose.height * s) + 1))
        pic.paste(p.crop(((p.width - a) // 2, (p.height - b) // 2, (p.width + a) // 2, (p.height + b) // 2)), (x, y))
        png = subprocess.run(['rsvg-convert', str(OUT / f'{id}_{name}.svg')], stdout=subprocess.PIPE, check=True).stdout
        over = Image.open(io.BytesIO(png)).convert('RGBA'); pic.paste(over, (0, 0), over)
        pic = pic.resize((w * 400 // h, 400)); S.paste(pic, (at, 10)); at += pic.width + 10
    Path(folder).mkdir(parents=True, exist_ok=True); S.save(Path(folder) / f'{id}.jpg', quality=88)

if __name__ == '__main__': main()
