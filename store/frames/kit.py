"""Frame kit: a frame is data for the app (SVG overlay + window + text places, see `render/frame/FrameDesigns.kt`).

    from kit import *
    @frame('hochzeit', 'Wedding greenery', 'Hochzeitsgrün', ['WEDDING'])
    def hochzeit(w, h):                       # called for wide 1800x1200, tall 1200x1800, square 1200x1200
        win = (60, 60, w - 120, h - 300)
        return Frame(window=win, paper='#F4DDD6', under='<svg on the paper, hidden behind the photo>',
                     over='<svg on top of paper AND photo>', texts=[title('SERIF', 110, '#5B2B35', w/2, h-120, 900), ...])

Frame fields
  window  (x, y, w, h) bounding box of the photo; None = EDGE frame, photo fills everything
  hole    path data of the opening if it is not the plain window rect (arch, rounded, circle, tilted rect ...)
  paper   color of the paper (WINDOW only)      under / over   svg bodies, no <text> in them
Texts are drawn live by the app: title() = event title ("Anna & Ben", "Frohe Weihnachten 2026"), greeting() = title
without a year at its end, year() = the year alone, date(fmt) with fmt NUMBERS | WORDS | CAPITALS | STAMP.
  args: font, size, color, x, y (baseline), width (max; longer texts shrink), anchor='middle'|'start'|'end',
  tracking=em, rotate=deg, caps=True, glow=color.  Fonts: SERIF Cormorant, DISPLAY DM Serif, HAND Caveat,
  SCRIPT Great Vibes, SANS Jost, BRUSH Kaushan, STAMP Share Tech Mono.
Allowed SVG: path rect circle ellipse line polygon g use, linear/radialGradient, clipPath, opacity, transform, strokes, dashes.
FORBIDDEN (the app cannot draw it): filter, mask, pattern, text, image, <style>, CSS, blend modes. build() checks this.
Shadows: shadow(path_d, blur=14, dy=8, alpha=.28) - stacked strokes, use it for a few large shapes only.
Helpers: rect() circle() rrect_d(x,y,w,h,r) rect_d(...) path(d, fill, extra) rot(body, deg, cx, cy) tree(PAL, x, base, height, slim)
COLORS (nine palettes: paper, ink, second ink, accents...), PAL trees. ids inside one frame must be unique.
"""
import math, random, re
from dataclasses import dataclass, field
from pathlib import Path

HERE = Path(__file__).resolve().parent
ASSETS = HERE.parent.parent / 'app/src/main/assets'
FORMATS = {'wide': (1800, 1200), 'tall': (1200, 1800), 'square': (1200, 1200)}
FONTS = ('SERIF', 'DISPLAY', 'HAND', 'SCRIPT', 'SANS', 'BRUSH', 'STAMP')
OCC = ('PARTY', 'CHRISTMAS', 'NEW_YEAR', 'WEDDING', 'BIRTHDAY'); ALL = list(OCC)
# paper, ink, second ink, accents: the colors of the collages (CollageStyles.kt)
COLORS = {'CREAM': ('#F5F2EC', '#1D1B19', '#857A6D', '#B08D57', '#8FA58A', '#C9807A', '#E3B27E'),
 'SAND': ('#E8DCC7', '#3A2F28', '#8B5E45', '#C9774F', '#8B5E45', '#7F9478', '#FCFAF4'),
 'BLUSH': ('#F4DDD6', '#5B2B35', '#64785F', '#C9807A', '#8FA58A', '#E3B27E', '#FFFFFF'),
 'RED': ('#7A1626', '#FFF3E4', '#FFF3E4', '#E7C27A', '#FFF3E4', '#F08A6B', '#2F7D5B'),
 'PLUM': ('#3B1530', '#FFF3E4', '#FFB45C', '#FF6F59', '#FFB45C', '#F7B7C6', '#FFF3E4'),
 'NIGHT': ('#141B3A', '#FFF3E4', '#F6E7C4', '#E7C27A', '#F6E7C4', '#8FA6E0', '#FFFFFF'),
 'PETROL': ('#1F5C63', '#FFF3E4', '#FFC15E', '#FF7A59', '#FFC15E', '#F9C6CF', '#FFF3E4'),
 'GREEN': ('#1D4A37', '#FCF6E8', '#E6D3A3', '#D2AF6A', '#F6EEDC', '#8DB89A', '#E08A6B'),
 'BLACK': ('#17171A', '#F5F2EC', '#E8CFA0', '#E8CFA0', '#FFFFFF', '#8A8A90', '#D98C7A')}

@dataclass
class Frame:
    window: tuple = None; hole: str = None; paper: str = None; under: str = ''; over: str = ''; texts: list = field(default_factory=list)
def _t(kind, font, size, color, x, y, width, anchor='middle', tracking=0, rotate=0, caps=False, glow=None, fmt=None):
    assert font in FONTS and re.fullmatch('#[0-9A-Fa-f]{6}', color), (font, color)
    return {k: v for k, v in dict(kind=kind, font=font, size=round(size, 1), color=color, x=round(x, 1), y=round(y, 1), width=round(width, 1), anchor=anchor, tracking=tracking, rotate=rotate, caps=caps, glow=glow, format=fmt).items() if v not in (None, 0, False)}
def title(*a, **k): return _t('TITLE', *a, **k)
def greeting(*a, **k): return _t('GREETING', *a, **k)
def year(*a, **k): return _t('YEAR', *a, **k)
def date(fmt, *a, **k): assert fmt in ('NUMBERS', 'WORDS', 'CAPITALS', 'STAMP'); return _t('DATE', *a, fmt=fmt, **k)

def rect(x, y, w, h, fill, extra=''): return f'<rect x="{x}" y="{y}" width="{w}" height="{h}" fill="{fill}" {extra}/>'
def rot(body, deg, cx, cy): return f'<g transform="rotate({deg} {cx} {cy})">{body}</g>'
def path(d, fill='none', extra=''): return f'<path d="{d}" fill="{fill}" {extra}/>'
def circle(x, y, r, fill, extra=''): return f'<circle cx="{x:.1f}" cy="{y:.1f}" r="{r:.1f}" fill="{fill}" {extra}/>'
def rect_d(x, y, w, h): return f'M{x:.1f},{y:.1f}h{w:.1f}v{h:.1f}h{-w:.1f}Z'
def rrect_d(x, y, w, h, r): return f'M{x + r:.1f},{y:.1f}h{w - 2 * r:.1f}a{r},{r} 0 0 1 {r},{r}v{h - 2 * r:.1f}a{r},{r} 0 0 1 {-r},{r}h{-(w - 2 * r):.1f}a{r},{r} 0 0 1 {-r},{-r}v{-(h - 2 * r):.1f}a{r},{r} 0 0 1 {r},{-r}Z'
def shadow(d, blur=14, dy=8, alpha=.28, color='#1A0E08', steps=7):
    a = 1 - (1 - alpha) ** (1 / steps)
    return f'<g transform="translate(0 {dy})">' + ''.join(f'<path d="{d}" fill="{color}" fill-opacity="{a:.3f}" stroke="{color}" stroke-opacity="{a:.3f}" stroke-width="{2 * blur * (i + .5) / steps:.1f}" stroke-linejoin="round"/>' for i in range(steps)) + '</g>'

PAL = {'FAR': ('#1F4D38', '#1B4632', '#183F2D', '#153828', '#153828'), 'MID': ('#2F6B4F', '#296046', '#23553D', '#1E4A35', '#173B2A'),
       'GREEN': ('#4A8264', '#3F7257', '#34624A', '#2A543E', '#5D4A36'), 'DARK': ('#1D4A37', '#194231', '#153A2A', '#113124', '#3A2F22'),
       'CREAM': ('#F6EEDC', '#EBE0C9', '#DDD0B4', '#CDBF9F', '#A88A5E'), 'GOLD': ('#DFBF80', '#D2AF6A', '#C49E58', '#B48B4A', '#8A6A4C')}
TIERS = [(0, .295, .21), (.14, .49, .31), (.29, .68, .405), (.44, .865, .50)]
def tree(pal, x, base, height, slim=.72):
    """Tree of the winter forest, as in render/ForestScene.kt."""
    th = height; tw = th * slim; top = base - th; p = PAL[pal]; near = pal not in ('FAR', 'MID'); D = .0425
    o = rect(x - .055 * tw, top + .8 * th, .11 * tw, .2 * th, p[4])
    for i in (3, 2, 1, 0):
        ap, hem, hw = TIERS[i]; wx = hw * .46 * tw; wy = top + (ap + (hem - ap) * .62) * th; hy = top + hem * th; X = hw * tw
        o += f'<path fill="{p[i]}" d="M{x},{top + ap * th} Q{x + wx},{wy} {x + X},{hy} Q{x},{hy + 2 * D * th} {x - X},{hy} Q{x - wx},{wy} {x},{top + ap * th}Z"/>'
        if near:
            q = lambda f, v: f'{x + f * X:.1f},{top + (hem + v) * th:.1f}'
            o += f'<path fill="#FAFAF6" d="M{q(-1, 0)} Q{q(0, 2 * D)} {q(1, 0)} Q{q(.5, .0365)} {q(.3, .006)} Q{q(.12, .052)} {q(-.12, .022)} Q{q(-.4, .045)} {q(-.55, -.001)} Q{q(-.75, .02)} {q(-1, 0)}Z"/>'
    if near:
        f = .52; wx = .21 * .46; wy = .295 * .62; ex = 2 * (1 - f) * f * wx + f * f * .21; ey = 2 * (1 - f) * f * wy + f * f * .295
        q = lambda u, v: f'{x + u * tw:.1f},{top + v * th:.1f}'
        o += f'<path fill="#FAFAF6" d="M{q(0, 0)} Q{q(f * wx, f * wy)} {q(ex, ey)} Q{q(ex * .7, ey + .045)} {q(ex * .33, ey - .005)} Q{q(0, ey + .06)} {q(-ex * .33, ey - .005)} Q{q(-ex * .7, ey + .045)} {q(-ex, ey)} Q{q(-f * wx, f * wy)} {q(0, 0)}Z"/>'
    return o

REG = {}
def frame(id, en, de, occasions):
    def deco(f): f.meta = dict(id=id, labels=dict(en=en, de=de), occasions=occasions); REG[id] = f; return f
    return deco

def overlay(f, w, h):
    """The file the app gets: paper with the opening, decoration on it. No photo, no text."""
    b = ''
    if f.window:
        hole = f.hole or rect_d(*f.window); outer = f'M0,0H{w}V{h}H0Z'
        b += f'<path d="{outer} {hole}" fill="{f.paper}" fill-rule="evenodd"/>'
        if f.under: b += f'<clipPath id="paperclip"><path d="{outer} {hole}" clip-rule="evenodd"/></clipPath><g clip-path="url(#paperclip)">{f.under}</g>'
    else: b += f.under
    s = b + f.over
    bad = re.findall(r'<(?:filter|mask|pattern|text|image|style|fe\w+)\b|filter=|style=|mix-blend', s); assert not bad, f'forbidden svg: {set(bad)}'
    return f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}">{s}</svg>'
