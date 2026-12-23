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
