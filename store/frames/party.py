"""Group party: eight frames. Every short side is 1200, so lengths are absolute; w / h only move the anchors."""
from kit import *

def clip(id, d, body): return f'<clipPath id="{id}"><path d="{d}"/></clipPath><g clip-path="url(#{id})">{body}</g>'
def line(d, c, sw, extra=''): return f'<path d="{d}" fill="none" stroke="{c}" stroke-width="{sw:.1f}" {extra}/>'
def poly(pts): return 'M' + 'L'.join(f'{x:.1f},{y:.1f}' for x, y in pts) + 'Z'
def grad(id, stops, x1=0, y1=0, x2=0, y2=1):
    return f'<linearGradient id="{id}" x1="{x1}" y1="{y1}" x2="{x2}" y2="{y2}">' + ''.join(f'<stop offset="{o}" stop-color="{c}" stop-opacity="{a}"/>' for o, c, a in stops) + '</linearGradient>'

# ------------------------------------------------------------------ party: the approved draft
def piece(kind, x, y, r, deg, c, soft=False):
    """One flat confetti piece, r = half its size; soft = it lies on top and drops a small shadow."""
    sw = 0
    if kind == 'dot': d = f'M{x - r},{y}a{r},{r} 0 1 0 {2 * r},0a{r},{r} 0 1 0 {-2 * r},0Z'
    elif kind == 'ring': d, sw = f'M{x - r},{y}a{r},{r} 0 1 0 {2 * r},0a{r},{r} 0 1 0 {-2 * r},0Z', r * .42
    elif kind == 'half': d = f'M{x - r},{y + r * .42} A{r},{r} 0 0 1 {x + r},{y + r * .42} Z'
    elif kind == 'quarter': d = f'M{x - r * .6:.1f},{y + r * .6:.1f} v{-r * 1.3:.1f} a{r * 1.3:.1f},{r * 1.3:.1f} 0 0 1 {r * 1.3:.1f},{r * 1.3:.1f} Z'
    elif kind == 'bar': d, sw = f'M{x - r * .8:.1f},{y}h{r * 1.6:.1f}', r * .4
    else: d, sw = f'M{x - r * 1.5},{y} q{r * .5},{-r * .95} {r},0 t{r},0 t{r},0', r * .42
    o = ''
    if soft:
        for i in range(5):
            b = 2 * 11 * (i + .5) / 5
            o += f'<path d="{d}" fill="{"none" if sw else "#12040E"}" fill-opacity=".06" stroke="#12040E" stroke-opacity=".06" stroke-width="{sw + b:.1f}" stroke-linecap="round" stroke-linejoin="round"/>'
        o = f'<g transform="translate(0 6)">{rot(o, deg, x, y)}</g>'
    return o + rot(line(d, c, sw, 'stroke-linecap="round"') if sw else path(d, c), deg, x, y)

@frame('party', 'Confetti', 'Konfetti', ['PARTY', 'BIRTHDAY', 'NEW_YEAR'])
def party(w, h):
    bg, ink, ink2, co, ye, pi, cr = COLORS['PLUM']; wide, sq = w > h, w == h
    x, y, pw, ph = (76, 62, w - 152, 892) if wide else (56, 56, w - 112, 850 if sq else 1352)
    r, b = x + pw, y + ph
    back = [('half', w - 24, 44, 128, 222, co), ('dot', 20, 18, 74, 0, ye), ('wave', 44, b - 190, 54, 66, pi), ('bar', w - 32, y + ph * .5, 46, 100, ye),
            ('quarter', w - 70, h - 40, 215, -8, co), ('dot', w - 372, h - 12, 84, 0, pi), ('half', 0, h - 4, 56 if sq else 66, 28, ye)]
    front = [('wave', r - 210, b + 26, 88, -14, cr), ('half', r - 4, b - 150, 88, -62, ye), ('dot', r - 455, b + 8, 40, 0, co),
             ('bar', x + 2, y + 210, 78, 64, co), ('quarter', x + 150, y - 4, 66, 28, cr), ('ring', r - 14, y + 230, 48, 0, pi), ('dot', x + 62, y + 96, 17, 0, pi)]
    if wide: back += [('bar', w - 470, b + 122, 46, -35, ye)]
    elif not sq: back += [('bar', w - 158, b + 122, 44, -35, ye), ('dot', w - 520, h - 52, 14, 0, co)]
    under = ''.join(piece(*c) for c in back) + path(rrect_d(x - 12, y - 12, pw + 24, ph + 24, 44), cr)
    z = 140 if wide else 122 if sq else 158; ty = b + (144 if wide else 152 if sq else 200)
    return Frame((x, y, pw, ph), rrect_d(x, y, pw, ph, 34), bg, under, ''.join(piece(*c, soft=True) for c in front),
        [title('DISPLAY', z, ink, x + 2, ty, 1140 if wide else 790 if sq else 900, 'start'), date('CAPITALS', 'SANS', 35 if not sq else 31, ink2, x + 6, ty + z * .30 + 30, 620, 'start', tracking=.18)])

# ------------------------------------------------------------------ neon
def around(x, y, w, h, rad, s0, s1):
    """Part s0..s1 (0 = top left, clockwise, 1 = once around) of a rectangle with four different corner radii, as exact lines and arcs."""
    tl, tr, br, bl = rad; q = math.pi / 2
    seg = [('l', x + tl, y, x + w - tr, y), ('a', x + w - tr, y + tr, tr, -q), ('l', x + w, y + tr, x + w, y + h - br), ('a', x + w - br, y + h - br, br, 0),
           ('l', x + w - br, y + h, x + bl, y + h), ('a', x + bl, y + h - bl, bl, q), ('l', x, y + h - bl, x, y + tl), ('a', x + tl, y + tl, tl, 2 * q)]
    ln = [math.dist(s[1:3], s[3:5]) if s[0] == 'l' else s[3] * q for s in seg]; L = sum(ln); a, b = s0 * L, s1 * L; d = ''; pos = 0
    for s, l in list(zip(seg, ln)) * 2:
        lo, hi = max(a, pos), min(b, pos + l)
        if hi > lo:
            f, g = (lo - pos) / l, (hi - pos) / l
            if s[0] == 'l': P, Q = [(s[1] + (s[3] - s[1]) * t, s[2] + (s[4] - s[2]) * t) for t in (f, g)]; c = f'L{Q[0]:.1f},{Q[1]:.1f}'
            else: P, Q = [(s[1] + s[3] * math.cos(s[4] + q * t), s[2] + s[3] * math.sin(s[4] + q * t)) for t in (f, g)]; c = f'A{s[3]},{s[3]} 0 0 1 {Q[0]:.1f},{Q[1]:.1f}'
            d += ('' if d else f'M{P[0]:.1f},{P[1]:.1f}') + c
        pos += l
    return d

def tube(d, c, core, sw=9):
    o = ''.join(line(d, c, k, f'stroke-opacity="{a}" stroke-linecap="round" stroke-linejoin="round"') for k, a in ((74, .05), (50, .07), (30, .12), (18, .22)))
    return o + line(d, c, sw, 'stroke-linecap="round" stroke-linejoin="round"') + line(d, core, sw * .36, 'stroke-linecap="round" stroke-linejoin="round"')

@frame('neon', 'Neon sign', 'Neonschild', ['PARTY', 'BIRTHDAY', 'NEW_YEAR'])
def neon(w, h):
    wide, sq = w > h, w == h; pk, tq = '#FF4F93', '#46E0D2'
    x, y = 80, 80; pw, ph = w - 160, 878 if wide else 858 if sq else 1392
    big = 330 if wide else 270; rad = (56, big, 56, 56); hole = around(x, y, pw, ph, rad, 0, 1) + 'Z'
    off = lambda k: (x - k, y - k, pw + 2 * k, ph + 2 * k, tuple(r + k for r in rad))
    rnd = random.Random(4); under = ''
    bw, bh = 118, 46                                     # a few bricks catch the light, most of the wall stays dark
    for j in range(-1, h // bh + 1):
        for i in range(-1, w // bw + 2):
            bx, by = i * bw + (j % 2) * bw / 2, j * bh
            near = math.exp(-((bx - w * .93) / 330) ** 2 - ((by - h) / 260) ** 2) + .8 * math.exp(-((bx - w) / 300) ** 2 - (by / 260) ** 2) + .5 * math.exp(-(bx / 220) ** 2 - ((by - h * .62) / 330) ** 2)
            if rnd.random() < near: under += path(rrect_d(bx + 3, by + 3, bw - 6, bh - 6, 4), '#2C2350', f'fill-opacity="{.35 + .65 * min(1, near):.2f}"')
    per = 2 * (pw + ph); top = (pw - 56 - big) / per
    A = around(*off(30), .035, .50 if wide else .44 if sq else .47); B = around(*off(30), .60 if wide else .56 if sq else .58, .985)
    C = around(*off(56), top * .62, top + (.21 if wide else .24))
    D = around(*off(4), .70 if not wide else .77, .83 if not wide else .90)
    over = tube(A, pk, '#FFE3EE') + tube(B, pk, '#FFE3EE') + tube(C, tq, '#E9FFFC', 8)
    z = 132 if wide else 124 if sq else 150; ty = h - (80 if wide else 104 if sq else 150)
    return Frame((x, y, pw, ph), hole, '#191433', under, over,
        [title('SCRIPT', z, '#FFE9F1', 92, ty, w - 640 if wide else w - 200, 'start', glow=pk),
         date('NUMBERS', 'SANS', 34, tq, w - 92 if wide else 98, ty - 6 if wide else ty + (68 if sq else 84), 460, 'end' if wide else 'start', tracking=.12)])

# ------------------------------------------------------------------ memphis
@frame('memphis', 'Memphis', 'Memphis', ['PARTY', 'BIRTHDAY'])
def memphis(w, h):
    wide, sq = w > h, w == h; paper, navy, pk, ye, te = '#FAF2E3', '#2A2B63', '#FF6B8B', '#FFC533', '#19A49B'
    x, y, pw, ph = 66, 66, w - 132, 894 if wide else 884 if sq else 1430; r, b = x + pw, y + ph; sx, sy = (118, 84) if not sq else (104, 74)
    stair = [(x, y), (r, y), (r, b - 3 * sy), (r - sx, b - 3 * sy), (r - sx, b - 2 * sy), (r - 2 * sx, b - 2 * sy), (r - 2 * sx, b - sy), (r - 3 * sx, b - sy), (r - 3 * sx, b), (x, b)]
    hole = poly(stair); under = path(poly([(a + 24, c + 24) for a, c in stair]), te)
    # striped disc, cropped by the upper right corner
    cx, cy, R = w - 54, 46, 184; disc = f'M{cx - R},{cy}a{R},{R} 0 1 0 {2 * R},0a{R},{R} 0 1 0 {-2 * R},0Z'
    over = path(disc, ye) + clip('md', disc, ''.join(line(f'M{cx - 460 + i * 52},{cy + 260}l520,-520', navy, 17) for i in range(12)))
    # zigzag on the left edge
    zx, zy, n = 8, b - (500 if not sq else 420), 5; zz = f'M{zx},{zy}' + ''.join(f'l{74 if i % 2 == 0 else -74},62' for i in range(n))
    over += line(f'M{zx + 13},{zy + 13}' + zz.split('l', 1)[1].join(('l', '')), navy, 32, 'stroke-linejoin="miter"') + line(zz, pk, 32, 'stroke-linejoin="miter"')
    # dotted triangle leaning on the steps, half disc, squiggle
    tx, ty0 = w - 210, h - 256; tri = poly([(tx - 70, ty0 + 266), (tx + 80, ty0 - 40), (tx + 262, ty0 + 278)])
    over += path(tri, pk) + clip('mt', tri, ''.join(circle(tx - 80 + i * 44 + (j % 2) * 22, ty0 - 20 + j * 38, 8, navy) for i in range(9) for j in range(9)))
    hx, hy = w - 330, h + 6; over += path(f'M{hx - 92},{hy}a92,92 0 0 1 184,0Z', ye)
    qx, qy = r - 34, b - 3 * sy - 60
    z = 118 if wide else 104 if sq else 122; ty = h - (158 if not (sq or wide) else 104)
    return Frame((x, y, pw, ph), hole, paper, under, over,
        [title('SANS', z, navy, x - 4, ty, w - 560 if wide else 690 if sq else 830, 'start', tracking=-.01), date('CAPITALS', 'SANS', 32, '#0F7F79', x, ty + 64, 600, 'start', tracking=.16)])

# ------------------------------------------------------------------ tropical
def bez(p, n=120):
    o = []
    for a, b, c, d in p:
        for i in range(n + 1):
            t = i / n; o.append(tuple((1 - t) ** 3 * a[k] + 3 * t * (1 - t) ** 2 * b[k] + 3 * t * t * (1 - t) * c[k] + t ** 3 * d[k] for k in (0, 1)))
    return o
def leafspace(x, y, deg, L, bend):
    a = math.radians(deg); ca, sa = math.cos(a), math.sin(a)
    def g(u, v): v += bend * u * u; return x + (u * ca - v * sa) * L, y + (u * sa + v * ca) * L
    return g
def cutleaf(g, L, side, margin, slits, fill, holes=(), lobe=0):
    """Half a leaf; slits (t on the margin, half width, depth 0..1 left at the midrib, how far the cut runs back) open it from the edge."""
    m = [(u, v * side) for u, v in margin]; n = len(m) - 1; f = lambda p: '{:.1f},{:.1f}'.format(*g(*p)); d = 'M' + f((m[0][0], 0)) + 'L' + f(m[0]); i = 0
    if lobe:   # every lobe between two cuts gets round shoulders
        cuts = [0] + [s[0] for s in slits] + [1.0]
        for a, b in zip(cuts, cuts[1:]):
            for k2 in range(int(a * n), int(b * n) + 1):
                q = abs(2 * (k2 / n - a) / (b - a) - 1)
                if (a == 0 and k2 / n < b / 2) or (b == 1 and k2 / n > (a + 1) / 2): continue
                m[k2] = (m[k2][0] - .035 * q ** 4, m[k2][1] * (1 - lobe * q ** 3))
    for t, hw, depth, back in slits:
        a, b = int((t - hw) * n), int((t + hw) * n); mu, mv = m[int(t * n)]; inner = (mu - back, mv * depth)
        for k in range(i, a + 1, 3): d += 'L' + f(m[k])
        d += 'L' + f(m[a])
        c1 = ((m[a][0] * .45 + inner[0] * .55) - .012, (m[a][1] * .5 + inner[1] * .5)); c2 = ((m[b][0] * .45 + inner[0] * .55) + .03, (m[b][1] * .5 + inner[1] * .5))
        d += f'Q{f(c1)} {f(inner)}Q{f(c2)} {f(m[b])}'; i = b
    for k in range(i, n + 1, 3): d += 'L' + f(m[k])
    d += 'L' + f(m[n]) + 'L' + f((1, 0)) + ''.join('L' + f((1 - k / 12, 0)) for k in range(1, 13)) + 'Z'
    for hu, hv, a, b in holes:
        d += 'M' + 'L'.join(f((hu + a * math.cos(q) + b * .5 * math.sin(q), side * (hv + b * math.sin(q) + a * .35 * math.cos(q)))) for q in [math.tau * k / 14 for k in range(14)]) + 'Z'
    return path(d, fill, 'fill-rule="evenodd"')
def rib(g, c, w0, u0=-.25, u1=.97):
    P = [(u0 + (u1 - u0) * i / 16, (1 - i / 16) * w0) for i in range(17)]; return path(poly([g(u, w) for u, w in P] + [g(u, -w) for u, w in P[::-1]]), c)
HEART = bez([((.02, 0), (-.34, .06), (-.26, .60), (.22, .54)), ((.22, .54), (.60, .49), (.80, .15), (1.06, 0))])
BLADE = bez([((0, 0), (.06, .15), (.24, .20), (.48, .185)), ((.48, .185), (.76, .16), (.92, .07), (1, 0))])
def monstera(x, y, deg, L, a, b, r, bend=.06):
    g = leafspace(x, y, deg, L, bend)
    S = [(.45, .012, .30, .05), (.565, .012, .24, .09), (.665, .012, .22, .12), (.755, .011, .24, .13), (.84, .009, .32, .11)]
    H = [(.13, .12, .040, .017), (.27, .085, .036, .015), (.40, .070, .030, .012)]
    return cutleaf(g, L, 1, HEART, S, a, H, .10) + cutleaf(g, L, -1, HEART, [(t + .02, *q) for t, *q in S], b, H[1:], .10) + rib(g, r, .010)
def banana(x, y, deg, L, a, b, r, bend=.12, cuts=((.42, .012, .30, .05), (.63, .016, .22, .07), (.80, .010, .45, .05)), cuts2=((.33, .010, .5, .04), (.55, .018, .2, .07))):
    g = leafspace(x, y, deg, L, bend); return cutleaf(g, L, 1, BLADE, cuts, a) + cutleaf(g, L, -1, BLADE, cuts2, b) + rib(g, r, .008)
def palm(x, y, deg, L, a, b, r, bend=.18, n=11, wide=.075, reach=.46):
    g = leafspace(x, y, deg, L, bend); o = ''
    for i in range(n):
        u = .10 + .86 * i / (n - 1); l = reach * (.62 + .9 * u if u < .42 else 1 - .72 * ((u - .42) / .58) ** 1.4)
        for s in (-1, 1):
            q = math.radians(64 - 40 * u) * s; cu, su = math.cos(q), math.sin(q); W = wide * (.55 + l)
            p = lambda t, v: g(u + (t * l) * cu - v * su, (t * l) * su + v * cu + s * .05 * t * t * l * -1)
            f = lambda t, v: '{:.1f},{:.1f}'.format(*p(t, v))
            o += path(f'M{f(0, 0)}C{f(.25, W * .62)} {f(.7, W * .5)} {f(1, 0)}C{f(.7, -W * .5)} {f(.25, -W * .62)} {f(0, 0)}Z', a if s > 0 else b)
    return o + rib(g, r, .008, -.2, 1.02)

@frame('tropical', 'Tropical night', 'Tropennacht', ['PARTY', 'BIRTHDAY'])
def tropical(w, h):
    wide, sq = w > h, w == h; night = '#0D1B33'; T1, T2 = '#1C7A6B', '#14605A'; D1, D2 = '#2C6E8E', '#235A78'; V1, V2 = '#6B3E86', '#57306F'; C1, C2 = '#F27A5E', '#DD5F50'; mint = '#8FD0AE'
    k = 1 if wide else .80 if sq else .94; by = h - (30 if wide else 90 if sq else 200)
    P = lambda dx, dy: (dx * k, by + dy * k)
    left = palm(*P(-140, -130), -68, 530 * k, D1, D2, '#7FB6C9', .10) + banana(*P(-85, -170), -80, 560 * k, C1, C2, '#FFB08F', .14) + banana(*P(-20, 20), -17, 640 * k, V1, V2, '#A877BE', -.10) \
         + monstera(*P(-20, 40 if wide else -20), -40, 500 * k, T1, T2, mint)
    j = .86 if wide else .66 if sq else .74
    R = lambda dx, dy: (w + dx * j, dy * j)
    right = palm(*R(110, -60), 158, 600 * j, D1, D2, '#7FB6C9', -.12) + banana(*R(40, -130), 114, 580 * j, T1, T2, mint, .12) + banana(*R(120, 60), 122, 380 * j, V1, V2, '#A877BE', .1, cuts2=((.5, .016, .3, .07),))
    g0 = h - (300 if wide else 320 if sq else 430)
    over = left + right + grad('tg', ((0, night, 0), (.45, night, .62), (.75, night, .94), (1, night, 1))) + rect(0, g0, w, h - g0, 'url(#tg)')
    z = 138 if wide else 112 if sq else 140
    if wide: T = [title('BRUSH', z, '#FFF1DC', w - 80, h - 122, 1050, 'end'), date('CAPITALS', 'SANS', 34, '#FFB08F', w - 84, h - 42, 700, 'end', tracking=.18)]
    else: ty = h - (112 if sq else 150); T = [title('BRUSH', z, '#FFF1DC', w / 2, ty, w - 150), date('CAPITALS', 'SANS', 32, '#FFB08F', w / 2, ty + (70 if sq else 84), 700, tracking=.18)]
    return Frame(over=over, texts=T)

# ------------------------------------------------------------------ retro70
@frame('retro70', 'Seventies', 'Siebziger', ['PARTY', 'BIRTHDAY'])
def retro70(w, h):
    wide, sq = w > h, w == h; paper, br, ru, orr, oc = '#F6E7CB', '#54291C', '#B23F22', '#E0782A', '#EDB24A'
    pw, ph = w - 156, 880 if wide else 850 if sq else 1390; R = 340 if wide else 300; xc, yc = pw - R, ph - R
    hole = f'M0,0H{pw}V{yc}A{R},{R} 0 0 1 {xc},{ph}H0Z'; under = ''; s = 36; q = R + 13
    for c in (oc, orr, ru, br):
        e = q + s / 2; under += line(f'M-10,{yc + e:.1f}H{xc}A{e},{e} 0 0 0 {xc + e:.1f},{yc}V-10', c, s + .6); q += s
    z = 116 if wide else 104 if sq else 146; ty = h - (64 if wide else 94 if sq else 130)
    T = [title('DISPLAY', z, br, 64, ty, w - 560 if wide else w - 130, 'start')]
    T.append(date('NUMBERS', 'SANS', 34, ru, w - 60, ty, 420, 'end', tracking=.08) if wide else date('NUMBERS', 'SANS', 34, ru, 68, ty + (60 if sq else 80), 500, 'start', tracking=.08))
    return Frame((0, 0, pw, ph), hole, paper, under, '', T)

# ------------------------------------------------------------------ popart
@frame('popart', 'Pop art', 'Pop-Art', ['PARTY', 'BIRTHDAY'])
def popart(w, h):
    wide, sq = w > h, w == h; bl, ye = '#1B3FE0', '#FFD91C'
    a, b = (128, 244) if wide else (130, 228) if sq else (190, 330); L = lambda x: h - a - (b - a) * x / w; deg = -math.degrees(math.atan((b - a) / w)); p = 46
    dots = []
    n = int((w + h) / p) + 4
    for i in range(-n, n):
        for j in range(-n, n):
            x, y = w + (i + j) * p * .5, h + (i - j) * p * .5
            if not (-40 < x < w + 40 and y < h + 40): continue
            F = 58 + (400 if not sq else 300) * max(0, x / w) ** 5; t = L(x) - y
            if t < -40 or t > F: continue
            r = p * .54 * (1 - max(0, t) / F) ** .95
            if r > 2.6: dots.append((x, y, r))
    lay = lambda c, dx, dy, k: ''.join(circle(x + dx, y + dy, r * k, c) for x, y, r in dots)
    solid = lambda c, d: path(f'M-20,{L(-20) + d:.1f}L{w + 20},{L(w + 20) + d:.1f}V{h + 20}H-20Z', c)
    over = lay(ye, -13, -13, 1) + solid(ye, -13) + lay(bl, 0, 0, 1) + solid(bl, 0)
    z = 108 if wide else 98 if sq else 132; x0 = 70; ty = L(x0) + z * .72 + (22 if h <= w else 46)
    T = [title('SANS', z, '#FFFFFF', x0, ty, w - 150, 'start', tracking=-.01, rotate=round(deg, 2), caps=True)]
    T.append(date('NUMBERS', 'SANS', 36, ye, w - 64, h - (40 if h <= w else 56), 460, 'end', tracking=.06))
    return Frame(over=over, texts=T)

# ------------------------------------------------------------------ wimpel
def bunting(A, C, B, flags, cord):
    """Pennants on one hanging line (quadratic A-C-B). flags: (t0, t1, drop, sway, fill, shade, tail)."""
    P = lambda t: tuple((1 - t) ** 2 * A[k] + 2 * t * (1 - t) * C[k] + t * t * B[k] for k in (0, 1)); o = ''
    for t0, t1, drop, sway, c, dk, tail in flags:
        (x0, y0), (x1, y1), (mx, my) = P(t0), P(t1), P((t0 + t1) / 2); a = math.atan2(y1 - y0, x1 - x0) * .62; dx, dy = -math.sin(a), math.cos(a)
        tx, ty = mx + dx * drop + sway, my + dy * drop; cx, cy = 2 * mx - (x0 + x1) / 2, 2 * my - (y0 + y1) / 2
        if tail:   # swallow tail
            ax, ay, bx, by = x0 + dx * drop + sway, y0 + dy * drop, x1 + dx * drop + sway, y1 + dy * drop; nx, ny = mx + dx * drop * .74 + sway * .8, my + dy * drop * .74
            d = f'M{x0:.1f},{y0:.1f}Q{cx:.1f},{cy:.1f} {x1:.1f},{y1:.1f}Q{x1 + dx * drop * .5:.1f},{y1 + dy * drop * .5:.1f} {bx:.1f},{by:.1f}L{nx:.1f},{ny:.1f}L{ax:.1f},{ay:.1f}Q{x0 + dx * drop * .5:.1f},{y0 + dy * drop * .5:.1f} {x0:.1f},{y0:.1f}Z'
        else:
            q = lambda X, Y: (X * .5 + tx * .5 - sway * .30, Y * .5 + ty * .5)
            d = 'M{:.1f},{:.1f}Q{:.1f},{:.1f} {:.1f},{:.1f}Q{:.1f},{:.1f} {:.1f},{:.1f}Q{:.1f},{:.1f} {:.1f},{:.1f}Z'.format(x0, y0, cx, cy, x1, y1, *q(x1, y1), tx, ty, *q(x0, y0), x0, y0)
        id = f'w{abs(hash((round(x0), round(y0), drop))) % 10 ** 8}'
        fold = 'M{:.1f},{:.1f}Q{:.1f},{:.1f} {:.1f},{:.1f}l{:.1f},{:.1f}Q{:.1f},{:.1f} {:.1f},{:.1f}Z'.format(x0, y0, cx, cy, x1, y1, dx * 24, dy * 24, cx + dx * 24, cy + dy * 24, x0 + dx * 24, y0 + dy * 24)
        o += shadow(d, 12, 8, .22, steps=5) + path(d, c) + clip(id, d, path(fold, dk))
    return line('M{:.1f},{:.1f}Q{:.1f},{:.1f} {:.1f},{:.1f}'.format(*A, *C, *B), cord, 6) + o

@frame('wimpel', 'Garden bunting', 'Gartenwimpel', ['PARTY', 'BIRTHDAY', 'WEDDING'])
def wimpel(w, h):
    wide, sq = w > h, w == h; cr = '#FBF3E2'; pk, pk2 = '#F19BA6', '#DD7C8B'; bu, bu2 = '#F8CC66', '#E5AF42'; sg, sg2 = '#86AD8C', '#698F72'; sk, sk2 = '#9CC4DB', '#79A6C1'; co, co2 = '#EF7D5C', '#D66243'
    k = 1 if wide else .84 if sq else .98
    q = k if wide else k * .92; near = bunting((-90, 455 * k), (270 * k, 330 * k), (590 * k, -70), [(.05, .32, 262 * k, 20, co, co2, 0), (.36, .57, 200 * k, -8, bu, bu2, 0), (.61, .755, 140 * k, 8, sk, sk2, 1), (.79, .90, 92 * k, -4, pk, pk2, 0)], cr)
    far = bunting((w - 500 * q, -60), (w - 270 * q, 160 * q), (w + 70, 190 * q), [(.25, .39, 84 * q, 6, sg, sg2, 0), (.44, .60, 112 * q, -8, cr, '#E3D5B8', 1), (.65, .98, 225 * q, 14, pk, pk2, 0)], cr)
    # the title's flag comes in from the left edge
    fw, fh = (1180, 196) if wide else (1070, 190) if sq else (1090, 214); y0 = h - fh - (62 if wide else 56 if sq else 96); tilt = -2.2
    flag = f'M-60,{y0}Q{fw * .45:.0f},{y0 - 16} {fw},{y0 + 8}L{fw - 74},{y0 + fh * .52:.0f}L{fw},{y0 + fh}Q{fw * .5:.0f},{y0 + fh - 18} -60,{y0 + fh}Z'
    hind = f'M-60,{y0 + 26}Q{fw * .5:.0f},{y0 + 30} {fw + 58},{y0 - 14}L{fw + 2},{y0 + fh * .5 + 6:.0f}L{fw + 74},{y0 + fh + 4}Q{fw * .5:.0f},{y0 + fh + 30} -60,{y0 + fh + 24}Z'
    under = shadow(hind, 12, 7, .2, steps=5) + path(hind, sg) + shadow(flag, 9, 5, .2, steps=5) + path(flag, cr) + clip('wf', flag, rect(-60, y0 - 30, 84, fh + 60, bu))
    z = 126 if wide else 108 if sq else 136; ty = y0 + fh * .55
    T = [title('HAND', z, '#3E4A3C', 72, ty - 3, fw - 190, 'start', rotate=tilt), date('CAPITALS', 'SANS', 27, '#C2543A', 78, ty + (62 if wide else 60 if sq else 68), 600, 'start', tracking=.16, rotate=tilt)]
    return Frame(over=far + near + rot(under, tilt, 72, ty), texts=T)

# ------------------------------------------------------------------ konzert
@frame('konzert', 'Concert ticket', 'Konzertkarte', ['PARTY', 'BIRTHDAY'])
def konzert(w, h):
    wide, sq = w > h, w == h; bk, hot, cr = '#171315', '#FF4B22', '#F8EEDC'; side = w >= h; m = 26; rnd = random.Random(11); N = 30
    x, y = 58, 58; pw, ph = (w - 58 - 372, h - 116) if wide else (w - 58 - 320, h - 116) if sq else (w - 116, h - 58 - 404)
    # torn outer end of the stub
    L = h if side else w; e = (w if side else h) - m; t = m; tear = []
    while t < L - m: tear.append((t, e - rnd.uniform(4, 26))); t += rnd.uniform(16, 44)
    tear.append((L - m, e - 12)); per = (x + pw + 34) if side else (y + ph + 34)
    def ticket(grow):
        T = [(q, v + grow * rnd.uniform(.5, 1.3)) for q, v in tear]
        if side: return f'M{m},{m}H{per - N}A{N},{N} 0 0 0 {per + N},{m}H{T[0][1]:.0f}' + ''.join(f'L{v:.0f},{q:.0f}' for q, v in T) + f'V{h - m}H{per + N}A{N},{N} 0 0 0 {per - N},{h - m}H{m}Z'
        return f'M{m},{m}V{per - N}A{N},{N} 0 0 1 {m},{per + N}V{T[0][1]:.0f}' + ''.join(f'L{q:.0f},{v:.0f}' for q, v in T) + f'H{w - m}V{per + N}A{N},{N} 0 0 1 {w - m},{per - N}V{m}Z'
    under = path(ticket(12), cr) + path(ticket(0), hot)
    under += line(f'M{per},{m + N + 14}V{h - m - N}' if side else f'M{m + N + 14},{per}H{w - m - N}', bk, 7, 'stroke-dasharray="0.1 21" stroke-linecap="round"')
    bars = ''; q = 0; bl = 230
    while q < bl: s = rnd.choice((4, 4, 7, 11, 16)); bars += (rect(e - (138 if wide else 114), h - 64 - q - s, 84 if wide else 62, s, bk) if side else rect(w - 64 - q - s, e - 142, s, 84, bk)); q += s + rnd.choice((5, 8, 12))
    under += bars
    if side:
        tx = per + (134 if wide else 108); z = 146 if wide else 112
        T = [title('SANS', z, bk, tx, h - 62, h - 124, 'start', tracking=-.02, rotate=-90, caps=True), date('NUMBERS', 'STAMP', 50 if wide else 44, cr, e - (78 if wide else 68), h - 62 - bl - 60, 560, 'start', rotate=-90)]
    else:
        ty = per + 160; T = [title('SANS', 158, bk, 62, ty, w - 124, 'start', tracking=-.02, caps=True), date('NUMBERS', 'STAMP', 54, cr, 64, e - 70, 640, 'start')]
    return Frame((x, y, pw, ph), None, bk, under, '', T)
