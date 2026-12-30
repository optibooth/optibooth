"""Group neutral: seven frames for every event. Typography and paper do the work."""
from kit import *

def tilt_d(x, y, w, h, deg, cx, cy):
    """Rectangle turned around (cx, cy) as path data and its bounding box."""
    a = math.radians(deg); c, s = math.cos(a), math.sin(a)
    P = [(cx + (p - cx) * c - (q - cy) * s, cy + (p - cx) * s + (q - cy) * c) for p, q in ((x, y), (x + w, y), (x + w, y + h), (x, y + h))]
    X, Y = [p[0] for p in P], [p[1] for p in P]
    return 'M' + 'L'.join(f'{p:.1f},{q:.1f}' for p, q in P) + 'Z', (min(X), min(Y), max(X) - min(X), max(Y) - min(Y))
def spot(x, y, deg, cx, cy):
    a = math.radians(deg); c, s = math.cos(a), math.sin(a); return cx + (x - cx) * c - (y - cy) * s, cy + (x - cx) * s + (y - cy) * c

# ------------------------------------------------------------------ magazin: the headline stands on the photo's edge
@frame('magazin', 'Magazine', 'Magazin', ALL)
def magazin(w, h):
    u = min(w, h); q = w > h
    x = .115 * u if q else .098 * w; y = (.222 if q else .196) * h if w >= h else .138 * h
    size = .30 * u; d = .030 * u; cx = x * .5 + d * .36
    return Frame(window=(x, y, w - x, h - y), paper='#F5F2EC', texts=[
        title('DISPLAY', size, '#1D1B19', x - .004 * u, y + .001 * u, w - x - .06 * u, 'start', caps=True),
        date('NUMBERS', 'SANS', d, '#1D1B19', cx, h - .06 * u, h * .6, 'start', tracking=.14, rotate=-90)])

# ------------------------------------------------------------------ analog: an instant print on a second one, date burnt into the film
@frame('analog', 'Instant print', 'Sofortbild', ALL)
def analog(w, h):
    u = min(w, h); pw, ph = w - .062 * u, h - .062 * u; x, y = (w - pw) / 2, (h - ph) / 2 - .004 * u; T = -1.0; cx, cy = w / 2, h / 2
    b = .036 * u; lip = .166 * u; ix, iy, iw, ih = x + b, y + b, pw - 2 * b, ph - b - lip
    hole, win = tilt_d(ix, iy, iw, ih, T, cx, cy); card = rrect_d(x, y, pw, ph, round(.008 * u, 1))
    under = rot(shadow(card, .020 * u, .003 * u, .24) + path(card, '#F1E9DA'), 1.6 if w >= h else 1.5, cx, cy) + rot(shadow(card, .020 * u, .003 * u, .27) + path(card, '#FCFAF4'), T, cx, cy)
    over = (f'<clipPath id="anA"><path d="{hole}"/></clipPath>'
            '<radialGradient id="anV" cx=".5" cy=".45" r=".75"><stop offset=".62" stop-color="#1A0E08" stop-opacity="0"/><stop offset="1" stop-color="#1A0E08" stop-opacity=".42"/></radialGradient>'
            f'<radialGradient id="anC" gradientUnits="userSpaceOnUse" cx="0" cy="0" r="1" gradientTransform="translate({win[0] + win[2]:.0f} {win[1] + win[3]:.0f}) scale({.52 * u:.0f} {.30 * u:.0f})"><stop offset="0" stop-color="#1A0E08" stop-opacity=".78"/><stop offset=".5" stop-color="#1A0E08" stop-opacity=".46"/><stop offset="1" stop-color="#1A0E08" stop-opacity="0"/></radialGradient>'
            f'<g clip-path="url(#anA)">{rect(*[round(v, 1) for v in win], "url(#anV)")}{rect(*[round(v, 1) for v in win], "url(#anC)")}</g>' + path(hole, 'none', f'stroke="#2A1A10" stroke-opacity=".30" stroke-width="{.0022 * u:.1f}"'))
    tx, ty = spot(ix + .02 * u, y + ph - lip * .30, T - .4, cx, cy); sx, sy = spot(ix + iw - .045 * u, iy + ih - .042 * u, T, cx, cy)
    return Frame(window=win, hole=hole, paper='#D9C8AE', under=under, over=over, texts=[
        title('HAND', .128 * u, '#3A2F28', tx, ty, iw * .93, 'start', rotate=T - .5),
        date('STAMP', 'STAMP', .048 * u, '#FF8C35', sx, sy, iw * .5, 'end', rotate=T)])

# ------------------------------------------------------------------ filmstreifen: a strip of negative on the light table
DIGIT = {'2': 'M0,2.6C0,1 1.1,0 2.6,0C4.2,0 5.2,1 5.2,2.5C5.2,4.4 3.4,5.7 0,9H5.4', '4': 'M4,9V0L0,6.2H5.6', 'A': 'M0,9L2.8,0L5.6,9M1,6H4.6', '3': 'M.3,1.4C.9,.4 1.7,0 2.7,0C4.1,0 5,.9 5,2.2C5,3.5 4,4.3 2.4,4.3C4.2,4.3 5.3,5.2 5.3,6.6C5.3,8.1 4.1,9 2.6,9C1.4,9 .5,8.5 0,7.5', '5': 'M4.8,0H1L.5,4.1C1.1,3.6 1.8,3.4 2.6,3.4C4.2,3.4 5.3,4.5 5.3,6.1C5.3,7.8 4.2,9 2.5,9C1.4,9 .5,8.5 0,7.6'}
def marks(s, x, y, size, color, deg):
    k = size / 9; o = ''.join(f'<path d="{DIGIT[c]}" transform="translate({i * 8.2} 0)" fill="none" stroke="{color}" stroke-width="1.25" stroke-linecap="round" stroke-linejoin="round"/>' for i, c in enumerate(s))
    return f'<g transform="translate({x:.1f} {y:.1f}) rotate({deg}) scale({k:.3f})">{o}</g>'

@frame('filmstreifen', 'Film strip', 'Filmstreifen', ALL)
def filmstreifen(w, h):
    u = min(w, h); q = w > h; side = .116 * u; foot = (.170 if w >= h else .180) * u; top = .040 * u
    base, amber, light = '#171210', '#F2A03D', '#F4ECDD'
    x, y, a, b = side, top, w - 2 * side, h - top - foot; r = .012 * u
    pitch = h / round(h / (.083 * u)); hw, hh = .050 * u, .036 * u; u_ = ''
    d = ''.join(rrect_d(X, (i + .5) * pitch - hh / 2 + pitch * .22, hw, hh, round(.009 * u, 1)) for i in range(-1, round(h / pitch) + 1) for X in (.018 * u, w - .018 * u - hw))
    u_ += path(d, light)
    # neighbours on the strip: only the edge of the previous and the next picture
    u_ += path(rrect_d(x, h - .017 * u, a, .06 * u, r), '#2F4F52') + path(rrect_d(x, -.05 * u, a, .062 * u, r), '#7A5236')
    m = side - (side - .018 * u - hw) / 2 ; z = .020 * u
    u_ += marks('24A', m + z / 2, h * .13, z, amber, 90)
    X = w - m; u_ += path(f'M{X - z * .45:.1f},{h * .30:.1f}h{z * .9:.1f}l{-z * .45:.1f},{z * 1.0:.1f}Z', amber) + marks('24', X + z / 2, h * .335, z, amber, 90)
    rnd = random.Random(4); Y = h * .62
    for _ in range(13): t = rnd.choice((.10, .10, .2, .3)) * z; u_ += rect(round(X - z * .5, 1), round(Y, 1), round(z, 1), round(t * 1.6, 1), amber); Y += t * 1.6 + rnd.choice((.2, .3, .45)) * z
    return Frame(window=(x, y, a, b), hole=rrect_d(x, y, a, b, round(r, 1)), paper=base, under=u_, texts=[
        title('STAMP', .092 * u, amber, x + .012 * u, h - .058 * u, a - .024 * u, 'start', caps=True),
        date('NUMBERS', 'STAMP', .027 * u, amber, m - .009 * u, h * .56, h * .3, 'start', rotate=90)])

# ------------------------------------------------------------------ passepartout: gallery mat, bevel cut, caption
@frame('passepartout', 'Gallery mat', 'Passepartout', ALL)
def passepartout(w, h):
    u = min(w, h); q = w > h; m = (.082 if q else .075) * u; foot = (.160 if w >= h else .195) * u; e = .0085 * u
    x, y, a, b = m, m, w - 2 * m, h - m - foot; mat = '#3E4A41'; X, Y, A, B = x - e, y - e, a + 2 * e, b + 2 * e
    P = lambda *p: 'M' + 'L'.join(f'{i:.1f},{j:.1f}' for i, j in p) + 'Z'
    # bevel: four slanted faces of the ivory core, light from above left
    o = path(P((X, Y), (X + A, Y), (x + a, y), (x, y)), '#C9C0AC') + path(P((X, Y), (x, y), (x, y + b), (X, Y + B)), '#D9D1BF') + path(P((X + A, Y), (X + A, Y + B), (x + a, y + b), (x + a, y)), '#F3ECDD') + path(P((X, Y + B), (x, y + b), (x + a, y + b), (X + A, Y + B)), '#FFFAEE')
    # gold line with notched corners
    g = .026 * u; n = .020 * u; L, T, R, D = x - g, y - g, x + a + g, y + b + g
    o += path(f'M{L + n:.1f},{T:.1f}H{R - n:.1f}A{n:.1f},{n:.1f} 0 0 0 {R:.1f},{T + n:.1f}V{D - n:.1f}A{n:.1f},{n:.1f} 0 0 0 {R - n:.1f},{D:.1f}H{L + n:.1f}A{n:.1f},{n:.1f} 0 0 0 {L:.1f},{D - n:.1f}V{T + n:.1f}A{n:.1f},{n:.1f} 0 0 0 {L + n:.1f},{T:.1f}Z', 'none', f'stroke="#C6A768" stroke-width="{.0026 * u:.1f}"')
    base = h - (.048 if w >= h else .064) * u; s = .022 * u
    sh = '<linearGradient id="ppT" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#0E120F" stop-opacity=".42"/><stop offset="1" stop-color="#0E120F" stop-opacity="0"/></linearGradient><linearGradient id="ppL" x1="0" y1="0" x2="1" y2="0"><stop offset="0" stop-color="#0E120F" stop-opacity=".34"/><stop offset="1" stop-color="#0E120F" stop-opacity="0"/></linearGradient>'
    sh += path(rect_d(x, y, a, s), 'url(#ppT)') + path(rect_d(x, y, s * .8, b), 'url(#ppL)')   # the mat's shadow on the picture
    return Frame(window=(x, y, a, b), paper=mat, under=o, over=sh, texts=[
        title('SERIF', .072 * u, '#F6F0E2', x, base, a * (.74 if q else .70), 'start'),
        date('NUMBERS', 'SANS', .025 * u, '#D3B87E', x + a, base, a * .26, 'end', tracking=.10)])

# ------------------------------------------------------------------ farbflaechen: Bauhaus blocks
@frame('farbflaechen', 'Color blocks', 'Farbflächen', ALL)
def farbflaechen(w, h):
    u = min(w, h); q = w > h; c = round((.180 if q else .140) * u); f = round((.185 if q else .150) * u); y1 = h - f; R = round((.30 if q else .34) * u)
    red, blue, yel, cream, ink = '#D9432F', '#23418F', '#F2B52B', '#F2E9D8', '#1C1A1C'
    hole = f'M{c},0H{w}V{y1 - R}A{R},{R} 0 0 1 {w - R},{y1}H{c}Z'
    foot = y1 if q else y1 - c                                                # the quarter circle's tile: in the band (wide) or on top of it
    b1, b2 = round(foot * .50), round(foot * .79); s = c // 2; k = f if q else c
    o = rect(0, 0, c, foot + 1, yel) + rect(0, 0, c, b2, cream) + rect(0, 0, c, b1, blue) + rect(0, foot, c, k, ink) + path(f'M0,{foot + k}V{foot + k - c}A{c},{c} 0 0 1 {c},{foot + k}Z', cream if q else red)
    o += path(f'M{w - R},{y1 - R}H{w}V{h if q else y1}H{w - R}Z', red)
    over = path(f'M{c},{b2 - 2 * s}A{s},{s} 0 0 1 {c},{b2}Z', red) + path(f'M{c + .5},{b2 - 2 * s}H{c}A{s},{s} 0 0 0 {c},{b2}h.5Z', ink)
    x = c + .035 * u if q else .045 * u; d = .034 * u
    return Frame(window=(c, 0, w - c, y1), hole=hole, paper=cream, under=o, over=over, texts=[
        title('SANS', (.110 if q else .088) * u, ink, x, h - f * .35, (w - R - .045 * u if q else w - .045 * u) - x, 'start'),
        date('NUMBERS', 'SANS', d, cream, c * .5 + d * .35, .045 * u, b1 - .09 * u, 'end', tracking=.08, rotate=-90)])

# ------------------------------------------------------------------ briefmarke: a stamp on an envelope
def perf(x, y, w, h, p):
    """Perforated edge: half round bites, whole teeth at the corners."""
    nx, ny = round(w / p), round(h / p); o = f'M{x:.1f},{y:.1f}'
    for n, L, (dx, dy) in ((nx, w, (1, 0)), (ny, h, (0, 1)), (nx, w, (-1, 0)), (ny, h, (0, -1))):
        s = L / n; r = s * .29; g = s / 2 - r; ln = f'l{dx * g:.2f},{dy * g:.2f}'
        o += (ln + f'a{r:.2f},{r:.2f} 0 0 0 {dx * 2 * r:.2f},{dy * 2 * r:.2f}' + ln) * n
    return o + 'Z'

@frame('briefmarke', 'Postage stamp', 'Briefmarke', ALL)
def briefmarke(w, h):
    u = min(w, h); q = w > h; env, white, navy, red = '#B9CBD6', '#FBF8F1', '#22324F', '#D2452F'
    l, t, r, b = .060 * u, .052 * u, .030 * u, .034 * u; X, Y, A, B = l, t, w - l - r, h - t - b
    m = .036 * u; foot = (.140 if w >= h else .190) * u; x, y, a, c = X + m, Y + m, A - 2 * m, B - m - foot
    d = perf(X, Y, A, B, .036 * u)
    under = shadow(d, .012 * u, .003 * u, .25, '#14202E') + path(d, white)
    # postmark: rings cropped by the corner, waves run over the stamp's upper edge
    cx, cy, R = .118 * u, .098 * u, .125 * u; S = lambda k: f'stroke="{red}" stroke-width="{k * u:.1f}" stroke-linecap="round"'
    o = circle(cx, cy, R, 'none', S(.0052)) + circle(cx, cy, R * .64, 'none', S(.0034))
    for i in range(24):
        an = math.tau * i / 24; o += path(f'M{cx + math.cos(an) * R * .76:.1f},{cy + math.sin(an) * R * .76:.1f}L{cx + math.cos(an) * R * .88:.1f},{cy + math.sin(an) * R * .88:.1f}', 'none', S(.0042)) if i % 6 else ''
    for i in (-1, 0, 1): L = R * (.34 if i else .46); o += path(f'M{cx - L:.1f},{cy + i * R * .22:.1f}h{2 * L:.1f}', 'none', S(.0046))
    wl = .105 * u
    for i in range(5):
        yy = cy + (i - 2) * .026 * u; x0 = cx + math.sqrt(R * R - (yy - cy) ** 2) + .012 * u; n = (5, 6, 6, 5, 4)[i]
        o += path(f'M{x0:.1f},{yy:.1f}q{wl / 4:.1f},{-.020 * u:.1f} {wl / 2:.1f},0' + f't{wl / 2:.1f},0' * (2 * n - 1), 'none', S(.0046))
    return Frame(window=(x, y, a, c), paper=env, under=under, over=f'<g opacity=".88">{rot(o, -5, cx, cy)}</g>', texts=[
        title('DISPLAY', (.088 if w != h else .080) * u, navy, x, Y + B - foot * (.34 if w >= h else .47), a * (.76 if q else .72 if w == h else 1), 'start'),
        date('NUMBERS', 'SANS', .026 * u, red, x + a if w >= h else x + .003 * u, Y + B - foot * (.34 if w >= h else .185), a * .22, 'end' if w >= h else 'start', tracking=.08)])

# ------------------------------------------------------------------ untertitel: only type, like the last still of a film
@frame('untertitel', 'Film title', 'Filmtitel', ALL)
def untertitel(w, h):
    u = min(w, h); H = .46 * u; k = '#0C0D10'
    o = f'<linearGradient id="utG" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="{k}" stop-opacity="0"/><stop offset=".25" stop-color="{k}" stop-opacity=".10"/><stop offset=".5" stop-color="{k}" stop-opacity=".40"/><stop offset=".75" stop-color="{k}" stop-opacity=".74"/><stop offset="1" stop-color="{k}" stop-opacity=".88"/></linearGradient>' + rect(0, round(h - H, 1), w, round(H, 1), 'url(#utG)')
    return Frame(over=o, texts=[title('SANS', .076 * u, '#FFFFFF', w / 2, h - .108 * u, w - .12 * u, tracking=.22, caps=True),
        date('NUMBERS', 'SANS', .024 * u, '#E9E2D3', w / 2, h - .052 * u, w * .5, tracking=.16)])
