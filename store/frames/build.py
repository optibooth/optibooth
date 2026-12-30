#!/usr/bin/env python3
"""Builds the frames of the app: assets/frames/*.svg and designs.json.

    python3 store/frames/build.py                    # all frames
    python3 store/frames/build.py --sheet DIR [ID]   # plus a contact sheet per frame (rsvg-convert, Pillow)
    python3 store/frames/build.py --colors DIR [ID]  # plus every frame that can wear colors in each of them

New frame: a function in one of the groups (see kit.py) and its id under its events in collection.json, which also
decides the order in the app. Ids are stored on every tablet: never rename one.
"""
import json, re, subprocess, sys
from concurrent.futures import ThreadPoolExecutor
import kit
from kit import ASSETS, COLORS, FORMATS, HERE, REG, overlay
from tints import TINTS
import birthday, christmas, neutral, newyear, party, wedding  # noqa: F401  they register their frames

OUT = ASSETS / 'frames'
short = lambda s: re.sub(r'(?<![#\w])-?\d+\.\d{2,}(?!\w)', lambda m: ('%.2f' % float(m[0])).rstrip('0').rstrip('.'), re.sub(r'\s{2,}', ' ', s))

def inside(window, w, h):
    """A photo that reaches beyond the picture would stick out of its print in a collage."""
    x, y, a, b = window; l, t = max(x, 0), max(y, 0)
    return [round(v, 1) for v in (l, t, min(x + a, w) - l, min(y + b, h) - t)]

def main():
    sheet, colors = (sys.argv[sys.argv.index(o) + 1:] if o in sys.argv else [] for o in ('--sheet', '--colors'))
    events = json.loads((HERE / 'collection.json').read_text())
    for f in OUT.glob('*.svg'): f.unlink()
    designs = []; jobs = []
    for id in dict.fromkeys(i for ids in events.values() for i in ids):
        layouts = {}; tint = TINTS.get(id)
        for name, (w, h) in FORMATS.items():
            f = REG[id](w, h)
            svg = short(overlay(f, w, h)); (OUT / f'{id}_{name}.svg').write_text(svg)
            if tint:
                missing = [c for c in tint['colors'] if c not in svg]; assert not missing, f'{id}_{name} does not use {missing}: see tints.py'
                for t in f.texts:
                    role = tint['by_color'].get(t['color']) or tint['texts'][t['kind']]
                    if role: t['role'] = role
            layouts[name.upper()] = {k: v for k, v in dict(window=inside(f.window, w, h) if f.window else None, texts=f.texts).items() if v}
        designs.append(dict(id=f'design_{id}', labels=REG[id].meta['labels'], occasions=[e for e, ids in events.items() if id in ids], **(dict(tint=tint['colors']) if tint else {}), layouts=layouts))
        if sheet and (len(sheet) == 1 or id in sheet[1:]): preview(id, sheet[0])
        if tint and colors and (len(colors) == 1 or id in colors[1:]): jobs.append((id, tint, layouts['WIDE'], colors[0]))
    with ThreadPoolExecutor(4) as pool: list(pool.map(lambda job: color_sheet(*job), jobs))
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

def worn(tint, palette):
    """Colors of the drawing -> colors of the palette, as `FrameDesigns.dye` does it."""
    paper, ink, date, *accents = COLORS[palette]; shade = '#' + ''.join('%02X' % round(int(paper[i:i + 2], 16) * .72) for i in (1, 3, 5))
    roles = dict(PAPER=paper, INK=ink, DATE=date, SHADE=shade, **{f'A{i}': a for i, a in enumerate(accents)})
    return {c: roles[r] for c, r in tint['colors'].items()}, roles

def color_sheet(id, tint, layout, folder):
    """The wide drawing with title and date, as drawn and in every color."""
    import io
    from pathlib import Path
    from PIL import Image, ImageDraw, ImageFont
    fonts = dict(SERIF='CormorantGaramond-SemiBold', DISPLAY='DMSerifDisplay-Regular', HAND='Caveat-SemiBold', SCRIPT='GreatVibes-Regular', SANS='Jost-Medium', BRUSH='KaushanScript-Regular', STAMP='ShareTechMono-Regular')
    svg = (OUT / f'{id}_wide.svg').read_text(); pose = Image.open(ASSETS / 'samples/pose_1.webp').convert('RGB'); S = Image.new('RGB', (5 * 460 + 10, 2 * 310 + 10), '#C9C6C1')
    for i, palette in enumerate([None, *COLORS]):
        colors, roles = worn(tint, palette) if palette else ({}, {}); w, h = FORMATS['wide']
        drawing = re.sub('#[0-9A-Fa-f]{6}', lambda m: colors.get(m[0].upper(), m[0]), svg)
        x, y, a, b = map(round, layout.get('window') or (0, 0, w, h)); s = max(a / pose.width, b / pose.height); p = pose.resize((round(pose.width * s) + 1, round(pose.height * s) + 1))
        pic = Image.new('RGB', (w, h)); pic.paste(p.crop(((p.width - a) // 2, (p.height - b) // 2, (p.width + a) // 2, (p.height + b) // 2)), (x, y))
        over = Image.open(io.BytesIO(subprocess.run(['rsvg-convert'], input=drawing.encode(), stdout=subprocess.PIPE, check=True).stdout)).convert('RGBA'); pic.paste(over, (0, 0), over)
        for t in layout['texts']:
            font = ImageFont.truetype(str(ASSETS / 'fonts' / (fonts[t['font']] + '.ttf')), round(t['size'])); text = dict(YEAR='2027', DATE='30 . 12 . 2026').get(t['kind'], 'Sommerfest')
            layer = Image.new('RGBA', (w, h)); ImageDraw.Draw(layer).text((t['x'], t['y']), text, font=font, fill=roles.get(t.get('role'), t['color']), anchor={'start': 'ls', 'middle': 'ms', 'end': 'rs'}[t.get('anchor', 'middle')])
            layer = layer.rotate(-t.get('rotate', 0), center=(t['x'], t['y'])); pic.paste(layer, (0, 0), layer)
        S.paste(pic.resize((450, 300)), (10 + i % 5 * 460, 10 + i // 5 * 310))
    Path(folder).mkdir(parents=True, exist_ok=True); S.save(Path(folder) / f'{id}.jpg', quality=85)

if __name__ == '__main__': main()
