"""Vector decor for the bundled frames (own artwork): fir trees, gifts, baubles, garland as SVG."""
import math
import random

RED, RED_D = "#C8322F", "#9E2224"
GREEN, GREEN_D = "#2F7D4F", "#1F5C3A"
GOLD, GOLD_D = "#E9B949", "#C48F28"
CREAM, SNOW, SNOW_D = "#FFF4DF", "#FFFFFF", "#DCE8EE"
BLUE, BLUE_D = "#3E7C99", "#2B5C74"
BROWN = "#7A4B2A"


def svg(w, h, body):
    return f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}">{body}</svg>'


def tree(seed=0):
    """Three-tier fir with snow caps, 400x560; the right half is shaded."""
    light, dark = [(GREEN, GREEN_D), ("#3B8E5C", "#27694A"), ("#28694A", "#1A4C35")][seed % 3]
    o = [f'<rect x="176" y="480" width="48" height="80" rx="8" fill="{BROWN}"/>']
    for i, (top, bottom, half) in enumerate(((250, 500, 185), (135, 360, 145), (30, 225, 105))):
        n, x0 = 6, 200 - half
        step = 2 * half / n
        hem = "".join(f"Q{x0 + step * (k + .5):.1f},{bottom + 26} {x0 + step * (k + 1):.1f},{bottom} " for k in range(n))
        shape = f"M200,{top} L{x0},{bottom} {hem}Z"
        o.append(f'<clipPath id="t{i}"><path d="{shape}"/></clipPath><path fill="{light}" d="{shape}"/>'
                 f'<rect x="200" y="{top}" width="{half}" height="{bottom - top + 30}" fill="{dark}" clip-path="url(#t{i})"/>')
    top, cy, cx = 26, 100, 38
    o.append(f'<path fill="{SNOW}" d="M200,{top} L{200 - cx},{cy} q{cx * .3:.1f},22 {cx * .62:.1f},2 '
             f'q{cx * .38:.1f},30 {cx * .76:.1f},0 q{cx * .32:.1f},20 {cx * .62:.1f},-2 Z"/>')
    if seed % 3 == 0:
        pts = " ".join(f"{200 + r * math.sin(a):.1f},{30 - r * math.cos(a):.1f}"
                       for i in range(10) for a in [i * math.pi / 5] for r in [30 if i % 2 == 0 else 13])
        o.append(f'<polygon points="{pts}" fill="{GOLD}"/>')
    for x, y, c in ((150, 300, RED), (235, 330, GOLD), (125, 445, GOLD), (205, 440, RED), (280, 455, CREAM), (175, 195, GOLD), (228, 205, RED)):
        o.append(f'<circle cx="{x}" cy="{y}" r="12" fill="{c}"/>')
    return svg(400, 580, f'<g transform="translate(0,4)">{"".join(o)}</g>')


def gift(w, h, body, shade, ribbon, ribbon_d, pattern=None):
    """One parcel with lid and bow; bow sits in the top 90 units."""
    y, lid, cx, rw = 90, 46, w / 2, w * .15
    o = [f'<rect x="10" y="{y + lid - 6}" width="{w - 20}" height="{h - lid + 6}" rx="10" fill="{body}"/>',
         f'<path d="M{w * .72},{y + lid} H{w - 10} V{y + h - 10} a10,10 0 0 1 -10,10 H{w * .72} Z" fill="{shade}"/>']
    if pattern == "dots":
        o += [f'<circle cx="{x}" cy="{yy}" r="9" fill="{CREAM}" fill-opacity=".85"/>'
              for i, yy in enumerate(range(y + lid + 34, y + h - 14, 46)) for x in range(38 + (i % 2) * 28, w - 26, 56)
              if abs(x - cx) > rw * .5 + 12]
    if pattern == "stripes":
        o += [f'<rect x="{x}" y="{y + lid}" width="16" height="{h - lid}" fill="{CREAM}" fill-opacity=".8"/>'
              for x in range(30, w - 34, 44) if abs(x + 8 - cx) > rw * .5 + 12]
    o += [f'<rect x="{cx - rw / 2}" y="{y + lid}" width="{rw}" height="{h - lid}" fill="{ribbon}"/>',
          f'<rect x="0" y="{y}" width="{w}" height="{lid}" rx="10" fill="{body}"/>',
          f'<rect x="0" y="{y + lid - 9}" width="{w}" height="9" fill="{shade}"/>',
          f'<rect x="{cx - rw / 2 - 3}" y="{y}" width="{rw + 6}" height="{lid}" fill="{ribbon}"/>']
    for s in (-1, 1):
        o.append(f'<path fill="{ribbon}" d="M{cx},{y - 4} C{cx + s * 30},{y - 90} {cx + s * 112},{y - 88} {cx + s * 100},{y - 34} '
                 f'C{cx + s * 92},{y + 2} {cx + s * 40},{y + 4} {cx},{y - 4} Z"/>')
        o.append(f'<path fill="{ribbon_d}" d="M{cx + s * 12},{y - 14} C{cx + s * 34},{y - 58} {cx + s * 78},{y - 62} {cx + s * 74},{y - 34} '
                 f'C{cx + s * 68},{y - 14} {cx + s * 36},{y - 10} {cx + s * 12},{y - 14} Z"/>')
    o.append(f'<rect x="{cx - 20}" y="{y - 28}" width="40" height="34" rx="12" fill="{ribbon}"/>')
    return svg(w, y + h, "".join(o))


GIFTS = [
    (300, 230, RED, RED_D, GOLD, GOLD_D, None),
    (230, 330, GREEN, GREEN_D, CREAM, "#E3CFA6", "dots"),
    (340, 180, GOLD, GOLD_D, RED, RED_D, "stripes"),
    (260, 270, BLUE, BLUE_D, CREAM, "#E3CFA6", None),
    (290, 200, CREAM, "#E8D5AE", GREEN, GREEN_D, None),
    (220, 290, RED, RED_D, CREAM, "#E3CFA6", "stripes"),
]


def baubles():
    """Three baubles on strings from the top edge, 620x900."""
    o = []
    for x, drop, r, c, d in ((120, 420, 100, RED, RED_D), (330, 640, 125, GOLD, GOLD_D), (520, 330, 85, GREEN, GREEN_D)):
        cy = drop + r + 30
        o += [f'<path d="M{x},0 V{drop}" stroke="{GOLD_D}" stroke-width="7"/>',
              f'<circle cx="{x}" cy="{drop}" r="13" fill="none" stroke="{GOLD_D}" stroke-width="7"/>',
              f'<rect x="{x - 24}" y="{drop + 12}" width="48" height="32" rx="7" fill="{GOLD}"/>',
              f'<circle cx="{x}" cy="{cy}" r="{r}" fill="{d}"/>',
              f'<path fill="{c}" d="M{x - r},{cy} a{r},{r} 0 0 1 {1.72 * r},-{r * .7:.1f} a{r * 1.15:.1f},{r * 1.15:.1f} 0 0 1 -{1.05 * r:.1f},{1.66 * r:.1f} '
              f'a{r},{r} 0 0 1 -{.67 * r:.1f},-{.96 * r:.1f} Z"/>',
              f'<ellipse cx="{x - r * .42}" cy="{cy - r * .42}" rx="{r * .2}" ry="{r * .13}" fill="{SNOW}" fill-opacity=".75" '
              f'transform="rotate(-40 {x - r * .42} {cy - r * .42})"/>']
    return svg(620, 960, "".join(o))


GARLAND_PERIOD = 800


def garland(w=4800, h=520, seed=7):
    """Pine garland along the top edge: needles on a swag curve, berries and warm lights.

    Exactly periodic: for portrait and square photos FrameLayout.endsTile keeps both quarter ends
    and skips 1600 units of the middle, which only stays seamless if 1600 is a multiple of the period.
    """
    rnd = random.Random(seed)
    period, depth, base = GARLAND_PERIOD, 150, 80

    def curve(x):
        t = (x % period) / period
        return base + depth * 4 * t * (1 - t)

    o = []
    for color, count, length in ((GREEN_D, 430, 104), (GREEN, 380, 88), ("#4B9C68", 150, 70)):
        path = []
        for _ in range(count):
            x, a = rnd.uniform(0, period), rnd.uniform(0, 2 * math.pi)
            y, n = curve(x) + rnd.uniform(-20, 20), length * rnd.uniform(.7, 1.1)
            path += [f"M{round(x) + k * period},{y:.0f}l{n * math.cos(a):.0f},{n * .8 * math.sin(a):.0f}"
                     for k in range(-1, w // period + 1)]
        o.append(f'<path d="{"".join(path)}" stroke="{color}" stroke-width="9" stroke-linecap="round" fill="none"/>')
    for i, x in enumerate(range(0, w + 1, period // 4)):
        y = curve(x)
        if i % 2:
            o += [f'<circle cx="{x}" cy="{y + 18:.0f}" r="46" fill="{GOLD}" fill-opacity=".28"/>',
                  f'<circle cx="{x}" cy="{y + 18:.0f}" r="24" fill="#FFE59A"/>']
        else:
            o += [f'<circle cx="{x + dx}" cy="{y + dy:.0f}" r="25" fill="{c}"/><circle cx="{x + dx - 8}" cy="{y + dy - 8:.0f}" r="7" fill="#F0A09A"/>'
                  for dx, dy, c in ((-24, 6, RED), (24, 2, RED), (0, 38, RED_D))]
    return svg(w, h, "".join(o))


def penguin():
    """Waving penguin with red hat and green scarf, 640x860; outline matches the generated figures."""
    ink, body, hi = "#1E2A3A", "#33465E", "#47607E"
    st = f'stroke="{ink}" stroke-width="9" stroke-linejoin="round" stroke-linecap="round"'
    o = [
        # feet
        f'<path {st} fill="#F0962E" d="M205,800 q-62,-6 -72,34 q36,18 70,6 q40,14 76,-6 q-6,-34 -74,-34 Z"/>',
        f'<path {st} fill="#F0962E" d="M385,800 q-62,0 -74,34 q36,20 76,6 q34,12 70,-6 q-10,-40 -72,-34 Z"/>',
        # raised wing (behind the body), resting wing in front
        f'<path {st} fill="{body}" d="M452,470 C520,440 566,372 586,300 C594,268 630,280 626,320 C616,430 548,540 462,580 Z"/>',
        f'<path {st} fill="{body}" d="M295,190 C430,190 492,300 494,480 C498,690 430,818 295,818 C160,818 92,690 96,480 C98,300 160,190 295,190 Z"/>',
        f'<path fill="{hi}" d="M150,360 C122,440 118,560 138,640 C124,540 134,440 168,350 Z"/>',
        # belly and face
        f'<path fill="{SNOW}" d="M295,440 C392,440 424,540 420,630 C414,740 366,796 295,796 C224,796 176,740 170,630 C166,540 198,440 295,440 Z"/>',
        f'<path fill="{SNOW_D}" d="M420,630 C414,740 366,796 295,796 C268,796 244,788 224,772 C330,780 392,700 404,540 C418,570 422,600 420,630 Z"/>',
        f'<path fill="{SNOW}" d="M295,330 C270,262 172,276 172,362 C172,436 238,462 295,462 C352,462 418,436 418,362 C418,276 320,262 295,330 Z"/>',
        f'<path {st} fill="{body}" d="M128,500 C76,540 52,610 62,676 C68,706 98,704 108,680 C128,634 142,590 150,540 Z"/>',
    ]
    for x in (232, 358):
        o += [f'<ellipse cx="{x}" cy="354" rx="23" ry="29" fill="{ink}"/>',
              f'<circle cx="{x + 8}" cy="343" r="9" fill="{SNOW}"/><circle cx="{x - 7}" cy="366" r="4.5" fill="{SNOW}"/>']
    o += [
        f'<ellipse cx="196" cy="404" rx="24" ry="15" fill="#F4A6A0"/><ellipse cx="394" cy="404" rx="24" ry="15" fill="#F4A6A0"/>',
        f'<path {st} fill="#D97C1C" d="M266,400 Q295,448 324,400 Z"/>',
        f'<path {st} fill="#F0962E" d="M246,396 Q295,352 344,396 Q295,424 246,396 Z"/>',
        # scarf
        f'<path {st} fill="{GREEN_D}" d="M372,486 L440,468 L474,640 L404,654 Z"/>',
        f'<path stroke="{CREAM}" stroke-width="14" d="M392,574 L458,560 M398,608 L464,594"/>',
        f'<path {st} fill="{GREEN}" d="M118,446 Q295,540 472,446 Q492,486 476,514 Q295,608 114,514 Q98,486 118,446 Z"/>',
        f'<path stroke="{CREAM}" stroke-width="14" fill="none" d="M190,484 L184,540 M224,494 L220,552 M366,494 L370,552 M400,484 L406,540"/>',
        # hat
        f'<path {st} fill="{RED}" d="M146,262 C140,130 214,62 300,62 C386,62 452,130 444,262 Z"/>',
        f'<path fill="{RED_D}" d="M440,258 C446,140 390,72 318,68 C392,104 402,190 396,258 Z"/>',
        *[f'<path stroke="{RED_D}" stroke-width="7" fill="none" stroke-linecap="round" d="M{x},{y} Q{x + b},{y + 62} {x + b * .4:.0f},224"/>'
          for x, y, b in ((214, 118, -26), (262, 92, -14), (322, 92, 12))],
        f'<rect {st} x="122" y="226" width="346" height="64" rx="32" fill="{CREAM}"/>',
        *[f'<path stroke="#E3CFA6" stroke-width="7" stroke-linecap="round" d="M{x},242 V274"/>' for x in range(160, 450, 36)],
        f'<circle {st} cx="298" cy="52" r="42" fill="{CREAM}"/>',
        f'<path stroke="#E3CFA6" stroke-width="7" stroke-linecap="round" d="M280,44 q10,-12 20,-6 M304,68 q14,0 18,-12"/>',
    ]
    return svg(660, 860, "".join(o))


def gingerbread():
    """Waving gingerbread man with icing and buttons, 700x860."""
    ink, dough, shade, icing = "#6B3A17", "#C27A3A", "#A5622A", "#FFF8EA"
    # one limb/body silhouette from fat round strokes: outline first, dough on top, so joints merge
    limbs = "M350,430 L352,590 M334,470 L150,560 M366,470 L560,330 M330,590 L250,770 M374,590 L456,770"

    def shape(grow, color):
        return (f'<path d="{limbs}" stroke="{color}" stroke-width="{128 + grow}" stroke-linecap="round" fill="none"/>'
                f'<ellipse cx="351" cy="520" rx="{112 + grow / 2}" ry="{138 + grow / 2}" fill="{color}"/>'
                f'<circle cx="350" cy="232" r="{172 + grow / 2}" fill="{color}"/>')

    def zig(x, y, dx, dy, nx, ny, n=6, amp=15):
        """Icing zigzag centred at x,y along (dx,dy) with normal (nx,ny)."""
        pts = [(x + dx * (i / n - .5) + nx * amp * (-1) ** i, y + dy * (i / n - .5) + ny * amp * (-1) ** i) for i in range(n + 1)]
        return "M" + " L".join(f"{a:.0f},{b:.0f}" for a, b in pts)

    ic = f'stroke="{icing}" stroke-width="13" stroke-linecap="round" stroke-linejoin="round" fill="none"'
    o = [shape(20, ink), f'<g transform="translate(0,0)">{shape(0, shade)}</g>',
         f'<g transform="translate(-9,-9)">{shape(-20, dough)}</g>',
         f'<path {ic} d="{zig(168, 551, 50, 100, .9, -.43)}"/>', f'<path {ic} d="{zig(540, 345, 62, 88, .82, -.57)}"/>',
         f'<path {ic} d="{zig(268, 728, 108, 46, -.4, .92)}"/>', f'<path {ic} d="{zig(438, 728, 108, -46, .4, .92)}"/>',
         f'<path {ic} d="M222,150 Q262,92 304,112 Q348,72 392,112 Q440,92 476,150"/>']
    for x in (288, 412):
        o += [f'<ellipse cx="{x}" cy="222" rx="21" ry="27" fill="#3A2010"/><circle cx="{x + 7}" cy="212" r="8" fill="{SNOW}"/>']
    o += [f'<circle cx="246" cy="276" r="21" fill="#E58B6B"/><circle cx="454" cy="276" r="21" fill="#E58B6B"/>',
          f'<path d="M290,284 Q350,350 410,284" stroke="{icing}" stroke-width="14" stroke-linecap="round" fill="none"/>']
    # bow tie and buttons
    o += [f'<path fill="{RED}" stroke="{ink}" stroke-width="8" stroke-linejoin="round" d="M350,420 L276,382 Q262,420 276,460 Z M350,420 L424,382 Q438,420 424,460 Z"/>',
          f'<circle cx="350" cy="421" r="21" fill="{RED_D}" stroke="{ink}" stroke-width="8"/>']
    for y, c, d in ((506, GREEN, GREEN_D), (570, RED, RED_D), (634, GREEN, GREEN_D)):
        o += [f'<circle cx="350" cy="{y}" r="22" fill="{d}"/><circle cx="347" cy="{y - 3}" r="18" fill="{c}"/><circle cx="341" cy="{y - 9}" r="5" fill="{SNOW}" fill-opacity=".8"/>']
    return svg(700, 860, "".join(o))


# ---- New Year's Eve, wedding, birthday

NIGHT, NIGHT_D = "#1B2A4A", "#121D36"
GOLD_L, ROSE, ROSE_D, ICE = "#F6DC9A", "#E58C9A", "#C4667A", "#A9C8E8"
SAGE, SAGE_D, SAGE_L = "#8FA98A", "#6B8A6E", "#B7C8AE"


LINE = 14  # thinnest line that connects two shapes: the app looks for parts on a grid of 8 px


def burst(r, color, tip, rays=16, seed=0):
    """Firework of radius r. The rays meet in the middle and are never thinner than LINE, so that the app keeps it in one part."""
    size, o = 2 * r + 60, []
    c = size / 2
    for i in range(rays):
        a = 2 * math.pi * i / rays + seed
        long = i % 2 == 0
        length = r * (1 if long else .66)
        dx, dy = math.cos(a), math.sin(a)
        x, y, w = c + dx * length, c + dy * length, max(LINE, r * (.036 if long else .026))
        o.append(f'<path stroke="{color if long else tip}" stroke-width="{w:.1f}" d="M{c},{c} L{x:.1f},{y:.1f}"/>'
                 f'<circle cx="{x:.1f}" cy="{y:.1f}" r="{r * (.058 if long else .040):.1f}" fill="{tip if long else color}"/>')
    o.append(f'<circle cx="{c}" cy="{c}" r="{r * .09:.1f}" fill="{tip}"/>')
    return svg(size, size, "".join(o))


SKYLINE_PERIOD = 1600


def skyline(w=4800, h=470):
    """City at night along the bottom edge. Periodic like the garland, for the same reason."""
    houses = [(0, 190, 210, "flat"), (190, 150, 320, "spire"), (340, 210, 170, "gable"), (550, 170, 270, "flat"), (720, 130, 380, "dome"),
              (850, 200, 200, "flat"), (1050, 160, 300, "gable"), (1210, 210, 150, "flat"), (1420, 180, 250, "spire")]
    o = [f'<rect x="0" y="{h - 70}" width="{w}" height="70" fill="{NIGHT_D}"/>']
    for k in range(w // SKYLINE_PERIOD):
        for i, (x0, hw, hh, roof) in enumerate(houses):
            x, y, fill = x0 + k * SKYLINE_PERIOD, h - hh, NIGHT if i % 2 else NIGHT_D
            o.append(f'<rect x="{x}" y="{y}" width="{hw + 2}" height="{hh}" fill="{fill}"/>')
            mid = x + hw / 2
            if roof == "gable":
                o.append(f'<path fill="{fill}" d="M{x},{y + 1} L{mid},{y - 70} L{x + hw},{y + 1} Z"/>')
            if roof == "spire":
                o.append(f'<path fill="{fill}" d="M{x + 25},{y + 1} L{mid},{y - 110} L{x + hw - 25},{y + 1} Z"/>')
            if roof == "dome":
                o.append(f'<path fill="{fill}" d="M{x + 10},{y + 1} a{hw / 2 - 10},{hw / 2 - 10} 0 0 1 {hw - 20},0 Z"/><rect x="{mid - 5}" y="{y - 82}" width="10" height="40" fill="{fill}"/>')
            for row, wy in enumerate(range(int(y) + 34, h - 84, 52)):
                for col, wx in enumerate(range(x + 28, x + hw - 38, 44)):
                    if (row * 3 + col * 5 + i * 7) % 4 != 1:
                        o.append(f'<rect x="{wx}" y="{wy}" width="18" height="26" rx="3" fill="{GOLD if (row + col + i) % 3 else GOLD_L}"/>')
    return svg(w, h, "".join(o))


def star_path(cx, cy, r, inner=.46):
    pts = [(cx + q * math.sin(a), cy - q * math.cos(a)) for i in range(10) for a in [i * math.pi / 5] for q in [r if i % 2 == 0 else r * inner]]
    return "M" + " L".join(f"{x:.1f},{y:.1f}" for x, y in pts) + " Z"


def star_garland(w=4800, h=430):
    """Gold stars and discs on threads from a cord along the top edge; period GARLAND_PERIOD."""
    o = [f'<rect x="0" y="0" width="{w}" height="16" fill="{GOLD_D}"/>']
    items = ((50, 150, "star", 62, GOLD), (175, 290, "disc", 30, GOLD_L), (290, 210, "star", 44, GOLD_D), (400, 330, "star", 74, GOLD),
             (520, 160, "disc", 36, ROSE), (640, 260, "star", 50, GOLD_L), (745, 120, "disc", 28, GOLD_D))
    for k in range(w // GARLAND_PERIOD):
        for x0, y, kind, r, color in items:
            x = x0 + k * GARLAND_PERIOD
            o.append(f'<path d="M{x},8 V{y}" stroke="{GOLD_D}" stroke-width="{LINE}"/>')
            o.append(f'<path fill="{color}" d="{star_path(x, y, r)}" stroke="{color}" stroke-width="10" stroke-linejoin="round"/>' if kind == "star"
                     else f'<circle cx="{x}" cy="{y}" r="{r}" fill="{color}"/>')
    return svg(w, h, "".join(o))


def champagne():
    """Two flutes that touch, 760x1000."""
    def flute(flip):
        o = [f'<path fill="{ICE}" fill-opacity=".55" d="M-88,-430 C-96,-250 -74,-120 0,-96 C74,-120 96,-250 88,-430 Z"/>',
             f'<path fill="{GOLD}" d="M-90,-345 C-90,-226 -66,-122 0,-100 C66,-122 90,-226 90,-345 Q45,-322 0,-345 T-90,-345 Z"/>',
             f'<path fill="{GOLD_D}" d="M90,-345 C90,-226 66,-122 0,-100 C40,-140 56,-230 52,-334 Q72,-332 90,-345 Z"/>',
             f'<path fill="{SNOW}" fill-opacity=".7" d="M-66,-405 C-70,-300 -62,-220 -40,-170 C-50,-240 -50,-320 -44,-405 Z"/>',
             f'<rect x="-9" y="-100" width="18" height="230" fill="{ICE}"/><rect x="2" y="-100" width="7" height="230" fill="#86A9CC"/>',
             f'<ellipse cx="0" cy="136" rx="92" ry="20" fill="{ICE}"/><ellipse cx="0" cy="130" rx="64" ry="9" fill="{SNOW}" fill-opacity=".7"/>']
        o += [f'<circle cx="{x}" cy="{y}" r="{r}" fill="{SNOW}" fill-opacity=".85"/>' for x, y, r in ((-20, -180, 9), (14, -230, 7), (-34, -262, 6), (24, -296, 9), (-6, -310, 6))]
        return "".join(o) if not flip else f'<g transform="scale(-1,1)">{"".join(o)}</g>'

    o = [f'<g transform="translate(222,800) rotate(15)">{flute(False)}</g>', f'<g transform="translate(538,800) rotate(-15)">{flute(True)}</g>']
    # splash where the rims meet
    for a, r, color in ((-90, 280, GOLD), (-66, 250, GOLD_L), (-114, 250, GOLD_L), (-44, 215, ROSE), (-136, 215, ROSE)):
        x, y = 380 + r * math.cos(math.radians(a)), 440 + r * math.sin(math.radians(a))
        o.append(f'<path d="M380,440 L{x:.0f},{y:.0f}" stroke="{color}" stroke-width="13" stroke-linecap="round"/><path fill="{color}" d="{star_path(x, y, 32)}"/>')
    return svg(760, 1000, "".join(o))


def clock():
    """Round clock, two minutes to midnight, 760x760."""
    o = [f'<circle cx="380" cy="380" r="370" fill="{GOLD_D}"/><circle cx="380" cy="380" r="346" fill="{GOLD}"/><circle cx="380" cy="380" r="300" fill="{NIGHT_D}"/>',
         f'<circle cx="380" cy="380" r="286" fill="{CREAM}"/>', f'<path fill="#EFE0BE" d="M380,94 a286,286 0 0 1 0,572 a330,330 0 0 0 0,-572 Z"/>']
    for i in range(60):
        a, big = i * math.pi / 30, i % 5 == 0
        r0, r1 = (222 if big else 250), 266
        o.append(f'<path d="M{380 + r0 * math.sin(a):.1f},{380 - r0 * math.cos(a):.1f} L{380 + r1 * math.sin(a):.1f},{380 - r1 * math.cos(a):.1f}" '
                 f'stroke="{NIGHT_D}" stroke-width="{16 if big else 5}" stroke-linecap="round"/>')
    for deg, length, width in ((-1, 140, 24), (-12, 212, 15)):
        a = math.radians(deg)
        o.append(f'<path d="M{380 - 40 * math.sin(a):.1f},{380 + 40 * math.cos(a):.1f} L{380 + length * math.sin(a):.1f},{380 - length * math.cos(a):.1f}" '
                 f'stroke="{NIGHT}" stroke-width="{width}" stroke-linecap="round"/>')
    o.append(f'<circle cx="380" cy="380" r="26" fill="{GOLD_D}"/><path fill="{GOLD}" d="{star_path(380, 380, 20)}"/>')
    return svg(760, 760, "".join(o))


def leaves(w=1500, h=1150):
    """Corner spray for the top left: eucalyptus branches with cream blossoms."""
    def leaf(x, y, a, size, color, rib):
        return (f'<g transform="translate({x:.0f},{y:.0f}) rotate({a:.0f}) scale({size:.2f})"><path fill="{color}" d="M0,0 C34,-46 104,-50 150,0 C104,50 34,46 0,0 Z"/>'
                f'<path d="M0,0 H128" stroke="{rib}" stroke-width="6" stroke-linecap="round"/></g>')

    def branch(points, sizes, tones):
        (x0, y0), (x1, y1), (x2, y2) = points
        o = [f'<path d="M{x0},{y0} Q{x1},{y1} {x2},{y2}" stroke="{SAGE_D}" stroke-width="13" stroke-linecap="round" fill="none"/>']
        n = 9
        for i in range(1, n + 1):
            t = i / n
            x = (1 - t) ** 2 * x0 + 2 * t * (1 - t) * x1 + t * t * x2
            y = (1 - t) ** 2 * y0 + 2 * t * (1 - t) * y1 + t * t * y2
            a = math.degrees(math.atan2(2 * (1 - t) * (y1 - y0) + 2 * t * (y2 - y1), 2 * (1 - t) * (x1 - x0) + 2 * t * (x2 - x1)))
            size = sizes * (1.12 - .5 * t)
            color, rib = tones[i % len(tones)]
            o += [leaf(x, y, a - 52, size, color, rib), leaf(x, y, a + 52, size, *tones[(i + 1) % len(tones)])] if i < n else [leaf(x, y, a, size, color, rib)]
        return "".join(o)

    def blossom(x, y, r, petal, inner):
        o = "".join(f'<ellipse cx="{x + r * .56 * math.cos(a):.0f}" cy="{y + r * .56 * math.sin(a):.0f}" rx="{r * .52:.0f}" ry="{r * .40:.0f}" fill="{petal if i % 2 else inner}" '
                    f'transform="rotate({math.degrees(a):.0f} {x + r * .56 * math.cos(a):.0f} {y + r * .56 * math.sin(a):.0f})"/>'
                    for i in range(6) for a in [i * math.pi / 3 + .3])
        return o + f'<circle cx="{x}" cy="{y}" r="{r * .26:.0f}" fill="{GOLD}"/><circle cx="{x}" cy="{y}" r="{r * .13:.0f}" fill="{GOLD_D}"/>'

    green, light, deep = (SAGE, SAGE_D), (SAGE_L, SAGE), (SAGE_D, "#54715A")
    return svg(w, h, branch([(60, 90), (760, 40), (1360, 210)], 1.15, (green, light)) + branch([(60, 90), (70, 620), (240, 1050)], 1.1, (deep, green))
               + branch([(90, 100), (480, 300), (800, 560)], 1.0, (light, green, deep))
               + blossom(250, 230, 190, CREAM, "#FBE7D3") + blossom(500, 150, 125, "#F7D9D3", "#F2C6BF") + blossom(170, 480, 130, "#F7D9D3", "#F2C6BF"))


BALLOON_COLORS = (("#E4574F", "#BE3F3A"), (GOLD, GOLD_D), (BLUE, BLUE_D), ("#6FB08A", "#4E8C69"), (ROSE, ROSE_D))


def balloons(order=(0, 1, 2)):
    """Three balloons on strings that meet at the bottom edge, 860x1500."""
    knot = (430, 1500)
    o = []
    for (x, y, r), k in zip(((250, 330, 190), (620, 270, 205), (440, 620, 195)), order):
        color, dark = BALLOON_COLORS[k]
        bottom = y + r * 1.22
        o += [f'<path d="M{x},{bottom + 20:.0f} Q{(x + knot[0]) / 2 + 40:.0f},{(bottom + knot[1]) / 2:.0f} {knot[0]},{knot[1]}" stroke="#8A8F98" stroke-width="8" fill="none"/>',
              f'<path fill="{dark}" d="M{x - 22},{bottom + 30:.0f} L{x},{bottom - 8:.0f} L{x + 22},{bottom + 30:.0f} Z"/>',
              f'<path fill="{dark}" d="M{x},{y - r} C{x + r * 1.28:.0f},{y - r} {x + r * 1.12:.0f},{y + r * .72:.0f} {x},{bottom:.0f} C{x - r * 1.12:.0f},{y + r * .72:.0f} {x - r * 1.28:.0f},{y - r} {x},{y - r} Z"/>',
              f'<path fill="{color}" d="M{x},{y - r} C{x + r * .92:.0f},{y - r} {x + r * .74:.0f},{y + r * .62:.0f} {x - r * .10:.0f},{bottom - 12:.0f} C{x - r * 1.10:.0f},{y + r * .66:.0f} {x - r * 1.28:.0f},{y - r} {x},{y - r} Z"/>',
              f'<ellipse cx="{x - r * .46:.0f}" cy="{y - r * .42:.0f}" rx="{r * .13:.0f}" ry="{r * .24:.0f}" fill="{SNOW}" fill-opacity=".7" transform="rotate(32 {x - r * .46:.0f} {y - r * .42:.0f})"/>']
    return svg(860, 1500, "".join(o))


def bunting(w=4800, h=400):
    """Flags on a swag along the top edge; period GARLAND_PERIOD."""
    def curve(x):
        t = (x % GARLAND_PERIOD) / GARLAND_PERIOD
        return 40 + 110 * 4 * t * (1 - t)

    o, n = [], 5
    colors = [BALLOON_COLORS[i][0] for i in (0, 1, 2, 3, 4)]
    step = GARLAND_PERIOD / n
    for i in range(w // GARLAND_PERIOD * n):
        a, b = i * step + 8, (i + 1) * step - 8
        ya, yb = curve(a), curve(b)
        o.append(f'<path fill="{colors[i % n]}" d="M{a:.1f},{ya:.1f} L{b:.1f},{yb:.1f} L{(a + b) / 2:.1f},{(ya + yb) / 2 + 190:.1f} Z"/>')
        cx, cy = (a + b) / 2, (ya + yb) / 2 + 58
        o.append(f'<circle cx="{cx:.1f}" cy="{cy:.1f}" r="18" fill="{CREAM}"/>' if i % n % 2 == 0 else f'<path fill="{CREAM}" d="{star_path(cx, cy, 26)}"/>')
    cord = "M" + " L".join(f"{x},{curve(x) if x < w else 40:.1f}" for x in range(0, w + 1, 20))
    o.append(f'<path d="{cord}" stroke="#8A6A3A" stroke-width="13" fill="none" stroke-linejoin="round"/>')
    return svg(w, h, "".join(o))
