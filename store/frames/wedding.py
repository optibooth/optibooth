"""Wedding frames. Every layout hangs on edges and the short side u, so wide, tall and square are composed on their own."""
from kit import *
from plants import spline, stem, leaf, sprig, buds, mix

DESC = {'SERIF': .28, 'DISPLAY': .24, 'HAND': .23, 'SCRIPT': .40, 'SANS': .23}
def below(y, font, z, ds, gap=.35):
    """Baseline of a date of size ds that stays clear of the title's descenders."""
    return y + DESC[font] * z + ds * (.7 + gap)
def P(pts, u, x0=0, y0=0, sx=1, sy=1): return [(x0 + sx * a * u, y0 + sy * b * u) for a, b in pts]
def fmt(ps): return ' '.join(f'{x:.1f},{y:.1f}' for x, y in ps)
def poly(ps, close=True): return 'M' + 'L'.join(f'{x:.1f},{y:.1f}' for x, y in ps) + ('Z' if close else '')
def whole(w, h, hole): return f'M0,0H{w}V{h}H0Z {hole}'
def clip(id, d, body, rule=''): return f'<clipPath id="{id}"><path d="{d}" {rule}/></clipPath><g clip-path="url(#{id})">{body}</g>'
def edge_shadow(d, blur, dy, alpha=.3, color='#1A0E08', steps=5):
    """Soft shadow along an outline (not its inside); clip it to where the shadow falls."""
    a = 1 - (1 - alpha) ** (1 / steps)
    return f'<g transform="translate(0 {dy:.1f})">' + ''.join(f'<path d="{d}" fill="none" stroke="{color}" stroke-opacity="{a:.3f}" stroke-width="{2 * blur * (i + .5) / steps:.1f}"/>' for i in range(steps)) + '</g>'
def drop(body, u, alpha=.2, blur=.008, dy=.006, color='#1A0E08'):
    """Soft shadow for a whole sprig: its filled shapes, slightly lower, three stacked strokes."""
    d = ''.join(re.findall(r'<path fill="[^"]+" d="([^"]+)"', body)); d = re.sub(r'-?\d+\.\d+', lambda m: str(round(float(m[0]))), d)
    a = 1 - (1 - alpha) ** (1 / 2)
    return f'<g fill="{color}" stroke="{color}" fill-opacity="{a:.3f}" stroke-opacity="{a:.3f}" stroke-linejoin="round" transform="translate(0 {dy * u:.1f})">' + ''.join(f'<path d="{d}" stroke-width="{2 * blur * u * k:.1f}"/>' for k in (.2, .75)) + '</g>' + body
def count(c, k): return round(k * spline(c)[1])

# ------------------------------------------------------------------ hochzeit
@frame('hochzeit', 'Eucalyptus', 'Eukalyptus', ['WEDDING', 'BIRTHDAY'])
def hochzeit(w, h):
    """Eucalyptus grows out of the lower left corner, up the photo's side and along its lower edge."""
    paper, ink, green, rose, sage, gold, white = COLORS['BLUSH']; q = w > h; sq = w == h; u = min(w, h)
    m = .052 * u; foot = (.216 if q or sq else .240) * u; bot = h - foot
    S = lambda *p: P(p, u, 0, h, 1, -1)
    dark = [(mix(green, sage, .25), green), (mix(green, sage, .1), mix(green, ink, .18))]
    mid = [(mix(sage, white, .18), sage), (sage, mix(sage, green, .45)), (mix(sage, white, .08), mix(sage, green, .25))]
    pale = [(mix(sage, white, .56), mix(sage, white, .40)), (mix(sage, white, .30), mix(sage, white, .12))]
    up = [((-.05, .02), (.05, .24), (.045, .50), (.13, .73)), ((.0, .1), (.10, .28), (.165, .40), (.17, .53)), ((-.06, .0), (.03, .16), (.10, .33), (.09, .55))]
    if q: along = [((-.02, -.04), (.16, .09), (.37, .165), (.61, .150)), ((.05, .05), (.20, .17), (.32, .225), (.43, .215)), ((-.03, -.03), (.12, .075), (.30, .095), (.49, .055))]
    else: along = [((-.02, -.02), (.11, .12), (.215, .175), (.335, .170)), ((.03, .08), (.14, .20), (.23, .265), (.32, .285)), ((-.03, -.03), (.10, .06), (.23, .085), (.36, .05))]
    if not q and not sq: up = [((-.05, .02), (.05, .30), (.035, .62), (.115, .95)), ((.0, .15), (.09, .36), (.145, .50), (.135, .66)), ((-.06, .02), (.03, .20), (.10, .42), (.075, .70))]
    (A, C, E_), (B, D, G) = [[S(*c) for c in k] for k in (up, along)]; n = lambda c, k: round(k * spline(c)[1] / u)
    back = sprig(A, 5, n(A, 21), .135 * u, dark, 'lance', .15, .007 * u) + sprig(B, 8, n(B, 21), .125 * u, dark, 'lance', .15, .007 * u)
    twig = ''.join(buds(c, z, n(c, 17), .075 * u, .0095 * u, [rose, mix(rose, white, .35)], green, .0035 * u) for c, z in ((C, 3), (D, 9)))
    front = sprig(E_, 12, n(E_, 22), .105 * u, mid, 'round', .36, .007 * u) + sprig(G, 21, n(G, 22), .095 * u, pale, 'round', .36, .007 * u, stemc=sage)
    right = w - m - .012 * u; z = (.130 if q or sq else .138) * u; y = bot + (.112 if q or sq else .120) * u; ds = .025 * u
    return Frame(window=(m, m, w - 2 * m, bot - m), paper=paper, over=drop(back, u) + twig + drop(front, u),
                 texts=[title('SCRIPT', z, ink, right, y, w * (.495 if q else .53), 'end'), date('NUMBERS', 'SANS', ds, green, right, below(y, 'SCRIPT', z, ds, .2), w * .4, 'end', tracking=.25)])

# ------------------------------------------------------------------ bogen
def ginkgo(x, y, a, l, light, dark, stalk, open_=1.0, sw=4):
    """A ginkgo leaf: thin stalk, two lobes that meet in a notch, one lobe in the darker tone."""
    ca, sa = math.cos(a), math.sin(a)
    def g(p, v, s): return f'{x + (p * ca - v * s * open_ * sa) * l:.1f},{y + (p * sa + v * s * open_ * ca) * l:.1f}'
    o = f'<path d="M{g(0, 0, 1)}Q{g(.2, .05, 1)} {g(.42, 0, 1)}" fill="none" stroke="{stalk}" stroke-width="{sw:.1f}" stroke-linecap="round"/>'
    for s, c in ((1, light), (-1, dark)):
        o += f'<path fill="{c}" d="M{g(.36, 0, s)}C{g(.52, .05, s)} {g(.62, .30, s)} {g(.60, .60, s)}C{g(.74, .66, s)} {g(.80, .54, s)} {g(.88, .48, s)}C{g(1.0, .40, s)} {g(1.07, .24, s)} {g(1.04, .10, s)}C{g(1.02, .05, s)} {g(.90, .04, s)} {g(.80, 0, s)}Z"/>'
    return o

@frame('bogen', 'Arch', 'Rundbogen', ['WEDDING', 'BIRTHDAY'])
def bogen(w, h):
    """An arch like a chapel door; one ginkgo branch leans over its shoulder."""
    paper, ink, gold = '#F6F1E6', '#3B3222', '#B5904F'; u = min(w, h); q = w > h; sq = w == h
    m = .050 * u; foot = (.185 if q else .195 if sq else .235) * u; x, y, a, b = m, m * .92, w - 2 * m, h - m * .92 - foot
    ry = a / 2 if h > w else (.30 if q else .32) * u
    def arch(d): return f'M{x - d:.1f},{y + b + d:.1f}V{y + ry:.1f}A{a / 2 + d:.1f},{ry + d:.1f} 0 0 1 {x + a + d:.1f},{y + ry:.1f}V{y + b + d:.1f}Z'
    lines = path(arch(.0125 * u), 'none', f'stroke="{gold}" stroke-width="{.0052 * u:.1f}"') + path(arch(.0235 * u), 'none', f'stroke="{gold}" stroke-width="{.0022 * u:.1f}"')
    S = lambda *p: P(p, u, w, 0, -1, 1)          # from the upper right corner
    tones = [('#E3BC6A', '#CF9F48'), ('#EBCB86', '#DDB363'), ('#C99440', '#AF7C31')]; wood = '#7A5A33'
    main = S((-.05, .085), (.05, .10), (.15, .078), (.265, .10)) if q else S((-.05, .13), (.06, .15), (.15, .12), (.26, .13))
    side = S((-.05, .02), (.03, .20), (.045, .34), (.03, .50)) if q or sq else S((-.05, .02), (.035, .24), (.055, .46), (.03, .70))
    r = random.Random(4); o = ''
    def twig(c, ts, l):
        at, _ = spline(c); s = stem(at, .011 * u, .004 * u, wood); lv = ''
        for i, (t, da, k, tn) in enumerate(ts):
            X, Y, A = at(t); lv += ginkgo(X, Y, A + math.radians(da), l * k * u, *tones[tn], wood, r.uniform(.72, 1.05), .0042 * u)
        return s + lv
    T1 = twig(main, [(.24, 62, .95, 2), (.50, 52, 1.1, 1), (.60, -58, .85, 2), (.80, -84, .72, 0), (.99, -16, .9, 0)] if q else [(.24, -70, 1.0, 0), (.44, 48, 1.15, 1), (.66, -50, .75, 2), (.99, 12, .9, 0)], .19 if q else .175)
    T2 = twig(side, [(.30, -58, .9, 1), (.44, 46, 1.25 if q else 1.0, 0), (.60, -42, .75, 2), (.74, 58, .85, 1), (.99, 8, .8, 0)], .165)
    z = (.098 if q else .100 if sq else .122) * u; ty = y + b + (.110 if q else .114 if sq else .136) * u; ds = .025 * u
    return Frame(window=(x, y, a, b), hole=arch(0), paper=paper, under=lines, over=drop(T2, u, .16) + drop(T1, u, .16),
                 texts=[title('SERIF', z, ink, w / 2, ty, w * .72), date('WORDS', 'SANS', ds, '#8A6B35', w / 2, below(ty, 'SERIF', z, ds, .15), w * .5, tracking=.14)])

# ------------------------------------------------------------------ olivenzweig
def olives(pts, seed, ts, r0, colors, line, thick):
    r = random.Random(seed); at, _ = spline(pts); o = ''
    for i, t in enumerate(ts):
        x, y, a = at(t); b = a + math.radians(r.uniform(48, 80)) * (1 if i % 2 else -1); l = r0 * r.uniform(1.3, 2.0); X, Y = x + l * math.cos(b), y + l * math.sin(b); d = math.degrees(b); k = r.uniform(.85, 1.15)
        c, c2 = colors[i % len(colors)]
        o += path(f'M{x:.1f},{y:.1f}L{X:.1f},{Y:.1f}', 'none', f'stroke="{line}" stroke-width="{thick:.1f}"')
        o += rot(f'<path fill="{c}" d="{rrect_e(X + r0 * k, Y, r0 * 1.22 * k, r0 * .86 * k)}"/><path fill="{c2}" d="M{X - r0 * .22 * k:.1f},{Y:.1f}a{r0 * 1.22 * k:.1f},{r0 * .86 * k:.1f} 0 0 0 {r0 * 2.44 * k:.1f},0q{-r0 * 1.22 * k:.1f},{r0 * .5 * k:.1f} {-r0 * 2.44 * k:.1f},0Z"/>', round(d), round(X), round(Y))
    return o
def rrect_e(x, y, a, b): return f'M{x - a:.1f},{y:.1f}a{a:.1f},{b:.1f} 0 1 1 {2 * a:.1f},0a{a:.1f},{b:.1f} 0 1 1 {-2 * a:.1f},0Z'

@frame('olivenzweig', 'Olive branch', 'Olivenzweig', ['WEDDING', 'BIRTHDAY', 'PARTY'])
def olivenzweig(w, h):
    """Olive branches hang into the photo; the title sits on a sheet of vellum with another branch shining through."""
    ink = '#3C4630'; u = min(w, h); q = w > h; sq = w == h; band = (.168 if q or sq else .205) * u; top = h - band
    S = lambda *p: P(p, u); R = lambda *p: P(p, u, w, h, -1, -1)
    deep = [('#6F8256', '#55683F'), ('#5F7350', '#47593A')]; silver = [('#A9B596', '#8C9B78'), ('#C3CBB1', '#A5B08F'), ('#8E9F78', '#74875F')]; fruit = [('#4A3F45', '#3B3138'), ('#77854A', '#626F3A'), ('#5C4650', '#4A3741')]
    A = S((-.05, .00), (.14, .075), (.36, .085), (.60, .03)) if q else S((-.05, .00), (.12, .075), (.30, .085), (.47, .05))
    B = S((-.03, -.05), (.075, .18), (.095, .40), (.035, .63)) if q or sq else S((-.03, -.05), (.085, .24), (.10, .46), (.045, .74))
    C = S((-.04, .03), (.10, .15), (.185, .23), (.225, .35)) if q else S((-.04, .03), (.10, .16), (.165, .27), (.18, .42))
    D = R((-.05, .30), (.06, .20), (.17, .10), (.30, .03)); E_ = R((-.06, .12), (.04, .22), (.07, .32), (.05, .43))
    n = lambda c, k: round(k * spline(c)[1] / u)
    back = sprig(A, 7, n(A, 25), .125 * u, deep, 'lance', .115, .0085 * u, open_=48) + sprig(B, 15, n(B, 24), .125 * u, deep, 'lance', .115, .0085 * u, open_=48)
    fr = olives(A, 2, (.38, .47, .70), .0165 * u, fruit, '#55683F', .004 * u) + olives(B, 5, (.42, .52, .74), .0165 * u, fruit, '#55683F', .004 * u)
    front = sprig(C, 31, n(C, 28), .115 * u, silver, 'lance', .125, .0075 * u, open_=50, stemc='#74875F') + olives(C, 8, (.55, .68), .0175 * u, fruit, '#74875F', .004 * u)
    low = sprig(E_, 4, n(E_, 26), .115 * u, deep, 'lance', .12, .0085 * u, open_=48) + sprig(D, 9, n(D, 26), .12 * u, silver, 'lance', .125, .0085 * u, open_=48, stemc='#74875F')
    vellum = shadow(rect_d(-20, top, w + 40, band + 40), .012 * u, 0, .22, steps=4) + rect(0, top, w, band, '#F5F2E6', 'opacity=".88"') + rect(0, top, w, .0025 * u, '#FFFFFF', 'opacity=".8"')
    z = (.104 if q or sq else .125) * u; ty = top + (.090 if q or sq else .112) * u; ds = .023 * u; x = .066 * u
    return Frame(over=drop(low, u, .2) + vellum + drop(back, u, .25) + fr + drop(front, u, .22),
                 texts=[title('SERIF', z, ink, x, ty, w - .066 * u - (.34 if q else .20) * u, 'start'), date('CAPITALS', 'SANS', ds, '#66754C', x + .004 * u, below(ty, 'SERIF', z, ds, .15), w * .5, 'start', tracking=.18)])

# ------------------------------------------------------------------ pampas
def plume(pts, seed, n, size, tones, stemc, thick, lean=1):
    """Pampas grass as cut paper: a feather of soft overlapping blades that all fall to one side."""
    r = random.Random(seed); at, _ = spline(pts); o = stem(at, thick, thick * .4, stemc); L = []
    for i in range(n):
        f = i / (n - 1); t = .46 + .52 * f; x, y, a = at(t); env = (.55 + 1.0 * f) if f < .4 else .95 - .5 * ((f - .4) / .6) ** 1.5
        for s in (lean, -lean):
            if s != lean and r.random() < .25: continue
            l = size * env * r.uniform(.85, 1.15) * (1 if s == lean else .72); b = a + s * math.radians(r.uniform(20, 34) * (1.15 - .75 * f)); k = s * lean
            ca, sa = math.cos(b), math.sin(b); g = lambda p, v: f'{x + (p * ca - v * sa) * l:.1f},{y + (p * sa + v * ca) * l:.1f}'
            bend = lean * .30 * (1 if s == lean else .2); wd = .125
            L.append(f'<path fill="{r.choice(tones)}" d="M{g(-.05, 0)}C{g(.25, -wd)} {g(.65, bend * .5 - wd * 1.1)} {g(1, bend)}C{g(.6, bend * .5 + wd * 1.1)} {g(.25, wd * 1.1)} {g(-.05, 0)}Z"/>')
    return o + ''.join(L)
def palm(x, y, r, a0, a1, n, light, dark, stalk, thick):
    """Dried palm fan: pleats in two tones, the tips cut in a zigzag arch."""
    o = ''; st = (a1 - a0) / n
    for i in range(n):
        a = math.radians(a0 + i * st); b = math.radians(a0 + (i + 1) * st); m = (a + b) / 2; k = r * (1 - .20 * abs((i + .5) / n * 2 - 1) ** 1.6)
        pt = lambda ang, d: (x + d * math.cos(ang), y + d * math.sin(ang))
        o += f'<path fill="{light}" d="{poly([(x, y), pt(a, k * .86), pt(m, k)])}"/><path fill="{dark}" d="{poly([(x, y), pt(m, k), pt(b, k * .86)])}"/>'
    return o
def bunny(pts, r0, c, c2, stemc, thick):
    at, _ = spline(pts); x, y, a = at(1); d = math.degrees(a)
    return stem(at, thick, thick * .6, stemc) + rot(f'<path fill="{c}" d="M{x - r0 * .5:.1f},{y:.1f}C{x - r0 * .4:.1f},{y - r0 * 1.1:.1f} {x + r0 * 1.6:.1f},{y - r0:.1f} {x + r0 * 2.5:.1f},{y:.1f}C{x + r0 * 1.6:.1f},{y + r0:.1f} {x - r0 * .4:.1f},{y + r0 * 1.1:.1f} {x - r0 * .5:.1f},{y:.1f}Z"/><path fill="{c2}" d="M{x - r0 * .5:.1f},{y:.1f}C{x - r0 * .4:.1f},{y + r0 * 1.1:.1f} {x + r0 * 1.6:.1f},{y + r0:.1f} {x + r0 * 2.5:.1f},{y:.1f}Q{x + r0:.1f},{y + r0 * .35:.1f} {x - r0 * .5:.1f},{y:.1f}Z"/>', round(d, 1), round(x, 1), round(y, 1))

@frame('pampas', 'Pampas grass', 'Pampasgras', ['WEDDING', 'BIRTHDAY', 'PARTY'])
def pampas(w, h):
    """A dried bouquet leans in from the right: palm fan, plumes, bunny tails; the opening has one big round shoulder."""
    paper, ink, terra, rust = '#EBD9C1', '#6B3524', '#C4714A', '#A65636'; sand = ['#F3E6D0', '#E6D0AE', '#DABD94']; clay = ['#DDA07C', '#CF8A63', '#E6B695']
    u = min(w, h); q = w > h; sq = w == h; m = .052 * u; foot = (.200 if q or sq else .25) * u
    x, y, a, b = m, m, w - 2 * m, h - m - foot; R, r = (.42 if q else .36) * u, .012 * u
    hole = f'M{x + R:.1f},{y:.1f}H{x + a - r:.1f}q{r:.1f},0 {r:.1f},{r:.1f}V{y + b - r:.1f}q0,{r:.1f} {-r:.1f},{r:.1f}H{x + r:.1f}q{-r:.1f},0 {-r:.1f},{-r:.1f}V{y + R:.1f}A{R:.1f},{R:.1f} 0 0 1 {x + R:.1f},{y:.1f}Z'
    k = 1 if q else .90 if sq else 1.25; kx = 1 if q else .86; S = lambda *p: [(w - s * u * kx, h - t * u * k) for s, t in p]
    st = '#B08B5E'
    A = S((.12, -.04), (.055, .25), (.06, .50), (.145, .71)); B = S((.10, -.04), (.13, .20), (.19, .37), (.30, .47)); C = S((.02, -.04), (.0, .30), (.005, .45), (-.01, .62)); D = S((.14, -.04), (.22, .12), (.33, .22), (.46, .235))
    fan = palm(w - .02 * u, h + .02 * u, (.40 if q else .35) * u, 186, 282, 9, terra, rust, rust, 4)
    o = drop(plume(C, 6, 17, .15 * u, clay, st, .008 * u, -1), u, .16) + drop(plume(A, 3, 21, .165 * u, sand, st, .008 * u, -1), u, .2) + drop(plume(B, 8, 19, .145 * u, clay, st, .008 * u, -1), u, .2)
    tails = bunny(S((.12, -.02), (.18, .16), (.235, .25), (.25, .345)), .021 * u, '#F7EDDB', '#E8D6B8', st, .004 * u) + bunny(S((.10, -.02), (.10, .22), (.10, .34), (.075, .43)), .023 * u, '#F7EDDB', '#E8D6B8', st, .004 * u) + bunny(S((.12, -.02), (.25, .14), (.31, .21), (.335, .275)), .019 * u, '#F7EDDB', '#E8D6B8', st, .004 * u)
    z = (.125 if q or sq else .15) * u; ty = y + b + (.108 if q or sq else .135) * u; ds = .026 * u; tx = x + .01 * u
    return Frame(window=(x, y, a, b), hole=hole, paper=paper, over=o + drop(fan, u, .2) + tails,
                 texts=[title('HAND', z, ink, tx, ty, w - tx - (.44 if q else .385) * u, 'start'), date('WORDS', 'SANS', ds, '#9A5A3C', tx + .003 * u, below(ty, 'HAND', z, ds, .25), w * .4, 'start', tracking=.12)])

# ------------------------------------------------------------------ goldlinien
@frame('goldlinien', 'Gold lines', 'Goldlinien', ['WEDDING', 'BIRTHDAY'])
def goldlinien(w, h):
    """A cut-gem opening; fine gold polygons cross at its corners, ruscus grows behind the lines."""
    paper, ink, gold, gold2 = '#10302A', '#F6EBD2', '#D9B56C', '#A98A4C'; u = min(w, h); q = w > h; sq = w == h
    m = .060 * u; foot = (.200 if q or sq else .255) * u; x0, y0, x1, y1 = m, m, w - m, h - foot
    c = lambda a, b: (a * u, b * u); TL, TR, BR, BL = c(.10, .13), c(.27, .20), c(.09, .12), c(.24, .17)
    if not q: TL, TR, BR, BL = c(.09, .13), c(.21, .22), c(.08, .13), c(.19, .20)
    V = [(x0, y0 + TL[1]), (x0 + TL[0], y0), (x1 - TR[0], y0), (x1, y0 + TR[1]), (x1, y1 - BR[1]), (x1 - BR[0], y1), (x0 + BL[0], y1), (x0, y1 - BL[1])]
    e = u * .001; L = lambda ps, sw=2.6, col=gold, close=True: path(poly(ps, close), 'none', f'stroke="{col}" stroke-width="{sw * u / 1200:.1f}" stroke-linejoin="round"')
    off = [(-22, -10), (-8, -24), (10, -24), (24, -8), (24, 8), (8, 24), (-10, 24), (-24, 10)]
    rim = [(p[0] + d[0] * e, p[1] + d[1] * e) for p, d in zip(V, off)]
    # two loose polygons: each keeps some corners of the gem and overshoots others
    K1 = [(x0 - 40 * e, y0 + .30 * u), (x0 + .20 * u, y0 - 34 * e), (x1 - .13 * u, y0 - 34 * e), (x1 + 34 * e, y0 + .34 * u), (x1 + 34 * e, y1 - .05 * u), (x1 - .17 * u, y1 + 30 * e), (x0 + .13 * u, y1 + 30 * e), (x0 - 40 * e, y1 - .29 * u)]
    kn = (x1 - .055 * u, y0 + .045 * u); kl = (x0 + .045 * u, y1 - .035 * u)       # points of the facets in the two large corners
    facets = L([rim[2], kn, rim[3]], 2.2, gold, False) + L([kn, (w + 10, -10)], 2.2, gold, False) + L([K1[2], kn, K1[3]], 1.8, gold2, False) + L([rim[6], kl, rim[7]], 2.2, gold, False) + L([kl, (-10, y1 + .10 * u)], 2.2, gold, False) + L([K1[6], kl, K1[7]], 1.8, gold2, False)
    G = [('#3F7A5E', '#2F6450'), ('#2C5F4B', '#214E3E'), ('#4F8A6A', '#3B7258')]; n = lambda c, k: round(k * spline(c)[1] / u)
    S = lambda *p: P(p, u, w, 0, -1, 1); Q = lambda *p: P(p, u, 0, y1, 1, 1)
    A = S((-.05, .01), (.08, .07), (.20, .075), (.36, .045)); B = S((-.04, -.02), (.045, .13), (.065, .27), (.045, .42)); C = Q((-.05, .03), (.03, -.09), (.065, -.20), (.05, -.34)); D = Q((-.05, .10), (.07, .025), (.17, -.005), (.29, -.03))
    sp = lambda c, s, l: sprig(c, s, n(c, 17), l * u, G, 'lance', .24, .007 * u, stemc='#214E3E', open_=54)
    leaves = drop(sp(B, 4, .125), u, .25) + drop(sp(A, 11, .125), u, .25) + drop(sp(C, 6, .115), u, .25) + drop(sp(D, 19, .11), u, .25)
    z = (.098 if q else .094 if sq else .112) * u; ty = y1 + (.120 if q or sq else .150) * u; ds = .024 * u
    return Frame(window=(x0, y0, x1 - x0, y1 - y0), hole=poly(V), paper=paper, over=leaves + L(K1, 1.8, gold2) + L(rim, 3.4) + facets,
                 texts=[title('SERIF', z, ink, w / 2, ty, w * .72, tracking=.10, caps=True), date('NUMBERS', 'SANS', ds, gold, w / 2, below(ty, 'SERIF', z * .8, ds), w * .5, tracking=.22)])

# ------------------------------------------------------------------ ringe
@frame('ringe', 'Two rings', 'Zwei Ringe', ['WEDDING'])
def ringe(w, h):
    """The opening IS the pair of rings: two huge circles, linked, cropped by the edges."""
    paper, ink, g1, g2 = '#E7E3DD', '#2B2A2C', '#B8925A', '#C08478'; u = min(w, h); q = w > h; sq = w == h
    if q: r, (ax, ay), (bx, by) = .300 * w, (.335 * w, .358 * h), (.665 * w, .358 * h)
    elif sq: r, (ax, ay), (bx, by) = .425 * w, (.375 * w, .362 * h), (.625 * w, .362 * h)
    else: r, (ax, ay), (bx, by) = .492 * w, (.415 * w, .272 * h), (.585 * w, .528 * h)
    # union outline of both circles through their two crossing points
    d = math.dist((ax, ay), (bx, by)); mx, my = (ax + bx) / 2, (ay + by) / 2; ux, uy = (bx - ax) / d, (by - ay) / d
    def union(R):
        k = math.sqrt(R * R - d * d / 4); p1, p2 = (mx + uy * k, my - ux * k), (mx - uy * k, my + ux * k)
        return f'M{p1[0]:.1f},{p1[1]:.1f}A{R:.1f},{R:.1f} 0 1 0 {p2[0]:.1f},{p2[1]:.1f}A{R:.1f},{R:.1f} 0 1 0 {p1[0]:.1f},{p1[1]:.1f}Z', p1, p2
    hole, p1, p2 = union(r); R = r + .020 * u; sw = .0062 * u
    ring = lambda X, Y, c, k=R, s=sw: circle(X, Y, k, 'none', f'stroke="{c}" stroke-width="{s:.1f}"')
    lines = ring(ax, ay, g1) + ring(bx, by, g2)
    # inside the photo each ring goes on for a moment and fades before it reaches anybody's face
    if q or sq: gr = lambda i, c: f'<linearGradient id="{i}" gradientUnits="userSpaceOnUse" x1="0" y1="{p2[1] - .14 * u:.1f}" x2="0" y2="{p2[1] - .03 * u:.1f}"><stop offset="0" stop-color="{c}" stop-opacity="0"/><stop offset="1" stop-color="{c}"/></linearGradient>'
    else: gr = lambda i, c: f'<linearGradient id="{i}" gradientUnits="userSpaceOnUse" x1="0" y1="0" x2="{w}" y2="0"><stop offset=".03" stop-color="{c}"/><stop offset=".15" stop-color="{c}" stop-opacity="0"/><stop offset=".85" stop-color="{c}" stop-opacity="0"/><stop offset=".97" stop-color="{c}"/></linearGradient>'
    inner = gr('ra', '#E9C88F') + gr('rb', '#EBB3A6') + clip('inside', hole, ring(ax, ay, 'url(#ra)') + ring(bx, by, 'url(#rb)'))
    X0, X1 = max(0, min(ax, bx) - r), min(w, max(ax, bx) + r); Y0, Y1 = max(0, min(ay, by) - r), max(ay, by) + r
    z = (.082 if q else .080 if sq else .096) * u; ds = .024 * u; ty = h - (.083 if q or sq else .100) * u
    return Frame(window=(X0, Y0, X1 - X0, Y1 - Y0), hole=hole, paper=paper, under=lines, over=inner,
                 texts=[title('SANS', z, ink, w / 2, ty, w * .8, tracking=.02), date('NUMBERS', 'SANS', ds, '#8C6A3C', w / 2, below(ty, 'SANS', z, ds, .6), w * .5, tracking=.22)])

# ------------------------------------------------------------------ rosen
def petal(x, y, a, R, wd, fill, sh):
    ca, sa = math.cos(a), math.sin(a); f = lambda k, dy: (lambda p, v: f'{x + (p * ca - v * wd * sa) * R * k:.1f},{y + (p * sa + v * wd * ca) * R * k + dy:.1f}')
    def d(g): return f'M{g(0, 0)}C{g(.15, -.62)} {g(.66, -.98)} {g(.93, -.50)}C{g(1.05, -.26)} {g(.99, -.10)} {g(1.0, .04)}C{g(1.03, .20)} {g(1.03, .34)} {g(.90, .54)}C{g(.62, .95)} {g(.15, .60)} {g(0, 0)}Z'
    return f'<path fill="{sh}" fill-opacity=".20" d="{d(f(1.035, R * .025))}"/><path fill="{fill}" d="{d(f(1, 0))}"/>'
def rose(x, y, R, seed, rows, sh='#3A0D18'):
    """An open cut-paper rose: rows of wide petals, each row smaller, turned and in the next tone; a curled heart."""
    r = random.Random(seed); o = ''; turn = r.uniform(0, 360)
    for k, (size, n, tones) in enumerate(rows):
        order = list(range(n)); order = order[::2] + order[1::2]
        for i in order: o += petal(x + r.uniform(-.02, .02) * R, y + r.uniform(-.02, .02) * R, math.radians(turn + i * 360 / n + r.uniform(-7, 7)), R * size * r.uniform(.94, 1.05), r.uniform(.92, 1.12) * 3.6 / n * 1.18, tones[i % len(tones)], sh)
        turn += 180 / n + r.uniform(-9, 9)
    return o

@frame('rosen', 'Paper roses', 'Papierrosen', ['WEDDING', 'BIRTHDAY'])
def rosen(w, h):
    """Three oversized cut-paper roses fill one corner, a single one answers from the opposite edge."""
    paper, ink = '#4B1322', '#F9E4DC'; u = min(w, h); q = w > h; sq = w == h
    blush, rosy, dusk, wine, deep = ['#F6DAD0', '#F1CABF'], ['#E9B0A6', '#E2A096'], ['#D07F7C', '#C46F70'], ['#A33F50', '#93344A'], ['#7A2238', '#6A1B31']
    big = [(1, 6, blush), (.80, 6, blush[1:] + rosy[:1]), (.60, 5, rosy), (.43, 5, dusk), (.27, 4, wine), (.14, 3, deep)]
    mid = [(1, 6, dusk), (.78, 5, dusk[1:] + wine[:1]), (.56, 5, wine), (.34, 3, deep)]
    small = [(1, 5, wine), (.74, 5, wine[1:] + deep[:1]), (.48, 4, deep), (.26, 3, dusk)]
    m = .052 * u; foot = (.215 if q or sq else .26) * u; x, y, a, b = m, m, w - 2 * m, h - m - foot
    L = [('#8C3A4A', '#742C3E'), ('#6E2437', '#5E1B2E')]
    def lf(X, Y, deg, l, t=0): return leaf(X * u, Y * u, math.radians(deg), l * u, .30, .05, *L[t])
    gl = lf(.30, .10, 4, .24) + lf(.27, .15, 34, .16, 1) + lf(.10, .30, 88, .24) + lf(.14, .30, 58, .19, 1)
    s = 1 if q else .92
    R1, R2, R3 = rose(.085 * u * s, .10 * u * s, .215 * u * s, 5, big), rose(.325 * u * s, .015 * u, .135 * u * s, 8, mid), rose(.012 * u, .345 * u * s, .125 * u * s, 3, small)
    ex, ey = w - .01 * u, h - (.05 if q or sq else .07) * u
    end = leaf(ex - .06 * u, ey - .05 * u, math.radians(212), .17 * u, .30, .05, *L[0]) + leaf(ex - .02 * u, ey - .08 * u, math.radians(256), .18 * u, .30, -.05, *L[1]) + rose(ex, ey, .135 * u, 12, big[:1] + big[2:])
    z = (.112 if q or sq else .13) * u; ty = y + b + (.118 if q or sq else .145) * u; ds = .025 * u; tx = x + .004 * u
    return Frame(window=(x, y, a, b), paper=paper, over=drop(gl, u, .25) + R3 + R2 + R1 + end,
                 texts=[title('DISPLAY', z, ink, tx, ty, w - tx - .26 * u, 'start'), date('CAPITALS', 'SANS', ds, '#E2A096', tx + .004 * u, below(ty, 'DISPLAY', z, ds), w * .5, 'start', tracking=.18)])
