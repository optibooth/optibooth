"""Stems, leaves and buds of the botanical frames."""
from kit import *

def mix(a, b, t):
    p = lambda c: [int(c[i:i + 2], 16) for i in (1, 3, 5)]
    return '#' + ''.join(f'{round(x + (y - x) * t):02X}' for x, y in zip(p(a), p(b)))

def spline(pts, n=40):
    """Points on a Catmull-Rom curve: [(x, y, angle)], evenly spread over its length."""
    P = [(2 * pts[0][0] - pts[1][0], 2 * pts[0][1] - pts[1][1])] + list(pts) + [(2 * pts[-1][0] - pts[-2][0], 2 * pts[-1][1] - pts[-2][1])]
    c = []
    for i in range(1, len(P) - 2):
        a, b, d, e = P[i - 1:i + 3]
        for j in range(60):
            t = j / 60; c.append(tuple(.5 * (2 * b[m] + (d[m] - a[m]) * t + (2 * a[m] - 5 * b[m] + 4 * d[m] - e[m]) * t * t + (3 * b[m] - a[m] - 3 * d[m] + e[m]) * t ** 3) for m in (0, 1)))
    c.append(pts[-1]); L = [0]
    for p, r in zip(c, c[1:]): L.append(L[-1] + math.dist(p, r))
    def at(t):
        s = min(max(t, 0), 1) * L[-1]; i = max(1, next((i for i, l in enumerate(L) if l >= s), len(L) - 1)); f = (s - L[i - 1]) / ((L[i] - L[i - 1]) or 1)
        p, r = c[i - 1], c[i]; return p[0] + (r[0] - p[0]) * f, p[1] + (r[1] - p[1]) * f, math.atan2(r[1] - p[1], r[0] - p[0])
    return at, L[-1]

def stem(at, w0, w1, color, n=36):
    l, r = [], []
    for i in range(n + 1):
        x, y, a = at(i / n); t = (w0 + (w1 - w0) * i / n) / 2; l.append((x - math.sin(a) * t, y + math.cos(a) * t)); r.append((x + math.sin(a) * t, y - math.cos(a) * t))
    return f'<path fill="{color}" d="M' + 'L'.join(f'{x:.1f},{y:.1f}' for x, y in l + r[::-1]) + 'Z"/>'

def leaf(x, y, a, length, wide, bend, light, dark, kind='lance'):
    """One flat leaf from its stalk (x, y) in direction a: two tones meet in a curved midrib. bend sweeps the tip sideways."""
    ca, sa = math.cos(a), math.sin(a); s0 = .10 if kind == 'lance' else .13
    g = lambda u, v: f'{x + (u * ca - v * sa) * length:.1f},{y + (u * sa + v * ca) * length:.1f}'
    B = lambda u: bend * u * u   # midrib
    if kind == 'lance': k1, k2, top = (.30, 1.0), (.68, .80), 1.0
    else: k1, k2, top = (.16, 1.18), (.92, 1.22), 1.0
    def half(side, fill):
        return f'<path fill="{fill}" d="M{g(s0, B(s0))} C{g(k1[0], B(k1[0]) + side * wide * k1[1])} {g(k2[0], B(k2[0]) + side * wide * k2[1])} {g(top, B(top))} Q{g(.55, B(.55) - bend * .2)} {g(s0, B(s0))}Z"/>'
    return f'<path d="M{g(0, 0)} L{g(s0 * 1.3, B(s0))}" stroke="{dark}" stroke-width="{max(1.6, length * .022):.1f}" stroke-linecap="round"/>' + half(1, light) + half(-1, dark)

def sprig(pts, seed, n, size, tones, kind='lance', wide=.17, thick=6, start=.08, open_=58, stemc=None):
    """Leaves on a curved stem: uneven gaps, sides that do not strictly alternate, some turned away (narrow), smaller and closer to the tip."""
    r = random.Random(seed); at, total = spline(pts); back, front = '', ''; side = r.choice((-1, 1)); t = start; g = (1 - start) / n; free = {-1: -9, 1: -9}; last = None
    while t < .965:
        f = (t - start) / (1 - start); x, y, a = at(t)
        grow = (.62 + .9 * f) if f < .42 else 1.0 - .62 * ((f - .42) / .58) ** 1.3
        l = size * grow * r.uniform(.78, 1.16); turned = r.random() < .26; wd = wide * (r.uniform(.42, .6) if turned else r.uniform(.88, 1.12))
        if t * total < free[side]: side = -side
        if t * total < free[side]: t += g * .3; continue
        free[side] = t * total + l * wd * (2.1 if kind == 'round' else 1.5)
        ang = math.radians((open_ - 30 * f) * r.uniform(.62, 1.28)); bend = side * r.uniform(-.20, .06)
        last = r.choice([c for c in tones if c != last]); lt, dk = last; body = leaf(x, y, a + side * ang, l, wd, bend, *((lt, dk) if side > 0 else (dk, lt)), kind)
        if r.random() < .35: back += body
        else: front += body
        if r.random() < .84: side = -side
        t += g * r.uniform(.5, 1.45) * (1.15 - .45 * f)
    x, y, a = at(.985); lt, dk = tones[0]
    return back + stem(at, thick, thick * .28, stemc or tones[-1][1]) + front + leaf(x, y, a + .12, size * .46, wide * .85, -.08, lt, dk, kind)

def buds(pts, seed, n, reach, r0, colors, line, thick=3):
    """A loose filler twig: hair-thin side stalks, each ends in a small bud."""
    r = random.Random(seed); at, _ = spline(pts); o = stem(at, thick, thick * .5, line); side = 1; t = .3
    while t < 1:
        x, y, a = at(t); l = reach * r.uniform(.45, 1.1) * (1.15 - .6 * t); b = a + side * math.radians(r.uniform(22, 58)); X, Y = x + l * math.cos(b), y + l * math.sin(b)
        mx, my = x + l * .55 * math.cos(a + side * .15), y + l * .55 * math.sin(a + side * .15); e = r0 * r.uniform(.6, 1.2)
        o += f'<path d="M{x:.1f},{y:.1f} Q{mx:.1f},{my:.1f} {X:.1f},{Y:.1f}" fill="none" stroke="{line}" stroke-width="{thick * .6:.1f}"/><ellipse cx="{X:.1f}" cy="{Y:.1f}" rx="{e * 1.25:.1f}" ry="{e * .9:.1f}" fill="{r.choice(colors)}" transform="rotate({math.degrees(b):.0f} {X:.1f} {Y:.1f})"/>'
        side = -side; t += .7 / n * r.uniform(.6, 1.4)
    x, y, a = at(1); return o + f'<circle cx="{x:.1f}" cy="{y:.1f}" r="{r0 * .8:.1f}" fill="{colors[0]}"/>'
