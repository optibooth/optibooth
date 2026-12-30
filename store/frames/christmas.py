"""Christmas and winter: nine frames."""
from kit import *

def pt(x, y, a, d): return x + math.cos(a) * d, y + math.sin(a) * d
def poly(ps): return 'M' + ' L'.join(f'{x:.1f},{y:.1f}' for x, y in ps) + 'Z'
def clip(id, d, body): return f'<clipPath id="{id}"><path d="{d}"/></clipPath><g clip-path="url(#{id})">{body}</g>'
def line(x1, y1, x2, y2, c, sw, extra=''): return f'<path d="M{x1:.1f},{y1:.1f} L{x2:.1f},{y2:.1f}" fill="none" stroke="{c}" stroke-width="{sw}" {extra}/>'
def fade(id, c, stops): return f'<linearGradient id="{id}" x1="0" y1="0" x2="0" y2="1">' + ''.join(f'<stop offset="{o}" stop-color="{c}" stop-opacity="{a}"/>' for o, a in stops) + '</linearGradient>'
def circ_d(x, y, r): return f'M{x - r:.1f},{y:.1f}a{r},{r} 0 1 0 {2 * r},0a{r},{r} 0 1 0 {-2 * r},0Z'

# ------------------------------------------------------------------ winterwald
@frame('winterwald', 'Winter forest', 'Winterwald', ['CHRISTMAS', 'NEW_YEAR', 'WEDDING', 'PARTY'])
def winterwald(w, h):
    wide, sq = w > h, w == h; paper, ink, ink2, gold, *_ = COLORS['GREEN']
    o = fade('gr', '#143628', ((0, 0), (1, .8))) + rect(0, h * .72, w, h * .28, 'url(#gr)')
    r = random.Random(21); n = 0                                              # sparse snowfall: dense at the top, only the sides further down
    while n < 58:
        x, y = r.random(), .5 * r.random() ** 1.7
        if y > .12 and abs(x - .5) < .1 + y * 1.1: continue
        n += 1; o += f'<circle cx="{x * w:.0f}" cy="{y * h:.0f}" r="{r.choice((1.8, 2.4, 2.4, 3.4, 5.5)):.1f}" fill="#FCF6E8" opacity="{.85 - y:.2f}"/>'
    g = h - (236 if wide else 215 if sq else 245)                             # snow line in the middle
    k = .74 if sq else 1
    T = lambda L: ''.join(tree(p, x * w, g + b, t * k, .56 if p in ('FAR', 'MID') else .72) for p, x, t, b in L)
    if wide:
        haze = (('FAR', .052, 560, 60), ('MID', .115, 330, 60), ('FAR', .945, 620, 60), ('MID', .875, 330, 60))
        back = (('DARK', .158, 185, 40), ('CREAM', .835, 190, 50))
        front = (('GOLD', .012, 640, 310), ('CREAM', .108, 285, 272), ('GREEN', .985, 750, 326), ('DARK', .888, 235, 262))
    else:
        haze = (('FAR', .10, 560, 60), ('MID', .205, 330, 60), ('FAR', .90, 640, 60), ('MID', .80, 300, 60))
        back = (('DARK', .27, 175, 40), ('CREAM', .765, 200, 50))
        front = (('GOLD', .0, 680, 325), ('CREAM', .125, 300, 285), ('GREEN', 1.0, 820, 345), ('DARK', .885, 225, 275))
        if sq: front = (('GOLD', .0, 690, 285), ('CREAM', .125, 300, 245), ('GREEN', 1.0, 820, 295), ('DARK', .885, 225, 238))
    o += T(haze)
    o += f'<path fill="#AFC6B8" d="M0,{g - 80} C{w * .2},{g - 60} {w * .33},{g + 30} {w * .55},{g + 20} S{w * .86},{g - 50} {w},{g - 100} V{h} H0Z"/>'
    o += T(back)
    o += f'<path fill="#EEF3EC" d="M0,{g - 20} C{w * .2},{g - 26} {w * .40},{g + 62} {w * .62},{g + 34} S{w * .88},{g - 26} {w},{g - 30} V{h} H0Z"/>'
    o += T(front)
    x = w * .5 - (0 if wide else 6 if sq else 14); z = 118 if wide else 108 if sq else 136
    return Frame(over=o, texts=[title('SCRIPT', z, paper, x, h - (98 if wide else 88 if sq else 104), 1080 if wide else 700 if sq else 650),
                                date('CAPITALS', 'SANS', 27, '#80602F', x, h - (22 if not sq else 24), 560, tracking=.21)])

# ------------------------------------------------------------------ weihnacht
def fstar(x, y, r, c, c2, n=8, inner=.42, turn=0, long=1.0):
    """Folded paper star: every ray has a light and a dark half; the four main rays may be longer."""
    o = ''
    for i in range(n):
        a = math.radians(turn - 90 + i * 360 / n); R = r * (1 if i % 2 == 0 else long); k = math.pi / n; tip = pt(x, y, a, R)
        for s, f in ((-1, c), (1, c2)): o += f'<path d="{poly([(x, y), tip, pt(x, y, a + s * k, r * inner)])}" fill="{f}" stroke="{f}" stroke-width=".8"/>'
    return o
def fstar_d(x, y, r, n=8, inner=.42, turn=0, long=1.0):
    ps = []
    for i in range(n):
        a = math.radians(turn - 90 + i * 360 / n); ps += [pt(x, y, a, r * (1 if i % 2 == 0 else long)), pt(x, y, a + math.pi / n, r * inner)]
    return poly(ps)
def thread(x, y, c='#E7C27A', sw=2.6): return f'<path d="M{x},-10 V{y}" stroke="{c}" stroke-width="{sw}"/>'
def ball(x, y, r, c): return thread(x, y - r) + rect(x - r * .17, y - r * 1.15, r * .34, r * .26, '#E7C27A') + circle(x, y, r, c)

@frame('weihnacht', 'Star and baubles', 'Stern und Kugeln', ['CHRISTMAS'])
def weihnacht(w, h):
    wide, sq = w > h, w == h; paper, ink, _, gold, *_ = COLORS['RED']; red2 = '#A32639'; dk = '#C99F52'
    m = 62; win = (m, m, w - 2 * m, h - m - (250 if wide else 240 if sq else 300)); b = win[1] + win[3]; k = .82 if sq else 1
    o = path(rect_d(m - 12, m - 12, win[2] + 24, win[3] + 24), 'none', f'stroke="{gold}" stroke-width="2.6"')
    s = dict(long=.60, inner=.36, turn=8); o += shadow(fstar_d(92 * k, 128 * k, 350 * k, **s), 12, 8, .3) + fstar(92 * k, 128 * k, 350 * k, gold, dk, **s)
    X = lambda v: w - v * k
    o += ball(X(20), 128 * k, 74 * k, red2) + ball(X(148), 300 * k, 50 * k, ink)
    o += thread(X(252), 100 * k) + fstar(X(252), 158 * k, 66 * k, gold, dk, long=.60, inner=.36) + (ball(X(338), 262, 21, red2) if wide else '')
    z = 122 if wide else 114 if sq else 146; ty = b + (130 if wide else 126 if sq else 156)
    return Frame(window=win, paper=paper, over=o, texts=[greeting('SCRIPT', z, ink, w / 2, ty, w - 220), year('SANS', 36 if not sq else 33, gold, w / 2 + 7, ty + (90 if wide else 80 if sq else 94), 400, tracking=.4)])

# ------------------------------------------------------------------ kugeln
def bauble(id, x, y, r, c, deg, motif, cap='#C8A063', hang=False):
    """Flat bauble, its pattern drawn on a disc of radius 100 around 0,0 and cropped by it."""
    k = r / 100; b = path('M-13,-122h26v26h-26Z', cap) + path('M0,-122a11,11 0 1 1 .1,0', 'none', f'stroke="{cap}" stroke-width="4"')
    b += clip(id, circ_d(0, 0, 100), rect(-101, -101, 202, 202, c) + motif)
    s = shadow(circ_d(x, y, r), 16, 8, .24)
    return s + (thread(x, y - r * 1.4, cap, 3) if hang else '') + f'<g transform="translate({x:.1f} {y:.1f}) rotate({deg}) scale({k:.4f})">{b}</g>'
def m_zigzag(a, b, c):
    z = lambda y, t, f: path('M-108,' + str(y) + ''.join(f' l18,{-26 if i % 2 == 0 else 26}' for i in range(12)) + f' v{t}' + ''.join(f' l-18,{-26 if i % 2 == 0 else 26}' for i in range(12)) + 'Z', f)
    return rect(-101, 52, 202, 50, b) + z(-28, 20, a) + z(8, 20, c) + z(44, 20, a) + rect(-101, -101, 202, 36, b)
def m_petals(a, b):                                                           # rows of half discs
    o = ''
    for j, y in enumerate((-60, -20, 20, 60, 100)):
        for i in range(-3, 4): o += path(f'M{i * 50 + (25 if j % 2 else 0) - 25},{y}a25,25 0 0 1 50,0Z', a if j % 2 else b)
    return o
def m_diamonds(a, b, c):
    o = rect(-101, -34, 202, 68, a)
    for i in range(-3, 4): o += path(f'M{i * 38},-34l19,34l-19,34l-19,-34Z', b) + path(f'M{i * 38},-14l8,14l-8,14l-8,-14Z', c)
    return o + rect(-101, -52, 202, 7, a) + rect(-101, 45, 202, 7, a)
def m_stripes(a, b): return rect(-101, -62, 202, 30, a) + rect(-101, -20, 202, 10, b) + rect(-101, 2, 202, 46, a) + rect(-101, 60, 202, 10, b)
def m_fans(a, b):                                                             # quarter circles in a grid, mid-century
    o = ''
    for i in range(-2, 2):
        for j in range(-2, 2):
            x, y = i * 50, j * 50; f = a if (i + j) % 2 else b
            o += path(f'M{x},{y}h50a50,50 0 0 1 -50,50Z' if (i * 3 + j) % 4 < 2 else f'M{x + 50},{y + 50}h-50a50,50 0 0 1 50,-50Z', f)
    return o

@frame('kugeln', 'Large baubles', 'Große Kugeln', ['CHRISTMAS'])
def kugeln(w, h):
    wide, sq = w > h, w == h; paper, plum, rose, ochre, sage, clay, cream = '#EFE7DB', '#4A2A3A', '#D9A79C', '#D3A04F', '#8A9C86', '#B5583F', '#F7F1E6'
    m = 54; win = (m, m, w - 2 * m, h - m - (218 if wide else 222 if sq else 300)); b = win[1] + win[3]
    A = lambda x, y, r, d=-24: bauble('kA', x, y, r, plum, d, m_fans(ochre, rose))
    B = lambda x, y, r, d=18: bauble('kB', x, y, r, sage, d, m_stripes(cream, plum))
    C = lambda x, y, r, d=0, hang=True: bauble('kC', x, y, r, clay, d, m_diamonds(cream, plum, ochre), hang=hang)
    D = lambda x, y, r, d=0, hang=True: bauble('kD', x, y, r, rose, d, m_petals(cream, clay), hang=hang)
    E = lambda x, y, r, d=0: bauble('kE', x, y, r, ochre, d, m_zigzag(cream, plum, clay))
    if wide: o = D(w - 262, 66, 104) + C(w - 28, 150, 205, 6) + B(388, h + 6, 178) + A(92, h - 138, 292, 24)
    elif sq: o = D(w - 196, 44, 80) + C(w - 14, 104, 152, 6) + B(262, h + 26, 130) + A(34, h - 120, 212, 26)
    else: o = D(224, 44, 104) + C(14, 150, 182, -6) + E(w - 292, b - 62, 112, -16) + A(w - 14, b - 196, 250, -20)
    if wide: t = [title('DISPLAY', 124, plum, w - 66, h - 96, 1080, 'end'), date('CAPITALS', 'SANS', 28, clay, w - 66, h - 36, 600, 'end', tracking=.16)]
    elif sq: t = [title('DISPLAY', 92, plum, w - 58, h - 104, 710, 'end'), date('CAPITALS', 'SANS', 26, clay, w - 58, h - 46, 600, 'end', tracking=.16)]
    else: t = [title('DISPLAY', 128, plum, 60, h - 118, w - 120, 'start'), date('CAPITALS', 'SANS', 30, clay, 64, h - 52, 700, 'start', tracking=.16)]
    return Frame(window=win, paper=paper, hole=rrect_d(*win, 40), over=o, texts=t)

# ------------------------------------------------------------------ winterdorf
def house(x, base, bw, wall, roof, c, snow, wins, lit='#FFC56B', dim='#E79A4C', over=16, chim=None, sh=True):
    """Gabled house front cut from paper. wins: (fx, fy from the base up, w, h, kind)."""
    m = x + bw / 2; ey = base - wall; t = ey - roof; k = roof / (bw / 2)
    body = f'M{x},{base + 80}V{ey}L{m},{t}L{x + bw},{ey}V{base + 80}Z'; o = ''
    if chim: cx, cw, ch = chim; o += rect(x + cx * bw, t + abs(cx + cw / bw / 2 - .5) * bw * k - ch, cw, ch + 60, c) + rect(x + cx * bw - 5, t + abs(cx + cw / bw / 2 - .5) * bw * k - ch - 10, cw + 10, 14, snow)
    if sh: o += shadow(body, 12, 4, .26, '#0A0C22', 4)
    o += path(body, c)
    th = 24 + bw * .05                                                        # snow on the roof: a thick cut chevron
    o += path(f'M{m},{t - th}L{x + bw + over},{ey + over * k - th * .55}q4,{th * .8} -14,{th * .62}L{m},{t + 4}L{x - over + 14},{ey + over * k + th * .07}q-18,{th * .1} -14,{-th * .62}Z', snow)
    for fx, fy, a, b, kind in wins:
        X, Y = x + fx * bw - a / 2, base - fy - b
        if kind == 'arch': o += path(f'M{X},{Y + b}V{Y + a / 2}a{a / 2},{a / 2} 0 0 1 {a},0V{Y + b}Z', lit)
        elif kind == 'round': o += circle(X + a / 2, Y + a / 2, a / 2, lit)
        elif kind == 'door': o += path(f'M{X},{base + 40}V{Y + a / 2}a{a / 2},{a / 2} 0 0 1 {a},0V{base + 40}Z', dim)
        else: o += rect(X, Y, a, b, dim if kind == 'dim' else lit)
        if kind == 'cross': o += rect(X + a / 2 - 3, Y, 6, b, c) + rect(X, Y + b * .42, a, 6, c)
        if kind == 'bar': o += rect(X + a / 2 - 3, Y, 6, b, c)
    return o

@frame('winterdorf', 'Winter village', 'Winterdorf', ['CHRISTMAS', 'NEW_YEAR', 'PARTY'])
def winterdorf(w, h):
    wide, sq = w > h, w == h; night, cream, snow = '#232857', '#FFF3E4', '#DDE1F4'; k = 1 if wide else .82 if sq else 1.0
    plum, slate, brick, far, far2 = '#6B3A5B', '#3F4A8C', '#A34E4B', '#2E3570', '#39427F'
    g = h - (206 if wide else 196 if sq else 262)
    def H(side, x, dy, bw, wall, roof, *a, **q):
        bw, wall, roof = bw * k, wall * k, roof * k; X = x * k if side == 'l' else w - x * k - bw
        a = list(a); a[2] = [(fx, fy * k, p * k, r * k, kd) for fx, fy, p, r, kd in a[2]]
        if q.get('chim'): q['chim'] = (q['chim'][0], q['chim'][1] * k, q['chim'][2] * k)
        return house(X, g + dy, bw, wall, roof, *a, **q)
    o = fade('ng', night, ((0, 0), (1, .75))) + rect(0, h * .68, w, h * .32, 'url(#ng)')
    o += H('l', 118, -10, 150, 260, 150, far, '#8E98CF', [(.5, 210, 26, 34, 'dim')], sh=False) + H('r', 142, -10, 150, 176, 124, far, '#8E98CF', [(.36, 150, 24, 30, 'dim')], sh=False)
    o += path(f'M0,{g - 66} C{w * .16},{g - 74} {w * .30},{g + 24} {w * .52},{g + 22} S{w * .84},{g - 62} {w},{g - 60} V{h} H0Z', '#9AA3D6')
    o += H('l', 330 if wide else 262, 40, 118, 82, 84, slate, snow, [(.5, 44, 34, 42, 'cross')], sh=True) if not (sq or not wide) else ''
    o += H('l', -64, 34, 236, 330, 200, plum, snow, [(.62, 372, 34, 34, 'round'), (.48, 236, 40, 64, 'bar'), (.76, 236, 40, 64, 'bar'), (.62, 84, 78, 100, 'cross')], chim=(.72, 36, 92))
    o += H('l', 176, 44, 172, 150, 132, brick, snow, [(.5, 164, 30, 40, 'arch'), (.30, 62, 42, 56, 'cross'), (.72, 0, 42, 98, 'door')])
    o += H('r', -96, 34, 250, 214, 206, slate, snow, [(.42, 250, 44, 60, 'arch'), (.24, 96, 52, 74, 'cross'), (.56, 96, 52, 74, 'cross')], chim=(.16, 34, 96))
    o += H('r', 176, 46, 138, 112, 116, plum, snow, [(.5, 118, 24, 24, 'round'), (.5, 44, 50, 46, 'bar')])
    o += path(f'M0,{g + 6} C{w * .14},{g - 6} {w * .28},{g + 48} {w * .50},{g + 40} S{w * .82},{g - 2} {w},{g + 6} V{h} H0Z', snow)
    a1, a2, a3, a4 = (.045, .06, .76, .90) if wide else (.05, .07, .78, .92) if sq else (.03, .05, .80, .94)
    lo = h - (64 if not (wide or sq) else 46)                                 # snow drifts at both sides, night between them
    o += path(f'M0,{lo} C{w * a1},{lo - 30} {w * a2},{g + 74} {w * .30},{g + 60} S{w * .62},{g + 50} {w * a3},{g + 58} C{w * a4},{g + 62} {w * .97},{lo - 74} {w * 1.03},{lo - 30} V{h} H0Z', night)
    return Frame(over=o, texts=[title('DISPLAY', 80 if wide else 68 if sq else 92, cream, w / 2, h - (74 if wide else 70 if sq else 96), w - (420 if wide else 330 if sq else 300)), date('CAPITALS', 'SANS', 24, '#FFC56B', w / 2, h - (24 if not (sq or wide) else 22) - (14 if h > w else 0), 600, tracking=.2)])

# ------------------------------------------------------------------ strick
SW, SH = 14, 12                                                               # one stitch
def stitches(cells):
    """Knit stitches (small V from two slanted leaves) as one relative path."""
    o, px, py = [], 0, 0
    for c, r in sorted(cells, key=lambda q: (q[1], q[0])):
        x, y = c * SW, r * SH; o.append(f'm{x - px},{y - py}l6.5,5v9l-6.5,-5zm14,0l-6.5,5v9l6.5,-5z'); px, py = x + 14, y
    return 'M0,0' + ''.join(o)
def rose():
    """Norwegian eight-petal rose on 17 x 17 stitches: (petals, small filling)."""
    A, B = [], []
    for x in range(-8, 9):
        for y in range(-8, 9):
            a, b = max(abs(x), abs(y)), min(abs(x), abs(y))
            if 1 <= b < a and b <= 4 and b >= a - 4: A.append((x, y))
            elif (b == 0 and a in (6, 7, 8)) or (b == 1 and a == 8) or (a, b) in ((7, 7), (8, 8), (8, 7), (7, 6), (8, 6)): B.append((x, y))
    return A, B

@frame('strick', 'Nordic knit', 'Strickmuster', ['CHRISTMAS'])
def strick(w, h):
    wide, sq = w > h, w == h; gap, wool, blue, rust = '#D3C6B0', '#EDE5D6', '#2F4A5C', '#B4523A'
    A, B = rose(); cols, rows = w // SW + 2, h // SH + 2
    d = f'<path id="row" d="{stitches([(c, 0) for c in range(cols)])}" fill="{wool}"/>'
    o = d + ''.join(f'<use href="#row" y="{r * SH}"/>' for r in range(1, rows))
    use = lambda id, c, r: f'<use href="#{id}" x="{c * SW}" y="{r * SH}"/>'
    if wide:
        win = (280, 56, w - 280 - 56, h - 56 - 196); n = 5; P = 22; c0 = 9; r0 = 6                       # roses run down the left side
        o += f'<g id="rs">{path(stitches(A), blue)}{path(stitches(B), rust)}</g>'.replace('<g id="rs">', f'<g id="rs" transform="translate({c0 * SW} {r0 * SH})">')
        o += ''.join(f'<use href="#rs" y="{i * P * SH}"/>' for i in range(1, n))
        edge = [(c, r) for r in range(rows) for c in (-0, 18) if r % 2 == 0]
        o += path(stitches(edge), blue)
        lice = [(c, r) for r in range(0, rows, 4) for c in range(21, cols, 6)]
    else:
        win = (40, 40, 1120, 782) if sq else (56, 56, w - 112, h - 56 - 420); r0 = (win[1] + win[3]) // SH + (10 if sq else 12); P = 20
        o += f'<g id="rs" transform="translate({3 * SW} {r0 * SH})">{path(stitches(A), blue)}{path(stitches(B), rust)}</g>'
        o += ''.join(f'<use href="#rs" x="{i * P * SW}"/>' for i in range(1, 5))
        if not sq: o += path(stitches([(c, r) for c in range(0, cols, 2) for r in (r0 - 10, r0 + 10)]), blue)
    if wide: t = [title('SERIF', 104, blue, 306, h - 78, w - 306 - 330 - 60, 'start'), date('NUMBERS', 'SANS', 28, rust, w - 60, h - 78, 330, 'end', tracking=.06)]
    else: t = [title('SERIF', 98 if sq else 108, blue, w / 2, h - (46 if sq else 42), w - (140 if sq else 180))]
    return Frame(window=win, paper=gap, hole=rrect_d(*win, 14), under=o, texts=t)

# ------------------------------------------------------------------ geschenkband
def bow(cx, cy, s, deg, red, dark, light, deep):
    """Bow folded from flat paper strips; drawn around 0,0, loops about 300 long."""
    def loop(f):
        out = [(0, -34), (-150, -168), (-318, -120), (-300, 40), (-150, 66), (0, 34)]
        P = lambda q: poly([(x * f, y) for x, y in q])
        return shadow(P(out), 12, 8, .22, '#4A0D12', 4) + path(P(out), red) + path(P([(-60, -30), (-150, -168), (-318, -120), (-208, -48)]), deep) \
            + path(P([(-318, -120), (-300, 40), (-208, -48)]), light) + path(P([(0, 34), (-150, 66), (-300, 40), (-208, -48), (-60, -30), (0, -34)]), red)
    tail = lambda q: shadow(poly(q), 9, 6, .2, '#4A0D12', 4) + path(poly(q), dark)
    b = tail([(-20, 0), (40, 10), (-60, 300), (-104, 246), (-166, 262)]) + tail([(-10, 10), (50, -10), (210, 214), (150, 222), (128, 284)])
    b += rot(loop(-.92), -34, 0, 0) + loop(1) + shadow(poly([(-52, -46), (46, -52), (54, 44), (-44, 52)]), 8, 4, .25, '#4A0D12', 4) + path(poly([(-52, -46), (46, -52), (54, 44), (-44, 52)]), light) + path(poly([(-44, 52), (54, 44), (46, 10), (-48, 20)]), red)
    return f'<g transform="translate({cx} {cy}) rotate({deg}) scale({s})">{b}</g>'

@frame('geschenkband', 'Gift ribbon', 'Geschenkband', ['CHRISTMAS', 'BIRTHDAY', 'WEDDING'])
def geschenkband(w, h):
    wide, sq = w > h, w == h; paper, tone, red, dark, light, deep, cream = '#EBCBBF', '#E3BCAE', '#B8323A', '#94222C', '#CE4A4B', '#7A1722', '#FFF4E8'
    if wide: win = (56, 56, w - 56 - 180, h - 56 - 222); vx, vw, hy, hh, s = w - 148, 100, h - 188, 142, 1.06
    elif sq: win = (46, 46, w - 46 - 160, h - 46 - 220); vx, vw, hy, hh, s = w - 124, 86, h - 180, 128, .74
    else: win = (50, 50, w - 50 - 160, h - 50 - 270); vx, vw, hy, hh, s = w - 126, 92, h - 222, 150, .8
    r = random.Random(4); u = ''
    for j in range(-1, h // 74 + 1):                                          # printed paper: tone on tone short strokes
        for i in range(-1, w // 74 + 1):
            x, y = i * 74 + (37 if j % 2 else 0), j * 74; u += f'M{x},{y + 30}l14,-14'
    o = path(u, 'none', f'stroke="{tone}" stroke-width="7" stroke-linecap="round"')
    v = rect_d(vx, -40, vw, h + 80); q = rect_d(-40, hy, w + 80, hh)
    o += shadow(v, 9, 3, .18, '#5A1A14', 5) + path(v, red) + ''.join(rect(vx + e, 0, 5, h, deep, 'opacity=".55"') for e in (10, vw - 15))
    o += shadow(q, 9, 4, .18, '#5A1A14', 5) + path(q, red) + ''.join(rect(0, hy + e, w, 5, deep, 'opacity=".55"') for e in (10, hh - 15))
    cx, cy = vx + vw * .46, hy + hh * .44
    return Frame(window=win, paper=paper, under=o, over=bow(cx, cy, s, 14, red, dark, light, deep),
                 texts=[title('SERIF', hh * .68, cream, win[0] + 6, hy + hh * .66, vx - 330 * s - win[0] - 30, 'start')])

# ------------------------------------------------------------------ lichterkette
def bez(p, t): a, b, c, d = p; m = 1 - t; return tuple(m ** 3 * a[i] + 3 * m * m * t * b[i] + 3 * m * t * t * c[i] + t ** 3 * d[i] for i in (0, 1))

@frame('lichterkette', 'String lights', 'Lichterkette', ['CHRISTMAS', 'PARTY', 'NEW_YEAR', 'WEDDING', 'BIRTHDAY'])
def lichterkette(w, h):
    wide, sq = w > h, w == h; dark, cream, amber, hot, cord = '#1C1219', '#FFF0D6', '#FFB74A', '#FFE3A3', '#2B1D22'
    if wide: S = [([(-30, 470), (70, 520), (250, 330), (330, -30)], (.16, .5, .8), 1.15), ([(330, -30), (620, 110), (1040, 100), (1360, -30)], (.16, .42, .62, .86), .58), ([(1360, -30), (1420, 330), (1650, 430), (w + 30, 250)], (.3, .6, .87), 1.05)]
    elif sq: S = [([(-30, 380), (50, 420), (170, 260), (220, -30)], (.2, .58), .95), ([(220, -30), (420, 80), (700, 80), (900, -30)], (.2, .5, .78), .5), ([(900, -30), (940, 250), (1080, 330), (w + 30, 190)], (.36, .74), .85)]
    else: S = [([(-30, 610), (60, 660), (210, 420), (250, -30)], (.16, .46, .76), 1.1), ([(250, -30), (420, 190), (720, 180), (930, -30)], (.24, .60), .7), ([(930, -30), (960, 400), (1090, 520), (w + 30, 330)], (.40, .80), 1)]
    glow = lamps = ''; cd = f'M{S[0][0][0][0]},{S[0][0][0][1]}' + ''.join(' C' + ' '.join(f'{x},{y}' for x, y in p[1:]) for p, *_ in S)
    for j, (p, ts, k) in enumerate(S):
        for i, t in enumerate(ts):
            x, y = bez(p, t); z = k * (1, .86, 1.1, .92)[(i + j) % 4]; d = ((x * 7.3 + i * 31) % 17) - 8; cy = y + 74 * z
            for R, a in ((160, .10), (108, .16), (70, .24)): glow += circle(x, cy, R * z, amber, f'opacity="{a}"')
            b = path('M-10,-2h20l3,30h-26Z', cord) + path('M-13,26C-14,48 -37,60 -37,90A37,37 0 0 0 37,90C37,60 14,48 13,26Z', amber) + path('M0,64a24,24 0 0 1 0,48a24,24 0 0 1 0,-48Z', hot)
            lamps += f'<g transform="translate({x:.1f} {y:.1f}) rotate({d:.1f}) scale({z:.3f})">{b}</g>'
    o = fade('lt', dark, ((0, .55), (1, 0))) + rect(0, 0, w, h * .3, 'url(#lt)') + fade('lb', dark, ((0, 0), (.45, .62), (.75, .94), (1, 1)))
    gy = h * (.71 if not sq else .69); o += rect(0, gy, w, h - gy, 'url(#lb)')
    o += glow + path(cd, 'none', f'stroke="{cord}" stroke-width="6"') + lamps
    return Frame(over=o, texts=[title('HAND', 142 if wide else 124 if sq else 164, cream, w / 2, h - (104 if wide else 100 if sq else 140), w - 160), date('CAPITALS', 'SANS', 28, amber, w / 2, h - (36 if wide else 34 if sq else 56), 700, tracking=.22)])

# ------------------------------------------------------------------ eiskristall
def crystal(x, y, R, c, fills, sw, turn=0):
    """Cut ice crystal: opaque faceted plates (legible on any photo), engraved with fine lines."""
    f1, f2, f3 = fills; back, l, d, L = '', '', '', ''; q = math.pi / 3
    ln = lambda *p: 'M' + 'L'.join(f'{u:.1f},{v:.1f}' for u, v in p)
    for i in range(6):
        a = math.radians(turn + 60 * i)
        def P(t, e=0, m=a): p = pt(x, y, m, t * R); return pt(*p, m + math.pi / 2, e * R)
        n = a + q / 2; back += poly([(x, y), P(.34, -.13, n), P(.66, 0, n), P(.34, .13, n)]); L += ln(P(.30, 0, n), P(.66, 0, n))
        for s in (-1, 1):                                                     # slim side plates, folded along the middle
            for t, z in ((.50, .30), (.70, .20)):
                o = P(t); m = a + s * q; tip = pt(*o, m, z * R); mid = pt(*o, m, z * .62 * R)
                for k in (-1, 1): v = poly([o, pt(*mid, m + math.pi / 2, k * .034 * R), tip]); l, d = (l + v, d) if k < 0 else (l, d + v)
        l += poly([(x, y), P(.52, -.085), P(1)]); d += poly([(x, y), P(.52, .085), P(1)])
        for t in (.34, .44, .54, .64, .74): e = .085 * (t / .52 if t < .52 else (1 - t) / .48); L += ln(P(t - .05, -e * .9), P(t), P(t - .05, e * .9))
    hexa = lambda r, t=0: poly([pt(x, y, math.radians(turn + t + 60 * i), r * R) for i in range(6)])
    return path(back, f3) + path(d, f2) + path(l, f1) + path(L + hexa(.24) + hexa(.15, 30), 'none', f'stroke="{c}" stroke-width="{sw}" stroke-linejoin="round" stroke-linecap="round"')

@frame('eiskristall', 'Ice crystal', 'Eiskristall', ['CHRISTMAS', 'NEW_YEAR', 'WEDDING', 'PARTY'])
def eiskristall(w, h):
    wide, sq = w > h, w == h; paper, ink, ice, ice2, steel = '#E6EDF1', '#27435A', '#CFDEE7', '#F6FAFC', '#6E93AB'
    if wide: win = (70, 70, w - 140, h - 70 - 212); cut = 260; C = (w - 40, 56, 480, 16); D = (60, h - 20, 290, 4)
    elif sq: win = (56, 56, w - 112, h - 56 - 226); cut = 190; C = (w - 28, 42, 350, 16); D = (30, h - 10, 220, 4)
    else: win = (60, 60, w - 120, h - 60 - 290); cut = 240; C = (w - 30, 56, 430, 16); D = (24, h - 20, 270, 4)
    x, y, a, b = win; k = cut * math.tan(math.radians(30))
    hole = f'M{x},{y}H{x + a - cut}L{x + a},{y + k:.1f}V{y + b}H{x}Z'
    o = path(f'M{x + a - cut},{y}L{x + a},{y + k:.1f}', 'none', f'stroke="{ice2}" stroke-width="6"')
    X = w - 72 if wide else w - 60
    return Frame(window=win, paper=paper, hole=hole, under=crystal(D[0], D[1], D[2], paper, ('#D3E0E8', '#C3D4DE', '#D9E4EB'), 2.5, D[3]), over=crystal(C[0], C[1], C[2], steel, (ice2, '#C4D7E2', '#A9C3D2'), 2.5, C[3]),
                 texts=[title('SANS', 88 if wide else 68 if sq else 88, ink, X, h - (106 if wide else 112 if sq else 142), w - (460 if wide else 360), 'end', tracking=.01),
                        date('NUMBERS', 'SANS', 27, steel, X, h - (42 if wide else 52 if sq else 78), 500, 'end', tracking=.14)])

# ------------------------------------------------------------------ sternennacht
def spark(x, y, r, c, c2=None, fat=.07, deg=0, side=.62):
    """Slim four-pointed star with hollow sides; c2 colors one half of every ray."""
    T = [(0, -r), (r * side, 0), (0, r), (-r * side, 0)]; q = r * fat; K = [(q, -q), (q, q), (-q, q), (-q, -q)]; o = ['', '']
    f = lambda p: f'{x + p[0]:.1f},{y + p[1]:.1f}'; mid = lambda a, b: ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2)
    for i in range(4):
        A, B, C = T[i], T[(i + 1) % 4], K[i]; u, v = mid(A, C), mid(C, B); m = mid(u, v)
        o[0] += f'M{f((0, 0))}L{f(A)}Q{f(u)} {f(m)}Z'; o[1] += f'M{f((0, 0))}L{f(m)}Q{f(v)} {f(B)}Z'
    b = (path(o[0], c, f'stroke="{c}" stroke-width=".8"') + path(o[1], c2, f'stroke="{c2}" stroke-width=".8"')) if c2 else path(f'M{f(T[0])}' + ''.join(f'Q{f(K[i])} {f(T[(i + 1) % 4])}' for i in range(4)) + 'Z', c)
    return rot(b, deg, x, y) if deg else b

@frame('sternennacht', 'Starry night', 'Sternennacht', ['CHRISTMAS', 'NEW_YEAR', 'WEDDING', 'PARTY'])
def sternennacht(w, h):
    wide, sq = w > h, w == h; night, cream, gold, pale, deep = '#121A3C', '#FFF3E4', '#E2B866', '#F6E3B4', '#1C2753'
    if wide: x, y, a, b, ry = 66, 62, w - 132, 912, 300
    elif sq: x, y, a, b, ry = 56, 58, w - 112, 904, 270
    else: x, y, a, b, ry = 62, 70, w - 124, 1450, 538
    rx = a / 2; cx = w / 2; cy = y + ry
    hole = f'M{x},{y + b}V{cy}A{rx},{ry} 0 0 1 {x + a},{cy}V{y + b}Z'
    o = ''; tilt = -42 if wide else -45; e = math.radians(tilt)                # the star stands on the vault, its trail follows it
    n = 60
    for off, end, sw in ((12, 205, 7), (24, 182, 5), (35, 222, 3.5), (45, 160, 2.5)):
        P = [(cx + (rx + off) * math.cos(v), cy + (ry + off) * math.sin(v)) for v in [e - i / n * math.radians(end + tilt) for i in range(n + 1)]]
        inner = [(cx + (rx + off + sw * (1 - i / n)) * math.cos(v), cy + (ry + off + sw * (1 - i / n)) * math.sin(v)) for i, v in enumerate([e - i / n * math.radians(end + tilt) for i in range(n + 1)])]
        o += path(poly(P + inner[::-1]), gold)
    sx, sy = cx + (rx + 24) * math.cos(e), cy + (ry + 24) * math.sin(e); R = 250 if wide else 200 if sq else 240
    star = spark(sx, sy, R * .56, '#C99A48', None, -.05, 57, .9) + spark(sx, sy, R, pale, gold, -.045, 12)
    small = {'wide': ((60, 70, 40), (168, 128, 14), (250, 44, 20), (40, 208, 12), (w - 46, 300, 22), (w - 58, 52, 14), (90, h - 110, 30), (196, h - 48, 11), (w - 110, h - 66, 17)),
             'sq': ((50, 60, 34), (142, 108, 12), (208, 36, 15), (32, 178, 10), (w - 34, 270, 17), (w - 40, 36, 12), (64, h - 84, 24), (w - 74, h - 50, 14)),
             'tall': ((72, 84, 46), (196, 150, 16), (300, 50, 22), (46, 250, 14), (112, 330, 9), (w - 44, 420, 22), (w - 54, 60, 16), (78, h - 62, 28), (190, h - 34, 10), (w - 96, h - 58, 17))}['wide' if wide else 'sq' if sq else 'tall']
    for i, (px, py, r) in enumerate(small): o += spark(px, py, r * 1.15, pale if i % 3 else gold, None, .10)
    return Frame(window=(x, y, a, b), paper=night, hole=hole, under=o, over=star,
                 texts=[title('SERIF', 116 if wide else 100 if sq else 128, cream, w / 2, h - (112 if wide else 114 if sq else 138), w - (420 if wide else 260)),
                        date('CAPITALS', 'SANS', 26, gold, w / 2, h - (42 if wide else 48 if sq else 70), 600, tracking=.26)])
