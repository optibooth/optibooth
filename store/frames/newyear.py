"""New Year's Eve: eight frames, each carried by one idea. The short side is always 1200."""
from kit import *
MAIN = 'NEW_YEAR'; pi = math.pi
def pol(x, y, a, r): return x + math.cos(a) * r, y + math.sin(a) * r
def poly(ps): return 'M' + 'L'.join(f'{x:.0f},{y:.0f}' for x, y in ps) + 'Z'
def fade(id, color, stops, y, w, h):
    return f'<linearGradient id="{id}" x1="0" y1="0" x2="0" y2="1">' + ''.join(f'<stop offset="{o}" stop-color="{color}" stop-opacity="{a}"/>' for o, a in stops) + '</linearGradient>' + rect(0, y, w, h, f'url(#{id})')

# ------------------------------------------------------------------ silvester: big gold year, confetti from above
@frame('silvester', 'Midnight gold', 'Mitternachtsgold', [MAIN])
def silvester(w, h):
    bg, ink, _, go, pa, *_ = COLORS['NIGHT']; dark = '#C2934A'; wide, tall = w > h, h > w; rnd = random.Random(27)
    z = 252 if wide else 300 if tall else 236; by = h - (112 if wide else 160 if tall else 108); g0 = h * (.68 if tall else .62)
    o = fade('nt', bg, ((0, .6), (1, 0)), 0, w, h * .24) + fade('ng', bg, ((0, 0), (.45, .66), (.72, .96), (1, 1)), g0, w, h - g0)
    placed = []
    def piece(x, y, r, c, t, d):
        if t < .25: return circle(x, y, r * .6, c)
        b = rect(round(x - r, 1), round(y - r * .36, 1), round(2 * r, 1), round(r * .72, 1), c) if t < .75 else path(poly([(x, y - r * 1.2), (x + r * .7, y), (x, y + r * 1.2), (x - r * .7, y)]), c)
        return rot(b, round(d), round(x), round(y))
    big = [(.985, .10, 40, go, .5, 62), (.80, .012, 44, dark, .5, 24), (.035, .055, 36, pa, .5, 128), (.20, -.002, 38, go, .9, 30), (.90, .20, 24, pa, .9, 20), (.62, .006, 26, go, .5, 160), (.012, .27, 26, dark, .5, 80), (.93, .035, 20, go, .1, 0)]
    for fx, fy, r, c, t, d in big: placed.append((fx * w, fy * h, r)); o += piece(fx * w, fy * h, r, c, t, d)
    for _ in range(2600):
        x, y = rnd.uniform(-10, w + 10), rnd.uniform(-10, h * .5); side = (x / w - .5) * 2
        reach = h * (.06 + (.42 if side > 0 else .28) * abs(side) ** 2)
        if y > reach or rnd.random() < (max(0, y) / reach) ** .6: continue
        r = rnd.choice((6, 8, 11, 15, 20)) * (1.25 - .75 * max(0, y) / reach)
        if any(math.hypot(x - p, y - v) < 2.6 * (r + s) for p, v, s in placed): continue
        placed.append((x, y, r)); o += piece(x, y, r, rnd.choice((go, go, pa, dark)), rnd.random(), rnd.uniform(0, 180))
    s = z * .163
    return Frame(over=o, texts=[year('DISPLAY', z, go, w / 2, by, w * .7, tracking=.03), greeting('SANS', s, ink, w / 2, by + s * 1.75, w - 180, tracking=.32, caps=True)])

# ------------------------------------------------------------------ artdeco: stepped opening, a gold fan in the upper corners
def stepped(x, y, w, h, a, n, b, m):
    """Closed outline: upper corners with n steps of size a, lower corners with m steps of size b."""
    left = [(x, y + n * a)]; low = [(x, y + h - m * b)]
    for i in range(n): left += [(x + (i + 1) * a, y + (n - i) * a), (x + (i + 1) * a, y + (n - 1 - i) * a)]
    for i in range(m): low += [(x + (i + 1) * b, y + h - (m - i) * b), (x + (i + 1) * b, y + h - (m - 1 - i) * b)]
    mir = lambda ps: [(2 * x + w - q, r) for q, r in ps]
    return poly(left + mir(left)[::-1] + mir(low) + low[::-1])

def fan(cx, cy, R, a0, a1, n, tones, bg):
    """Scalloped blades in three tiers, each tier half a blade off, like a peacock's tail."""
    o = ''
    for k, (r, m) in enumerate(((R, n), (R * .70, n), (R * .42, n))):
        st = (a1 - a0) / m; off = 0 if k % 2 == 0 else st / 2
        for i in range(m + k % 2):
            a = a0 + st * (i + .5) - off
            def petal(r, s):
                q = r * math.sin(s); base = r * math.cos(s); l, t = pol(cx, cy, a - s, r), pol(cx, cy, a + s, r)
                return f'M{cx},{cy}L{l[0]:.1f},{l[1]:.1f}A{q:.1f},{q:.1f} 0 0 1 {t[0]:.1f},{t[1]:.1f}Z'
            s = st / 2
            o += path(petal(r, s), tones[k], f'stroke="{bg}" stroke-width="5"') + path(petal(r * .93, s * .70), bg) + path(petal(r * .875, s * .52), tones[(k + 1) % 3])
    return o

@frame('artdeco', 'Art deco', 'Art déco', [MAIN, 'WEDDING', 'PARTY', 'BIRTHDAY'])
def artdeco(w, h):
    bg, go, lt, dk = '#16161A', '#D9B26A', '#F0D9A4', '#A67C3D'; wide, tall = w > h, h > w
    m = 58; foot = 238 if wide else 290 if tall else 226; a = 92 if wide else 92 if tall else 78; b = 26
    x, y, iw, ih = m, m, w - 2 * m, h - m - foot
    line = lambda d, sw, c: path(stepped(x - d, y - d, iw + 2 * d, ih + 2 * d, a, 3, b, 3), 'none', f'stroke="{c}" stroke-width="{sw}"')
    o = line(10, 7, go) + line(23, 2.5, go) + line(33, 2.5, dk)
    R = a * 3.02
    o += fan(0, 0, R, 0, pi / 2, 5, (go, lt, dk), bg) + fan(w, 0, R, pi / 2, pi, 5, (go, lt, dk), bg)
    bot = y + ih; z = 84 if wide else 84 if tall else 72; ty = bot + (132 if wide else 150 if tall else 124)
    # stepped pyramid lines run from both sides towards the date
    for i in range(4):
        L = (w - 520) / 2 - i * 62; Y = h - 34 - i * 13
        o += rect(0, Y, L, 4 if i else 7, go if i % 2 == 0 else dk) + rect(w - L, Y, L, 4 if i else 7, go if i % 2 == 0 else dk)
    return Frame((x, y, iw, ih), stepped(x, y, iw, ih, a, 3, b, 3), bg, '', o,
                 [title('SANS', z, lt, w / 2, ty, w - (230 if wide else 170), tracking=.2 if wide else .12, caps=True), date('NUMBERS', 'SANS', 30, go, w / 2, h - 34 if not tall else h - 44, 440, tracking=.14)])

# ------------------------------------------------------------------ feuerwerk: three huge bursts of tapered strokes
def burst(cx, cy, R, n, tones, seed, w, h, drop=.06):
    """Long strokes, short strokes between them, dots at the rim. Strokes that point at the people are shorter."""
    r = random.Random(seed); o = {c: '' for c in tones}; mid = math.atan2(h * .5 - cy, w * .5 - cx); dots = ''
    for c, lo, hi, off, fat in ((tones[0], .30, 1.0, 0, 1), (tones[1], .16, .64, .5, .8), (tones[2], 0, .86, .5, .85)):
        for i in range(n):
            a = 2 * pi * (i + off + r.uniform(-.13, .13)) / n; q = R * (1 - .27 * max(0, math.cos(a - mid)) ** 3); r1 = q * hi * r.uniform(.88, 1.05); r0 = q * lo * r.uniform(.85, 1.15); s = R * .0195 * fat
            x0, y0 = pol(cx, cy, a, r0); x1, y1 = pol(cx, cy, a, r1); y1 += R * drop * hi; mx, my = pol(cx, cy, a, (r0 + r1) / 2)
            if not (-40 < x1 < w + 40 and -40 < y1 < h + 40) and not (-20 < x0 < w + 20 and -20 < y0 < h + 20): continue
            if lo == 0: dots += circle(x1, y1, s, c); continue
            t = math.atan2(y1 - my, x1 - mx) + pi / 2; e, f = pol(x1, y1, t, s), pol(x1, y1, t, -s); g, j = pol(mx, my, t, s * .55), pol(mx, my, t, -s * .55)
            o[c] += f'M{x0:.0f},{y0:.0f}Q{g[0]:.1f},{g[1]:.1f} {e[0]:.1f},{e[1]:.1f}A{s:.1f},{s:.1f} 0 0 0 {f[0]:.1f},{f[1]:.1f}Q{j[0]:.1f},{j[1]:.1f} {x0:.0f},{y0:.0f}Z'
    return ''.join(path(d, c) for c, d in o.items() if d) + dots

@frame('feuerwerk', 'Fireworks', 'Feuerwerk', [MAIN, 'PARTY', 'BIRTHDAY', 'WEDDING'])
def feuerwerk(w, h):
    bg = '#2A0F33'; wide, tall = w > h, h > w; g0 = h * (.68 if tall else .60)
    o = fade('ft', bg, ((0, .55), (1, 0)), 0, w, h * .3) + fade('fg', bg, ((0, 0), (.4, .62), (.7, .95), (1, 1)), g0, w, h - g0)
    G, C, B = ('#FFC45C', '#FFE9BE', '#F08A3C'), ('#FF6B5E', '#FFB9A6', '#E23D62'), ('#A9B8FF', '#F3E9FF', '#7C83E8')
    L = [(w - 40, 80, 520, 30, G, 3), (-20, h - 210, 370, 24, C, 5), (250, -50, 330, 22, B, 9)] if wide else \
        [(w - 50, 130, 580, 30, G, 3), (-40, h - 640, 360, 24, C, 5), (170, -30, 330, 22, B, 9)] if tall else \
        [(w - 30, 50, 460, 28, G, 3), (-40, h - 440, 270, 22, C, 5), (170, -60, 280, 20, B, 9)]
    for x, y, R, n, t, s in L: o += burst(x, y, R, n, t, s, w, h)
    z = 150 if wide else 158 if tall else 132; ty = h - (132 if wide else 178 if tall else 122)
    return Frame(over=o, texts=[title('SCRIPT', z, '#FFF3E4', w / 2 + (0 if wide else 14), ty, w - (640 if wide else 160)), date('CAPITALS', 'SANS', 29, G[0], w / 2, ty + (96 if wide else 108 if tall else 88), 600, tracking=.2)])

# ------------------------------------------------------------------ goldregen: foil flakes, dense at the right, thinning diagonally
@frame('goldregen', 'Gold leaf', 'Blattgold', [MAIN, 'WEDDING', 'BIRTHDAY', 'PARTY'])
def goldregen(w, h):
    wide, tall = w > h, h > w; r = random.Random(11); tones = ('#B98F4A', '#D3AC62', '#E6CB8C', '#9A7234', '#C9A052')
    m = 58; foot = 222 if wide else 300 if tall else 226; x, y, iw, ih = m, m, w - 2 * m, h - m - foot; q = 300 if wide else 330 if tall else 250
    hole = f'M{x},{y + q}A{q},{q} 0 0 1 {x + q},{y}H{x + iw}V{y + ih}H{x}Z'
    d = {c: '' for c in tones}; Lx = w * (.40 if wide else .46)
    for _ in range(5200 if wide else 3800):
        px, py = r.uniform(w - Lx * 1.02, w + 14), r.uniform(-14, h + 10); s = ((w - px) + .36 * py * (1200 / h if tall else 1)) / Lx
        if s > 1 or r.random() > .93 * (1 - s) ** 2.15: continue
        z = r.choice((5, 7, 9, 12, 16, 22, 30)) * (1.12 - .72 * s); a = r.uniform(0, pi); k = r.choice((4, 5, 5, 6)); e = r.uniform(.42, .8); ps = []
        for i in range(k):
            t = 2 * pi * (i + r.uniform(-.28, .28)) / k; u, v = math.cos(t) * z * r.uniform(.75, 1.1), math.sin(t) * z * e
            ps.append((px + u * math.cos(a) - v * math.sin(a), py + u * math.sin(a) + v * math.cos(a)))
        d[r.choice(tones)] += 'M' + 'L'.join(f'{i:.0f},{j:.0f}' for i, j in ps) + 'Z'
    z = 124 if wide else 138 if tall else 108; ty = y + ih + (114 if wide else 146 if tall else 110)
    return Frame((x, y, iw, ih), hole, '#F8F3E9', '', ''.join(path(v, c) for c, v in d.items()),
                 [title('SERIF', z, '#3A2C1E', x, ty, w - (420 if wide else 230), anchor='start'), date('CAPITALS', 'SANS', 28, '#94703A', x + 4, ty + (68 if not tall else 80), 560, anchor='start', tracking=.2)])

# ------------------------------------------------------------------ mitternacht: a huge dial printed on the paper, the photo lies on it
@frame('mitternacht', 'Almost midnight', 'Kurz vor zwölf', [MAIN])
def mitternacht(w, h):
    wide, tall = w > h, h > w; bg, iv, ho, mu = '#2B2960', '#FBF1E0', '#FF9D6E', '#7F7CC4'
    wx, wh = (396, 1008) if wide else (232, 1456) if tall else (268, 932)
    cx, cy, R = (212, 640, 596) if wide else (126, 860, 640) if tall else (140, 556, 500)
    o = f'<circle cx="{cx}" cy="{cy}" r="{R}" fill="#35337A"/>' + circle(cx, cy, R, 'none', f'stroke="{iv}" stroke-width="4"') + circle(cx, cy, R + 30, 'none', f'stroke="{mu}" stroke-width="2"')
    p, q = pol(cx, cy, math.radians(-100), R), pol(cx, cy, -pi / 2, R); o += f'<path d="M{cx},{cy}L{p[0]:.1f},{p[1]:.1f}A{R},{R} 0 0 1 {q[0]:.1f},{q[1]:.1f}Z" fill="#6A57B8"/>'
    for i in range(60):
        a = 2 * pi * i / 60 - pi / 2; five = i % 5 == 0; p, q = pol(cx, cy, a, R - 24), pol(cx, cy, a, R - (104 if five else 58))
        o += f'<path d="M{p[0]:.1f},{p[1]:.1f}L{q[0]:.1f},{q[1]:.1f}" stroke="{iv if five else mu}" stroke-width="{11 if five else 4}"/>'
    def hand(deg, l, tail, sw, c):
        a = math.radians(deg - 90); p, q = pol(cx, cy, a, -tail), pol(cx, cy, a, l); return f'<path d="M{p[0]:.1f},{p[1]:.1f}L{q[0]:.1f},{q[1]:.1f}" stroke="{c}" stroke-width="{sw}"/>'
    o += hand(-1, R * .60, 90, 20, iv) + hand(-10, R * .88, 130, 9, ho) + circle(cx, cy, 22, ho) + circle(cx, cy, 8, bg)
    ty = h - (72 if wide else 128 if tall else 100)
    return Frame((wx, 0, w - wx, wh), None, bg, o, '', [title('DISPLAY', 104 if wide else 112 if tall else 84, iv, w - 60, ty, 900 if wide else 1000 if tall else 700, anchor='end'),
                 date('NUMBERS', 'SANS', 28, ho, w - 60, ty + (46 if wide else 66 if tall else 54), 500, anchor='end', tracking=.12)])

# ------------------------------------------------------------------ discokugel: one large mirror ball, its light spots; the title stands in the biggest spot
def ball(cx, cy, R, w, h, tones, gap, step=10, tilt=24, roll=-16, seed=4):
    r = random.Random(seed); ti, ro = math.radians(tilt), math.radians(roll); d = {c: '' for c in tones}; lx = (-.55, .45, .70)
    def P(la, lo):
        X, Y, Z = math.cos(la) * math.sin(lo), math.sin(la), math.cos(la) * math.cos(lo)
        Y, Z = Y * math.cos(ti) - Z * math.sin(ti), Y * math.sin(ti) + Z * math.cos(ti)
        return X * math.cos(ro) - Y * math.sin(ro), X * math.sin(ro) + Y * math.cos(ro), Z
    for i in range(int(180 / step)):
        l0 = math.radians(-90 + i * step); l1 = l0 + math.radians(step); lm = (l0 + l1) / 2; n = max(5, round(360 / step * math.cos(lm)))
        for j in range(n):
            a0 = 2 * pi * (j + (i % 2) * .5) / n; a1 = a0 + 2 * pi / n; g = .045 * math.radians(step); gl = g / max(.2, math.cos(lm))
            X, Y, Z = P(lm, (a0 + a1) / 2)
            if Z < .03: continue
            c = [P(l0 + g, a0 + gl), P(l0 + g, a1 - gl), P(l1 - g, a1 - gl), P(l1 - g, a0 + gl)]; ps = [(cx + R * p[0], cy - R * p[1]) for p in c]
            if all(x < 0 or x > w or y < 0 or y > h for x, y in ps): continue
            v = .50 - .62 * X + .30 * Y + r.uniform(-.30, .30)
            d[tones[min(len(tones) - 1, max(0, int(v * len(tones))))]] += 'M' + 'L'.join(f'{x:.1f},{y:.1f}' for x, y in ps) + 'Z'
    return circle(cx, cy, R, gap) + ''.join(path(v, c) for c, v in d.items() if v)

@frame('discokugel', 'Mirror ball', 'Discokugel', [MAIN, 'PARTY', 'BIRTHDAY'])
def discokugel(w, h):
    wide, tall = w > h, h > w; tones = ('#4B2A86', '#6A43AE', '#8F68CF', '#B796E6', '#DCC8F7', '#FFF6FF')
    cx, cy, R = (w - 50, 20, 410) if wide else (w - 30, 40, 400) if tall else (w - 40, 10, 340)
    o = ''
    ex, ey, rx, ry = (w * .46, h + 70, 960, 278) if wide else (w * .47, h + 60, 760, 420) if tall else (w * .47, h + 70, 720, 285)
    o += f'<ellipse cx="{ex + 60:.0f}" cy="{ey - 16:.0f}" rx="{rx * 1.10:.0f}" ry="{ry * 1.12:.0f}" fill="#F7DDFF" fill-opacity=".34"/><ellipse cx="{ex:.0f}" cy="{ey:.0f}" rx="{rx}" ry="{ry}" fill="#EBD9FB"/>'
    o += ball(cx, cy, R, w, h, tones, '#2E1660')
    z = 126 if wide else 140 if tall else 108; ty = h - (92 if wide else 168 if tall else 92)
    return Frame(over=o, texts=[title('BRUSH', z, '#3F1F7A', ex, ty, 1000 if wide else 900 if tall else 800), date('CAPITALS', 'SANS', 27, '#7A4FBF', ex, ty + (60 if not tall else 78), 560, tracking=.2)])

# ------------------------------------------------------------------ luftschlangen: long paper streamers in two tones
def curve(pts):
    P = [tuple(2 * a - b for a, b in zip(pts[0], pts[1]))] + list(pts) + [tuple(2 * a - b for a, b in zip(pts[-1], pts[-2]))]
    def at(t):
        t = min(max(t, 0), 1) * (len(pts) - 1); i = min(int(t), len(pts) - 2); t -= i; a, b, c, d = P[i:i + 4]
        return tuple(.5 * (2 * b[m] + (c[m] - a[m]) * t + (2 * a[m] - 5 * b[m] + 4 * c[m] - d[m]) * t * t + (3 * b[m] - a[m] - 3 * c[m] + d[m]) * t ** 3) for m in (0, 1))
    return at
def ribbon(pts, loops, amp, v, front, back, phase=0, n=None, squash=.62):
    """A flat band swept along looping coils: v is the constant direction of its width, so it turns over by itself."""
    S = curve(pts); n = n or int(loops * 22); C = []
    for i in range(n + 1):
        t = i / n; x, y = S(t); x2, y2 = S(min(1, t + .01)); x1, y1 = S(max(0, t - .01)); a = math.atan2(y2 - y1, x2 - x1); A = amp * (1.12 - .5 * t)
        th = 2 * pi * loops * t + phase; p, q = A * math.sin(th) * squash, A * math.cos(th); C.append((x + p * math.cos(a) - q * math.sin(a), y + p * math.sin(a) + q * math.cos(a)))
    seg, cur, sg = [], [C[0]], None
    for p, q in zip(C, C[1:]):
        s = (q[0] - p[0]) * v[1] - (q[1] - p[1]) * v[0] > 0
        if sg is not None and s != sg: seg.append((sg, cur)); cur = [p]
        sg = s; cur.append(q)
    seg.append((sg, cur)); f = b = ''
    for s, c in seg:
        d = 'M' + 'L'.join(f'{x:.0f},{y:.0f}' for x, y in c + [(x + v[0], y + v[1]) for x, y in c[::-1]]) + 'Z'
        if s: f += d
        else: b += d
    st = lambda c: f'stroke="{c}" stroke-width="1.5" stroke-linejoin="round"'
    return f'<g transform="translate(7 12)" opacity=".16">{path(b + f, "#3A1410")}</g>' + path(b, back, st(back)) + path(f, front, st(front))

@frame('luftschlangen', 'Streamers', 'Luftschlangen', [MAIN, 'BIRTHDAY', 'PARTY'])
def luftschlangen(w, h):
    wide, tall = w > h, h > w; m = 66; foot = 236 if wide else 310 if tall else 236; x, y, iw, ih = m, m, w - 2 * m, h - m - foot; deg = math.radians(1.3)
    c = [(x, y), (x + iw, y), (x + iw, y + ih), (x, y + ih)]; ox, oy = x + iw / 2, y + ih / 2
    c = [(ox + (p - ox) * math.cos(deg) - (q - oy) * math.sin(deg), oy + (p - ox) * math.sin(deg) + (q - oy) * math.cos(deg)) for p, q in c]
    X, Y = [p for p, _ in c], [q for _, q in c]; win = (min(X), min(Y), max(X) - min(X), max(Y) - min(Y))
    co, ye, pe, pk = ('#F2553D', '#B9301F'), ('#FFB82E', '#D98A12'), ('#1F7F86', '#0F5359'), ('#F48FB1', '#CF5C86')
    b = h - foot
    o = ribbon([(-90, b * .30), (70, b * .50), (60, b * .78), (190, b + 60), (330, h + 60)], 5.2, 92, (30, 50), *pe)
    o += ribbon([(-90, 90), (190, 78), (460, 20), (700, -90)], 4.4, 88, (46, 34), *pk, phase=2.4, squash=1.0)
    o += ribbon([(-110, b * .74), (110, b * .96), (300 if wide else 230, b + 90), (520 if wide else 320, h + 70)], 4.2, 96, (26, 54), *ye, phase=1)
    o += ribbon([(-60, -60), (80, b * .20), (70, b * .44), (-110, b * .66)], 4.2, 104, (34, 46), *co, phase=.6)
    z = 142 if wide else 150 if tall else 116; ty = h - (92 if wide else 150 if tall else 96)
    return Frame(win, poly(c), '#FCE9CF', '', o, [title('HAND', z, '#5A1E2A', w - 70, ty, 1080 if wide else 760 if tall else 700, anchor='end', rotate=1.3 if 0 else 0), date('CAPITALS', 'SANS', 27, '#B9301F', w - 72, ty + (56 if not tall else 72), 500, anchor='end', tracking=.18)])

# ------------------------------------------------------------------ grossezahl: the year as a poster, printed twice, slightly off register
@frame('grossezahl', 'Big number', 'Große Zahl', [MAIN])
def grossezahl(w, h):
    wide = w > h; bg, iv, dk = '#E8452C', '#FFF1DC', '#8E1420'
    if wide:
        x = 372; win = (x, 0, w - x, 990); z = 480   # the digits stand a little inside the photo
        T = [year('SANS', z, dk, x + 40 - 16, h - 2, h, anchor='start', rotate=-90), year('SANS', z, iv, x + 40, h - 16, h, anchor='start', rotate=-90),
             greeting('SANS', 108, iv, w - 64, h - 68, w - x - 190, anchor='end')]
    else:
        tall = h > w; H = 1200 if tall else 734; win = (0, 0, w, H); z = 474 if tall else 456; base = H - 38 + z * .7
        T = [year('SANS', z, dk, w / 2 + 12, base + 16, w), year('SANS', z, iv, w / 2, base, w), greeting('SANS', 112 if tall else 84, iv, w / 2, h - (112 if tall else 56), w - 130)]
    return Frame(win, None, bg, '', '', T)
