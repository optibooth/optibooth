"""Birthday: eight frames. The short side is always 1200, so plain pixels work in all three formats."""
from kit import *

# ------------------------------------------------------------------ helpers
def n1(v): return f'{v:.1f}'.rstrip('0').rstrip('.')
def smooth(pts, closed=True, k=1 / 6):
    """Bezier path through the points (Catmull-Rom)."""
    n = len(pts); g = (lambda i: pts[i % n]) if closed else (lambda i: pts[min(max(i, 0), n - 1)])
    d = f'M{n1(pts[0][0])},{n1(pts[0][1])}'
    for i in range(n if closed else n - 1):
        a, b, c, e = g(i - 1), g(i), g(i + 1), g(i + 2)
        d += f'C{n1(b[0] + (c[0] - a[0]) * k)},{n1(b[1] + (c[1] - a[1]) * k)} {n1(c[0] - (e[0] - b[0]) * k)},{n1(c[1] - (e[1] - b[1]) * k)} {n1(c[0])},{n1(c[1])}'
    return d + ('Z' if closed else '')
def sample(pts, m=26):
    o = []
    for i in range(len(pts) - 1):
        a, b, c, e = pts[max(i - 1, 0)], pts[i], pts[i + 1], pts[min(i + 2, len(pts) - 1)]
        for j in range(m):
            t = j / m; o.append(tuple(.5 * (2 * b[q] + (c[q] - a[q]) * t + (2 * a[q] - 5 * b[q] + 4 * c[q] - e[q]) * t * t + (3 * b[q] - a[q] - 3 * c[q] + e[q]) * t ** 3) for q in (0, 1)))
    return o + [pts[-1]]
def poly(ps): return 'M' + 'L'.join(f'{n1(x)},{n1(y)}' for x, y in ps) + 'Z'
def clip(id, d, body): return f'<clipPath id="{id}"><path d="{d}"/></clipPath><g clip-path="url(#{id})">{body}</g>'
def circ_d(x, y, r): return f'M{n1(x - r)},{n1(y)}a{n1(r)},{n1(r)} 0 1 1 {n1(2 * r)},0a{n1(r)},{n1(r)} 0 1 1 {n1(-2 * r)},0Z'
def pol(x, y, deg, d): a = math.radians(deg); return x + math.cos(a) * d, y + math.sin(a) * d
def turn(ps, deg, cx, cy):
    c, s = math.cos(math.radians(deg)), math.sin(math.radians(deg)); return [(cx + (x - cx) * c - (y - cy) * s, cy + (x - cx) * s + (y - cy) * c) for x, y in ps]
def balloon_d(x, y, r, deg=0):
    """Balloon outline: full on top, tapering towards the knot."""
    P = turn([(x, y - 1.16 * r), (x + .72 * r, y - .88 * r), (x + r, y - .16 * r), (x + .74 * r, y + .60 * r), (x + .17 * r, y + 1.17 * r), (x - .17 * r, y + 1.17 * r), (x - .74 * r, y + .60 * r), (x - r, y - .16 * r), (x - .72 * r, y - .88 * r)], deg, x, y)
    return smooth(P, True, .175)
def knot_d(x, y, r, deg, k=.085):
    P = turn([(x - k * .45 * r, y + 1.16 * r), (x + k * .45 * r, y + 1.16 * r), (x + k * 1.25 * r, y + (1.18 + 1.7 * k) * r), (x, y + (1.18 + 1.35 * k) * r), (x - k * 1.25 * r, y + (1.18 + 1.7 * k) * r)], deg, x, y); return poly(P)
def fmt(w, h): return 'wide' if w > h else 'tall' if h > w else 'square'

# ------------------------------------------------------------------ 1 geburtstag
def burst(x, y, k, long_, colors, seed):
    """Paper strips fly out of the corner: long along the picture's edges, short towards the faces."""
    r = random.Random(seed); o = ''; a = 84; i = 0
    while a < 182:
        sp = r.choice((3.6, 5, 6.5, 8.5)); m = a + sp / 2; q = abs(m - 134) / 46; r0 = k * r.choice((186, 200, 236)); r1 = k * (330 + r.choice((-14, 14, 50, 84))) + (long_[0] if m < 134 else long_[1]) * q ** 2.4 * r.uniform(.7, 1.05)
        c = colors[i % len(colors)]; A, B, C, D = pol(x, y, a + sp * .22, r0), pol(x, y, a + sp * .78, r0), pol(x, y, a + sp, r1), pol(x, y, a, r1 * r.uniform(.95, 1.0)); o += path(poly([A, B, C, D]), c)
        if r.random() < .45 and m < 158: o += circle(*pol(x, y, m + r.uniform(-2, 2), r1 + k * r.uniform(34, 60)), k * r.uniform(8, 17), colors[(i + 2) % len(colors)])
        a += sp + r.uniform(1.8, 3); i += 1
    return o

@frame('geburtstag', 'Birthday paper', 'Geburtstag', ['BIRTHDAY', 'PARTY'])
def geburtstag(w, h):
    bg, ink, ink2, co, ye, pi, cr = COLORS['PETROL']; f = fmt(w, h); wide = f == 'wide'
    top = h - {'wide': 212, 'tall': 300, 'square': 212}[f]; R = 3400 if wide else 1900; ax = w * .57
    A = circ_d(ax, top + R, R); B = circ_d(-30 if wide else -60, h + 250, 500 if f != 'tall' else 555); C = circ_d(w * .24, h + 330, 545 if f != 'tall' else 660); D = circ_d(w + 40, h + 60, 250 if f != 'tall' else 330)
    o = path(D, pi) + path(C, ye) + path(B, co) + clip('g1', C, path(B, '#E85F43')) + path(A, bg) + clip('g2', A, path(B, '#2A6A70') + path(D, '#2A6A70'))
    k = {'wide': 1, 'tall': 1.02, 'square': .8}[f]; x, y = w + 34 * k, -34 * k
    o += burst(x, y, k, {'wide': (300, 330), 'tall': (520, 260), 'square': (260, 200)}[f], [co, ye, cr, pi, co, ye, pi], 5) + path(circ_d(x, y, 160 * k), co) + path(circ_d(x, y, 104 * k), ye)
    for a, b, q, c in ((14, 26, 58, co), (120, 60, 17, ye), (38, 158, 24, pi), (212, 14, 26, cr), (92, 250, 10, co)): o += circle(a * k, b * k, q * k, c)
    z = {'wide': 122, 'tall': 138, 'square': 112}[f]; cx = w * (.57 if wide else .525); ty = h - {'wide': 94, 'tall': 138, 'square': 92}[f]
    return Frame(over=o, texts=[title('DISPLAY', z, ink, cx, ty, w * (.62 if wide else .80)), date('CAPITALS', 'SANS', z * .24, ink2, cx, ty + z * .55, w * .6, tracking=.2)])

# ------------------------------------------------------------------ 2 ballons
@frame('ballons', 'Giant balloons', 'Riesenballons', ['BIRTHDAY', 'PARTY', 'WEDDING'])
def ballons(w, h):
    f = fmt(w, h); paper, au, ro, ap = '#F5EBE2', '#4B2440', '#D9584F', '#F0A06F'
    m = 64; foot = {'wide': 236, 'tall': 320, 'square': 236}[f]; win = (m, m, w - 2 * m, h - m - foot)
    big, mid, up = {'wide': ((w - 110, h - 60, 345, 14), (w - 500, h + 190, 290, -12), (74, 96, 215, -14)), 'tall': ((w - 90, h - 180, 370, 14), (w - 420, h + 170, 270, -14), (84, 140, 235, -14)), 'square': ((w - 50, h - 60, 280, 14), (w - 360, h + 180, 240, -12), (54, 72, 165, -14))}[f]
    X, Y, r, d = up; k = turn([(X, Y + 1.28 * r)], d, X, Y)[0]
    o = path(balloon_d(*mid), ap, 'fill-opacity=".92"') + path(balloon_d(*big), ro, 'fill-opacity=".86"')
    o += path(knot_d(*up), au) + path(f'M{n1(k[0])},{n1(k[1])}c-26,50 22,96 0,160S{n1(k[0] - 40)},{n1(k[1] + 270)} {n1(k[0] + 14)},{n1(k[1] + 350)}', 'none', f'stroke="{ap}" stroke-width="5" stroke-linecap="round"') + path(balloon_d(*up), au, 'fill-opacity=".88"')
    z = {'wide': 122, 'tall': 128, 'square': 100}[f]; ty = h - {'wide': 114, 'tall': 186, 'square': 114}[f]
    return Frame(window=win, paper=paper, over=o, texts=[title('DISPLAY', z, au, m, ty, {'wide': 960, 'tall': 640, 'square': 600}[f], 'start'), date('WORDS', 'SANS', 32, ro, m + 4, ty + 72, 500, 'start', tracking=.06)])

# ------------------------------------------------------------------ 3 kerzen
def candle(i, x, base, wd, ht, c, c2, kind, fl=1.0):
    y = base - ht; d = rrect_d(x - wd / 2, y, wd, ht + 10, min(6, wd * .2)); b = path(d, c); s = ''
    if kind == 'spiral':
        t = y - wd
        while t < base + wd: s += poly([(x - wd, t + wd * .9), (x + wd, t - wd * .9), (x + wd, t - wd * .9 + wd * .62), (x - wd, t + wd * .9 + wd * .62)]); t += wd * 1.5
    elif kind == 'ring':
        t = y + wd * .8
        while t < base: s += rect_d(x - wd, t, 2 * wd, wd * .34); t += wd * .95
    elif kind == 'long': s = rect_d(x - wd * .5, y, wd * .36, ht + 10)
    elif kind == 'half': s = rect_d(x - wd, y + ht * .45, 2 * wd, ht)
    if s: b += clip(f'k{i}', d, path(s, c2))
    F = wd * .62 * fl + 5; fy = y - 12
    flame = lambda q, col: path(f'M{n1(x)},{n1(fy - q * 3.3)}C{n1(x + q * .35)},{n1(fy - q * 2.3)} {n1(x + q)},{n1(fy - q * 1.6)} {n1(x + q)},{n1(fy - q * .9)}A{n1(q)},{n1(q * .95)} 0 0 1 {n1(x - q)},{n1(fy - q * .9)}C{n1(x - q)},{n1(fy - q * 1.6)} {n1(x - q * .35)},{n1(fy - q * 2.3)} {n1(x)},{n1(fy - q * 3.3)}Z', col)
    return path(f'M{n1(x)},{n1(y + 2)}V{n1(fy - 6)}', 'none', 'stroke="#5B2333" stroke-width="4"') + flame(F, '#F6A53C') + flame(F * .5, '#FFF0C4') + b

@frame('kerzen', 'Cake candles', 'Kerzen', ['BIRTHDAY'])
def kerzen(w, h):
    f = fmt(w, h); wine, rose, cream, red, mus, teal = '#5B2333', '#F4C3C4', '#FFF4E4', '#D8463F', '#EFB14A', '#2F6F73'
    top = h - {'wide': 190, 'tall': 270, 'square': 190}[f]; r = random.Random({'wide': 11, 'tall': 5, 'square': 8}[f]); o = ''; i = 0; x = 18; hi = {'wide': 400, 'tall': 560, 'square': 380}[f]
    pal = [(red, cream), (cream, red), (teal, cream), (mus, wine), (cream, teal), (wine, rose), (rose, wine), (cream, mus)]; kinds = ['spiral', 'ring', 'none', 'long', 'half', 'spiral']; lp = lk = None
    front = ''
    while x < w + 10:
        q = abs(x / w - .5) * 2; env = 16 + hi * max(0, (q - .30) / .70) ** 1.5; wd = r.choice((18, 22, 26, 32, 40)) * (.8 + .25 * q)
        ht = env * r.uniform(.45, 1.05) + 14; p = r.choice([c for c in pal if c != lp]); k = r.choice([c for c in kinds if c != lk]); lp, lk = p, k
        deep = False
        c = candle(i, x, top + (r.uniform(24, 60) if deep else 0), wd, ht + (30 if deep else 0), *p, k, .62 + .4 * q)
        if deep: front += c
        else: o += c
        i += 1; x += wd * .5 + r.choice((20, 26, 34, 58, 84)) * (1.35 - .45 * q) + 14
    o += rect(0, top, w, h - top, rose) + rect(0, top, w, 16, cream) + front
    z = {'wide': 104, 'tall': 116, 'square': 92}[f]; ty = h - {'wide': 82, 'tall': 124, 'square': 82}[f]
    return Frame(over=o, texts=[title('SANS', z, wine, w / 2, ty, w * .70), date('CAPITALS', 'SANS', 26, red, w / 2, ty + z * .24 + 32, w * .6, tracking=.22)])

# ------------------------------------------------------------------ 4 zuckerguss
def drips(w, base, reach, seed, wide=(44, 150), gap=(30, 130)):
    """Lower edge of an icing: uneven rounded drips, long at the sides, short over the heads."""
    r = random.Random(seed); x = -r.uniform(10, 50); d = f'M-60,-40V{n1(base)}H{n1(x)}'; ends = []; up = base
    while x < w + 40:
        a = r.uniform(*wide); q = min(1, abs((x + a / 2) / w - .5) * 2); L = 2 + a * .42 + r.choice((0, 6, 14, 30)) + reach * q ** 2.6 * r.choice((.25, .55, .8, 1.1)); e = a * r.uniform(.50, .56); y = max(base + L - e * .75 * max(0, 1 - q * q * 1.3), base + 20 + e * .3); g = r.uniform(*gap); nb = base + r.uniform(-14, 14)
        s = (y - e * .1 - base) * .5
        d += f'C{n1(x + 4)},{n1(up + s)} {n1(x + a / 2 - e)},{n1(y - s * .9)} {n1(x + a / 2 - e)},{n1(y - e * .1)}A{n1(e)},{n1(e)} 0 0 0 {n1(x + a / 2 + e)},{n1(y - e * .1)}C{n1(x + a / 2 + e)},{n1(y - s * .9)} {n1(x + a - 4)},{n1(nb + s * .8)} {n1(x + a)},{n1(nb)}'
        d += f'C{n1(x + a + g * .1)},{n1(nb - g * .34)} {n1(x + a + g * .9)},{n1(nb - g * .34)} {n1(x + a + g)},{n1(nb)}'
        ends.append((x + a / 2, y, a)); x += a + g; up = nb
    return d + f'H{w + 80}V-40Z', ends

@frame('zuckerguss', 'Icing', 'Zuckerguss', ['BIRTHDAY', 'PARTY'])
def zuckerguss(w, h):
    f = fmt(w, h); pink, deep, cream, choc = '#F08FA4', '#C9506F', '#FFF6E6', '#5A2A2E'
    base = {'wide': 214, 'tall': 280, 'square': 200}[f]; reach = {'wide': 210, 'tall': 330, 'square': 190}[f]
    A, _ = drips(w, base + 8, reach * .8, 4, (60, 130), (90, 230)); B, _ = drips(w, base - 26, reach * .9, {'wide': 17, 'tall': 23, 'square': 9}[f])
    o = shadow(A, 16, 8, .26) + path(A, choc) + shadow(B, 9, 5, .22) + path(B, pink)
    r = random.Random(6); P = []; cols = [cream, '#F6C453', '#4FA3A0', deep, cream]
    for _ in range(4000):
        if len(P) >= {'wide': 15, 'tall': 11, 'square': 11}[f]: break
        x, y = r.uniform(0, w), r.uniform(8, base - 40); q = abs(x / w - .5) * 2
        if q < .81 or any(math.dist((x, y), p) < 50 for p in P): continue
        P.append((x, y)); o += rot(rect(x - 17, y - 5.5, 34, 11, cols[len(P) % 5], 'rx="5.5"'), r.uniform(0, 180), x, y)
    z = {'wide': 116, 'tall': 130, 'square': 98}[f]; ty = {'wide': 122, 'tall': 172, 'square': 118}[f]
    return Frame(window=(0, base - 60, w, h - base + 60), paper=pink, over=o, texts=[title('BRUSH', z, cream, w / 2, ty, w * .76)])

# ------------------------------------------------------------------ 5 wabenball
def fan(x, y, r, n, c, c2, hub, turn_=0, inner=.0, tip=.06):
    """Paper rosette: pleats with a light and a dark side, a pointed rim."""
    A = B = ''
    for i in range(n):
        a = turn_ + i * 360 / n; s = 360 / n; p0, p1, p2 = pol(x, y, a, r * (1 - tip)), pol(x, y, a + s / 2, r), pol(x, y, a + s, r * (1 - tip))
        A += poly([(x, y), p0, p1]); B += poly([(x, y), p1, p2])
    return path(circ_d(x, y, r * .9), c2) + path(A, c) + path(B, c2) + circle(x, y, r * .13, hub)
def comb(x, y, r, c, c2, c3, deg=0, n=9, m=8):
    """Honeycomb ball: a stretched diamond lattice on a disc."""
    P = lambda i, j: (x + r * math.cos(math.pi * (j / m - .5)) * math.sin(math.pi * (i / n - .5)), y + r * math.sin(math.pi * (j / m - .5)))
    a = b = ''
    for j in range(0, 2 * m):
        for i in range(-1, 2 * n + 1):
            if (i + j) % 2: continue
            q = lambda u, v: P(min(max(u / 2, 0), n), min(max(v / 2, 0), m)); d = poly([q(i, j), q(i + 1, j + 1), q(i, j + 2), q(i - 1, j + 1)])
            if j % 4 == 0: a += d
            elif j % 4 == 2: b += d
    return rot(circle(x, y, r, c) + path(a, c2) + path(b, c3), deg, x, y)

@frame('wabenball', 'Paper rosettes', 'Papierrosetten', ['BIRTHDAY', 'PARTY', 'WEDDING'])
def wabenball(w, h):
    f = fmt(w, h); paper, ink, ter, ter2, och, och2, bl, bl2, gr, gr2 = '#F7EFE4', '#2F4038', '#C8603F', '#AE4C30', '#E3A948', '#CC9034', '#EFC3B4', '#E3AC9B', '#3F5B4C', '#324A3E'
    m = 60; foot = {'wide': 226, 'tall': 310, 'square': 226}[f]; win = (m, m, w - 2 * m, h - m - foot); H = rrect_d(*win, 120)
    b = m + win[3]; o = ''; S = lambda x, y, r: shadow(circ_d(x, y, r), 13, 7, .24)
    k = {'wide': 1, 'tall': 1.08, 'square': .84}[f]
    def F_(x, y, r, *a, **q): return S(x, y, r * .97) + fan(x, y, r, *a, **q)
    def C_(x, y, r, *a, **q): return S(x, y, r) + comb(x, y, r, *a, **q)
    o += F_(w - 200 * k, -6, 120 * k, 22, bl, bl2, ter, 4) + C_(w - 20 * k, 40 * k, 190 * k, ter, ter2, '#D67A58', 24) + F_(w - 40 * k, 300 * k, 84 * k, 18, och, och2, paper, 3)
    o += F_(330 * k, h - 24, 130 * k, 22, bl, bl2, ter, 2) + F_(30 * k, h - 330 * k, 150 * k, 26, och, och2, gr, 5) + C_(90 * k, h - 70 * k, 220 * k, gr, gr2, '#56765F', -18) + F_(252 * k, h - 190 * k, 62 * k, 16, ter, ter2, paper, 0)
    z = {'wide': 128, 'tall': 134, 'square': 102}[f]; ty = h - {'wide': 108, 'tall': 172, 'square': 112}[f]; e = w - m - 14
    return Frame(window=win, hole=H, paper=paper, over=o, texts=[title('SERIF', z, ink, e, ty, {'wide': 1130, 'tall': 640, 'square': 640}[f], 'end'), date('CAPITALS', 'SANS', 27, ter, e, ty + 68, 500, 'end', tracking=.2)])

# ------------------------------------------------------------------ 6 regenbogen
def cloud_d(x, y, parts):
    return ''.join(circ_d(x + a, y + b, r) for a, b, r in parts)

@frame('regenbogen', 'Rainbow', 'Regenbogen', ['BIRTHDAY', 'PARTY'])
def regenbogen(w, h):
    f = fmt(w, h); sky, ink = '#CBDDDC', '#33505E'; bands = ['#D8674C', '#EBB04E', '#F6E3C0', '#7FA68E', '#4C7890']
    bw = {'wide': 25, 'tall': 26, 'square': 21}[f]; n = len(bands); x0 = n * bw - 56; y0 = n * bw + 4
    x1 = w + 40 if f == 'wide' else w - 14; ry = {'wide': 520, 'tall': 560, 'square': 460}[f]
    def arch(e, close=True):
        a, b, t = x0 - e, x1 + e, y0 - e; c = (a + b) / 2; rx = c - a; R = ry + e; k = .70
        return f'M{n1(a)},{h}V{n1(t + R)}C{n1(a)},{n1(t + R * (1 - k))} {n1(c - rx * k)},{n1(t)} {n1(c)},{n1(t)}S{n1(b)},{n1(t + R * (1 - k))} {n1(b)},{n1(t + R)}V{h}' + ('Z' if close else '')
    win = (x0 - 3, y0 - 3, min(x1, w) - x0 + 6, h - y0 + 3); u = circle(26, 20, 120, '#F3CF7C')
    for i in range(n, 0, -1): u += shadow(arch(i * bw), 5, 3, .18) * (i == n) + path(arch(i * bw), bands[n - i])
    cy = h - {'wide': 44, 'tall': 116, 'square': 54}[f]; W = w / 1200
    back = cloud_d(0, cy, [(10 * W, -90, 140), (180 * W, -46, 116), (w - 40, -130, 176), (w - 230 * W, -60, 124), (w * .5, 60, 180)]) + rect_d(0, cy - 20, w, 300)
    front = cloud_d(0, cy, [(-20, -20, 190), (210, 10, 150), (420, 10, 165), (660, 20, 200), (900, 30, 200), (1130, 20, 184), (1340, 20, 165), (1560, 0, 170), (1790, -20, 200)] if f == 'wide' else [(-20, -30, 170), (150 * W, 20, 120), (330 * W, 30, 170), (560 * W, 60, 220), (800 * W, 40, 180), (960 * W, 40, 120), (1150 * W, -6, 170)]) + rect_d(0, cy - (105 if f == 'wide' else 60), w, 400)
    o = path(arch(0), 'none', f'stroke="{bands[-1]}" stroke-width="5"') + path(back, '#B9D0D6') + shadow(front, 14, -4, .18) + path(front, '#FFFBF2')
    k = {'wide': 1, 'tall': 1, 'square': .8}[f]
    c = cloud_d(w - 100 * k, 120 * k, [(-120 * k, 26 * k, 44 * k), (-50 * k, 0, 72 * k), (50 * k, -14 * k, 88 * k), (120 * k, 20 * k, 60 * k)]) + rect_d(w - 220 * k, 120 * k, 300 * k, 70 * k)
    o += shadow(c, 12, 7, .22) + path(c, '#FFFBF2')
    z = {'wide': 120, 'tall': 146, 'square': 108}[f]; ty = h - {'wide': 82, 'tall': 114, 'square': 80}[f]
    return Frame(window=win, hole=arch(0), paper=sky, under=u, over=o, texts=[title('HAND', z, ink, w / 2, ty, w * (.64 if f == 'wide' else .78)), date('NUMBERS', 'SANS', 25, bands[0], w / 2, ty + (66 if f == 'tall' else 54), 500, tracking=.12)])

# ------------------------------------------------------------------ 7 goldballon
@frame('goldballon', 'Golden balloon', 'Goldballon', ['BIRTHDAY', 'NEW_YEAR', 'WEDDING', 'PARTY'])
def goldballon(w, h):
    f = fmt(w, h); paper, gold, dg, cream = '#0E1F1A', '#DDB56B', '#9A7638', '#F6EBD2'
    m = 58; foot = {'wide': 230, 'tall': 316, 'square': 230}[f]; win = (m, m, w - 2 * m, h - m - foot); b = m + win[3]; o = ''; r = random.Random(31); P = []
    B1, B2 = {'wide': ((w - 120, 330, 150, 9), (w - 318, 170, 80, -8)), 'tall': ((w - 130, 440, 160, 9), (w - 60, 170, 92, -8)), 'square': ((w - 84, 300, 112, 9), (w - 40, 110, 66, -8))}[f]
    x0, y0, W, H_ = win; q = 84; notch = lambda e, q=q: f'M{x0 + q + e},{y0 + e}H{x0 + W - q - e}a{q},{q} 0 0 0 {q},{q}V{b - q - e}a{q},{q} 0 0 0 {-q},{q}H{x0 + q + e}a{q},{q} 0 0 0 {-q},{-q}V{y0 + q + e}a{q},{q} 0 0 0 {q},{-q}Z'
    o += path(notch(-13), 'none', f'stroke="{gold}" stroke-width="3"')
    half = {'wide': 480, 'tall': 400, 'square': 390}[f]
    for _ in range(9000):
        x, y = r.uniform(-10, w + 10), h - (r.random() ** 1.5) * h * .54; t = (h - y) / (h * .54); s = abs(x - w / 2) / (w / 2); lim = .80 if x > w / 2 else .86
        if r.random() > (max(0, (s - .56) / .44) ** 1.5 * (1 - t) ** 1.3 * (1 if x > w / 2 else .75)): continue
        R = r.choice((4, 5, 7, 9, 13, 20, 26)) * (1.15 - .6 * t)
        if (y < b + R and s < lim) or (abs(x - w / 2) < half + R + 12) or any(math.dist((x, y), p[:2]) < R + p[2] + 9 for p in P): continue
        P.append((x, y, R)); o += circle(x, y, R, r.choice((gold, gold, cream, dg)))
        if len(P) > 150: break
    J = (w - 66, h * .70)
    for x, y, q, d in (B2, B1):
        k = turn([(x, y + 1.32 * q)], d, x, y)[0]; dy = J[1] - k[1]
        o += path(f'M{n1(k[0])},{n1(k[1])}C{n1(k[0] - 46)},{n1(k[1] + dy * .36)} {n1(J[0] + 60)},{n1(k[1] + dy * .6)} {J[0]},{n1(J[1])}S{n1(J[0] + 30)},{h - 120} {J[0] - 30},{h + 20}', 'none', f'stroke="{gold}" stroke-width="3"')
        o += path(balloon_d(x, y, q, d), gold, f'fill-opacity=".14" stroke="{gold}" stroke-width="5"') + path(knot_d(x, y, q, d), gold)
    z = {'wide': 126, 'tall': 138, 'square': 106}[f]; ty = h - {'wide': 100, 'tall': 168, 'square': 102}[f]
    return Frame(window=win, hole=notch(0), paper=paper, over=o, texts=[title('SCRIPT', z, cream, w / 2, ty, 2 * half - 30), date('CAPITALS', 'SANS', 26, gold, w / 2, ty + 74, 600, tracking=.24)])

# ------------------------------------------------------------------ 8 scherenschnitt
def alga(x, y, deg, length, seed, fat=1.0, n=4):
    """Cut-out seaweed: a spine with rounded, uneven fingers. One path."""
    r = random.Random(seed); d = ''
    def finger(px, py, a, l, w0, w1, bend):
        """Narrow at the root, full near the round tip."""
        c = [(px, py, a)]
        for i in range(10): g = a + bend * (i + .5) / 10; px, py = pol(px, py, g, l / 10); c.append((px, py, a + bend * (i + 1) / 10))
        L, R = [], []
        for i, q in ((0, w0), (4, w0 + (w1 - w0) * .55), (8, w1)): X, Y, g = c[i]; L.append(pol(X, Y, g + 90, q / 2)); R.append(pol(X, Y, g - 90, q / 2))
        X, Y, g = c[-1]; e = [pol(X, Y, g + t, w1 * .46) for t in (58, 0, -58)]
        return re.sub(r'\.\d+', '', smooth(L + e + R[::-1])), c
    W = length * .12 * fat; s, c = finger(x, y, deg, length, W * .8, W * 1.2, r.uniform(-24, 24)); d += s
    for i in range(n):
        for sd in (-1, 1):
            t = 10 * (.10 + .80 * (i + (.12 if sd > 0 else -.12) + .12) / n); k = int(t); q, g = c[k], c[k + 1]; px, py = q[0] + (g[0] - q[0]) * (t - k), q[1] + (g[1] - q[1]) * (t - k)
            d += finger(px, py, q[2] + sd * r.uniform(54, 64), length * (.47 - .05 * i) * r.uniform(.84, 1.12), W * .62, W * 1.24, -sd * r.uniform(16, 40))[0]
    return d

@frame('scherenschnitt', 'Paper cut-outs', 'Scherenschnitt', ['BIRTHDAY', 'PARTY', 'WEDDING'])
def scherenschnitt(w, h):
    f = fmt(w, h); cream, blue, red, yel, grn, pink, ink = '#FBF3E2', '#2747A6', '#E2472F', '#F5B52E', '#1F8A5F', '#F29DB4', '#1E2A55'
    foot = {'wide': 226, 'tall': 310, 'square': 226}[f]; b = h - foot; win = (76, 70, w - 152, b - 70)
    H = poly([(84, 78), (w * .55, 70), (w - 88, 84), (w - 76, b * .6), (w - 86, b - 8), (w * .42, b), (76, b - 12), (86, b * .45)])
    u = path(poly([(0, 0), (w * .38, 0), (w * .372, 120), (120, 126), (112, h * .44), (0, h * .43)]), pink) + path(poly([(w * .38, 0), (w * .74, 0), (w * .735, 130), (w * .372, 130)]), yel)
    u += path(poly([(w * .74, 0), (w, 0), (w, h * .5), (w - 140, h * .51), (w - 130, 130), (w * .735, 130)]), blue) + path(poly([(0, h * .43), (130, h * .44), (124, b + 20), (0, b + 26)]), grn)
    u += path(poly([(w, h * .5), (w, h), (w * .80, h), (w * .81, b - 30), (w - 140, b - 40), (w - 130, h * .51)]), red)
    k = {'wide': 1, 'tall': 1.1, 'square': .8}[f]
    L = [(alga(-20, -30 * k, 44, 330 * k, 3, 1), red), (alga(w + 40, 330 * k, -118, 330 * k, 8, 1), cream), (alga(w + 10, h + 40, -118, 460 * k, 12, 1), yel), (alga(-50, b + 60, -62, 320 * k, 5, 1), blue)]
    o = ''.join(shadow(d, 7, 5, .22, steps=3) + path(d, c) for d, c in L)
    z = {'wide': 112, 'tall': 120, 'square': 94}[f]; ty = h - {'wide': 108, 'tall': 176, 'square': 108}[f]
    return Frame(window=win, hole=H, paper=cream, under=u, over=o, texts=[title('DISPLAY', z, ink, 84, ty, {'wide': 1240, 'tall': 720, 'square': 740}[f], 'start'), date('NUMBERS', 'SANS', 30, red, 88, ty + 70, 500, 'start', tracking=.08)])
