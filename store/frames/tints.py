"""Which frames can wear another color, and how: `id: tint({color of the drawing: role}, texts)`.

Roles are the parts of a palette of the app (`CollageStyles.PALETTES`): PAPER, INK, DATE, A0..A3 (accents), SHADE
(darker
paper). `texts` gives title and date a role; '' = they lie on something that keeps its color.
Left out on purpose: scenes and materials that live from their own colors (forest, village, neon, film, knitting, clock ...).
A color that is not listed stays as drawn. Look at every one of them: build.py --colors DIR [ID].
"""
ROLES = ('PAPER', 'INK', 'DATE', 'SHADE', 'A0', 'A1', 'A2', 'A3')

def tint(colors, texts='INK DATE', by_color={}):
    """by_color: role of the texts drawn in that color, before `texts`."""
    assert all(r in ROLES for r in [*colors.values(), *by_color.values()]), colors
    ink, date = (texts.split() + ['', ''])[:2] if texts else ('', '')
    return dict(colors={k.upper(): v for k, v in colors.items()}, texts={'TITLE': ink, 'GREETING': ink, 'DATE': date, 'YEAR': ink}, by_color=by_color)

TINTS = {
    'party': tint({'#3B1530': 'PAPER', '#FF6F59': 'A0', '#FFB45C': 'A1', '#F7B7C6': 'A2', '#FFF3E4': 'INK'}),
    'retro70': tint({'#F6E7CB': 'PAPER'}),
    'memphis': tint({'#FAF2E3': 'PAPER'}),
    'luftschlangen': tint({'#FCE9CF': 'PAPER'}),
    'magazin': tint({'#F5F2EC': 'PAPER'}, 'INK INK'),
    'analog': tint({'#D9C8AE': 'PAPER'}, ''),
    'farbflaechen': tint({'#F2E9D8': 'PAPER', '#D9432F': 'A0', '#F2B52B': 'A1', '#23418F': 'INK', '#1C1A1C': 'A2'}, 'INK PAPER'),
    'popart': tint({'#1B3FE0': 'PAPER'}),
    'weihnacht': tint({'#7A1626': 'PAPER'}),
    'kugeln': tint({'#EFE7DB': 'PAPER'}),
    'sternennacht': tint({'#121A3C': 'PAPER'}),
    'geschenkband': tint({'#EBCBBF': 'PAPER'}, ''),
    'passepartout': tint({'#3E4A41': 'PAPER'}),
    'briefmarke': tint({'#B9CBD6': 'PAPER'}, ''),
    'artdeco': tint({'#16161A': 'PAPER'}),
    'goldregen': tint({'#F8F3E9': 'PAPER'}),
    'grossezahl': tint({'#E8452C': 'PAPER'}, by_color={'#8E1420': 'SHADE'}),
    'hochzeit': tint({'#F4DDD6': 'PAPER'}),
    'pampas': tint({'#EBD9C1': 'PAPER'}),
    'rosen': tint({'#4B1322': 'PAPER'}),
    'bogen': tint({'#F6F1E6': 'PAPER'}),
    'goldlinien': tint({'#10302A': 'PAPER'}),
    'olivenzweig': tint({'#F5F2E6': 'PAPER'}),
    'ringe': tint({'#E7E3DD': 'PAPER'}),
    'geburtstag': tint({'#1F5C63': 'PAPER', '#2A6A70': 'SHADE'}),
    'ballons': tint({'#F5EBE2': 'PAPER'}),
    'wabenball': tint({'#F7EFE4': 'PAPER'}),
    'scherenschnitt': tint({'#FBF3E2': 'PAPER'}),
    'kerzen': tint({'#F4C3C4': 'PAPER'}),
    'zuckerguss': tint({'#F08FA4': 'PAPER'}),
    'goldballon': tint({'#0E1F1A': 'PAPER'}),
}
