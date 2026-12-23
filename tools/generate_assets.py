#!/usr/bin/env python3
"""
Asset generator for SysCore: Power & Grid (Phase 1 + Phase 2).

Produces, from the catalogue below (mirrors PowerGridContent.java / PowerBlocks.java /
PowerItems.java; a unit test keeps both in sync):
  - 16x16 item textures (Industrial Slate / JAPPA: 5-step ramps, top-left light, cool shadows, no #000000,
    strict alpha 0/255, 1px outline #27303E)
  - item models, client items, block states/models for liquid blocks
  - Phase 2: switchboard PT1..PT8 (incl. door-open variants), switchboard door block,
    E-Stop pillar, terminal clamp items, door items; blockstates with the exact
    property names/values from SwitchboardBlock/SwitchboardDoorBlock/EStopPillarBlock,
    loot tables (self-drop), syscore_power block/item tags
  - en_us.json and de_de.json (full parity)
  - c:* item and fluid tags

Run:  python3 tools/generate_assets.py
"""
import json
import os
import sys

# Repo-Hygiene: kein __pycache__/*.pyc im Workspace erzeugen.
sys.dont_write_bytecode = True
from PIL import Image

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources")
NS = "syscore_power"
ASSETS = os.path.join(ROOT, "assets", NS)
DATA = os.path.join(ROOT, "data")
OUTLINE = (0x27, 0x30, 0x3E, 255)


def rgb(h):
    return ((h >> 16) & 255, (h >> 8) & 255, h & 255)


def rgba(h):
    """24-bit int -> strict RGBA 4-tuple. Pillow requires alpha in every pixel."""
    return ((h >> 16) & 255, (h >> 8) & 255, h & 255, 255)


def clamp(v):
    return max(0, min(255, int(round(v))))


def ramp(base):
    """5-step JAPPA ramp: outline-ish shadow, shadow, base, light, specular (cool shadows, warm-neutral lights)."""
    r, g, b = rgb(base)
    def mix(c, t, k):
        return clamp(c + (t - c) * k)
    deep = (mix(r, 0x27, 0.65), mix(g, 0x30, 0.65), mix(b, 0x3E, 0.65))
    shadow = (clamp(r * 0.72 - 4), clamp(g * 0.74), clamp(b * 0.80 + 8))
    light = (mix(r, 255, 0.28), mix(g, 255, 0.28), mix(b, 255, 0.24))
    spec = (mix(r, 255, 0.62), mix(g, 255, 0.62), mix(b, 255, 0.62))
    return [deep + (255,), shadow + (255,), (r, g, b, 255), light + (255,), spec + (255,)]


STEEL = 0x65768F
COPPER = 0xC87A42
GOLD = 0xE0A82E
PORCELAIN = 0xE6E9EE
SLATE = 0x414D61
BLUE = 0x3B8DF8
GREEN = 0x36B34E
SILICON = 0x3A4E78
TUNGSTEN = 0x7D8795
CYAN = 0x54C7EC


class Canvas:
    def __init__(self):
        self.layers = []  # (set of pixels, ramp)
        self.fixed = {}   # (x,y) -> rgba, drawn on top without auto shading

    def add(self, pixels, base):
        self.layers.append((set(p for p in pixels if 1 <= p[0] <= 14 and 1 <= p[1] <= 14), ramp(base)))

    def rect(self, x0, y0, x1, y1, base):
        self.add([(x, y) for x in range(x0, x1 + 1) for y in range(y0, y1 + 1)], base)

    def px(self, x, y, base, level=2):
        self.fixed[(x, y)] = ramp(base)[level]

    def render(self):
        img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
        owner = {}
        for i, (pix, _) in enumerate(self.layers):
            for p in pix:
                owner[p] = i
        union = set(owner)
        for (x, y), i in owner.items():
            rp = self.layers[i][1]
            same = lambda dx, dy: owner.get((x + dx, y + dy)) == i
            lvl = 2
            if not same(-1, 0) or not same(0, -1):
                lvl = 3
            if not same(1, 0) or not same(0, 1):
                lvl = 1 if lvl == 2 else 2
            img.putpixel((x, y), rp[lvl])
        for (x, y), c in self.fixed.items():
            if 0 <= x < 16 and 0 <= y < 16:
                img.putpixel((x, y), c)
                union.add((x, y))
        # specular dot on the brightest layer's top-left pixel
        if self.layers:
            for pix, rp in self.layers[:1]:
                if pix:
                    sx, sy = min(pix, key=lambda p: (p[1] + p[0], p[1]))
                    img.putpixel((sx, sy), rp[4])
        for (x, y) in list(union):
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, ny = x + dx, y + dy
                if 0 <= nx < 16 and 0 <= ny < 16 and (nx, ny) not in union:
                    img.putpixel((nx, ny), OUTLINE)
        return img


def disc(cx, cy, r, inner=0.0):
    return [(x, y) for x in range(16) for y in range(16)
            if inner * inner <= (x - cx) ** 2 + (y - cy) ** 2 <= r * r]


# ------------------------------------------------------- syscore-core parity (M2: CI parity with core templates)
CORE_REPO = os.environ.get("SYSCORE_CORE_REPO", os.path.expanduser("~/projects/syscore-core"))
CORE_TEMPLATES = os.path.join(CORE_REPO, "tools", "templates")


def _load_core_mask(name):
    """Alpha mask (set of opaque pixels) from a syscore-core template PNG."""
    path = os.path.join(CORE_TEMPLATES, name + ".png")
    img = Image.open(path).convert("RGBA")
    return {(x, y) for x in range(16) for y in range(16) if img.getpixel((x, y))[3] > 0}


def _mask_from_rows(rows):
    """Alpha mask from a 16-char-per-row ASCII grid ('.' = transparent)."""
    return {(x, y) for y, row in enumerate(rows) for x, ch in enumerate(row) if ch != "."}


# Exact syscore-core BUCKET_BASE_GRID silhouette (tools/generate_element_textures.py):
# bucket shell with rim and handle; the liquid fill uses the core bucket_fill.png mask.
CORE_BUCKET_SHELL = _mask_from_rows([
    "................",
    ".....111111.....",
    "...1133444411...",
    "..13........31..",
    "..1..........1..",
    "..142......231..",
    "..154222222341..",
    "..155544332341..",
    "..155w54332341..",
    "..145w54332341..",
    "..135w54332341..",
    "...1554433241...",
    "...1454433241...",
    "....14543241....",
    ".....111111.....",
    "................",
])

# Full opaque silhouette of the finished core bucket (sulfuric_acid_bucket.png): shell + liquid fill.
CORE_BUCKET_SHELL_FULL = _mask_from_rows([
    "................",
    ".....######.....",
    "...##########...",
    "..############..",
    "..############..",
    "..############..",
    "..############..",
    "..############..",
    "..############..",
    "..############..",
    "..############..",
    "...##########...",
    "...##########...",
    "....########....",
    ".....######.....",
    "................",
])

try:
    CORE_INGOT_MASK = _load_core_mask("ingot")
    CORE_BUCKET_FILL_MASK = _load_core_mask("bucket_fill")
except Exception:  # core repo not available -> fall back to embedded copies (byte-identical silhouettes)
    CORE_INGOT_MASK = _mask_from_rows([
        "................",
        "................",
        "..........##....",
        ".......######...",
        "....##########..",
        ".##############.",
        "################",
        "################",
        "################",
        "################",
        "###############.",
        ".############...",
        "..########......",
        "...####.........",
        "................",
        "................",
    ])
    CORE_BUCKET_FILL_MASK = _mask_from_rows([
        "................",
        "................",
        "................",
        "....########....",
        "...##########...",
        ".....######.....",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
    ])


def _draw_core_mask(c, mask, rp):
    """Fill an arbitrary core silhouette with a JAPPA ramp: top/left exposed pixels get the light step.

    ALL mask pixels are drawn (including row/col 0 and 15) so the rendered alpha silhouette
    matches the core template exactly; save_png() strips any auto-outline ring afterwards.
    """
    for (x, y) in sorted(mask, key=lambda p: (p[1], p[0])):
        lvl = 2 if ((x - 1, y) in mask and (x, y - 1) in mask) else 3
        c.fixed[(x, y)] = rp[lvl]



# ---------------------------------------------------------------- templates
def t_ingot(c, col, acc):
    """Exact syscore-core ingot.png silhouette (IoU 1.0), filled with the metal JAPPA ramp."""
    rp = ramp(col)
    _draw_core_mask(c, CORE_INGOT_MASK, rp)
    # Core ingot.png is fully opaque inside its silhouette; force-fill every pixel so the
    # rendered alpha mask matches the template exactly (IoU 1.0) regardless of Canvas auto-outline.
    for (x, y) in sorted(CORE_INGOT_MASK):
        c.fixed[(x, y)] = rp[2]


def t_dust(c, col, acc):
    """Core ingot.png silhouette, dusted: matte base tone + light/dark grain speckles."""
    rp = ramp(col)
    _draw_core_mask(c, CORE_INGOT_MASK, rp)
    for (x, y), lvl in (((5, 8), 3), ((9, 7), 4), ((7, 10), 1), ((11, 8), 3), ((6, 11), 1)):
        if (x, y) in CORE_INGOT_MASK:
            c.fixed[(x, y)] = rp[lvl]


def t_plate(c, col, acc):
    """Core ingot.png silhouette as a flat plate: uniform base tone + corner rivets."""
    rp = ramp(col)
    _draw_core_mask(c, CORE_INGOT_MASK, rp)
    for (x, y), lvl in (((3, 6), 1), ((12, 5), 1), ((4, 10), 1), ((11, 9), 1)):
        if (x, y) in CORE_INGOT_MASK:
            c.fixed[(x, y)] = rp[lvl]


def t_foil(c, col, acc):
    """Core ingot.png silhouette as thin foil: bright top sheet + darker folded lower layer."""
    rp = ramp(col)
    _draw_core_mask(c, CORE_INGOT_MASK, rp)
    for (x, y) in sorted(CORE_INGOT_MASK, key=lambda p: (p[1], p[0])):
        if y >= 9:
            c.fixed[(x, y)] = rp[1]


def t_wire(c, col, acc):
    c.add([(3 + i, 12 - i) for i in range(10)] + [(4 + i, 12 - i) for i in range(10)], col)
    c.rect(2, 11, 4, 13, acc)


def t_coil(c, col, acc):
    c.add(disc(7.5, 7.5, 5.6, 2.4), col)
    for a in ((7, 3), (7, 12), (3, 7), (12, 7)):
        c.px(a[0], a[1], acc, 3)


def t_disc(c, col, acc):
    for k, y in enumerate((4, 8, 11)):
        c.add([(x, yy) for yy in range(y, y + 3) for x in range(3 + (k % 2), 13 - (k % 2))], col)
    c.rect(7, 2, 8, 13, acc)


def t_tape(c, col, acc):
    c.add(disc(7.5, 7.5, 5.6, 1.8), col)
    c.rect(10, 11, 13, 13, acc)


def t_contact(c, col, acc):
    c.rect(5, 6, 10, 13, col)
    c.rect(4, 3, 11, 5, acc)


def t_lamination(c, col, acc):
    c.rect(2, 4, 12, 6, col)
    c.rect(3, 7, 13, 9, col)
    c.rect(2, 10, 12, 12, acc)


def t_stack(c, col, acc):
    c.rect(3, 3, 12, 12, col)
    for y in (5, 7, 9, 11):
        c.add([(x, y) for x in range(3, 13)], acc)


def t_wound(c, col, acc):
    c.rect(3, 3, 12, 12, SLATE)
    for y in range(4, 12, 2):
        c.add([(x, y) for x in range(3, 13)], col)
    c.rect(7, 2, 8, 13, acc)


def t_chute(c, col, acc):
    c.rect(2, 11, 13, 13, col)
    for x in (3, 5, 7, 9, 11):
        c.rect(x, 3, x, 10, acc)


def t_spring(c, col, acc):
    pts = [(4, 3), (11, 4), (4, 6), (11, 7), (4, 9), (11, 10), (4, 12)]
    px = []
    for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
        steps = max(abs(x1 - x0), abs(y1 - y0))
        for i in range(steps + 1):
            px.append((x0 + (x1 - x0) * i // steps, y0 + (y1 - y0) * i // steps))
    c.add(px, col)
    c.rect(3, 13, 12, 14, acc)


def t_sensor(c, col, acc):
    c.add(disc(7.5, 7.5, 5.0, 2.6), col)
    c.rect(1, 7, 3, 8, acc)
    c.rect(12, 7, 14, 8, acc)


def t_relay(c, col, acc):
    c.rect(2, 4, 13, 12, col)
    c.rect(4, 6, 6, 8, acc)
    c.rect(9, 9, 11, 10, GREEN)


def t_stator(c, col, acc):
    c.add([p for p in disc(7.5, 7.5, 6.4, 3.4) if p[1] <= 8 or p[0] <= 8], col)
    for p in ((3, 4), (5, 2), (8, 2), (2, 7)):
        c.px(p[0], p[1], acc, 3)


def t_rotor(c, col, acc):
    c.add(disc(7.5, 7.5, 5.8, 0), col)
    c.rect(7, 1, 8, 14, acc)
    c.rect(1, 7, 14, 8, acc)
    c.px(7, 7, col, 4)


def t_exciter(c, col, acc):
    c.rect(2, 3, 13, 12, col)
    c.add(disc(7.5, 7.5, 3.2, 1.6), acc)
    c.rect(2, 13, 13, 13, GOLD)


def t_governor(c, col, acc):
    c.rect(2, 3, 13, 12, 0x2F6B4F)
    c.rect(4, 5, 7, 7, col)
    c.rect(9, 8, 11, 10, col)
    c.add([(x, 11) for x in range(3, 13)], acc)


def t_electrode(c, col, acc):
    c.rect(3, 3, 12, 12, col)
    for x in range(4, 12, 2):
        for y in range(4, 12, 2):
            c.px(x, y, acc, 3)


def t_separator(c, col, acc):
    c.rect(3, 3, 12, 12, col)
    for p in ((5, 5), (8, 5), (11, 5), (5, 8), (8, 8), (11, 8), (5, 11), (8, 11), (11, 11)):
        c.px(p[0], p[1], col, 0)


def t_cell(c, col, acc):
    c.rect(5, 4, 10, 13, col)
    c.rect(6, 2, 9, 3, acc)
    c.rect(5, 7, 10, 8, acc)


def t_bms(c, col, acc):
    c.rect(2, 4, 13, 11, 0x24505A)
    c.rect(5, 6, 8, 9, SLATE)
    for x in range(3, 13, 2):
        c.px(x, 10, GOLD, 2)
    c.px(11, 6, acc, 2)


def t_busbar(c, col, acc):
    c.rect(1, 6, 14, 9, col)
    for x in (3, 7, 11):
        c.px(x, 7, SLATE, 0)
        c.px(x, 8, SLATE, 0)


def t_module(c, col, acc):
    c.rect(2, 4, 13, 12, SLATE)
    for x in (3, 6, 9):
        c.rect(x, 5, x + 2, 11, col)
    c.rect(12, 6, 12, 7, acc)


def t_rack(c, col, acc):
    c.rect(1, 3, 14, 13, SLATE)
    for y in (4, 7, 10):
        c.rect(2, y, 13, y + 1, col)
        c.px(12, y, acc, 3)


def t_cell_solar(c, col, acc):
    c.rect(3, 3, 12, 12, col)
    for v in (6, 9):
        c.add([(v, y) for y in range(3, 13)], acc)
        c.add([(x, v) for x in range(3, 13)], acc)


def t_matrix(c, col, acc):
    c.rect(1, 1, 14, 14, SLATE)
    for gx in range(3):
        for gy in range(3):
            c.rect(2 + gx * 4, 2 + gy * 4, 4 + gx * 4, 4 + gy * 4, col)


def t_junction(c, col, acc):
    c.rect(3, 4, 12, 11, col)
    c.rect(6, 12, 9, 14, acc)
    c.px(4, 5, GOLD, 3)


def t_glass(c, col, acc):
    c.rect(2, 2, 13, 13, col)
    c.add([(3 + i, 3 + i) for i in range(6)], acc)


def t_tandem(c, col, acc):
    c.rect(3, 3, 12, 7, col)
    c.rect(3, 8, 12, 12, acc)


def t_inverter(c, col, acc):
    c.rect(2, 3, 13, 12, col)
    c.add([(3, 8), (4, 6), (5, 5), (6, 6), (7, 8), (8, 10), (9, 11), (10, 10), (11, 8)], acc)


def t_multijunction(c, col, acc):
    c.rect(3, 3, 12, 5, col)
    c.rect(3, 6, 12, 8, acc)
    c.rect(3, 9, 12, 12, GREEN)


def t_optics(c, col, acc):
    c.add(disc(7.5, 7.5, 5.8, 0), col)
    c.add(disc(7.5, 7.5, 2.4, 0), acc)


def t_bucket(c, col, acc):
    """SysCore bucket: exact core sulfuric_acid_bucket.png silhouette; only the liquid uses the medium colour."""
    shell_rp = ramp(STEEL)
    _draw_core_mask(c, CORE_BUCKET_SHELL_FULL, shell_rp)
    # Liquid fill drawn last so it overrides Canvas.render()'s auto-outline ring inside the silhouette.
    fill_rp = ramp(col)
    for (x, y) in sorted(CORE_BUCKET_FILL_MASK | CORE_BUCKET_SHELL_FULL, key=lambda p: (p[1], p[0])):
        if x in (0, 15) or y in (0, 15):
            continue
        if (x, y) in CORE_BUCKET_FILL_MASK:
            lvl = 2 if ((x - 1, y) in CORE_BUCKET_FILL_MASK and (x, y - 1) in CORE_BUCKET_FILL_MASK) else 3
            c.fixed[(x, y)] = fill_rp[lvl]
        elif c.fixed.get((x, y)) is None:
            lvl = 2 if ((x - 1, y) in CORE_BUCKET_SHELL_FULL and (x, y - 1) in CORE_BUCKET_SHELL_FULL) else 3
            c.fixed[(x, y)] = shell_rp[lvl]


def _cable_coil(c, col):
    """Cable coil on a slate jacket base (#333D4D) with the voltage-tier jacket colour."""
    c.add(disc(7.5, 7.5, 6.0, 2.2), SLATE)                        # slate jacket base
    c.add([(x, y) for (x, y) in disc(7.5, 7.5, 4.6, 3.0)], col)   # voltage-colour winding


def _cable_bushing(c, x, porcelain_ramp):
    """Porcelain bushing end cap with rib rings (110 kV / 380 kV terminations)."""
    for y in range(2, 7):
        c.fixed[(x, y)] = porcelain_ramp[2 if y % 2 else 3]
    c.fixed[(x - 1, 6)] = porcelain_ramp[1]
    c.fixed[(x + 1, 6)] = porcelain_ramp[1]


def t_cable(c, col, acc):
    """Power cable coil; jacket colour follows the VoltageTier accent code."""
    _cable_coil(c, col)
    if col == 0xC93B3B:      # 110 kV HV: porcelain shield terminations (#D5DCE4 ribs)
        _cable_bushing(c, 3, ramp(0xD5DCE4))
        _cable_bushing(c, 12, ramp(0xD5DCE4))
    elif col == 0xDDE5EE:    # 380 kV EHV/Ultra: deep-red signal ring (#B82E2E)
        for p in ((7, 2), (8, 2), (7, 12), (8, 12)):
            c.fixed[p] = rgba(0xB82E2E)


def t_cable_heavy(c, col, acc):
    """Heavy variants: double stripe in #F0A050 at 20 kV."""
    _cable_coil(c, col)
    if col == 0xD96B27:      # 20 kV heavy: double stripe in #F0A050
        for p in ((4, 3), (5, 3), (11, 4), (12, 5)):
            c.fixed[p] = rgba(0xF0A050)
        for p in ((4, 4), (5, 4), (11, 5), (12, 6)):
            c.fixed[p] = rgba(0xF0A050)


# ------------------------------------------------------------- phase 2 templates
def t_clamp(c, col, acc):
    """Terminal clamp module: DIN-rail body with a round clamp jaw."""
    c.rect(3, 3, 12, 12, SLATE)
    c.add(disc(7.5, 7.5, 4.2, 2.2), col)
    c.rect(6, 1, 9, 2, acc)


def t_door(c, col, acc, windowed):
    """Switchboard door panel; windowed variant gets a glass pane cut-out."""
    c.rect(3, 1, 12, 14, col)
    c.rect(4, 2, 11, 13, acc)
    if windowed:
        c.rect(5, 3, 10, 7, 0xA9D4E6)
        for p in ((6, 4), (7, 5), (8, 6)):
            c.fixed[p] = rgba(0xE6F3FA)
    else:
        c.rect(5, 4, 10, 11, col)
    c.px(11, 8, GOLD, 3)


def t_door_small_solid(c, col, acc):
    t_door(c, col, acc, False)


def t_door_small_windowed(c, col, acc):
    t_door(c, col, acc, True)


def t_door_tall_solid(c, col, acc):
    t_door(c, col, acc, False)
    c.add([(x, 8) for x in range(4, 12)], SLATE)


def t_door_tall_windowed(c, col, acc):
    t_door(c, col, acc, True)
    c.add([(x, 8) for x in range(4, 12)], SLATE)


def t_estop_pillar(c, col, acc):
    """E-Stop pillar: slim column with a red mushroom button."""
    c.rect(6, 2, 9, 14, col)
    c.add(disc(7.5, 5.5, 3.4, 0), 0xC93B3B)
    c.px(6, 4, 0xE07070, 3)
    c.rect(5, 12, 10, 13, acc)


# id -> (name_en, name_de, template, base colour, accent colour)
ITEMS = {
    "electrical_steel_ingot": ("Electrical Steel Ingot", "Elektrostahl-Barren", t_ingot, 0x7F8EA6, STEEL),
    "electrical_steel_dust": ("Electrical Steel Dust", "Elektrostahl-Staub", t_dust, 0x6D7C93, STEEL),
    "electrical_steel_plate": ("Electrical Steel Plate", "Elektrostahl-Platte", t_plate, 0x7F8EA6, STEEL),
    "electrical_steel_foil": ("Electrical Steel Foil", "Elektrostahl-Folie", t_foil, 0x93A6C0, STEEL),
    "hv_porcelain_disc": ("HV Porcelain Disc", "HV-Porzellanscheibe", t_disc, PORCELAIN, 0xB9A07A),
    "hv_insulation_tape": ("HV Insulation Tape", "HV-Isolierband", t_tape, 0x2A3140, GOLD),
    "tungsten_copper_contact": ("Tungsten-Copper Contact", "Wolfram-Kupfer-Kontakt", t_contact, TUNGSTEN, COPPER),
    "nbti_superconductor_ingot": ("NbTi Superconductor Ingot", "NbTi-Supraleiter-Barren", t_ingot, 0x5E7BB0, CYAN),
    "nbti_superconductor_wire": ("NbTi Superconductor Wire", "NbTi-Supraleiter-Draht", t_wire, 0x5E7BB0, CYAN),
    "nbti_superconductor_coil": ("NbTi Superconductor Coil", "NbTi-Supraleiter-Spule", t_coil, 0x5E7BB0, CYAN),
    "varnished_core_lamination": ("Varnished Core Lamination", "Lackierte Kernlamelle", t_lamination, 0x7F8EA6, GOLD),
    "laminated_core_stack": ("Laminated Core Stack", "Geschichteter Kernstapel", t_stack, 0x7F8EA6, STEEL),
    "wound_transformer_coil": ("Wound Transformer Coil", "Gewickelte Trafospule", t_wound, COPPER, 0x93A6C0),
    "arc_chute": ("Arc Chute", "Lichtbogenkammer", t_chute, STEEL, COPPER),
    "spring_trip_actuator": ("Spring Trip Actuator", "Federspeicher-Auslöser", t_spring, 0x93A6C0, SLATE),
    "current_sensor_coil": ("Current Sensor Coil", "Stromsensor-Spule", t_sensor, COPPER, STEEL),
    "trip_relay_unit": ("Trip Relay Unit", "Auslöse-Relaiseinheit", t_relay, SLATE, GOLD),
    "stator_segment": ("Stator Segment", "Statorsegment", t_stator, STEEL, COPPER),
    "rotor_assembly": ("Rotor Assembly", "Rotor-Baugruppe", t_rotor, STEEL, COPPER),
    "exciter_unit": ("Exciter Unit", "Erregereinheit", t_exciter, SLATE, COPPER),
    "sync_governor_module": ("Sync Governor Module", "Synchron-Reglermodul", t_governor, BLUE, GOLD),
    "coated_electrode_foil": ("Coated Electrode Foil", "Beschichtete Elektrodenfolie", t_electrode, 0x4D5B72, 0x93A6C0),
    "cell_separator": ("Cell Separator", "Zellseparator", t_separator, 0xB9C4D4, STEEL),
    "battery_cell": ("Battery Cell", "Batteriezelle", t_cell, 0x4D5B72, GOLD),
    "bms_controller_board": ("BMS Controller Board", "BMS-Steuerplatine", t_bms, 0x24505A, GOLD),
    "copper_busbar": ("Copper Busbar", "Kupfer-Stromschiene", t_busbar, COPPER, STEEL),
    "battery_module": ("Battery Module", "Batteriemodul", t_module, 0x4D5B72, GOLD),
    "battery_rack_unit": ("Battery Rack Unit", "Batterie-Rackeinheit", t_rack, 0x4D5B72, GREEN),
    "crude_solar_cell": ("Crude Solar Cell", "Grobe Solarzelle", t_cell_solar, 0x44506B, 0x93A6C0),
    "solar_cell_matrix_t1": ("Solar Cell Matrix T1", "Solarzellen-Matrix T1", t_matrix, 0x44506B, STEEL),
    "junction_box_lv": ("LV Junction Box", "NS-Anschlussdose", t_junction, SLATE, COPPER),
    "doped_silicon_cell": ("Doped Silicon Cell", "Dotierte Siliziumzelle", t_cell_solar, SILICON, 0x93A6C0),
    "solar_cell_matrix_t2": ("Solar Cell Matrix T2", "Solarzellen-Matrix T2", t_matrix, SILICON, STEEL),
    "tempered_solar_glass": ("Tempered Solar Glass", "Gehärtetes Solarglas", t_glass, 0xA9D4E6, 0xE6F3FA),
    "junction_box_mv": ("MV Junction Box", "MS-Anschlussdose", t_junction, 0x5B6B85, 0xD96B27),
    "tandem_solar_cell": ("Tandem Solar Cell", "Tandem-Solarzelle", t_tandem, 0x2E4F8F, 0x7A5CB0),
    "solar_cell_matrix_t3": ("Solar Cell Matrix T3", "Solarzellen-Matrix T3", t_matrix, 0x2E4F8F, STEEL),
    "mppt_micro_inverter": ("MPPT Micro Inverter", "MPPT-Mikrowechselrichter", t_inverter, SLATE, GOLD),
    "multi_junction_cell": ("Multi-Junction Cell", "Mehrfachsolarzelle", t_multijunction, 0x7A5CB0, BLUE),
    "solar_cell_matrix_t4": ("Solar Cell Matrix T4", "Solarzellen-Matrix T4", t_matrix, 0x7A5CB0, GOLD),
    "anti_reflective_optics": ("Anti-Reflective Optics", "Entspiegelungsoptik", t_optics, 0x93A6C0, BLUE),
}

CABLES = {
    "power_cable_600v": ("600 V Power Cable", "600-V-Stromkabel", 0x3B9E9C, False),
    "power_cable_1kv": ("1 kV Power Cable", "1-kV-Stromkabel", 0xD6A832, False),
    "power_cable_20kv": ("20 kV Power Cable", "20-kV-Stromkabel", 0xD96B27, False),
    "power_cable_20kv_heavy": ("20 kV Heavy Power Cable", "20-kV-Hochstromkabel", 0xD96B27, True),
    "power_cable_110kv": ("110 kV Power Cable", "110-kV-Stromkabel", 0xC93B3B, False),
    "power_cable_380kv": ("380 kV Power Cable", "380-kV-Stromkabel", 0xDDE5EE, False),
    "power_cable_380kv_ultra": ("380 kV Ultra Power Cable", "380-kV-Ultra-Stromkabel", 0xDDE5EE, True),
}

# id, name_en, name_de, colour
FLUIDS = {
    "molten_electrical_steel": ("Molten Electrical Steel", "Flüssiger Elektrostahl", 0xC9D3DE),
    "transformer_oil": ("Transformer Oil", "Transformatoröl", 0xC9A227),
    "sf6_gas": ("SF6 Gas", "SF6-Gas", 0xB8D8E8),
    "battery_acid": ("Battery Acid", "Batteriesäure", 0xB9D93B),
    "lithium_electrolyte": ("Lithium Electrolyte", "Lithium-Elektrolyt", 0xE6E1C5),
}

LOCKOUTS = {
    "buchholz_trip": ("Buchholz Relay Trip", "Buchholz-Auslösung"),
    "thermal_runaway": ("Thermal Runaway", "Thermisches Durchgehen"),
    "quench": ("Superconductor Quench", "Supraleiter-Quench"),
    "e_stop": ("Emergency Stop", "Not-Halt"),
    "sync_fault": ("Synchronisation Fault", "Synchronisationsfehler"),
    "ufls_shed": ("Under-Frequency Load Shedding", "Unterfrequenz-Lastabwurf"),
    "arc_flash": ("Arc Flash", "Störlichtbogen"),
    "overload_trip": ("Overload Trip", "Überlast-Auslösung"),
    "rotor_obstructed": ("Rotor Obstructed", "Rotor blockiert"),
    "overspeed_brake": ("Overspeed Brake", "Überdrehzahl-Bremse"),
    "dual_master_conflict": ("Dual Master Conflict", "Doppel-Master-Konflikt"),
}

TOOL_ACTIONS = {}

# ---------------------------------------------------------------- phase 2 catalogues
# Switchboard cabinets PT1..PT8 (PowerBlocks.SWITCHBOARDS). PT1..PT3 are half-block LV,
# PT4..PT8 full-block HV cabinets.
SWITCHBOARDS = {
    "switchboard_pt1": ("PT1 Switchboard", "PT1-Schaltschrank", 0x4D5B72),
    "switchboard_pt2": ("PT2 Switchboard", "PT2-Schaltschrank", 0x4D5B72),
    "switchboard_pt3": ("PT3 Switchboard", "PT3-Schaltschrank", 0x4D5B72),
    "switchboard_pt4": ("PT4 Switchboard", "PT4-Schaltschrank", 0x5B6B85),
    "switchboard_pt5": ("PT5 Switchboard", "PT5-Schaltschrank", 0x5B6B85),
    "switchboard_pt6": ("PT6 Switchboard", "PT6-Schaltschrank", 0x5B6B85),
    "switchboard_pt7": ("PT7 Switchboard", "PT7-Schaltschrank", 0x5B6B85),
    "switchboard_pt8": ("PT8 Switchboard", "PT8-Schaltschrank", 0x5B6B85),
}

# Terminal clamp modules (PowerItems.CLAMP_ITEMS, keyed by TerminalModuleKind).
CLAMPS = {
    "feed_through_clamp": ("Feed-Through Clamp", "Durchführungs-Klemme", 0x3B9E9C),
    "breaker_clamp": ("Breaker Clamp", "Schutzschalt-Klemme", 0xD6A832),
    "metering_clamp": ("Metering Clamp", "Messklemme", 0x54C7EC),
    "it_ups_feed_clamp": ("IT/UPS Feed Clamp", "IT/UPS-Versorgungsklemme", 0x36B34E),
    "exotic_48v_converter_clamp": ("Exotic 48 V Converter Clamp", "Exotische 48-V-Umsetzerklemme", 0x7A5CB0),
    "hv_feed_through_clamp": ("HV Feed-Through Clamp", "HS-Durchführungs-Klemme", 0xD96B27),
    "hv_breaker_clamp": ("HV Breaker Clamp", "HS-Schutzschalt-Klemme", 0xD96B27),
    "isolator_loto_clamp": ("Isolator LOTO Clamp", "Trennschalter-LOTO-Klemme", 0xC93B3B),
}

# Switchboard door items (PowerItems.DOOR_*).
DOORS = {
    "switchboard_door_small_solid": ("Small Solid Switchboard Door", "Kleine massive Schaltschranktür", 0x65768F),
    "switchboard_door_small_windowed": ("Small Windowed Switchboard Door", "Kleine verglaste Schaltschranktür", 0x65768F),
    "switchboard_door_tall_solid": ("Tall Solid Switchboard Door", "Hohe massive Schaltschranktür", 0x5B6B85),
    "switchboard_door_tall_windowed": ("Tall Windowed Switchboard Door", "Hohe verglaste Schaltschranktür", 0x5B6B85),
}

# E-Stop pillar block item (PowerItems.E_STOP_PILLAR).
E_STOP_PILLAR = {
    "e_stop_pillar": ("Emergency Stop Pillar", "Not-Halt-Säule", 0x65768F),
}

# Blockstate property values, exactly as registered in the block classes
# (SwitchboardBlock / SwitchboardDoorBlock / EStopPillarBlock + blockstate enums).
FACING_VALUES = ["north", "east", "south", "west"]
BUS_VALUES = ["single", "left", "center", "right"]
VISUAL_VALUES = ["off", "idle", "online", "overload", "lockout"]
BREAKER_VALUES = ["open", "closed", "tripped"]
DOOR_VARIANT_VALUES = ["none", "solid", "windowed"]


WRITTEN_ASSETS = set()
_PRUNE_SUBDIRS = ("blockstates", "items", "models", "textures")


def _track_asset(path):
    norm = os.path.normpath(path)
    if norm.startswith(os.path.normpath(ASSETS) + os.sep):
        WRITTEN_ASSETS.add(norm)


def _prune_stale_assets():
    """Remove any orphaned files under assets/syscore_power not emitted by this run."""
    removed = 0
    for sub in _PRUNE_SUBDIRS:
        base = os.path.join(ASSETS, sub)
        if not os.path.isdir(base):
            continue
        for root, dirs, files in os.walk(base, topdown=False):
            for fn in files:
                full = os.path.normpath(os.path.join(root, fn))
                if full not in WRITTEN_ASSETS:
                    os.remove(full)
                    removed += 1
            for d in dirs:
                dp = os.path.join(root, d)
                if not os.listdir(dp):
                    os.rmdir(dp)
    if removed:
        print(f"Pruned {removed} orphaned asset file(s).")


def write(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)
    _track_asset(path)


def write_json(path, obj):
    write(path, json.dumps(obj, indent=2, ensure_ascii=False, sort_keys=False) + "\n")


def _display_3d_block(gui_translation=(0, 0, 0), gui_scale=0.625):
    return {
        "gui": {
            "rotation": [30, 225, 0],
            "translation": list(gui_translation),
            "scale": [gui_scale, gui_scale, gui_scale],
        },
        "ground": {
            "rotation": [0, 0, 0],
            "translation": [0, 3, 0],
            "scale": [0.25, 0.25, 0.25],
        },
        "fixed": {
            "rotation": [0, 0, 0],
            "translation": [0, 0, 0],
            "scale": [0.5, 0.5, 0.5],
        },
        "thirdperson_righthand": {
            "rotation": [75, 45, 0],
            "translation": [0, 2.5, 0],
            "scale": [0.375, 0.375, 0.375],
        },
        "thirdperson_lefthand": {
            "rotation": [75, 45, 0],
            "translation": [0, 2.5, 0],
            "scale": [0.375, 0.375, 0.375],
        },
        "firstperson_righthand": {
            "rotation": [0, 45, 0],
            "translation": [0, 0, 0],
            "scale": [0.4, 0.4, 0.4],
        },
        "firstperson_lefthand": {
            "rotation": [0, 225, 0],
            "translation": [0, 0, 0],
            "scale": [0.4, 0.4, 0.4],
        },
    }


def write_3d_block_item(item_id, block_model_name, particle_tex, gui_translation=(0, 0, 0), gui_scale=0.625):
    """Emit MC 26.1.2 items/<id>.json + models/item/<id>.json pointing at a true 3D block model."""
    write_json(os.path.join(ASSETS, "items", item_id + ".json"),
               {"model": {"type": "minecraft:model", "model": f"{NS}:item/{item_id}"}})
    write_json(os.path.join(ASSETS, "models", "item", item_id + ".json"), {
        "parent": f"{NS}:block/{block_model_name}",
        "gui_light": "side",
        "textures": {"particle": f"{NS}:block/{particle_tex}"},
        "display": _display_3d_block(gui_translation=gui_translation, gui_scale=gui_scale),
    })


def _auto_face_uv(face, x0, y0, z0, x1, y1, z1):
    def c(v):
        return max(0.0, min(16.0, round(float(v), 3)))
    if face == "north":
        return [c(16 - x1), c(16 - y1), c(16 - x0), c(16 - y0)]
    if face == "south":
        return [c(x0), c(16 - y1), c(x1), c(16 - y0)]
    if face == "west":
        return [c(z0), c(16 - y1), c(z1), c(16 - y0)]
    if face == "east":
        return [c(16 - z1), c(16 - y1), c(16 - z0), c(16 - y0)]
    if face == "up":
        return [c(x0), c(z0), c(x1), c(z1)]
    return [c(x0), c(16 - z1), c(x1), c(16 - z0)]


def box_elem(x0, y0, z0, x1, y1, z1, tex, uv_map=None, omit=(), rotation=None, full_uv=False):
    """Build one axis-aligned (or rotated) element dict with safe [0..16] UVs."""
    uv_map = uv_map or {}
    faces = {}
    for f in ("north", "south", "east", "west", "up", "down"):
        if f in omit:
            continue
        tkey = tex.get(f) if isinstance(tex, dict) else tex
        if tkey is None:
            continue
        if f in uv_map:
            uv = list(uv_map[f])
        elif full_uv:
            uv = [0, 0, 16, 16]
        else:
            uv = _auto_face_uv(f, x0, y0, z0, x1, y1, z1)
        faces[f] = {"uv": uv, "texture": "#" + tkey}
    el = {"from": [x0, y0, z0], "to": [x1, y1, z1], "faces": faces}
    if rotation is not None:
        el["rotation"] = rotation
    return el


def write_block_model(name, textures, elements, render_type=None):
    """Write a block model JSON ensuring 'particle' and every referenced #key are declared directly."""
    tex_dict = {k: (v if ":" in v else f"{NS}:block/{v}") for k, v in textures.items()}
    obj = {"textures": tex_dict, "elements": elements}
    if render_type:
        obj["render_type"] = render_type
    write_json(os.path.join(ASSETS, "models", "block", name + ".json"), obj)
    return obj


def _draw_chassis_face(name, kind, frame_hex=0x536073, accent_hex=0xE0A82E, hv_warn=False,
                       has_port=False, port_col=0xC87A42, base_hex=0x333D4D):
    """Procedural opaque 16x16 Industrial Slate multi-face machine panel (zero #000000)."""
    img = Image.new("RGBA", (16, 16), rgba(base_hex))
    px = img.load()
    fr = ramp(frame_hex)
    sl = ramp(base_hex)
    st = ramp(STEEL)
    ar = ramp(accent_hex)

    # Outer 1px micro-chamfer frame (light top/left, cool-dark bottom/right).
    for i in range(16):
        px[i, 0] = fr[3]
        px[i, 15] = fr[0]
        px[0, i] = fr[3]
        px[15, i] = fr[0]
    for (bx, by) in ((1, 1), (14, 1), (1, 14), (14, 14)):
        px[bx, by] = st[3]

    if kind == "side":
        # Folded sheet-metal panel with seam, cooling louver bank & optional HV warning skirt.
        for x in range(2, 14):
            px[x, 2] = sl[3]
            px[x, 12] = sl[1]
        for y in range(4, 11, 2):
            for x in range(3, 13):
                px[x, y] = rgba(0x262E3B)
                px[x, y + 1] = sl[3 if y < 8 else 2]
        for x in range(2, 14):
            px[x, 11] = ar[2 if (x % 3 != 0) else 1]
    elif kind == "top":
        # Bolted maintenance hatch + lifting-eye corner lugs + cooling grille (NO electrical port).
        for x in range(3, 13):
            px[x, 3] = rgba(0x262E3B)
            px[x, 12] = rgba(0x5B6B85)
        for y in range(3, 13):
            px[3, y] = rgba(0x262E3B)
            px[12, y] = rgba(0x5B6B85)
        for y in range(4, 12):
            for x in range(4, 12):
                px[x, y] = rgba(0x3B4657 if (x + y) % 2 == 0 else 0x333D4D)
        for y in (5, 7, 9):
            for x in range(5, 11):
                px[x, y] = rgba(0x262E3B)
        for (lx, ly) in ((2, 2), (13, 2), (2, 13), (13, 13)):
            px[lx, ly] = st[4]
        for x in range(6, 10):
            px[x, 13] = ar[2]
    elif kind == "bottom":
        # Heavy mounting flange, earthing lug & vibration isolation feet.
        for y in range(2, 14):
            for x in range(2, 14):
                px[x, y] = rgba(0x262E3B if (x in (2, 13) or y in (2, 13)) else 0x333D4D)
        for (fx, fy) in ((1, 1), (2, 1), (1, 2), (14, 1), (13, 1), (14, 2),
                         (1, 14), (2, 14), (1, 13), (14, 14), (13, 14), (14, 13)):
            px[fx, fy] = rgba(0x191F28)
        for x in range(5, 11):
            for y in range(5, 11):
                px[x, y] = rgba(0x414D61 if (x in (5, 10) or y in (5, 10)) else 0x262E3B)
        if has_port:
            # Conduit junction boss on solar_panel bottom (where canConnect(DOWN) == true).
            pr = ramp(port_col)
            for y in range(6, 10):
                for x in range(6, 10):
                    px[x, y] = pr[2 if (x in (6, 9) or y in (6, 9)) else 3]
        else:
            # Earthing stud.
            px[7, 7] = rgba(GOLD)
            px[8, 8] = rgba(GOLD)
    elif kind == "back":
        # Rear sheet panel; electrical port flange drawn ONLY when has_port=True.
        for x in range(2, 14):
            px[x, 2] = sl[3]
            px[x, 13] = sl[1]
        for y in (3, 12):
            for x in range(3, 13):
                px[x, y] = rgba(0x262E3B)
        if has_port:
            pr = ramp(port_col)
            for y in range(5, 11):
                for x in range(5, 11):
                    px[x, y] = rgba(0x191F28)
            for y in range(6, 10):
                for x in range(6, 10):
                    px[x, y] = pr[3 if (x == 6 or y == 6) else 1]
            px[7, 7] = rgba(0x262E3B)
            px[8, 8] = rgba(0x262E3B)
            # Corner bolts on port flange.
            for (bx, by) in ((4, 4), (11, 4), (4, 11), (11, 11)):
                px[bx, by] = st[4]
        else:
            # Structural rear access plate (multiblock backplane / local clamp mount).
            for y in range(4, 12):
                for x in range(4, 12):
                    px[x, y] = rgba(0x414D61)
            for x in range(4, 12):
                px[x, 4] = sl[3]
                px[x, 11] = rgba(0x262E3B)
            for y in (6, 8, 10):
                for x in range(5, 11):
                    px[x, y] = rgba(0x262E3B)
    elif kind == "interior":
        # Recessed switchboard cabinet interior backplane (DIN ducting, cable channels).
        for y in range(16):
            for x in range(16):
                if x in (2, 3, 12, 13):
                    px[x, y] = rgba(0x262E3B)
                elif y % 3 == 0:
                    px[x, y] = rgba(0x3D495C)
                else:
                    px[x, y] = rgba(0x2B3444)
        for y in range(2, 14, 2):
            px[2, y] = rgba(0x4D5B72)
            px[13, y] = rgba(0x4D5B72)
        for x in range(4, 12):
            px[x, 6] = rgba(0x5B6B85)
            px[x, 9] = rgba(0x191F28)
    elif kind == "bezel":
        # Crisp anodized front bezel / frame material.
        for y in range(16):
            for x in range(16):
                if x == 0 or y == 0:
                    px[x, y] = fr[3]
                elif x == 15 or y == 15:
                    px[x, y] = fr[0]
                elif (x + y) % 5 == 0:
                    px[x, y] = fr[2]
                else:
                    px[x, y] = fr[1]
        for (bx, by) in ((1, 1), (14, 1), (1, 14), (14, 14)):
            px[bx, by] = st[4]

    if hv_warn and kind in ("side", "back"):
        for x in range(1, 15):
            c = GOLD if (x // 2) % 2 == 0 else 0x191F28
            px[x, 13] = rgba(c)
            px[x, 14] = rgba(0x191F28 if c == GOLD else GOLD)

    _save_opaque_block_png(name, img)


def _draw_solid_color_tex(name, base_hex, accent_hex=None):
    img = Image.new("RGBA", (16, 16), rgba(base_hex))
    px = img.load()
    rp = ramp(base_hex)
    for y in range(16):
        for x in range(16):
            if x == 0 or y == 0:
                px[x, y] = rp[3]
            elif x == 15 or y == 15:
                px[x, y] = rp[0]
            else:
                px[x, y] = rp[2]
    if accent_hex is not None:
        ar = ramp(accent_hex)
        for x in range(2, 14):
            px[x, 2] = ar[3]
            px[x, 13] = ar[1]
    _save_opaque_block_png(name, img)


def _draw_shared_m2_textures():
    """Generate shared Industrial Slate multi-face chassis and widget textures."""
    _draw_chassis_face("switchboard_interior", "interior")
    _draw_chassis_face("machine_side_lv", "side", 0x536073, 0xE0A82E, hv_warn=False)
    _draw_chassis_face("machine_side_hv", "side", 0x28303D, 0xE0A82E, hv_warn=True)
    _draw_chassis_face("machine_top_lv", "top", 0x536073, 0xC87A42)
    _draw_chassis_face("machine_top_hv", "top", 0x28303D, 0xE0A82E)
    _draw_chassis_face("machine_bottom_lv", "bottom", 0x536073, 0xC87A42, has_port=False)
    _draw_chassis_face("machine_bottom_hv", "bottom", 0x28303D, 0xE0A82E, has_port=False)
    _draw_chassis_face("machine_back_port_lv", "back", 0x536073, 0xC87A42, hv_warn=False, has_port=True, port_col=0xC87A42)
    _draw_chassis_face("machine_back_port_hv", "back", 0x28303D, 0xE0A82E, hv_warn=True, has_port=True, port_col=0xD96B27)
    _draw_chassis_face("machine_back_panel_lv", "back", 0x536073, 0xE0A82E, hv_warn=False, has_port=False)
    _draw_chassis_face("machine_back_panel_hv", "back", 0x28303D, 0xE0A82E, hv_warn=True, has_port=False)
    _draw_chassis_face("machine_back_clamp_48v", "back", 0x536073, 0x8A6BA8, hv_warn=False, has_port=False)
    _draw_chassis_face("machine_bezel_t1", "bezel", TIER_FRAME[1][0])
    _draw_chassis_face("machine_bezel_t2", "bezel", TIER_FRAME[2][0])
    _draw_chassis_face("machine_bezel_t3", "bezel", TIER_FRAME[3][0])
    _draw_chassis_face("machine_bezel_t4", "bezel", TIER_FRAME[4][0])
    _draw_chassis_face("solar_panel_bottom", "bottom", 0x536073, 0xC87A42, has_port=True, port_col=0xC87A42)
    _draw_chassis_face("solar_rail_metal", "bezel", 0x4D5B72)
    _draw_chassis_face("cabinet_din_rail", "bezel", 0x7B8EA6)
    _draw_chassis_face("copper_busbar_3d", "bezel", COPPER)
    _draw_solid_color_tex("widget_loto_gold", GOLD)
    _draw_solid_color_tex("widget_loto_red", 0xE54845)
    _draw_solid_color_tex("widget_steel", STEEL)
    _draw_solid_color_tex("widget_breaker_dark", 0x27303E)
    _draw_solid_color_tex("widget_breaker_red", 0xC93B3B)
    _draw_solid_color_tex("widget_formed_green", GREEN)
    _draw_solid_color_tex("widget_soc_green", GREEN)
    _draw_solid_color_tex("widget_soc_amber", GOLD)
    _draw_solid_color_tex("widget_soc_red", 0xE54845)
    _draw_solid_color_tex("widget_soc_cyan", 0x79BAFF)
    for state, col in (("off", 0x5B6B85), ("idle", 0x5B6B85), ("online", 0x36B34E),
                       ("overload", 0xE0A82E), ("lockout", 0xE54845)):
        _draw_solid_color_tex(f"widget_led_{state}", col)
    # Tinted window glass for 3D door cutouts (semi-transparent allowed on glass per design system).
    glass = Image.new("RGBA", (16, 16), (0x6B, 0x8A, 0xA8, 72))
    gpx = glass.load()
    for i in range(16):
        gpx[i, 0] = (0x93, 0xA6, 0xC0, 140)
        gpx[i, 15] = (0x27, 0x30, 0x3E, 140)
        gpx[0, i] = (0x93, 0xA6, 0xC0, 140)
        gpx[15, i] = (0x27, 0x30, 0x3E, 140)
    for i in range(3, 12):
        gpx[i, 14 - i] = (0xCB, 0xD9, 0xEB, 160)
        if i + 1 < 15:
            gpx[i + 1, 14 - i] = (0xA9, 0xD4, 0xE6, 110)
    _save_block_image("door_glass_pane", glass)
    _draw_chassis_face("door_frame_slate", "bezel", 0x414D61)
    _draw_chassis_face("door_panel_solid", "side", 0x414D61, 0x5B6B85, hv_warn=False, base_hex=0x3A4557)


def _draw_casing_variants(block_id, frame_hex=0x536073, accent_hex=0x65768F, is_hv=False):
    """Create multi-face top/bottom/side variants for a structural casing block (keeping <block_id>.png intact)."""
    _draw_chassis_face(f"{block_id}_top", "top", frame_hex, accent_hex)
    _draw_chassis_face(f"{block_id}_bottom", "bottom", frame_hex, accent_hex)


def _strip_outline(img, mask):
    """Remove auto-outline pixels: any opaque pixel outside the given mask becomes transparent.

    Canvas.render() adds a 1px #27303E outline ring around every drawn shape; for items that
    must match a syscore-core template silhouette 1:1 (IoU >= 0.85) this ring is stripped so
    the rendered alpha mask equals the core mask exactly.
    """
    px = img.load()
    for x in range(16):
        for y in range(16):
            if (x, y) not in mask:
                px[x, y] = (0, 0, 0, 0)
    return img


def save_png(name, canvas):
    path = os.path.join(ASSETS, "textures", "item", name + ".png")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    canvas.render().save(path)
    _track_asset(path)


def _jappa_shade(base_rgb, factor):
    """JAPPA shading: darken towards cool slate (never pure black), lighten towards white."""
    r, g, b = base_rgb
    if factor < 1.0:
        # shadow: scale down but shift slightly cooler (blue channel kept higher)
        return (max(0, int(r * factor)), max(0, int(g * factor)), min(255, int(b * factor + 8)))
    f = min(factor, 1.6)
    return (min(255, int(r * f)), min(255, int(g * f)), min(255, int(b * f)))


def save_fluid_png(name, base_rgb):
    """Render a 16x16 fluid still texture: full-alpha liquid surface with soft JAPPA waves."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 255))
    px = img.load()
    for y in range(16):
        for x in range(16):
            wave = 1.0 + 0.09 * ((x + y * 3) % 7 - 3) / 3.0
            if (x * 5 + y * 2) % 11 == 0:
                wave *= 0.94
            r, g, b = _jappa_shade(base_rgb, wave)
            if r == 0 and g == 0 and b == 0:
                r, g, b = 10, 12, 16
            px[x, y] = (r, g, b, 255)
    path = os.path.join(ASSETS, "textures", "block", name + ".png")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path)
    _track_asset(path)


def fluid_block_model(fid):
    """Fluid particle model: real 'elements' cube whose faces use #particle only."""
    return {
        "textures": {"particle": f"{NS}:block/{fid}_still"},
        "elements": [{
            "from": [0, 0, 0],
            "to": [16, 16, 16],
            "faces": {
                "north": {"uv": [0, 0, 16, 16], "texture": "#particle"},
                "east": {"uv": [0, 0, 16, 16], "texture": "#particle"},
                "south": {"uv": [0, 0, 16, 16], "texture": "#particle"},
                "west": {"uv": [0, 0, 16, 16], "texture": "#particle"},
                "up": {"uv": [0, 0, 16, 16], "texture": "#particle"},
                "down": {"uv": [0, 0, 16, 16], "texture": "#particle"}
            }
        }]
    }


def save_core_parity_png(name, canvas, mask):
    """Render a canvas and force its alpha silhouette to EXACTLY the given core mask (IoU 1.0)."""
    img = _strip_outline(canvas.render(), mask)
    px = img.load()
    for (x, y) in sorted(mask, key=lambda p: (p[1], p[0])):
        if not (0 <= x < 16 and 0 <= y < 16):
            continue
        cur = px[x, y]
        if cur[3] == 0:
            px[x, y] = (0x65, 0x76, 0x8F, 255)
    path = os.path.join(ASSETS, "textures", "item", name + ".png")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path)
    _track_asset(path)


def item_files(item_id):
    write_json(os.path.join(ASSETS, "items", item_id + ".json"),
               {"model": {"type": "minecraft:model", "model": f"{NS}:item/{item_id}"}})
    write_json(os.path.join(ASSETS, "models", "item", item_id + ".json"),
               {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/{item_id}"}})


# ──────────────────────────────────────────────────────────────────────
# Multipart block models & textures for switchboard / door / e-stop
# ──────────────────────────────────────────────────────────────────────

def _save_block_image(name, img):
    """Save a 16x16 PIL RGBA image directly to textures/block/."""
    path = os.path.join(ASSETS, "textures", "block", name + ".png")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path)
    _track_asset(path)


def _save_opaque_block_png(name, img):
    """Save a 16x16 block texture guaranteeing alpha == 255 and no #000000 on every pixel."""
    px = img.load()
    for y in range(16):
        for x in range(16):
            r, g, b, a = px[x, y]
            if a != 255:
                a = 255
            if r == 0 and g == 0 and b == 0:
                r, g, b = 0x19, 0x1F, 0x28
            px[x, y] = (r, g, b, a)
    _save_block_image(name, img)


def _quad_model(name, quads, render_type=None):
    """Write a real cuboid-geometry block model."""
    textures = {"particle": f"{NS}:block/{quads[0][2]}"}
    for (_, _, tex) in quads:
        textures.setdefault(tex, f"{NS}:block/{tex}")
    elements = []
    for (f, t, tex) in quads:
        elements.append({
            "from": list(f), "to": list(t),
            "faces": {
                "north": {"uv": [0, 0, 16, 16], "texture": "#" + tex},
                "east": {"uv": [0, 0, 16, 16], "texture": "#" + tex},
                "south": {"uv": [0, 0, 16, 16], "texture": "#" + tex},
                "west": {"uv": [0, 0, 16, 16], "texture": "#" + tex},
                "up": {"uv": [0, 0, 16, 16], "texture": "#" + tex},
                "down": {"uv": [0, 0, 16, 16], "texture": "#" + tex},
            },
        })
    write_block_model(name, textures, elements, render_type=render_type)


def _north_overlay_model(name, z_from, z_to, texture):
    """Single-face north-front cutout overlay plane."""
    write_block_model(name, {
        "particle": f"{NS}:block/{texture}",
        texture: f"{NS}:block/{texture}",
    }, [{
        "from": [0, 0, z_from],
        "to": [16, 16, z_to],
        "faces": {
            "north": {"uv": [0, 0, 16, 16], "texture": "#" + texture},
        },
    }], render_type="minecraft:cutout")


def _draw_bus_segment(base_col, seg_type):
    """Draw a seamless horizontal copper busbar segment for the north face.

    On a north face, u=0 (x=0) faces East (facing.getClockWise() = leftMatch) and
    u=16 (x=15) faces West (facing.getCounterClockWise() = rightMatch).
    """
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = img.load()
    rp = ramp(base_col)
    gold = ramp(GOLD)
    if seg_type == "single":
        x_start, x_end = 2, 13
        cap_left, cap_right = True, True
        lug_xs = (7, 8)
    elif seg_type == "left":
        x_start, x_end = 0, 13
        cap_left, cap_right = False, True
        lug_xs = (6, 7)
    elif seg_type == "right":
        x_start, x_end = 2, 15
        cap_left, cap_right = True, False
        lug_xs = (8, 9)
    else:  # center
        x_start, x_end = 0, 15
        cap_left, cap_right = False, False
        lug_xs = (7, 8)

    for x in range(x_start, x_end + 1):
        px[x, 2] = OUTLINE
        px[x, 3] = rp[3]
        px[x, 4] = rp[2]
        px[x, 5] = OUTLINE
    if cap_left:
        for y in range(2, 6):
            px[1, y] = OUTLINE
    if cap_right:
        for y in range(2, 6):
            px[14, y] = OUTLINE
    for lx in lug_xs:
        px[lx, 3] = gold[3]
        px[lx, 4] = gold[2]
    _save_block_image(f"switchboard_bus_{seg_type}", img)


def _draw_led(color, state):
    """2x2 px status LED overlay on transparent background, positioned clear of busbar and breaker."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = img.load()
    col = rgba(color)
    bezel = ramp(SLATE)[0]
    # 2x2 LED core at (12..13, 6..7) with dark bezel around it.
    for dx in (0, 1):
        for dy in (0, 1):
            px[12 + dx, 6 + dy] = col
    for p in ((11, 6), (11, 7), (14, 6), (14, 7), (12, 5), (13, 5), (12, 8), (13, 8)):
        px[p[0], p[1]] = bezel
    # Bright top-left highlight pixel inside the LED.
    px[12, 6] = tuple(min(255, v + 52) for v in col[:3]) + (255,)
    _save_block_image("switchboard_led_" + state, img)


def _draw_breaker(state):
    """Mechanical breaker lever overlay on transparent background (open, closed, 45-deg tripped)."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = img.load()
    handle = ramp(TUNGSTEN)
    gold = ramp(GOLD)
    if state == "open":
        # Lever pointing down.
        for y in range(9, 14):
            px[7, y] = handle[3]
            px[8, y] = handle[2]
            px[6, y] = OUTLINE
            px[9, y] = OUTLINE
        px[7, 14] = OUTLINE
        px[8, 14] = OUTLINE
        px[7, 9] = gold[3]
        px[8, 9] = gold[2]
    elif state == "closed":
        # Lever pointing up.
        for y in range(6, 11):
            px[7, y] = handle[3]
            px[8, y] = handle[2]
            px[6, y] = OUTLINE
            px[9, y] = OUTLINE
        px[7, 5] = OUTLINE
        px[8, 5] = OUTLINE
        px[7, 10] = gold[3]
        px[8, 10] = gold[2]
    elif state == "tripped":
        # True 45-degree diagonal lever from pivot (6, 10) up-right to (10, 6).
        for step in range(5):
            x = 6 + step
            y = 10 - step
            px[x, y] = handle[3]
            if x + 1 < 16:
                px[x + 1, y] = handle[1]
            if y - 1 >= 0:
                px[x, y - 1] = OUTLINE
            if x + 1 < 16 and y + 1 < 16:
                px[x + 1, y + 1] = OUTLINE
        px[6, 10] = gold[3]
        px[7, 10] = gold[2]
        px[6, 9] = gold[2]
        px[10, 6] = handle[4]
        px[11, 6] = OUTLINE
        px[10, 5] = OUTLINE
    _save_block_image(f"switchboard_breaker_{state}", img)


def _draw_loto():
    """3x4 px yellow-red LOTO padlock overlay placed directly over the breaker lever."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = img.load()
    steel = ramp(STEEL)
    slate0 = ramp(SLATE)[0]
    # Steel shackle arc.
    for p in ((6, 6), (7, 5), (8, 5), (9, 6)):
        px[p[0], p[1]] = steel[3]
    # Outline around lock body (x=5..10, y=7..12).
    for x in range(6, 10):
        px[x, 7] = rgba(GOLD)
        px[x, 8] = rgba(GOLD)
        px[x, 9] = rgba(0xE54845)
        px[x, 10] = rgba(0xE54845)
        px[x, 11] = OUTLINE
    for y in range(7, 11):
        px[5, y] = OUTLINE
        px[10, y] = OUTLINE
    # Keyhole.
    px[7, 8] = slate0
    px[8, 9] = slate0
    _save_block_image("switchboard_loto_locked", img)


def _draw_door_texture(name, variant, hinge_left=False):
    """Draw a 16x16 Industrial Slate switchboard door texture.

    Windowed doors have a true transparent glass opening (alpha=0) with a dark
    gasket frame and subtle diagonal specular reflection so interior LEDs and
    breaker levers remain visible through the door.
    """
    img = Image.new("RGBA", (16, 16), rgba(0x414D61))
    px = img.load()
    steel = ramp(STEEL)
    slate = ramp(SLATE)
    gold = ramp(GOLD)
    green = ramp(GREEN)

    # Outer 1px micro-bevel (light top/left, dark bottom/right).
    for x in range(16):
        px[x, 0] = steel[3]
        px[x, 15] = slate[0]
    for y in range(16):
        px[0, y] = steel[3]
        px[15, y] = slate[0]
    # Inner subtle panel border.
    for x in range(1, 15):
        px[x, 1] = rgba(0x5B6B85)
        px[x, 14] = rgba(0x262E3B)
    for y in range(1, 15):
        px[1, y] = rgba(0x5B6B85)
        px[14, y] = rgba(0x262E3B)

    if variant == "solid":
        for x in range(3, 13):
            px[x, 3] = rgba(0x262E3B)
            px[x, 12] = rgba(0x5B6B85)
        for y in range(3, 13):
            px[3, y] = rgba(0x262E3B)
            px[12, y] = rgba(0x5B6B85)
    elif variant == "windowed":
        # Dark gasket border around transparent safety-glass window.
        for x in range(4, 12):
            px[x, 3] = rgba(0x191F28)
            px[x, 11] = rgba(0x191F28)
        for y in range(3, 12):
            px[4, y] = rgba(0x191F28)
            px[11, y] = rgba(0x191F28)
        # Clear opening so breaker/LED/LOTO stay visible behind closed glass.
        for y in range(4, 11):
            for x in range(5, 11):
                px[x, y] = (0, 0, 0, 0)
        # Fine diagonal reflection streak.
        for i in range(4):
            rx, ry = 6 + i, 9 - i
            if 5 <= rx <= 10 and 4 <= ry <= 10:
                px[rx, ry] = (0xA9, 0xD4, 0xE6, 255)

    # Hinges on the hinged side; rotary latch handle on the opposite side.
    hx = 1 if hinge_left else 14
    lx = 12 if hinge_left else 2
    for hy in (3, 11):
        px[hx, hy] = steel[4]
        px[hx, hy + 1] = slate[0]
    px[lx, 8] = gold[3]
    px[lx, 9] = gold[2]
    px[lx + (1 if not hinge_left else 0), 8] = gold[2]
    # Small 2x1 LED light-pipe indicator near the top corner opposite the hinges.
    px[lx, 2] = green[2]
    px[lx + 1, 2] = green[3]
    _save_block_image(name, img)


def _draw_estop_textures():
    """Generate three 100% opaque 16x16 textures for the 3D E-Stop pillar."""
    # Slate housing (also used as particle texture).
    slate_img = Image.new("RGBA", (16, 16), rgba(0x414D61))
    px = slate_img.load()
    steel = ramp(STEEL)
    slate = ramp(SLATE)
    for x in range(16):
        px[x, 0] = steel[3]
        px[x, 15] = slate[0]
        px[x, 1] = rgba(0x5B6B85)
        px[x, 14] = rgba(0x262E3B)
    for y in range(16):
        px[0, y] = steel[3]
        px[15, y] = slate[0]
    for (bx, by) in ((2, 2), (13, 2), (2, 13), (13, 13)):
        px[bx, by] = steel[4]
    _save_opaque_block_png("e_stop_pillar_closed", slate_img)

    # Protective amber collar (#E0A82E) with dark-slate warning border (#191F28).
    collar_img = Image.new("RGBA", (16, 16), rgba(GOLD))
    cpx = collar_img.load()
    gold_r = ramp(GOLD)
    for x in range(16):
        cpx[x, 0] = gold_r[3]
        cpx[x, 15] = rgba(0x191F28)
        if (x // 2) % 2 == 0:
            cpx[x, 14] = rgba(0x191F28)
    for y in range(16):
        cpx[0, y] = gold_r[3]
        cpx[15, y] = gold_r[1]
    _save_opaque_block_png("e_stop_collar", collar_img)

    # Emergency red mushroom button (#E54845).
    btn_img = Image.new("RGBA", (16, 16), rgba(0xE54845))
    bpx = btn_img.load()
    red_r = ramp(0xE54845)
    for x in range(16):
        bpx[x, 0] = red_r[3]
        bpx[x, 15] = red_r[0]
    for y in range(16):
        bpx[0, y] = red_r[3]
        bpx[15, y] = red_r[0]
    for x in range(3, 13):
        for y in range(3, 13):
            bpx[x, y] = red_r[2]
    for x in range(4, 11):
        bpx[x, 4] = red_r[3]
    bpx[5, 5] = red_r[4]
    bpx[6, 5] = red_r[4]
    _save_opaque_block_png("e_stop_pillar_pressed", btn_img)


def _estop_model(name, pressed):
    """Multi-element opaque 3D model for the E-Stop pillar (2 px mechanical latch travel)."""
    elements = [
        # Base flange (4..12, 0..2, 4..12).
        {
            "from": [4, 0, 4], "to": [12, 2, 12],
            "faces": {
                "north": {"uv": [0, 0, 16, 4], "texture": "#slate"},
                "south": {"uv": [0, 0, 16, 4], "texture": "#slate"},
                "east": {"uv": [0, 0, 16, 4], "texture": "#slate"},
                "west": {"uv": [0, 0, 16, 4], "texture": "#slate"},
                "up": {"uv": [0, 0, 16, 16], "texture": "#slate"},
                "down": {"uv": [0, 0, 16, 16], "texture": "#slate"},
            },
        },
        # Main column (5..11, 2..14, 5..11).
        {
            "from": [5, 2, 5], "to": [11, 14, 11],
            "faces": {
                "north": {"uv": [2, 0, 14, 16], "texture": "#slate"},
                "south": {"uv": [2, 0, 14, 16], "texture": "#slate"},
                "east": {"uv": [2, 0, 14, 16], "texture": "#slate"},
                "west": {"uv": [2, 0, 14, 16], "texture": "#slate"},
                "up": {"uv": [2, 2, 14, 14], "texture": "#slate"},
                "down": {"uv": [2, 2, 14, 14], "texture": "#slate"},
            },
        },
        # Top cap (4.5..11.5, 14..15, 4.5..11.5).
        {
            "from": [4.5, 14, 4.5], "to": [11.5, 15, 11.5],
            "faces": {
                "north": {"uv": [0, 0, 16, 3], "texture": "#slate"},
                "south": {"uv": [0, 0, 16, 3], "texture": "#slate"},
                "east": {"uv": [0, 0, 16, 3], "texture": "#slate"},
                "west": {"uv": [0, 0, 16, 3], "texture": "#slate"},
                "up": {"uv": [0, 0, 16, 16], "texture": "#slate"},
                "down": {"uv": [0, 0, 16, 16], "texture": "#slate"},
            },
        },
        # Protective yellow collar on the north front (4.5..11.5, 9.5..14, 4..5).
        {
            "from": [4.5, 9.5, 4], "to": [11.5, 14, 5],
            "faces": {
                "north": {"uv": [0, 0, 16, 16], "texture": "#collar"},
                "south": {"uv": [0, 0, 16, 16], "texture": "#collar"},
                "east": {"uv": [0, 0, 4, 16], "texture": "#collar"},
                "west": {"uv": [0, 0, 4, 16], "texture": "#collar"},
                "up": {"uv": [0, 0, 16, 4], "texture": "#collar"},
                "down": {"uv": [0, 0, 16, 4], "texture": "#collar"},
            },
        },
    ]
    if not pressed:
        # Unpressed: stem (z=3..4) + protruding mushroom cap (z=1.5..3).
        elements.append({
            "from": [6.5, 11, 3], "to": [9.5, 12.5, 4],
            "faces": {f: {"uv": [4, 4, 12, 12], "texture": "#slate"}
                      for f in ("north", "south", "east", "west", "up", "down")},
        })
        elements.append({
            "from": [5.5, 10.25, 1.5], "to": [10.5, 13.25, 3],
            "faces": {f: {"uv": [0, 0, 16, 16], "texture": "#button"}
                      for f in ("north", "south", "east", "west", "up", "down")},
        })
    else:
        # Pressed: latched 2 px inward (cap z=3.5..4).
        elements.append({
            "from": [5.5, 10.25, 3.5], "to": [10.5, 13.25, 4],
            "faces": {f: {"uv": [0, 0, 16, 16], "texture": "#button"}
                      for f in ("north", "south", "east", "west", "up", "down")},
        })
    write_json(os.path.join(ASSETS, "models", "block", name + ".json"), {
        "textures": {
            "particle": f"{NS}:block/e_stop_pillar_closed",
            "slate": f"{NS}:block/e_stop_pillar_closed",
            "collar": f"{NS}:block/e_stop_collar",
            "button": f"{NS}:block/e_stop_pillar_pressed",
        },
        "elements": elements,
    })


# ── Design-CI: Achse-1 Rahmenlegierung pro Tech-Tier (T1..T4) ────────────
TIER_FRAME = {
    1: (0x536073, 0xB87D44),
    2: (0x7B8EA6, 0x4E6E9E),
    3: (0x28303D, 0x9CA8B8),
    4: (0x1B2230, 0x3B8DF8),
}
# Achse-3 Power-&-Grid-Spannungsbanderole pro Schrank (2px).
PT_BAND = {
    "switchboard_pt1": [0xC87A42],
    "switchboard_pt2": [0x3B9E9C],
    "switchboard_pt3": [0xD6A832],
    "switchboard_pt4": [0xD96B27],
    "switchboard_pt5": [0xD96B27, 0xF0A050],   # Doppelstreifen
    "switchboard_pt6": [0xC93B3B],
    "switchboard_pt7": [0xDDE5EE, 0xB82E2E],
    "switchboard_pt8": [0x3B8DF8, 0x79BAFF],   # Doppel-Ring
}
# Tech-Tier-Index je Schrank (für Achse-1/Achse-2).
PT_TIER = {
    "switchboard_pt1": 1, "switchboard_pt2": 1,
    "switchboard_pt3": 2, "switchboard_pt4": 2,
    "switchboard_pt5": 3, "switchboard_pt6": 3,
    "switchboard_pt7": 4, "switchboard_pt8": 4,
}
PT_HEAVY = {"switchboard_pt2", "switchboard_pt5", "switchboard_pt8"}


def _draw_pt_base(bid):
    """16x16 base cabinet texture per Design-CI (Industrial Slate + 3-Achsen).

    All 256 pixels are strictly opaque RGBA (alpha == 255) with zero #000000.
    """
    tier = PT_TIER[bid]
    frame, alloy = TIER_FRAME[tier]
    img = Image.new("RGBA", (16, 16), rgba(0x333D4D))
    px = img.load()
    # Achse 1: Rahmenlegierung (Außenkante + Eckbeschläge).
    for x in range(16):
        px[x, 0] = rgba(frame)
        px[x, 15] = rgba(frame)
    for y in range(16):
        px[0, y] = rgba(frame)
        px[15, y] = rgba(frame)
    for (ex, ey) in ((1, 1), (14, 1), (1, 14), (14, 14)):
        px[ex, ey] = rgba(alloy)
    # Innentürfläche SURFACE_ELEVATED #414D61.
    for x in range(3, 13):
        for y in range(5, 13):
            px[x, y] = rgba(0x414D61)
    # Spannungsbanderole (2px oben).
    bands = PT_BAND[bid]
    for i, col in enumerate(bands[:2]):
        yy = 2 + i * 2
        band_ramp = ramp(col)
        for x in range(2, 14):
            px[x, yy] = band_ramp[3 if (x + i) % 2 == 0 else 2]
    # Achse 2: Typenschild 8x3 mit Tier-Strichen #CBD9EB.
    for x in range(4, 12):
        px[x, 6] = rgba(0x27303E)
    for i in range(tier):
        px[5 + i, 7] = rgba(0xCBD9EB)
    if bid in PT_HEAVY:
        # Doppelte Unterstreichung + Akzentpunkt.
        for x in range(5, 9):
            px[x, 8] = rgba(0xCBD9EB)
        px[10, 7] = rgba(GOLD)
    # HV-Warnkante (PT4..PT8): 2px diagonal gestreift #191F28/#E0A82E unten.
    if bid in ("switchboard_pt4", "switchboard_pt5",
               "switchboard_pt6", "switchboard_pt7", "switchboard_pt8"):
        for x in range(1, 15):
            col = 0xE0A82E if (x // 2) % 2 == 0 else 0x191F28
            px[x, 13] = rgba(col)
            px[x, 14] = rgba(0x191F28 if col == 0xE0A82E else 0xE0A82E)
    _save_opaque_block_png(bid + "_base", img)


def _switchboard_frame_elements(z0, include_composite_bus=False, include_composite_widgets=False):
    """Disjoint 3D recessed cabinet enclosure: rear body, 2px front frame, DIN rail, breaker module."""
    back = {"north": "interior", "south": "back", "east": "side", "west": "side", "up": "top", "down": "bottom"}
    front_tex = {"north": "base", "south": "bezel", "east": "side", "west": "side", "up": "top", "down": "bottom"}
    elems = [
        # Recessed back enclosure body (front interior face at z = z0 + 2).
        box_elem(0, 0, z0 + 2, 16, 16, 16, back, uv_map={
            "north": [0, 0, 16, 16],
            "south": [0, 0, 16, 16],
            "east": [z0 + 2, 0, 16, 16],
            "west": [z0 + 2, 0, 16, 16],
            "up": [0, z0 + 2, 16, 16],
            "down": [0, z0 + 2, 16, 16],
        }),
        # Top header beam (alloy frame + voltage banderole on north face).
        box_elem(0, 13, z0, 16, 16, z0 + 2, front_tex, omit=("south",), uv_map={
            "north": [0, 0, 16, 3],
            "up": [0, z0, 16, z0 + 2],
        }),
        # Bottom plinth beam (alloy frame / 2px HV warning skirt on north face).
        box_elem(0, 0, z0, 16, 3, z0 + 2, front_tex, omit=("south",), uv_map={
            "north": [0, 13, 16, 16],
            "down": [0, 16 - (z0 + 2), 16, 16 - z0],
        }),
        # West (right) vertical pillar split around busbar slot y=[11..12.4].
        box_elem(0, 3, z0, 2, 11, z0 + 2, {"north": "base", "south": "bezel", "east": "bezel", "west": "side", "up": "bezel", "down": "bezel"},
                 omit=("south", "down"), uv_map={"north": [14, 5, 16, 13]}),
        box_elem(0, 12.4, z0, 2, 13, z0 + 2, {"north": "base", "south": "bezel", "east": "bezel", "west": "side", "up": "bezel", "down": "bezel"},
                 omit=("south", "up"), uv_map={"north": [14, 3, 16, 3.6]}),
        # East (left) vertical pillar split around busbar slot y=[11..12.4].
        box_elem(14, 3, z0, 16, 11, z0 + 2, {"north": "base", "south": "bezel", "east": "side", "west": "bezel", "up": "bezel", "down": "bezel"},
                 omit=("south", "down"), uv_map={"north": [0, 5, 2, 13]}),
        box_elem(14, 12.4, z0, 16, 13, z0 + 2, {"north": "base", "south": "bezel", "east": "side", "west": "bezel", "up": "bezel", "down": "bezel"},
                 omit=("south", "up"), uv_map={"north": [0, 3, 2, 3.6]}),
        # Internal 3D DIN top-hat mounting rail inside cavity.
        box_elem(2, 6.6, z0 + 1.4, 14, 8.4, z0 + 2.0, "din", omit=("south", "east", "west"), full_uv=True),
        # Internal 3D breaker/relay module carrying the 8x3 Tier Nameplate.
        box_elem(3.5, 4.5, z0 + 0.8, 12.5, 10.5, z0 + 1.4,
                 {"north": "base", "east": "bezel", "west": "bezel", "up": "bezel", "down": "bezel"},
                 uv_map={"north": [3.5, 5.5, 12.5, 11.5]}),
    ]
    if include_composite_bus:
        elems += [
            box_elem(2.2, 11.1, z0 + 0.6, 13.8, 12.3, z0 + 1.6, "bus", full_uv=True),
            box_elem(0, 11, z0, 2, 12.4, z0 + 2, "bezel", omit=("south", "up", "down"), full_uv=True),
            box_elem(14, 11, z0, 16, 12.4, z0 + 2, "bezel", omit=("south", "up", "down"), full_uv=True),
        ]
    if include_composite_widgets:
        elems += [
            box_elem(10.2, 8.8, z0 + 0.45, 11.8, 10.0, z0 + 0.80, "led_on", omit=("south",), full_uv=True),
            box_elem(7.0, 6.8, z0 + 0.50, 9.0, 8.0, z0 + 0.80, "brk_dark", omit=("south",), full_uv=True),
            box_elem(7.2, 8.0, z0 + 0.28, 8.8, 9.6, z0 + 0.68, "brk_red", full_uv=True),
        ]
    return elems


def switchboard_base_model(bid):
    """3D recessed switchboard enclosure: LV half-block (z=8..16) or HV full block (z=0..16)."""
    half = bid in ("switchboard_pt1", "switchboard_pt2", "switchboard_pt3")
    tier = PT_TIER[bid]
    cls = "lv" if half else "hv"
    z0 = 8 if half else 0
    base_textures = {
        "particle": f"{NS}:block/{bid}_base",
        "base": f"{NS}:block/{bid}_base",
        "interior": f"{NS}:block/switchboard_interior",
        "side": f"{NS}:block/machine_side_{cls}",
        "back": f"{NS}:block/machine_back_port_{cls}",
        "top": f"{NS}:block/machine_top_{cls}",
        "bottom": f"{NS}:block/machine_bottom_{cls}",
        "bezel": f"{NS}:block/machine_bezel_t{tier}",
        "din": f"{NS}:block/cabinet_din_rail",
    }
    write_block_model(bid + "_base", base_textures, _switchboard_frame_elements(z0))
    # Composite 3D inventory/hand item model (frame + busbar + online LED + closed breaker).
    item_textures = dict(base_textures)
    item_textures.update({
        "bus": f"{NS}:block/copper_busbar_3d",
        "led_on": f"{NS}:block/widget_led_online",
        "brk_dark": f"{NS}:block/widget_breaker_dark",
        "brk_red": f"{NS}:block/widget_breaker_red",
    })
    write_block_model(
        bid + "_item_3d",
        item_textures,
        _switchboard_frame_elements(z0, include_composite_bus=True, include_composite_widgets=True),
    )


def switchboard_item_model(bid):
    """Item model pointing at the composite 3D switchboard preview model."""
    half = bid in ("switchboard_pt1", "switchboard_pt2", "switchboard_pt3")
    write_3d_block_item(
        bid,
        bid + "_item_3d",
        bid + "_base",
        gui_translation=(0, 0, -2) if half else (0, 0, 0),
    )


def _door_3d_elements(variant, hinge_left, open_state, z_closed_front, z_open_start, z_open_end, tall_half=False):
    """Disjoint 3D door leaf with solid frame bars around windowed cutout + 3D handle."""
    elems = []
    if not open_state:
        z0, z1 = z_closed_front, z_closed_front + 2
        if variant == "windowed":
            # 4-bar solid 3D steel door frame around recessed glass pane.
            elems.append(box_elem(0, 0, z0, 16, 4, z1, "frame", full_uv=True))
            elems.append(box_elem(0, 12, z0, 16, 16, z1, "frame", full_uv=True))
            elems.append(box_elem(0, 4, z0, 4, 12, z1, "frame", omit=("up", "down"), full_uv=True))
            elems.append(box_elem(12, 4, z0, 16, 12, z1, "frame", omit=("up", "down"), full_uv=True))
            elems.append(box_elem(4, 4, z0 + 0.7, 12, 12, z0 + 1.3, "glass",
                                  omit=("up", "down", "east", "west"), full_uv=True))
        else:
            elems.append(box_elem(0, 0, z0, 16, 16, z1,
                                  {"north": "panel", "south": "panel", "east": "frame", "west": "frame", "up": "frame", "down": "frame"},
                                  full_uv=True))
        # 3D rotary latch handle on the non-hinged stile.
        hx0, hx1 = (12.6, 14.0) if hinge_left else (2.0, 3.4)
        elems.append(box_elem(hx0, 6.8, z0 - 0.6, hx1, 9.6, z0, "gold", omit=("south",), full_uv=True))
        # 3D hinges on hinged edge.
        gx0, gx1 = (0.0, 1.0) if hinge_left else (15.0, 16.0)
        elems.append(box_elem(gx0, 2.2, z0 - 0.4, gx1, 3.8, z0, "steel", omit=("south",), full_uv=True))
        elems.append(box_elem(gx0, 12.2, z0 - 0.4, gx1, 13.8, z0, "steel", omit=("south",), full_uv=True))
    else:
        x0, x1 = (0, 2) if hinge_left else (14, 16)
        z0, z1 = z_open_start, z_open_end
        if variant == "windowed":
            elems.append(box_elem(x0, 0, z0, x1, 4, z1, "frame", full_uv=True))
            elems.append(box_elem(x0, 12, z0, x1, 16, z1, "frame", full_uv=True))
            elems.append(box_elem(x0, 4, z0, x1, 12, z0 + 2, "frame", omit=("up", "down"), full_uv=True))
            elems.append(box_elem(x0, 4, z1 - 2, x1, 12, z1, "frame", omit=("up", "down"), full_uv=True))
            elems.append(box_elem(x0 + 0.7, 4, z0 + 2, x0 + 1.3, 12, z1 - 2, "glass",
                                  omit=("up", "down", "north", "south"), full_uv=True))
        else:
            elems.append(box_elem(x0, 0, z0, x1, 16, z1,
                                  {"north": "frame", "south": "frame", "east": "panel", "west": "panel", "up": "frame", "down": "frame"},
                                  full_uv=True))
        # Handle on free edge.
        if hinge_left:
            elems.append(box_elem(x1, 6.8, z0 + 0.6, x1 + 0.5, 9.6, z0 + 2.0, "gold", omit=("west",), full_uv=True))
        else:
            elems.append(box_elem(x0 - 0.5, 6.8, z0 + 0.6, x0, 9.6, z0 + 2.0, "gold", omit=("east",), full_uv=True))
    return elems


def _write_door_item_3d(did, variant, tall):
    """3D door item preview model centered in the block space."""
    tex = {
        "particle": f"{NS}:block/door_panel_solid",
        "frame": f"{NS}:block/door_frame_slate",
        "panel": f"{NS}:block/door_panel_solid",
        "glass": f"{NS}:block/door_glass_pane",
        "gold": f"{NS}:block/widget_loto_gold",
        "steel": f"{NS}:block/widget_steel",
    }
    if tall:
        # 2-block-tall door scaled down to fit cleanly inside 0..16 Y.
        if variant == "windowed":
            elems = [
                box_elem(2, 0, 7, 14, 3, 9, "frame", full_uv=True),
                box_elem(2, 13, 7, 14, 16, 9, "frame", full_uv=True),
                box_elem(2, 3, 7, 4, 13, 9, "frame", omit=("up", "down"), full_uv=True),
                box_elem(12, 3, 7, 14, 13, 9, "frame", omit=("up", "down"), full_uv=True),
                box_elem(4, 3, 7.7, 12, 13, 8.3, "glass", omit=("up", "down", "east", "west"), full_uv=True),
                box_elem(10.8, 6.5, 6.4, 12.0, 9.0, 7, "gold", omit=("south",), full_uv=True),
            ]
        else:
            elems = [
                box_elem(2, 0, 7, 14, 16, 9,
                         {"north": "panel", "south": "panel", "east": "frame", "west": "frame", "up": "frame", "down": "frame"},
                         full_uv=True),
                box_elem(10.8, 6.5, 6.4, 12.0, 9.0, 7, "gold", omit=("south",), full_uv=True),
            ]
        write_block_model(f"switchboard_door_item_{did}", tex, elems, render_type="minecraft:translucent")
    else:
        elems = _door_3d_elements(variant, True, False, 7, 0, 8)
        write_block_model(f"switchboard_door_item_{did}", tex, elems, render_type="minecraft:translucent")
    write_3d_block_item(did, f"switchboard_door_item_{did}", "door_panel_solid")


def shared_overlay_models():
    """Generate shared Industrial Slate multi-face textures and disjoint 3D overlay models."""
    _draw_shared_m2_textures()

    # 3D seamless copper busbars for LV (z0=8) and HV (z0=0).
    # NORTH facing: left neighbor (CW) = +X (East), right neighbor (CCW) = -X (West).
    for cls, z0 in (("lv", 8), ("hv", 0)):
        bus_tex = {
            "particle": f"{NS}:block/copper_busbar_3d",
            "bus": f"{NS}:block/copper_busbar_3d",
            "bezel": f"{NS}:block/machine_bezel_t{'1' if cls == 'lv' else '3'}",
        }
        for seg in ("single", "left", "center", "right"):
            x0 = 0.0 if seg in ("right", "center") else 2.2
            x1 = 16.0 if seg in ("left", "center") else 13.8
            elems = [box_elem(x0, 11.1, z0 + 0.6, x1, 12.3, z0 + 1.6, "bus", full_uv=True)]
            if seg in ("single", "left"):
                # Seal West (-X) pass-through slot.
                elems.append(box_elem(0, 11, z0, 2, 12.4, z0 + 2, "bezel", omit=("south", "up", "down"), full_uv=True))
            if seg in ("single", "right"):
                # Seal East (+X) pass-through slot.
                elems.append(box_elem(14, 11, z0, 16, 12.4, z0 + 2, "bezel", omit=("south", "up", "down"), full_uv=True))
            write_block_model(f"switchboard_bus_{cls}_{seg}", bus_tex, elems)

        # 3D status LED bezel inside cavity (x=[10.2..11.8], y=[8.8..10.0], z=[z0+0.45..z0+0.80]).
        for state in ("off", "idle", "online", "overload", "lockout"):
            write_block_model(
                f"switchboard_led_{cls}_{state}",
                {"particle": f"{NS}:block/widget_led_{state}", "led": f"{NS}:block/widget_led_{state}"},
                [box_elem(10.2, 8.8, z0 + 0.45, 11.8, 10.0, z0 + 0.80, "led", omit=("south",), full_uv=True)],
            )

        # 3D breaker handle (disjoint from LED and LOTO).
        brk_tex = {
            "particle": f"{NS}:block/widget_breaker_dark",
            "dark": f"{NS}:block/widget_breaker_dark",
            "red": f"{NS}:block/widget_breaker_red",
            "amber": f"{NS}:block/widget_loto_gold",
        }
        write_block_model(
            f"switchboard_breaker_{cls}_closed",
            brk_tex,
            [
                box_elem(7.0, 6.8, z0 + 0.50, 9.0, 8.0, z0 + 0.80, "dark", omit=("south",), full_uv=True),
                box_elem(7.2, 8.0, z0 + 0.28, 8.8, 9.6, z0 + 0.68, "red", full_uv=True),
            ],
        )
        write_block_model(
            f"switchboard_breaker_{cls}_open",
            brk_tex,
            [
                box_elem(7.0, 6.8, z0 + 0.50, 9.0, 8.0, z0 + 0.80, "dark", omit=("south",), full_uv=True),
                box_elem(7.2, 5.2, z0 + 0.28, 8.8, 6.8, z0 + 0.68, "dark", full_uv=True),
            ],
        )
        write_block_model(
            f"switchboard_breaker_{cls}_tripped",
            brk_tex,
            [
                box_elem(7.2, 6.7, z0 + 0.25, 8.8, 8.1, z0 + 0.80, "amber", full_uv=True,
                         rotation={"origin": [8.0, 7.4, z0 + 0.80], "axis": "x", "angle": 45}),
            ],
        )

        # 3D yellow-red LOTO padlock inside cavity (x=[4.5..6.5], y=[5.0..7.8], z=[z0+0.22..z0+0.68]).
        loto_tex = {
            "particle": f"{NS}:block/widget_loto_gold",
            "gold": f"{NS}:block/widget_loto_gold",
            "red": f"{NS}:block/widget_loto_red",
            "steel": f"{NS}:block/widget_steel",
        }
        write_block_model(
            f"switchboard_loto_{cls}_locked",
            loto_tex,
            [
                box_elem(4.5, 5.0, z0 + 0.22, 6.5, 5.9, z0 + 0.68, "red", omit=("up",), full_uv=True),
                box_elem(4.5, 5.9, z0 + 0.22, 6.5, 6.8, z0 + 0.68, "gold", omit=("down",), full_uv=True),
                box_elem(4.9, 6.8, z0 + 0.30, 6.1, 7.8, z0 + 0.56, "steel", omit=("down",), full_uv=True),
            ],
        )

    # Shared 3D front widgets for full-block machines/controllers (recessed front face at z=1.0).
    # Mutually disjoint AND clear of GeneratorKineticRenderer flywheel [5.12..10.88, 5.12..10.88, -1.12..0.48].
    for state in ("off", "idle", "online", "overload", "lockout"):
        write_block_model(
            f"machine_led_{state}",
            {"particle": f"{NS}:block/widget_led_{state}", "led": f"{NS}:block/widget_led_{state}"},
            [box_elem(11.8, 12.1, 0.45, 13.6, 13.3, 1.0, "led", omit=("south",), full_uv=True)],
        )
    write_block_model(
        "machine_loto_locked",
        {
            "particle": f"{NS}:block/widget_loto_gold",
            "gold": f"{NS}:block/widget_loto_gold",
            "red": f"{NS}:block/widget_loto_red",
            "steel": f"{NS}:block/widget_steel",
        },
        [
            box_elem(2.3, 4.3, 0.30, 4.1, 5.0, 0.95, "red", omit=("up",), full_uv=True),
            box_elem(2.3, 5.0, 0.30, 4.1, 5.7, 0.95, "gold", omit=("down",), full_uv=True),
            box_elem(2.7, 5.7, 0.45, 3.7, 6.4, 0.80, "steel", omit=("down",), full_uv=True),
        ],
    )
    write_block_model(
        "controller_formed_overlay",
        {"particle": f"{NS}:block/widget_formed_green", "ok": f"{NS}:block/widget_formed_green"},
        [box_elem(2.4, 12.1, 0.45, 4.2, 13.3, 1.0, "ok", omit=("south",), full_uv=True)],
    )

    # 3D doors for LV integrated cabinets (closed z=6..8, open x=0..2 z=0..8) and HV standalone door block (z=14..16, open z=8..16).
    door_tex = {
        "particle": f"{NS}:block/door_panel_solid",
        "frame": f"{NS}:block/door_frame_slate",
        "panel": f"{NS}:block/door_panel_solid",
        "glass": f"{NS}:block/door_glass_pane",
        "gold": f"{NS}:block/widget_loto_gold",
        "steel": f"{NS}:block/widget_steel",
    }
    for variant in ("solid", "windowed"):
        rt = "minecraft:translucent" if variant == "windowed" else None
        write_block_model(f"switchboard_door_lv_{variant}", door_tex,
                          _door_3d_elements(variant, True, False, 6, 0, 8), render_type=rt)
        write_block_model(f"switchboard_door_lv_{variant}_open", door_tex,
                          _door_3d_elements(variant, True, True, 6, 0, 8), render_type=rt)
        for hinge_left, suffix in ((True, "left"), (False, "right")):
            write_block_model(f"switchboard_hv_door_{variant}_{suffix}", door_tex,
                              _door_3d_elements(variant, hinge_left, False, 14, 8, 16), render_type=rt)
            write_block_model(f"switchboard_hv_door_{variant}_open_{suffix}", door_tex,
                              _door_3d_elements(variant, hinge_left, True, 14, 8, 16), render_type=rt)

    # E-Stop pillar opaque 3D models.
    _draw_estop_textures()
    _estop_model("e_stop_pillar_closed", pressed=False)
    _estop_model("e_stop_pillar_pressed", pressed=True)


def estop_item_model():
    """E-Stop item model inheriting the opaque 3D closed block model with display rig."""
    write_3d_block_item("e_stop_pillar", "e_stop_pillar_closed", "e_stop_pillar_closed")


def loot_self(block_id):
    """Loot table: the block drops itself via its block item."""
    write_json(os.path.join(DATA, NS, "loot_table", "blocks", block_id + ".json"),
               {"type": "minecraft:block",
                "pools": [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": f"{NS}:{block_id}"}]}]})


def loot_switchboard_door():
    """Alternatives loot table for the shared switchboard_door block (LOWER half drops exact variant)."""
    def entry(item_name, tall, variant):
        return {
            "type": "minecraft:item",
            "name": f"{NS}:{item_name}",
            "conditions": [{
                "condition": "minecraft:block_state_property",
                "block": f"{NS}:switchboard_door",
                "properties": {
                    "upper": "false",
                    "tall": "true" if tall else "false",
                    "door_variant": variant,
                },
            }],
        }

    write_json(os.path.join(DATA, NS, "loot_table", "blocks", "switchboard_door.json"), {
        "type": "minecraft:block",
        "pools": [{
            "rolls": 1,
            "entries": [{
                "type": "minecraft:alternatives",
                "children": [
                    entry("switchboard_door_small_solid", False, "solid"),
                    entry("switchboard_door_small_windowed", False, "windowed"),
                    entry("switchboard_door_tall_solid", True, "solid"),
                    entry("switchboard_door_tall_windowed", True, "windowed"),
                ],
            }],
        }],
    })


# ── Vanilla multipart condition helpers ─────────────────────────────────
# Property names verified against the Java block classes:
#   SwitchboardBlock:     facing(HORIZONTAL_FACING), connected_bus, power_visual_state,
#                         breaker_position, loto_locked(bool), door_variant, door_open(bool)
#   SwitchboardDoorBlock: facing, door_variant, upper(bool), tall(bool), hinge_left(bool), open(bool)
#   EStopPillarBlock:     estop_pressed(bool), facing
# Enum wire values are StringRepresentable lower-case names.

_FACING_Y = {"north": 0, "east": 90, "south": 180, "west": 270}


def _facing_parts(model, when=None):
    """One part per horizontal facing with the correct 'y' rotation.

    Vanilla multipart schema: 'when' is a FLAT property->string map only.
    """
    base = dict(when or {})
    parts = []
    for facing, y in _FACING_Y.items():
        w = dict(base)
        w["facing"] = facing
        parts.append({"when": w, "apply": {"model": model, "y": y}})
    return parts


def switchboard_blockstate(block_id):
    """Vanilla multipart blockstate for a switchboard cabinet (flat property maps)."""
    half = block_id in ("switchboard_pt1", "switchboard_pt2", "switchboard_pt3")
    cls = "lv" if half else "hv"
    parts = []
    # Base cabinet body.
    parts += _facing_parts(f"{NS}:block/{block_id}_base")
    # Connected busbar overlay (north face, Z-offset per class).
    for seg in ("single", "left", "center", "right"):
        parts += _facing_parts(f"{NS}:block/switchboard_bus_{cls}_{seg}",
                               {"connected_bus": seg})
    # Status LED overlay (north face, Z-offset per class).
    for led in ("off", "idle", "online", "overload", "lockout"):
        parts += _facing_parts(f"{NS}:block/switchboard_led_{cls}_{led}",
                               {"power_visual_state": led})
    # Breaker position lever overlay (north face, Z-offset per class).
    for brk in ("open", "closed", "tripped"):
        parts += _facing_parts(f"{NS}:block/switchboard_breaker_{cls}_{brk}",
                               {"breaker_position": brk})
    # LOTO padlock overlay (north face, Z-offset per class).
    parts += _facing_parts(f"{NS}:block/switchboard_loto_{cls}_locked",
                           {"loto_locked": "true"})
    # Integrated door overlays exist ONLY on LV half-block cabinets (PT1..PT3).
    # HV cabinets (PT4..PT8) use the standalone SwitchboardDoorBlock in front.
    if half:
        for variant in ("solid", "windowed"):
            parts += _facing_parts(f"{NS}:block/switchboard_door_lv_{variant}",
                                   {"door_variant": variant, "door_open": "false"})
            parts += _facing_parts(f"{NS}:block/switchboard_door_lv_{variant}_open",
                                   {"door_variant": variant, "door_open": "true"})
    write_json(os.path.join(ASSETS, "blockstates", block_id + ".json"),
               {"multipart": parts})


def door_blockstate():
    """Vanilla multipart blockstate for the standalone HV switchboard door block (incl. hinge_left)."""
    parts = []
    for variant in ("solid", "windowed"):
        for hinge_str, hinge_suffix in (("true", "left"), ("false", "right")):
            parts += _facing_parts(
                f"{NS}:block/switchboard_hv_door_{variant}_{hinge_suffix}",
                {"door_variant": variant, "open": "false", "hinge_left": hinge_str})
            parts += _facing_parts(
                f"{NS}:block/switchboard_hv_door_{variant}_open_{hinge_suffix}",
                {"door_variant": variant, "open": "true", "hinge_left": hinge_str})
    write_json(os.path.join(ASSETS, "blockstates", "switchboard_door.json"),
               {"multipart": parts})


def estop_blockstate():
    """Vanilla multipart blockstate for the E-Stop pillar."""
    parts = []
    parts += _facing_parts(f"{NS}:block/e_stop_pillar_closed",
                           {"estop_pressed": "false"})
    parts += _facing_parts(f"{NS}:block/e_stop_pillar_pressed",
                           {"estop_pressed": "true"})
    write_json(os.path.join(ASSETS, "blockstates", "e_stop_pillar.json"),
               {"multipart": parts})


def main():
    lang_en = {f"itemGroup.{NS}.power_grid": "SysCore: Power & Grid"}
    lang_de = {f"itemGroup.{NS}.power_grid": "SysCore: Power & Grid"}

    # Items whose silhouette must match a syscore-core template 1:1 (IoU >= 0.85 required).
    CORE_PARITY_MASKS = {
        "electrical_steel_ingot": CORE_INGOT_MASK,
        "nbti_superconductor_ingot": CORE_INGOT_MASK,
        "electrical_steel_dust": CORE_INGOT_MASK,
        "electrical_steel_plate": CORE_INGOT_MASK,
        "electrical_steel_foil": CORE_INGOT_MASK,
    }

    for item_id, (en, de, tpl, col, acc) in ITEMS.items():
        c = Canvas()
        tpl(c, col, acc)
        if item_id in CORE_PARITY_MASKS:
            save_core_parity_png(item_id, c, CORE_PARITY_MASKS[item_id])
        else:
            save_png(item_id, c)
        item_files(item_id)
        lang_en[f"item.{NS}.{item_id}"] = en
        lang_de[f"item.{NS}.{item_id}"] = de

    CABLE_SPECS = {
        "power_cable_600v": ("600 V 3P AC", "100 kW", "0.40%"),
        "power_cable_1kv": ("1 kV LV", "500 kW", "0.30%"),
        "power_cable_20kv": ("20 kV MV", "2.5 MW", "0.15%"),
        "power_cable_20kv_heavy": ("20 kV MV", "12 MW", "0.10%"),
        "power_cable_110kv": ("110 kV HV", "60 MW", "0.06%"),
        "power_cable_380kv": ("380 kV EHV", "250 MW", "0.03%"),
        "power_cable_380kv_ultra": ("380 kV EHV", "1 GW", "0.002%"),
    }

    for cid, (en, de, col, heavy) in CABLES.items():
        c = Canvas()
        (t_cable_heavy if heavy else t_cable)(c, col, STEEL)
        save_png(cid, c)
        item_files(cid)
        lang_en[f"item.{NS}.{cid}"] = en
        lang_de[f"item.{NS}.{cid}"] = de
        # Exact cable tooltips matching PowerCableCatalog (ASCII only).
        voltage_label, max_power_label, loss_label = CABLE_SPECS[cid]
        lang_en[f"tooltip.{NS}.{cid}.voltage"] = "Voltage: " + voltage_label
        lang_de[f"tooltip.{NS}.{cid}.voltage"] = "Spannung: " + voltage_label
        lang_en[f"tooltip.{NS}.{cid}.max_power"] = "Max Power: " + max_power_label
        lang_de[f"tooltip.{NS}.{cid}.max_power"] = "Max. Leistung: " + max_power_label
        lang_en[f"tooltip.{NS}.{cid}.loss"] = "Loss: " + loss_label + " / block"
        lang_de[f"tooltip.{NS}.{cid}.loss"] = "Verlust: " + loss_label + " / Block"
        lang_en[f"tooltip.{NS}.{cid}.tray"] = "Route in SysCore cable trays only"
        lang_de[f"tooltip.{NS}.{cid}.tray"] = "Nur in SysCore-Kabelrinnen verlegen"

    for fid, (en, de, col) in FLUIDS.items():
        c = Canvas()
        t_bucket(c, col, STEEL)
        # Bucket silhouette must equal the finished core bucket 1:1 (shell + fill, IoU >= 0.85).
        save_core_parity_png(fid + "_bucket", c, CORE_BUCKET_SHELL_FULL)
        item_files(fid + "_bucket")
        lang_en[f"item.{NS}.{fid}_bucket"] = en + " Bucket"
        lang_de[f"item.{NS}.{fid}_bucket"] = de + "-Eimer"
        lang_en[f"fluid.{NS}.{fid}"] = en
        lang_de[f"fluid.{NS}.{fid}"] = de
        lang_en[f"block.{NS}.{fid}_block"] = en
        lang_de[f"block.{NS}.{fid}_block"] = de
        save_fluid_png(fid + "_still", ((col >> 16) & 0xFF, (col >> 8) & 0xFF, col & 0xFF))
        write_json(os.path.join(ASSETS, "models", "block", fid + "_block.json"), fluid_block_model(fid))
        write_json(os.path.join(ASSETS, "blockstates", fid + "_block.json"),
                   {"variants": {"": {"model": f"{NS}:block/{fid}_block"}}})

    # ---- phase 2: shared overlay textures + real quad models (once)
    shared_overlay_models()

    # ---- phase 2: switchboards PT1..PT8 (base texture per tier + item + loot)
    for bid, (en, de, col) in SWITCHBOARDS.items():
        _draw_pt_base(bid)
        switchboard_base_model(bid)
        switchboard_item_model(bid)
        switchboard_blockstate(bid)
        loot_self(bid)
        lang_en[f"block.{NS}.{bid}"] = en
        lang_de[f"block.{NS}.{bid}"] = de

    # ---- phase 2: terminal clamp items
    for cid, (en, de, col) in CLAMPS.items():
        c = Canvas()
        t_clamp(c, col, STEEL)
        save_png(cid, c)
        item_files(cid)
        lang_en[f"item.{NS}.{cid}"] = en
        lang_de[f"item.{NS}.{cid}"] = de

    # ---- phase 2: switchboard door items (3D door leaf models)
    for did, (en, de, _col) in DOORS.items():
        variant = "windowed" if "windowed" in did else "solid"
        tall = "tall" in did
        _write_door_item_3d(did, variant, tall)
        lang_en[f"item.{NS}.{did}"] = en
        lang_de[f"item.{NS}.{did}"] = de

    # ---- phase 2: standalone HV switchboard door block (no block item registered)
    door_blockstate()
    loot_switchboard_door()

    # ---- phase 2: E-Stop pillar (block + block item, opaque 3D models)
    for bid, (en, de, col) in E_STOP_PILLAR.items():
        estop_item_model()
        estop_blockstate()
        loot_self(bid)
        lang_en[f"block.{NS}.{bid}"] = en
        lang_de[f"block.{NS}.{bid}"] = de

    # ---- phase 2: message keys used by SwitchboardBlock
    lang_en[f"block.{NS}.switchboard.door_closed"] = "The switchboard door is closed."
    lang_de[f"block.{NS}.switchboard.door_closed"] = "Die Schaltschranktür ist geschlossen."
    lang_en[f"block.{NS}.switchboard.hv_shock"] = "Electric shock! Use insulated tools on live HV cells."
    lang_de[f"block.{NS}.switchboard.hv_shock"] = "Elektrischer Schlag! Nutze isoliertes Werkzeug an spannungsführenden HS-Zellen."

    # ---- phase 2: clamp install feedback keys (SwitchboardBlock.useItemOn / InstallResult)
    lang_en[f"block.{NS}.switchboard.module_installed"] = "Module installed: %s (%d/%d)"
    lang_de[f"block.{NS}.switchboard.module_installed"] = "Klemme installiert: %s (%d/%d)"
    lang_en[f"block.{NS}.switchboard.module_full"] = "Switchboard full (%d/4) - remove a module first"
    lang_de[f"block.{NS}.switchboard.module_full"] = "Schaltschrank voll (%d/4) - zuerst ein Modul entfernen"
    lang_en[f"block.{NS}.switchboard.module_wrong_class"] = "Wrong cabinet class: this module does not fit this switchboard"
    lang_de[f"block.{NS}.switchboard.module_wrong_class"] = "Falsche Schrankklasse: dieses Modul passt nicht in diesen Schaltschrank"
    lang_en[f"block.{NS}.switchboard.module_wrong_voltage"] = "Wrong voltage tier: this module is restricted to 230 V / 48 V systems"
    lang_de[f"block.{NS}.switchboard.module_wrong_voltage"] = "Falsche Spannungsebene: dieses Modul ist nur fuer 230-V-/48-V-Systeme"

    # ---- phase 2: HMI keys used by SwitchboardScreen
    lang_en[f"hmi.{NS}.switchboard.title"] = "SWITCHBOARD"
    lang_de[f"hmi.{NS}.switchboard.title"] = "SCHALTSCHRANK"
    lang_en[f"hmi.{NS}.switchboard.telemetry"] = "TELEMETRY"
    lang_de[f"hmi.{NS}.switchboard.telemetry"] = "TELEMETRIE"
    lang_en[f"hmi.{NS}.switchboard.load"] = "Load: %s%%"
    lang_de[f"hmi.{NS}.switchboard.load"] = "Last: %s%%"
    lang_en[f"hmi.{NS}.switchboard.lockout"] = "Lockout: %s"
    lang_de[f"hmi.{NS}.switchboard.lockout"] = "Sperre: %s"
    lang_en[f"hmi.{NS}.switchboard.role.feeder"] = "FEEDER"
    lang_de[f"hmi.{NS}.switchboard.role.feeder"] = "EINSPEISUNG"
    lang_en[f"hmi.{NS}.switchboard.role.outgoing"] = "OUTGOING"
    lang_de[f"hmi.{NS}.switchboard.role.outgoing"] = "ABGANG"
    lang_en[f"hmi.{NS}.switchboard.role.bus_coupler"] = "BUS-CPLR"
    lang_de[f"hmi.{NS}.switchboard.role.bus_coupler"] = "KUPPLUNG"
    lang_en[f"hmi.{NS}.switchboard.loto_locked"] = "[LOTO] LOCKED"
    lang_de[f"hmi.{NS}.switchboard.loto_locked"] = "[LOTO] GESPERRT"
    lang_en[f"hmi.{NS}.switchboard.loto_unlocked"] = "[LOTO] UNLOCKED"
    lang_de[f"hmi.{NS}.switchboard.loto_unlocked"] = "[LOTO] FREI"
    lang_en[f"hmi.{NS}.switchboard.slot"] = "Slot %d: %s"
    lang_de[f"hmi.{NS}.switchboard.slot"] = "Platz %d: %s"
    lang_en[f"hmi.{NS}.switchboard.slot_empty"] = "[EMPTY]"
    lang_de[f"hmi.{NS}.switchboard.slot_empty"] = "[LEER]"
    lang_en[f"hmi.{NS}.switchboard.open"] = "0|OPEN"
    lang_de[f"hmi.{NS}.switchboard.open"] = "0 | AUS"
    lang_en[f"hmi.{NS}.switchboard.close"] = "I|CLOSE"
    lang_de[f"hmi.{NS}.switchboard.close"] = "I | EIN"
    lang_en[f"hmi.{NS}.switchboard.reset"] = "RESET"
    lang_de[f"hmi.{NS}.switchboard.reset"] = "RESET"
    lang_en[f"hmi.{NS}.switchboard.watt_limit"] = "WATT LIMIT"
    lang_de[f"hmi.{NS}.switchboard.watt_limit"] = "WATT-GRENZE"
    lang_en[f"hmi.{NS}.switchboard.apply"] = "APPLY"
    lang_de[f"hmi.{NS}.switchboard.apply"] = "ÜBERNEHMEN"
    lang_en[f"hmi.{NS}.switchboard.n1_ok"] = "N-1: OK"
    lang_de[f"hmi.{NS}.switchboard.n1_ok"] = "N-1: OK"
    lang_en[f"hmi.{NS}.switchboard.n1_radial"] = "N-1: RADIAL"
    lang_de[f"hmi.{NS}.switchboard.n1_radial"] = "N-1: STRANG"

    # ---- phase 2: static translation keys used by SwitchboardBlock / ClampItem
    lang_en[f"item.{NS}.clamp.compatible"] = "Fits: %s"
    lang_de[f"item.{NS}.clamp.compatible"] = "Passt auf: %s"
    lang_en[f"block.{NS}.clamp.class.half_block_lv"] = "Half-Block LV Cabinet"
    lang_de[f"block.{NS}.clamp.class.half_block_lv"] = "Halbblock-NS-Schrank"
    lang_en[f"block.{NS}.clamp.class.full_block_hv"] = "Full-Block HV Cabinet"
    lang_de[f"block.{NS}.clamp.class.full_block_hv"] = "Ganzblock-HS-Schrank"
    lang_en[f"item.{NS}.clamp.lv230_only"] = "LV 230 V systems only"
    lang_de[f"item.{NS}.clamp.lv230_only"] = "Nur NS-230-V-Anlagen"
    lang_en[f"block.{NS}.estop.coupled"] = "E-Stop pillar coupled to switchboard."
    lang_de[f"block.{NS}.estop.coupled"] = "Not-Halt-Säule mit Schaltschrank gekuppelt."
    lang_en[f"block.{NS}.door.too_tall"] = "This door is too tall for an LV half-block cabinet."
    lang_de[f"block.{NS}.door.too_tall"] = "Diese Tür ist zu hoch für einen NS-Halbblockschrank."

    for lid, (en, de) in LOCKOUTS.items():
        lang_en[f"lockout.{NS}.{lid}"] = en
        lang_de[f"lockout.{NS}.{lid}"] = de

    for tid, (en, de) in {
        "clamp_measure": ("Clamp Meter Measurement", "Stromzangen-Messung"),
        "insulation_test": ("Insulation Test", "Isolationsprüfung"),
        "battery_analyse": ("Battery Analysis", "Batterie-Analyse"),
    }.items():
        lang_en[f"tool_action.{NS}.{tid}"] = en
        lang_de[f"tool_action.{NS}.{tid}"] = de

    generate_phase3(lang_en, lang_de)
    generate_phase4(lang_en, lang_de)
    generate_phase5(lang_en, lang_de)
    generate_phase6(lang_en, lang_de)

    write_json(os.path.join(ASSETS, "lang", "en_us.json"), dict(sorted(lang_en.items())))
    write_json(os.path.join(ASSETS, "lang", "de_de.json"), dict(sorted(lang_de.items())))

    # ---- tags (c:*)
    def item_tag(path, values):
        write_json(os.path.join(DATA, "c", "tags", "item", path + ".json"),
                   {"replace": False, "values": [f"{NS}:{v}" for v in values]})

    def fluid_tag(path, values):
        write_json(os.path.join(DATA, "c", "tags", "fluid", path + ".json"),
                   {"replace": False, "values": [f"{NS}:{v}" for v in values]})

    item_tag("ingots/electrical_steel", ["electrical_steel_ingot"])
    item_tag("dusts/electrical_steel", ["electrical_steel_dust"])
    item_tag("plates/electrical_steel", ["electrical_steel_plate"])
    item_tag("foils/electrical_steel", ["electrical_steel_foil"])
    item_tag("ingots/nbti_superconductor", ["nbti_superconductor_ingot"])
    item_tag("wires/nbti_superconductor", ["nbti_superconductor_wire"])
    item_tag("coils/nbti_superconductor", ["nbti_superconductor_coil"])
    item_tag("insulators/porcelain", ["hv_porcelain_disc"])
    item_tag("tapes/insulation", ["hv_insulation_tape"])
    item_tag("contacts/tungsten_copper", ["tungsten_copper_contact"])
    item_tag("buckets/molten_electrical_steel", ["molten_electrical_steel_bucket"])
    item_tag("buckets/transformer_oil", ["transformer_oil_bucket"])
    item_tag("buckets/sf6_gas", ["sf6_gas_bucket"])
    item_tag("buckets/battery_acid", ["battery_acid_bucket"])
    item_tag("buckets/lithium_electrolyte", ["lithium_electrolyte_bucket"])
    item_tag("gas_sources/sf6", ["sf6_gas_bucket"])
    fluid_tag("molten_electrical_steel", ["molten_electrical_steel", "molten_electrical_steel_flowing"])
    fluid_tag("transformer_oil", ["transformer_oil", "transformer_oil_flowing"])
    fluid_tag("sf6_gas", ["sf6_gas", "sf6_gas_flowing"])
    fluid_tag("gases/sf6", ["sf6_gas", "sf6_gas_flowing"])
    fluid_tag("gaseous", ["sf6_gas", "sf6_gas_flowing"])
    fluid_tag("battery_acid", ["battery_acid", "battery_acid_flowing"])
    fluid_tag("lithium_electrolyte", ["lithium_electrolyte", "lithium_electrolyte_flowing"])

    # ---- phase 2 tags (syscore_power namespace)
    def ns_block_tag(path, values):
        write_json(os.path.join(DATA, NS, "tags", "block", path + ".json"),
                   {"replace": False, "values": [f"{NS}:{v}" for v in values]})

    def ns_item_tag(path, values):
        write_json(os.path.join(DATA, NS, "tags", "item", path + ".json"),
                   {"replace": False, "values": [f"{NS}:{v}" for v in values]})

    ns_block_tag("switchboards", list(SWITCHBOARDS))
    ns_block_tag("switchboards/lv", list(SWITCHBOARDS)[:3])
    ns_block_tag("switchboards/hv", list(SWITCHBOARDS)[3:])
    ns_block_tag("switchboard_doors", ["switchboard_door"])
    ns_block_tag("estop_pillars", list(E_STOP_PILLAR))
    ns_item_tag("switchboards", list(SWITCHBOARDS))
    ns_item_tag("switchboards/lv", list(SWITCHBOARDS)[:3])
    ns_item_tag("switchboards/hv", list(SWITCHBOARDS)[3:])
    ns_item_tag("terminal_clamps", list(CLAMPS))
    ns_item_tag("terminal_clamps/lv", list(CLAMPS)[:5])
    ns_item_tag("terminal_clamps/hv", list(CLAMPS)[5:])
    ns_item_tag("switchboard_doors", list(DOORS))

    _prune_stale_assets()

    print(f"items={len(ITEMS)} cables={len(CABLES)} fluids={len(FLUIDS)} lockouts={len(LOCKOUTS)} "
          f"switchboards={len(SWITCHBOARDS)} clamps={len(CLAMPS)} doors={len(DOORS)} "
          f"tr_blocks={len(PHASE3_TRANSFORMER_BLOCKS)+8} bushings={len(PHASE3_BUSHINGS)} "
          f"cv_blocks={len(PHASE3_CONVERTER_BLOCKS)+8}")


# ──────────────────────────────────────────────────────────────────────
# Phase 3: Transformers (PT1..PT8), Bushings (230V..380kV) & FE Converters
# ──────────────────────────────────────────────────────────────────────

PHASE3_TRANSFORMER_BLOCKS = {
    "transformer_tank_casing": ("Transformer Tank Casing", "Trafo-Kesselgehäuse"),
    "transformer_core_block": ("Transformer Core Block", "Trafo-Kernblock"),
    "transformer_radiator": ("Transformer Cooling Radiator", "Trafo-Kühlradiator"),
    "transformer_conservator": ("Transformer Conservator Tank", "Trafo-Ausdehnungsgefäß"),
}

PHASE3_BUSHINGS = {
    # id: (en, de, height_px, accent_rgb, porcelain)
    "transformer_bushing_230v": ("230 V Transformer Bushing", "230-V-Trafo-Durchführung", 6, 0xC87A42, False),
    "transformer_bushing_600v": ("600 V Transformer Bushing", "600-V-Trafo-Durchführung", 6, 0x3B9E9C, False),
    "transformer_bushing_1kv": ("1 kV Transformer Bushing", "1-kV-Trafo-Durchführung", 10, 0xD6A832, False),
    "transformer_bushing_20kv": ("20 kV Transformer Bushing", "20-kV-Trafo-Durchführung", 12, 0xD96B27, False),
    "transformer_bushing_110kv": ("110 kV Porcelain Bushing", "110-kV-Porzellan-Durchführung", 14, 0xC93B3B, True),
    "transformer_bushing_380kv": ("380 kV Porcelain Bushing", "380-kV-Porzellan-Durchführung", 16, 0xDDE5EE, True),
}

PHASE3_CONVERTER_BLOCKS = {
    "converter_casing": ("FE Converter Casing", "FE-Umrichter-Gehäuse"),
    "converter_power_module": ("FE Converter Power Module", "FE-Umrichter-Leistungsmodul"),
    "converter_heatsink": ("FE Converter Heatsink", "FE-Umrichter-Kühlkörper"),
    "fe_converter_port": ("FE Converter Energy Port", "FE-Umrichter-Energieport"),
}

P3_PT_BAND = {
    1: [0xC87A42],
    2: [0x3B9E9C],
    3: [0xD6A832],
    4: [0xD96B27],
    5: [0xD96B27, 0xF0A050],
    6: [0xC93B3B],
    7: [0xDDE5EE, 0xB82E2E],
    8: [0x3B8DF8, 0x79BAFF],
}
P3_PT_TIER = {1: 1, 2: 1, 3: 2, 4: 2, 5: 3, 6: 3, 7: 4, 8: 4}
P3_HEAVY = {2, 5, 8}


def _make_panel_img(base_col, border_col, rivet_col, seam=True):
    img = Image.new("RGBA", (16, 16), rgba(base_col))
    px = img.load()
    br = ramp(border_col)
    rr = ramp(rivet_col)
    for x in range(16):
        px[x, 0] = br[3]
        px[x, 15] = br[0]
    for y in range(16):
        px[0, y] = br[3]
        px[15, y] = br[0]
    if seam:
        base_r = ramp(base_col)
        for x in range(1, 15):
            px[x, 7] = base_r[1]
            px[x, 8] = base_r[3] if x % 3 == 0 else base_r[2]
    for (rx, ry) in ((2, 2), (13, 2), (2, 13), (13, 13)):
        px[rx, ry] = rr[3]
    return img


def _draw_phase3_structure_textures():
    # Quiet oil-slate tank casing (#2B3340) with subtle welded seam & bolts.
    _save_opaque_block_png("transformer_tank_casing",
                           _make_panel_img(0x2B3340, 0x3D4759, 0x5B6B85, seam=True))

    # Laminated electrical steel & copper winding core block.
    core = Image.new("RGBA", (16, 16), rgba(0x333D4D))
    px = core.load()
    st = ramp(0x7F8EA6)
    cu = ramp(COPPER)
    for y in range(16):
        for x in range(16):
            if x in (0, 15) or y in (0, 15):
                px[x, y] = rgba(0x27303E)
            elif 4 <= x <= 11 and 2 <= y <= 13:
                px[x, y] = cu[3 if (y % 2 == 0 and x < 9) else (2 if y % 2 == 0 else 1)]
            else:
                px[x, y] = st[2 if y % 2 == 0 else 1]
    _save_opaque_block_png("transformer_core_block", core)

    # Radiator cooling fin texture.
    rad = Image.new("RGBA", (16, 16), rgba(0x3B4657))
    rpx = rad.load()
    r_ramp = ramp(0x526075)
    for y in range(16):
        for x in range(16):
            if y in (0, 1, 14, 15):
                rpx[x, y] = r_ramp[2 if y < 8 else 1]
            elif x % 2 == 0:
                rpx[x, y] = r_ramp[3]
            else:
                rpx[x, y] = r_ramp[1]
    _save_opaque_block_png("transformer_radiator_fin", rad)

    # Conservator cylinder + sight glass cap.
    cons = _make_panel_img(0x333D4D, 0x4D5B72, 0x93A6C0, seam=False)
    _save_opaque_block_png("transformer_conservator_body", cons)
    glass = Image.new("RGBA", (16, 16), rgba(0x333D4D))
    gpx = glass.load()
    for y in range(16):
        for x in range(16):
            if x in (0, 15) or y in (0, 15):
                gpx[x, y] = rgba(0x4D5B72)
            elif 4 <= x <= 11 and 4 <= y <= 11:
                gpx[x, y] = rgba(0xC9A227 if y >= 7 else 0x191F28)
            elif x in (3, 12) and 3 <= y <= 12 or y in (3, 12) and 3 <= x <= 12:
                gpx[x, y] = rgba(0x93A6C0)
    gpx[5, 5] = rgba(0xA9D4E6)
    _save_opaque_block_png("transformer_conservator_cap", glass)

    # Converter casing & power module (IGBT bridge bank).
    _save_opaque_block_png("converter_casing",
                           _make_panel_img(0x333D4D, 0x4D5B72, 0x79BAFF, seam=True))
    pmod = Image.new("RGBA", (16, 16), rgba(0x262E3B))
    pm = pmod.load()
    bl = ramp(BLUE)
    for y in range(16):
        for x in range(16):
            if x in (0, 15) or y in (0, 15):
                pm[x, y] = rgba(0x414D61)
            elif x in (3, 4, 7, 8, 11, 12) and 2 <= y <= 13:
                pm[x, y] = bl[3 if y < 6 else (2 if y < 10 else 1)]
            elif y in (4, 11) and 2 <= x <= 13:
                pm[x, y] = rgba(GOLD)
    _save_opaque_block_png("converter_power_module", pmod)

    # Extruded heatsink aluminum blades.
    hs = Image.new("RGBA", (16, 16), rgba(0x3D495C))
    hpx = hs.load()
    al = ramp(0x7B8EA6)
    for y in range(16):
        for x in range(16):
            hpx[x, y] = al[3 if x % 2 == 0 else 1] if 1 <= y <= 14 else al[2]
    _save_opaque_block_png("converter_heatsink_fin", hs)

    # FE converter port front socket + side.
    _save_opaque_block_png("fe_converter_port_side",
                           _make_panel_img(0x333D4D, 0x5B6B85, 0xE0A82E, seam=False))
    port = _make_panel_img(0x333D4D, 0x5B6B85, 0xE0A82E, seam=False)
    ppx = port.load()
    for y in range(4, 12):
        for x in range(4, 12):
            ppx[x, y] = rgba(0x191F28)
    for y in range(5, 11):
        for x in range(5, 11):
            ppx[x, y] = rgba(0xE0A82E if (x in (5, 10) or y in (5, 10)) else 0x262E3B)
    for y in range(6, 10):
        for x in range(6, 10):
            ppx[x, y] = rgba(0x3B8DF8 if (x == 7 or x == 8) else 0x79BAFF)
    _save_opaque_block_png("fe_converter_port_front", port)

    # Bushing insulator material textures + metal cap + voltage bands.
    _save_opaque_block_png("bushing_porcelain", _make_panel_img(0xD5DCE4, 0x9AA6B5, 0xEBF0F5, seam=True))
    _save_opaque_block_png("bushing_rubber", _make_panel_img(0x414D61, 0x27303E, 0x65768F, seam=True))
    _save_opaque_block_png("bushing_metal", _make_panel_img(0x93A6C0, 0x414E61, 0xCBD9EB, seam=False))
    _save_opaque_block_png("bushing_signal_red", _make_panel_img(0xB82E2E, 0x6E1B1B, 0xE54845, seam=False))
    for bid, (_, _, _, col, _) in PHASE3_BUSHINGS.items():
        _save_opaque_block_png(bid + "_band", _make_panel_img(col, col, 0xCBD9EB, seam=False))


def _draw_controller_base(kind, lvl):
    """3-Axis CI 16x16 controller base texture (pairwise distinct across PT1..PT8 and device kinds)."""
    tier = P3_PT_TIER[lvl]
    frame, alloy = TIER_FRAME[tier]
    is_tr = kind == "transformer"
    img = Image.new("RGBA", (16, 16), rgba(0x333D4D if not is_tr else 0x2B3340))
    px = img.load()

    # Axis 1: Tech-tier alloy frame + corner rivets.
    for x in range(16):
        px[x, 0] = rgba(frame)
        px[x, 15] = rgba(frame)
    for y in range(16):
        px[0, y] = rgba(frame)
        px[15, y] = rgba(frame)
    for (ex, ey) in ((1, 1), (14, 1), (1, 14), (14, 14)):
        px[ex, ey] = rgba(alloy)

    # Inner recessed faceplate.
    for x in range(2, 14):
        for y in range(4, 13):
            px[x, y] = rgba(0x414D61)

    # Axis 3: Voltage band across the upper strip.
    bands = P3_PT_BAND[lvl]
    for i, col in enumerate(bands[:2]):
        yy = 2 + i
        br = ramp(col)
        for x in range(2, 14):
            px[x, yy] = br[3 if (x + i) % 2 == 0 else 2]

    # Add-on signature 1px accent bar (#E0A82E).
    for x in range(2, 14):
        px[x, 4] = rgba(GOLD)

    # Distinct emblem per controller family: dual copper coils (transformer) vs AC/DC bridge (converter).
    if is_tr:
        for y in range(6, 12):
            px[4, y] = rgba(COPPER)
            px[5, y] = rgba(0xE0A82E if y % 2 == 0 else COPPER)
            px[10, y] = rgba(COPPER)
            px[11, y] = rgba(0xE0A82E if y % 2 == 0 else COPPER)
        px[7, 6] = rgba(0x93A6C0)
        px[8, 6] = rgba(0x93A6C0)
    else:
        for y in range(6, 11):
            px[3, y] = rgba(BLUE)
            px[12, y] = rgba(GOLD)
        for i in range(6):
            px[5 + i, 10 - (i // 2)] = rgba(0x79BAFF if i < 3 else 0xF7D774)

    # Axis 2: Standardized 8x3 tier nameplate inside lower band.
    for x in range(4, 12):
        px[x, 10] = rgba(0x27303E)
    for i in range(tier):
        px[5 + i, 11] = rgba(0xCBD9EB)
    if lvl in P3_HEAVY:
        for x in range(5, 9):
            px[x, 12] = rgba(0xCBD9EB)
        px[10, 11] = rgba(GOLD)

    # HV diagonal warning skirt on PT4..PT8 (#191F28 + #E0A82E, never #000000).
    if lvl >= 4:
        for x in range(1, 15):
            col = GOLD if (x // 2) % 2 == 0 else 0x191F28
            px[x, 13] = rgba(col)
            px[x, 14] = rgba(0x191F28 if col == GOLD else GOLD)

    name = f"{'transformer' if is_tr else 'fe_converter'}_controller_pt{lvl}_base"
    _save_opaque_block_png(name, img)


def _write_cube_block(block_id, frame_hex=0x536073, accent_hex=0x65768F, is_hv=False):
    """Multi-face Industrial Slate structural casing block with 3D item display rig."""
    _draw_casing_variants(block_id, frame_hex=frame_hex, accent_hex=accent_hex, is_hv=is_hv)
    write_block_model(block_id, {
        "particle": f"{NS}:block/{block_id}",
        "side": f"{NS}:block/{block_id}",
        "top": f"{NS}:block/{block_id}_top",
        "bottom": f"{NS}:block/{block_id}_bottom",
    }, [
        box_elem(0, 0, 0, 16, 16, 16, {
            "north": "side", "south": "side", "east": "side", "west": "side",
            "up": "top", "down": "bottom",
        }, full_uv=True),
    ])
    write_json(os.path.join(ASSETS, "blockstates", block_id + ".json"),
               {"variants": {"": {"model": f"{NS}:block/{block_id}"}}})
    write_3d_block_item(block_id, block_id, block_id)
    loot_self(block_id)


def _write_fe_port_block():
    """3D FE converter port with recessed north bus socket framed by a 4-bar industrial flange collar."""
    write_block_model("fe_converter_port", {
        "particle": f"{NS}:block/fe_converter_port_front",
        "front": f"{NS}:block/fe_converter_port_front",
        "side": f"{NS}:block/fe_converter_port_side",
        "top": f"{NS}:block/machine_top_lv",
        "bottom": f"{NS}:block/machine_bottom_lv",
        "back": f"{NS}:block/machine_back_panel_lv",
        "bezel": f"{NS}:block/machine_bezel_t2",
    }, [
        # Main housing recessed 1px behind front flange.
        box_elem(0, 0, 1, 16, 16, 16, {
            "north": "front", "south": "back", "east": "side", "west": "side",
            "up": "top", "down": "bottom",
        }, full_uv=True),
        # 4-bar front flange collar (z=0..1, zero coplanar overlap).
        box_elem(0, 12, 0, 16, 16, 1, "bezel", omit=("south",), full_uv=True),
        box_elem(0, 0, 0, 16, 4, 1, "bezel", omit=("south",), full_uv=True),
        box_elem(0, 4, 0, 4, 12, 1, "bezel", omit=("south", "up", "down"), full_uv=True),
        box_elem(12, 4, 0, 16, 12, 1, "bezel", omit=("south", "up", "down"), full_uv=True),
    ])
    write_json(os.path.join(ASSETS, "blockstates", "fe_converter_port.json"), {
        "variants": {
            f"facing={f}": {"model": f"{NS}:block/fe_converter_port", "y": y}
            for f, y in _FACING_Y.items()
        }
    })
    write_3d_block_item("fe_converter_port", "fe_converter_port", "fe_converter_port_front")
    loot_self("fe_converter_port")


def _write_radiator_model():
    """Finned radiator: fins end at z=13 and butt cleanly against manifolds z=13..16 (zero overlap)."""
    elements = [
        box_elem(1, 1, 13, 15, 3, 16, "pipe", full_uv=True),
        box_elem(1, 13, 13, 15, 15, 16, "pipe", full_uv=True),
    ]
    for fx in (1, 4, 7, 10, 13):
        elements.append(box_elem(fx, 0, 5, fx + 2, 16, 13, "fin", full_uv=True))
    write_block_model("transformer_radiator", {
        "particle": f"{NS}:block/transformer_radiator_fin",
        "fin": f"{NS}:block/transformer_radiator_fin",
        "pipe": f"{NS}:block/transformer_tank_casing",
    }, elements)
    write_json(os.path.join(ASSETS, "blockstates", "transformer_radiator.json"), {
        "variants": {
            f"facing={f}": {"model": f"{NS}:block/transformer_radiator", "y": y}
            for f, y in _FACING_Y.items()
        }
    })
    write_3d_block_item("transformer_radiator", "transformer_radiator", "transformer_radiator_fin")
    loot_self("transformer_radiator")


def _write_conservator_model():
    """Disjoint octagonal horizontal expansion drum on twin stanchions + front sight-gauge collar."""
    elements = [
        # Twin support stanchions (y=0..4).
        box_elem(4, 0, 3, 12, 4, 5, "body", omit=("up",), full_uv=True),
        box_elem(4, 0, 11, 12, 4, 13, "body", omit=("up",), full_uv=True),
        # Center vertical slab of octagonal drum (x=4..12, y=4..14, z=2..14).
        box_elem(4, 4, 2, 12, 14, 14, {
            "north": "cap", "south": "body", "east": "body", "west": "body",
            "up": "body", "down": "body",
        }, full_uv=True),
        # West & east beveled lobes (disjoint from center slab!).
        box_elem(2, 6, 2, 4, 12, 14, "body", omit=("east",), full_uv=True),
        box_elem(12, 6, 2, 14, 12, 14, "body", omit=("west",), full_uv=True),
        # Protruding oil sight-glass boss on north end cap.
        box_elem(6, 7, 1, 10, 11, 2, {"north": "cap", "east": "pipe", "west": "pipe", "up": "pipe", "down": "pipe"},
                 full_uv=True),
    ]
    write_block_model("transformer_conservator", {
        "particle": f"{NS}:block/transformer_conservator_body",
        "body": f"{NS}:block/transformer_conservator_body",
        "cap": f"{NS}:block/transformer_conservator_cap",
        "pipe": f"{NS}:block/machine_bezel_t2",
    }, elements)
    write_json(os.path.join(ASSETS, "blockstates", "transformer_conservator.json"), {
        "variants": {
            f"facing={f}": {"model": f"{NS}:block/transformer_conservator", "y": y}
            for f, y in _FACING_Y.items()
        }
    })
    write_3d_block_item("transformer_conservator", "transformer_conservator", "transformer_conservator_body")
    loot_self("transformer_conservator")


def _write_heatsink_model():
    """Extruded heatsink backplate (z=12..16) + 6 disjoint fins (z=4..12)."""
    elements = [box_elem(0, 0, 12, 16, 16, 16, "plate", full_uv=True)]
    for x in (0, 3, 6, 9, 12, 15):
        elements.append(box_elem(x, 0, 4, x + 1, 16, 12, "fin", omit=("south",), full_uv=True))
    write_block_model("converter_heatsink", {
        "particle": f"{NS}:block/converter_heatsink_fin",
        "fin": f"{NS}:block/converter_heatsink_fin",
        "plate": f"{NS}:block/converter_casing",
    }, elements)
    write_json(os.path.join(ASSETS, "blockstates", "converter_heatsink.json"), {
        "variants": {
            f"facing={f}": {"model": f"{NS}:block/converter_heatsink", "y": y}
            for f, y in _FACING_Y.items()
        }
    })
    write_3d_block_item("converter_heatsink", "converter_heatsink", "converter_heatsink_fin")
    loot_self("converter_heatsink")


def _write_bushing_model(bid, height_px, porcelain):
    """Voltage-scaled 3D bushing built from strictly stacked disjoint axial Y-slices (zero Z-fighting)."""
    ins_tex = "bushing_porcelain" if porcelain else "bushing_rubber"
    # Build ordered (y0, y1, half_width, tex_key) slices from y=0 to y=height_px.
    slices = []
    if height_px <= 6:
        # Compact LV flange + voltage band + brass/steel stud.
        slices = [
            (0.0, 2.0, 4.0, "metal"),
            (2.0, 3.0, 3.0, "band"),
            (3.0, 4.5, 2.2, "ins"),
            (4.5, 6.0, 1.5, "metal"),
        ]
    elif height_px == 10:
        # 1 kV ribbed silicone bushing.
        slices = [
            (0.0, 2.0, 4.0, "metal"),
            (2.0, 3.0, 3.0, "band"),
            (3.0, 5.0, 2.0, "ins"),
            (5.0, 6.2, 3.5, "ins"),
            (6.2, 8.2, 2.0, "ins"),
            (8.2, 10.0, 1.5, "metal"),
        ]
    elif height_px == 12:
        # 20 kV MV shed insulator.
        slices = [
            (0.0, 2.0, 4.0, "metal"),
            (2.0, 3.0, 3.0, "band"),
            (3.0, 4.5, 2.0, "ins"),
            (4.5, 5.5, 3.5, "ins"),
            (5.5, 7.2, 2.0, "ins"),
            (7.2, 8.2, 3.5, "ins"),
            (8.2, 10.2, 2.0, "ins"),
            (10.2, 12.0, 1.5, "metal"),
        ]
    elif height_px == 14:
        # 110 kV HV porcelain shed insulator.
        slices = [
            (0.0, 2.0, 4.5, "metal"),
            (2.0, 3.0, 3.2, "band"),
            (3.0, 4.5, 2.0, "ins"),
            (4.5, 5.5, 4.2, "ins"),
            (5.5, 7.0, 2.0, "ins"),
            (7.0, 8.0, 4.0, "ins"),
            (8.0, 9.5, 2.0, "ins"),
            (9.5, 10.5, 3.8, "ins"),
            (10.5, 12.0, 2.0, "ins"),
            (12.0, 14.0, 1.5, "metal"),
        ]
    else:
        # 380 kV EHV porcelain stack with signal-red corona ring.
        slices = [
            (0.0, 2.0, 5.0, "metal"),
            (2.0, 3.0, 3.5, "band"),
            (3.0, 4.2, 2.0, "ins"),
            (4.2, 5.2, 4.5, "ins"),
            (5.2, 6.6, 2.0, "ins"),
            (6.6, 7.6, 4.2, "ins"),
            (7.6, 9.0, 2.0, "ins"),
            (9.0, 10.0, 4.0, "ins"),
            (10.0, 11.4, 2.0, "ins"),
            (11.4, 12.4, 3.8, "ins"),
            (12.4, 13.4, 2.0, "ins"),
            (13.4, 14.4, 3.6, "sig"),
            (14.4, 16.0, 1.6, "metal"),
        ]

    elements = []
    for idx, (y0, y1, hw, tkey) in enumerate(slices):
        elements.append(box_elem(8.0 - hw, y0, 8.0 - hw, 8.0 + hw, y1, 8.0 + hw, tkey, full_uv=True))

    textures = {
        "particle": f"{NS}:block/{ins_tex}",
        "ins": f"{NS}:block/{ins_tex}",
        "metal": f"{NS}:block/bushing_metal",
        "band": f"{NS}:block/{bid}_band",
    }
    if bid == "transformer_bushing_380kv":
        textures["sig"] = f"{NS}:block/bushing_signal_red"
    write_block_model(bid, textures, elements)
    write_json(os.path.join(ASSETS, "blockstates", bid + ".json"), {
        "variants": {
            "facing=up": {"model": f"{NS}:block/{bid}"},
            "facing=down": {"model": f"{NS}:block/{bid}", "x": 180},
            "facing=north": {"model": f"{NS}:block/{bid}", "x": 90},
            "facing=east": {"model": f"{NS}:block/{bid}", "x": 90, "y": 90},
            "facing=south": {"model": f"{NS}:block/{bid}", "x": 90, "y": 180},
            "facing=west": {"model": f"{NS}:block/{bid}", "x": 90, "y": 270},
        }
    })
    write_3d_block_item(bid, bid, ins_tex, gui_translation=(0, 1.5 if height_px <= 10 else 0, 0))
    loot_self(bid)


def _bezeled_machine_elements(include_composite_led=False, include_formed_badge=False,
                              include_soc_bar=False):
    """Full-block 3D machine with recessed front faceplate (z=1) and 4-bar alloy bezel (z=0..1)."""
    elems = [
        box_elem(0, 0, 1, 16, 16, 16, {
            "north": "base", "south": "back", "east": "side", "west": "side",
            "up": "top", "down": "bottom",
        }, full_uv=True),
        # 4-bar front alloy bezel frame (z=0..1).
        box_elem(0, 14, 0, 16, 16, 1, "bezel", omit=("south",), full_uv=True),
        box_elem(0, 0, 0, 16, 2, 1, "bezel", omit=("south",), full_uv=True),
        box_elem(0, 2, 0, 2, 14, 1, "bezel", omit=("south", "up", "down"), full_uv=True),
        box_elem(14, 2, 0, 16, 14, 1, "bezel", omit=("south", "up", "down"), full_uv=True),
    ]
    if include_composite_led:
        elems.append(box_elem(11.8, 12.1, 0.45, 13.6, 13.3, 1.0, "led_on", omit=("south",), full_uv=True))
    if include_formed_badge:
        elems.append(box_elem(2.4, 12.1, 0.45, 4.2, 13.3, 1.0, "ok", omit=("south",), full_uv=True))
    if include_soc_bar:
        for i in range(3):
            sx0 = 5.0 + i * 1.55
            elems.append(box_elem(sx0, 2.4, 0.55, sx0 + 1.35, 3.5, 1.0, "soc", omit=("south",), full_uv=True))
    return elems


def _write_controller_block(kind, lvl):
    """3D bezeled multiblock controller with multi-face textures and disjoint 3D widgets."""
    bid = f"{'transformer' if kind == 'transformer' else 'fe_converter'}_controller_pt{lvl}"
    _draw_controller_base(kind, lvl)
    tier = P3_PT_TIER[lvl]
    cls = "hv" if lvl >= 4 else "lv"
    tex = {
        "particle": f"{NS}:block/{bid}_base",
        "base": f"{NS}:block/{bid}_base",
        "side": f"{NS}:block/machine_side_{cls}",
        "back": f"{NS}:block/machine_back_panel_{cls}",
        "top": f"{NS}:block/machine_top_{cls}",
        "bottom": f"{NS}:block/machine_bottom_{cls}",
        "bezel": f"{NS}:block/machine_bezel_t{tier}",
    }
    write_block_model(bid + "_base", tex, _bezeled_machine_elements())
    item_tex = dict(tex)
    item_tex["led_on"] = f"{NS}:block/widget_led_online"
    item_tex["ok"] = f"{NS}:block/widget_formed_green"
    write_block_model(bid + "_item_3d", item_tex,
                      _bezeled_machine_elements(include_composite_led=True, include_formed_badge=True))
    write_3d_block_item(bid, bid + "_item_3d", bid + "_base")
    parts = []
    parts += _facing_parts(f"{NS}:block/{bid}_base")
    parts += _facing_parts(f"{NS}:block/controller_formed_overlay", {"formed": "true"})
    for led in ("off", "idle", "online", "overload", "lockout"):
        parts += _facing_parts(f"{NS}:block/machine_led_{led}", {"power_visual_state": led})
    parts += _facing_parts(f"{NS}:block/machine_loto_locked", {"loto_locked": "true"})
    write_json(os.path.join(ASSETS, "blockstates", bid + ".json"), {"multipart": parts})
    loot_self(bid)


def generate_phase3(lang_en, lang_de):
    _draw_phase3_structure_textures()
    _write_cube_block("transformer_tank_casing", 0x536073, 0xC87A42)
    _write_cube_block("transformer_core_block", 0x414D61, 0xC87A42)
    _write_radiator_model()
    _write_conservator_model()
    for bid, (en, de) in PHASE3_TRANSFORMER_BLOCKS.items():
        lang_en[f"block.{NS}.{bid}"] = en
        lang_de[f"block.{NS}.{bid}"] = de

    for bid, (en, de, h, _col, porc) in PHASE3_BUSHINGS.items():
        _write_bushing_model(bid, h, porc)
        lang_en[f"block.{NS}.{bid}"] = en
        lang_de[f"block.{NS}.{bid}"] = de

    _write_cube_block("converter_casing", 0x414D61, 0x79BAFF)
    _write_cube_block("converter_power_module", 0x28303D, 0x3B8DF8)
    _write_heatsink_model()
    _write_fe_port_block()
    for bid, (en, de) in PHASE3_CONVERTER_BLOCKS.items():
        lang_en[f"block.{NS}.{bid}"] = en
        lang_de[f"block.{NS}.{bid}"] = de

    tr_ctrl_ids = []
    cv_ctrl_ids = []
    for lvl in range(1, 9):
        _write_controller_block("transformer", lvl)
        _write_controller_block("fe_converter", lvl)
        tid = f"transformer_controller_pt{lvl}"
        cid = f"fe_converter_controller_pt{lvl}"
        tr_ctrl_ids.append(tid)
        cv_ctrl_ids.append(cid)
        lang_en[f"block.{NS}.{tid}"] = f"PT{lvl} Transformer Controller"
        lang_de[f"block.{NS}.{tid}"] = f"PT{lvl}-Trafo-Steuerung"
        lang_en[f"block.{NS}.{cid}"] = f"PT{lvl} FE Converter Controller"
        lang_de[f"block.{NS}.{cid}"] = f"PT{lvl}-FE-Umrichter-Steuerung"

    # Phase 3 messages & HMI translations (EN/DE parity, zero emojis).
    p3_lang = {
        f"block.{NS}.transformer.hv_shock": ("Electric shock! Use insulated tools on live HV equipment.",
                                             "Elektrischer Schlag! Isoliertes Werkzeug an spannungsführenden HS-Anlagen nutzen."),
        f"block.{NS}.transformer.fluid_filled": ("Coolant filled: %d / %d mB", "Kühlmedium gefüllt: %d / %d mB"),
        f"block.{NS}.transformer.fluid_full": ("Coolant tank full: %d / %d mB", "Kühlmitteltank voll: %d / %d mB"),
        f"block.{NS}.transformer.fluid_drained": ("Coolant drained: %d / %d mB", "Kühlmedium entnommen: %d / %d mB"),
        f"block.{NS}.converter.sf6_filled": ("SF6 filled: %d / %d mB", "SF6 gefüllt: %d / %d mB"),
        f"block.{NS}.converter.sf6_full": ("SF6 tank full: %d / %d mB", "SF6-Tank voll: %d / %d mB"),
        f"block.{NS}.converter.sf6_drained": ("SF6 drained: %d / %d mB", "SF6 entnommen: %d / %d mB"),
        f"hmi.{NS}.transformer.title": ("TRANSFORMER", "TRANSFORMATOR"),
        f"hmi.{NS}.transformer.telemetry": ("TELEMETRY", "TELEMETRIE"),
        f"hmi.{NS}.transformer.formed": ("[FORMED]", "[FORMIERT]"),
        f"hmi.{NS}.transformer.incomplete": ("[INCOMPLETE]", "[UNVOLLST.]"),
        f"hmi.{NS}.transformer.mode": ("MODE", "MODUS"),
        f"hmi.{NS}.transformer.mode.auto": ("AUTO", "AUTO"),
        f"hmi.{NS}.transformer.mode.step_up": ("STEP-UP", "HOCHSP."),
        f"hmi.{NS}.transformer.mode.step_down": ("STEP-DOWN", "ABSP."),
        f"hmi.{NS}.transformer.mode.isolated": ("ISOLATED", "ISOLIERT"),
        f"hmi.{NS}.transformer.tap": ("TAP CHANGER", "STUFENSCH."),
        f"hmi.{NS}.transformer.reset": ("RESET", "RESET"),
        f"hmi.{NS}.transformer.loto_locked": ("[LOTO] LOCKED", "[LOTO] GESPERRT"),
        f"hmi.{NS}.transformer.loto_unlocked": ("[LOTO] UNLOCKED", "[LOTO] FREI"),
        f"hmi.{NS}.transformer.lockout": ("Lockout: %s", "Sperre: %s"),
        f"hmi.{NS}.converter.title": ("FE CONVERTER", "FE-UMRICHTER"),
        f"hmi.{NS}.converter.telemetry": ("TELEMETRY", "TELEMETRIE"),
        f"hmi.{NS}.converter.formed": ("[FORMED]", "[FORMIERT]"),
        f"hmi.{NS}.converter.incomplete": ("[INCOMPLETE]", "[UNVOLLST.]"),
        f"hmi.{NS}.converter.direction": ("DIRECTION", "RICHTUNG"),
        f"hmi.{NS}.converter.dir.grid_to_fe": ("GRID -> FE", "NETZ -> FE"),
        f"hmi.{NS}.converter.dir.fe_to_grid": ("FE -> GRID", "FE -> NETZ"),
        f"hmi.{NS}.converter.dir.standby": ("STANDBY", "BEREITSCHAFT"),
        f"hmi.{NS}.converter.max_watts": ("MAX WATTS", "MAX. WATT"),
        f"hmi.{NS}.converter.apply": ("APPLY", "OK"),
        f"hmi.{NS}.converter.reset": ("RESET", "RESET"),
        f"hmi.{NS}.converter.loto_locked": ("[LOTO] LOCKED", "[LOTO] GESPERRT"),
        f"hmi.{NS}.converter.loto_unlocked": ("[LOTO] UNLOCKED", "[LOTO] FREI"),
        f"hmi.{NS}.converter.lockout": ("Lockout: %s", "Sperre: %s"),
    }
    for k, (en, de) in p3_lang.items():
        lang_en[k] = en
        lang_de[k] = de

    # Phase 3 block & item tags.
    transformers_all = list(PHASE3_TRANSFORMER_BLOCKS) + tr_ctrl_ids
    bushings_all = list(PHASE3_BUSHINGS)
    converters_all = list(PHASE3_CONVERTER_BLOCKS) + cv_ctrl_ids

    def ns_block_tag(path, values):
        write_json(os.path.join(DATA, NS, "tags", "block", path + ".json"),
                   {"replace": False, "values": [f"{NS}:{v}" for v in values]})

    def ns_item_tag(path, values):
        write_json(os.path.join(DATA, NS, "tags", "item", path + ".json"),
                   {"replace": False, "values": [f"{NS}:{v}" for v in values]})

    ns_block_tag("transformers", transformers_all)
    ns_item_tag("transformers", transformers_all)
    ns_block_tag("transformer_bushings", bushings_all)
    ns_item_tag("transformer_bushings", bushings_all)
    ns_block_tag("fe_converters", converters_all)
    ns_item_tag("fe_converters", converters_all)

    mineable_pickaxe = (list(SWITCHBOARDS) + ["switchboard_door", "e_stop_pillar"]
                        + transformers_all + bushings_all + converters_all)
    write_json(os.path.join(DATA, "minecraft", "tags", "block", "mineable", "pickaxe.json"),
               {"replace": False, "values": [f"{NS}:{v}" for v in mineable_pickaxe]})


def _draw_soc_overlay(name, level, x0=2, x1=14, y_bot=13):
    """4-segment horizontal SoC LED bar cutout overlay (level 1..4)."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = img.load()
    bar_w = x1 - x0
    seg_w = max(1, bar_w // 4)
    col = rgba(0xE0A82E if level == 1 else 0x36B34E)
    hi = rgba(0xF7D774 if level == 1 else 0x6CE681)
    border = rgba(0x191F28)
    for x in range(x0, x1):
        px[x, y_bot - 2] = border
        px[x, y_bot + 1] = border
    for s in range(level):
        sx = x0 + s * seg_w
        ex = min(x1 - 1, sx + seg_w - 1)
        for x in range(sx, ex):
            px[x, y_bot - 1] = hi
            px[x, y_bot] = col
    _save_block_image(name, img)


def _draw_phase4_structure_tex(bid, base_hex, accent_hex, stripe_kind):
    img = Image.new("RGBA", (16, 16), rgba(base_hex))
    px = img.load()
    br = ramp(base_hex)
    ar = ramp(accent_hex)
    for i in range(16):
        px[i, 0] = br[3]
        px[i, 15] = br[0]
        px[0, i] = br[3]
        px[15, i] = br[0]
    for (cx, cy) in ((1, 1), (14, 1), (1, 14), (14, 14)):
        px[cx, cy] = br[4]
    if stripe_kind == "turbine_casing":
        for y in (4, 8, 12):
            for x in range(2, 14):
                px[x, y] = br[1]
                px[x, y - 1] = br[3]
        for x in range(3, 13):
            px[x, 2] = ar[2]
    elif stripe_kind == "rotor":
        for y in range(3, 13):
            for x in range(3, 13):
                px[x, y] = ar[2 if (x + y) % 3 == 0 else 1]
        for x in range(5, 11):
            px[x, 7] = br[4]
            px[x, 8] = ar[3]
    elif stripe_kind == "bess_casing":
        for x in range(2, 14):
            px[x, 2] = ar[2]
            px[x, 3] = ar[1]
        for x in (4, 8, 12):
            for y in range(5, 13):
                px[x, y] = br[1]
    elif stripe_kind == "bess_rack":
        for y in (3, 6, 9, 12):
            for x in range(2, 14):
                px[x, y] = rgba(0x262E3B)
                px[x, y + 1] = ar[2 if (x % 4 != 0) else 3]
    elif stripe_kind == "smes_cryo":
        for y in range(3, 13):
            for x in range(3, 13):
                if (x + y) % 4 == 0:
                    px[x, y] = ar[3]
                elif x in (3, 12) or y in (3, 12):
                    px[x, y] = ar[2]
    _save_opaque_block_png(bid, img)


def _draw_phase4_machine_tex(bid, tier_lvl, accent_hex, hv_warn, tag_code, is_storage=False):
    frame, alloy = TIER_FRAME[min(4, max(1, (tier_lvl + 1) // 2))]
    img = Image.new("RGBA", (16, 16), rgba(0x333D4D))
    px = img.load()
    for i in range(16):
        px[i, 0] = rgba(frame)
        px[i, 15] = rgba(frame)
        px[0, i] = rgba(frame)
        px[15, i] = rgba(frame)
    for (ex, ey) in ((1, 1), (14, 1), (1, 14), (14, 14)):
        px[ex, ey] = rgba(alloy)
    for x in range(2, 14):
        for y in range(4, 12):
            px[x, y] = rgba(0x414D61)
    # Distinct top accent band + tag hash pattern so every base PNG is pairwise distinct
    ar = ramp(accent_hex)
    for x in range(2, 14):
        px[x, 2] = ar[3 if (x + tag_code) % 2 == 0 else 2]
        px[x, 3] = ar[1 if (x + tag_code) % 3 == 0 else 2]
    # Center instrument window / rotor / cell bars
    for x in range(4, 12):
        for y in range(5, 10):
            px[x, y] = rgba(0x262E3B)
    if is_storage:
        for bx in (5, 7, 9):
            px[bx, 6] = ar[2]
            px[bx, 7] = ar[3]
            px[bx, 8] = ar[2]
    else:
        for x in range(5, 11):
            px[x, 7] = ar[3 if (x + tag_code) % 2 == 0 else 2]
        px[6 + (tag_code % 4), 6] = rgba(0xCBD9EB)
        px[6 + ((tag_code + 2) % 4), 8] = rgba(0xCBD9EB)
    # Tier nameplate ticks (Axis 2)
    t_idx = min(4, max(1, (tier_lvl + 1) // 2))
    for i in range(t_idx):
        px[5 + i, 10] = rgba(0xCBD9EB)
    if hv_warn:
        for x in range(1, 15):
            c = 0xE0A82E if (x // 2) % 2 == 0 else 0x191F28
            px[x, 13] = rgba(c)
            px[x, 14] = rgba(0x191F28 if c == 0xE0A82E else 0xE0A82E)
    else:
        for x in range(2, 14):
            px[x, 13] = rgba(0x262E3B)
            px[x, 14] = rgba(0x414D61)
    _save_opaque_block_png(bid + "_base", img)


def _diesel_genset_elements(include_composite_led=False):
    elems = [
        # Heavy steel base skid.
        box_elem(0, 0, 0, 16, 3, 16, {"north": "bezel", "south": "back", "east": "side", "west": "side", "up": "top", "down": "bottom"}, full_uv=True),
        # Acoustic genset hood (front recessed to z=1).
        box_elem(0.5, 3, 1, 15.5, 14.5, 16, {"north": "base", "south": "back", "east": "side", "west": "side", "up": "top", "down": "bottom"}, full_uv=True),
        # 4-bar front control bezel (z=0..1).
        box_elem(0.5, 13.5, 0, 15.5, 14.5, 1, "bezel", omit=("south",), full_uv=True),
        box_elem(0.5, 3, 0, 15.5, 4.0, 1, "bezel", omit=("south", "down"), full_uv=True),
        box_elem(0.5, 4.0, 0, 2.0, 13.5, 1, "bezel", omit=("south", "up", "down"), full_uv=True),
        box_elem(14.0, 4.0, 0, 15.5, 13.5, 1, "bezel", omit=("south", "up", "down"), full_uv=True),
        # Top radiator vent deck & exhaust stack/muffler.
        box_elem(2, 14.5, 3, 11, 15.5, 14, "top", omit=("down",), full_uv=True),
        box_elem(12, 14.5, 10, 14.5, 16, 13, "steel", omit=("down",), full_uv=True),
    ]
    if include_composite_led:
        elems.append(box_elem(11.8, 12.1, 0.45, 13.6, 13.3, 1.0, "led_on", omit=("south",), full_uv=True))
    return elems


def _condenser_elements(include_composite_led=False):
    elems = [
        # Heavy concrete/steel foundation skid.
        box_elem(0, 0, 0, 16, 3, 16, {"north": "bezel", "south": "back", "east": "side", "west": "side", "up": "top", "down": "bottom"}, full_uv=True),
        # Center stator drum (front recessed to z=1 behind GeneratorKineticRenderer flywheel).
        box_elem(2, 3, 1, 14, 15, 16, {"north": "base", "south": "back", "east": "side", "west": "side", "up": "top", "down": "bottom"}, full_uv=True),
        # Octagonal side cooling ribs (z=0..16, disjoint from center drum).
        box_elem(0.5, 5, 1, 2, 13, 16, "side", omit=("east",), full_uv=True),
        box_elem(14, 5, 1, 15.5, 13, 16, "side", omit=("west",), full_uv=True),
        # Front bezel top/bottom + side caps (leaves x=[2..14], y=[4..13.8] open for widgets + BER flywheel).
        box_elem(2, 13.8, 0, 14, 15, 1, "bezel", omit=("south",), full_uv=True),
        box_elem(2, 3, 0, 14, 4.0, 1, "bezel", omit=("south", "down"), full_uv=True),
        box_elem(0.5, 5, 0, 2, 13, 1, "bezel", omit=("south",), full_uv=True),
        box_elem(14, 5, 0, 15.5, 13, 1, "bezel", omit=("south",), full_uv=True),
        # Top exciter hood.
        box_elem(4, 15, 2, 12, 16, 15, "top", omit=("down",), full_uv=True),
    ]
    if include_composite_led:
        elems.append(box_elem(11.8, 12.1, 0.45, 13.6, 13.3, 1.0, "led_on", omit=("south",), full_uv=True))
    return elems


def _ups_tower_elements(include_composite_led=False, include_soc_bar=False):
    """Floor-standing 3D tower/rack cabinet for 230V Online UPS and PT2/PT3 battery cabinets."""
    elems = [
        # Base plinth (z=1..15.5 so front bezel sits cleanly at z=0..1).
        box_elem(0.5, 0, 1, 15.5, 2, 15.5, "bottom", full_uv=True),
        # Main rack enclosure.
        box_elem(0.5, 2, 1, 15.5, 15, 15.5, {
            "north": "base", "south": "back", "east": "side", "west": "side",
            "up": "top", "down": "bottom",
        }, omit=("down",), full_uv=True),
        # Top cooling plenum.
        box_elem(1, 15, 1, 15, 16, 15, "top", omit=("down",), full_uv=True),
        # 4-bar front alloy bezel (z=0..1).
        box_elem(0.5, 14, 0, 15.5, 15, 1, "bezel", omit=("south",), full_uv=True),
        box_elem(0.5, 0, 0, 15.5, 2, 1, "bezel", omit=("south",), full_uv=True),
        box_elem(0.5, 2, 0, 2, 14, 1, "bezel", omit=("south", "up", "down"), full_uv=True),
        box_elem(14, 2, 0, 15.5, 14, 1, "bezel", omit=("south", "up", "down"), full_uv=True),
    ]
    if include_composite_led:
        elems.append(box_elem(11.8, 12.1, 0.45, 13.6, 13.3, 1.0, "led_on", omit=("south",), full_uv=True))
    if include_soc_bar:
        for i in range(3):
            sx0 = 5.0 + i * 1.55
            elems.append(box_elem(sx0, 2.4, 0.55, sx0 + 1.35, 3.5, 1.0, "soc", omit=("south",), full_uv=True))
    return elems


def _exotic_48v_elements(include_composite_led=False, include_soc_bar=False):
    """Compact wall-mount 3D 48V Exotic UPS matching EXOTIC_NORTH VoxelShape [2,1,6]..[14,15,16]."""
    elems = [
        box_elem(2, 1, 7, 14, 15, 16, {
            "north": "base", "south": "back", "east": "side", "west": "side",
            "up": "top", "down": "bottom",
        }, full_uv=True),
        box_elem(2, 13.5, 6, 14, 15, 7, "bezel", omit=("south",), full_uv=True),
        box_elem(2, 1, 6, 14, 2.5, 7, "bezel", omit=("south",), full_uv=True),
        box_elem(2, 2.5, 6, 3.5, 13.5, 7, "bezel", omit=("south", "up", "down"), full_uv=True),
        box_elem(12.5, 2.5, 6, 14, 13.5, 7, "bezel", omit=("south", "up", "down"), full_uv=True),
    ]
    if include_composite_led:
        elems.append(box_elem(10.5, 11.8, 6.45, 12.0, 13.0, 7.0, "led_on", omit=("south",), full_uv=True))
    if include_soc_bar:
        for i in range(3):
            sx0 = 4.6 + i * 1.75
            elems.append(box_elem(sx0, 3.0, 6.55, sx0 + 1.45, 4.0, 7.0, "soc", omit=("south",), full_uv=True))
    return elems


def _write_phase4_generator_block(bid, tier_lvl, accent_hex, hv_warn, tag_code, is_multiblock):
    _draw_phase4_machine_tex(bid, tier_lvl, accent_hex, hv_warn, tag_code, is_storage=False)
    t_idx = min(4, max(1, (tier_lvl + 1) // 2))
    cls = "hv" if hv_warn else "lv"
    back_tex = f"machine_back_panel_{cls}" if is_multiblock else f"machine_back_port_{cls}"
    tex = {
        "particle": f"{NS}:block/{bid}_base",
        "base": f"{NS}:block/{bid}_base",
        "side": f"{NS}:block/machine_side_{cls}",
        "back": f"{NS}:block/{back_tex}",
        "top": f"{NS}:block/machine_top_{cls}",
        "bottom": f"{NS}:block/machine_bottom_{cls}",
        "bezel": f"{NS}:block/machine_bezel_t{t_idx}",
        "steel": f"{NS}:block/widget_steel",
    }
    item_tex = dict(tex)
    item_tex["led_on"] = f"{NS}:block/widget_led_online"
    item_tex["ok"] = f"{NS}:block/widget_formed_green"
    if bid.startswith("diesel_generator"):
        write_block_model(bid + "_base", tex, _diesel_genset_elements())
        write_block_model(bid + "_item_3d", item_tex, _diesel_genset_elements(include_composite_led=True))
    elif bid.startswith("synchronous_condenser"):
        write_block_model(bid + "_base", tex, _condenser_elements())
        write_block_model(bid + "_item_3d", item_tex, _condenser_elements(include_composite_led=True))
    else:
        write_block_model(bid + "_base", tex, _bezeled_machine_elements())
        write_block_model(bid + "_item_3d", item_tex,
                          _bezeled_machine_elements(include_composite_led=True, include_formed_badge=is_multiblock))
    write_3d_block_item(bid, bid + "_item_3d", bid + "_base")
    parts = []
    parts += _facing_parts(f"{NS}:block/{bid}_base")
    if is_multiblock:
        parts += _facing_parts(f"{NS}:block/controller_formed_overlay", {"formed": "true"})
    for led in ("off", "idle", "online", "overload", "lockout"):
        parts += _facing_parts(f"{NS}:block/machine_led_{led}", {"power_visual_state": led})
    parts += _facing_parts(f"{NS}:block/machine_loto_locked", {"loto_locked": "true"})
    write_json(os.path.join(ASSETS, "blockstates", bid + ".json"), {"multipart": parts})
    loot_self(bid)


def _write_phase4_storage_block(bid, tier_lvl, accent_hex, hv_warn, tag_code, is_multiblock, compact_48v=False):
    _draw_phase4_machine_tex(bid, tier_lvl, accent_hex, hv_warn, tag_code, is_storage=True)
    t_idx = min(4, max(1, (tier_lvl + 1) // 2))
    cls = "hv" if hv_warn else "lv"
    if compact_48v:
        back_tex = "machine_back_clamp_48v"
        soc_prefix = "exotic_ups_soc"
        led_model = "exotic_ups_led"
        loto_model = "exotic_ups_loto_locked"
    else:
        back_tex = f"machine_back_panel_{cls}" if is_multiblock else f"machine_back_port_{cls}"
        soc_prefix = "storage_soc"
        led_model = "machine_led"
        loto_model = "machine_loto_locked"
    tex = {
        "particle": f"{NS}:block/{bid}_base",
        "base": f"{NS}:block/{bid}_base",
        "side": f"{NS}:block/machine_side_{cls}",
        "back": f"{NS}:block/{back_tex}",
        "top": f"{NS}:block/machine_top_{cls}",
        "bottom": f"{NS}:block/machine_bottom_{cls}",
        "bezel": f"{NS}:block/machine_bezel_t{t_idx}",
    }
    item_tex = dict(tex)
    item_tex["led_on"] = f"{NS}:block/widget_led_online"
    item_tex["ok"] = f"{NS}:block/widget_formed_green"
    item_tex["soc"] = f"{NS}:block/widget_soc_green"
    if compact_48v:
        write_block_model(bid + "_base", tex, _exotic_48v_elements())
        write_block_model(bid + "_item_3d", item_tex,
                          _exotic_48v_elements(include_composite_led=True, include_soc_bar=True))
        write_3d_block_item(bid, bid + "_item_3d", bid + "_base", gui_translation=(0, 0, -1.5))
    elif not is_multiblock:
        write_block_model(bid + "_base", tex, _ups_tower_elements())
        write_block_model(bid + "_item_3d", item_tex,
                          _ups_tower_elements(include_composite_led=True, include_soc_bar=True))
        write_3d_block_item(bid, bid + "_item_3d", bid + "_base")
    else:
        write_block_model(bid + "_base", tex, _bezeled_machine_elements())
        write_block_model(bid + "_item_3d", item_tex,
                          _bezeled_machine_elements(include_composite_led=True, include_formed_badge=True, include_soc_bar=True))
        write_3d_block_item(bid, bid + "_item_3d", bid + "_base")
    parts = []
    parts += _facing_parts(f"{NS}:block/{bid}_base")
    if is_multiblock:
        parts += _facing_parts(f"{NS}:block/controller_formed_overlay", {"formed": "true"})
    for s in (1, 2, 3, 4):
        parts += _facing_parts(f"{NS}:block/{soc_prefix}_{s}", {"soc_level": str(s)})
    for led in ("off", "idle", "online", "overload", "lockout"):
        parts += _facing_parts(f"{NS}:block/{led_model}_{led}", {"power_visual_state": led})
    parts += _facing_parts(f"{NS}:block/{loto_model}", {"loto_locked": "true"})
    write_json(os.path.join(ASSETS, "blockstates", bid + ".json"), {"multipart": parts})
    loot_self(bid)


def generate_phase4(lang_en, lang_de):
    # Shared 3D SoC bar segments (disjoint from LED, formed badge, LOTO padlock, and flywheel).
    soc_tex_names = {1: "widget_soc_red", 2: "widget_soc_amber", 3: "widget_soc_green", 4: "widget_soc_cyan"}
    for lvl in (1, 2, 3, 4):
        tname = soc_tex_names[lvl]
        st_elems = []
        ex_elems = []
        for i in range(lvl):
            sx0 = 5.0 + i * 1.55
            st_elems.append(box_elem(sx0, 2.4, 0.55, sx0 + 1.35, 3.5, 1.0, "soc", omit=("south",), full_uv=True))
            ex0 = 4.6 + i * 1.75
            ex_elems.append(box_elem(ex0, 3.0, 6.55, ex0 + 1.45, 4.0, 7.0, "soc", omit=("south",), full_uv=True))
        write_block_model(f"storage_soc_{lvl}",
                          {"particle": f"{NS}:block/{tname}", "soc": f"{NS}:block/{tname}"}, st_elems)
        write_block_model(f"exotic_ups_soc_{lvl}",
                          {"particle": f"{NS}:block/{tname}", "soc": f"{NS}:block/{tname}"}, ex_elems)

    # Compact 48V exotic UPS LED & LOTO 3D widgets (north face at z=7.0).
    for state in ("off", "idle", "online", "overload", "lockout"):
        write_block_model(
            f"exotic_ups_led_{state}",
            {"particle": f"{NS}:block/widget_led_{state}", "led": f"{NS}:block/widget_led_{state}"},
            [box_elem(10.5, 11.8, 6.45, 12.0, 13.0, 7.0, "led", omit=("south",), full_uv=True)],
        )
    write_block_model(
        "exotic_ups_loto_locked",
        {
            "particle": f"{NS}:block/widget_loto_gold",
            "gold": f"{NS}:block/widget_loto_gold",
            "red": f"{NS}:block/widget_loto_red",
            "steel": f"{NS}:block/widget_steel",
        },
        [
            box_elem(4.0, 10.6, 6.30, 5.6, 11.3, 6.95, "red", omit=("up",), full_uv=True),
            box_elem(4.0, 11.3, 6.30, 5.6, 12.0, 6.95, "gold", omit=("down",), full_uv=True),
            box_elem(4.35, 12.0, 6.45, 5.25, 12.6, 6.80, "steel", omit=("down",), full_uv=True),
        ],
    )

    # Structure blocks (multi-face Industrial Slate casings)
    structs = [
        ("turbine_casing", "Turbine Casing", "Turbinengehaeuse", 0x3D495C, 0xD6A832, "turbine_casing"),
        ("turbine_rotor_housing", "Turbine Rotor Housing", "Turbinen-Rotorgehaeuse", 0x354052, 0xC87A42, "rotor"),
        ("bess_casing", "BESS Container Casing", "BESS-Containergehaeuse", 0x2F3B4D, 0x36B34E, "bess_casing"),
        ("bess_rack_block", "BESS Battery Rack", "BESS-Batterieregal", 0x333E50, 0x3B8DF8, "bess_rack"),
        ("smes_cryo_casing", "SMES Cryo Casing", "SMES-Kryogehaeuse", 0x283447, 0x79BAFF, "smes_cryo"),
    ]
    for bid, en, de, base_c, acc_c, kind in structs:
        _draw_phase4_structure_tex(bid, base_c, acc_c, kind)
        _write_cube_block(bid, frame_hex=base_c, accent_hex=acc_c)
        lang_en[f"block.{NS}.{bid}"] = en
        lang_de[f"block.{NS}.{bid}"] = de

    # Generators & synchronous condenser
    gen_blocks = [
        ("diesel_generator_pt1", "PT1 Diesel Genset", "PT1-Dieselgenerator", 1, 0xC87A42, False, 1, False),
        ("diesel_generator_pt2", "PT2 Diesel Genset", "PT2-Dieselgenerator", 2, 0x3B9E9C, False, 2, False),
        ("synchronous_condenser_pt4", "PT4 Synchronous Condenser", "PT4-Phasenschieber", 4, 0xD96B27, True, 3, False),
    ]
    for lvl, col in ((3, 0xD6A832), (4, 0xD96B27), (5, 0xF0A050), (6, 0xC93B3B)):
        gen_blocks.append((f"sync_turbine_controller_pt{lvl}",
                           f"PT{lvl} Sync Turbine Controller", f"PT{lvl}-Synchronturbinen-Steuerung",
                           lvl, col, lvl >= 4, 10 + lvl, True))
    gen_ids = []
    for bid, en, de, lvl, col, hv, tag_c, mb in gen_blocks:
        _write_phase4_generator_block(bid, lvl, col, hv, tag_c, mb)
        gen_ids.append(bid)
        lang_en[f"block.{NS}.{bid}"] = en
        lang_de[f"block.{NS}.{bid}"] = de

    # Storage single & multiblock controllers
    st_blocks = [
        ("online_ups_230v", "230V Online UPS", "230V-Online-USV", 1, 0x3B8DF8, False, 21, False, False),
        ("exotic_ups_48v", "48V Exotic UPS", "48V-Exoten-USV", 1, 0x8A6BA8, False, 22, False, True),
        ("cabinet_battery_pt2", "PT2 Battery Cabinet", "PT2-Batterieschrank", 2, 0x3B9E9C, False, 23, False, False),
        ("cabinet_battery_pt3", "PT3 Lithium Battery Cabinet", "PT3-Lithium-Batterieschrank", 3, 0xD6A832, False, 24, False, False),
    ]
    for lvl, col in ((4, 0xD96B27), (5, 0xF0A050), (6, 0xC93B3B)):
        st_blocks.append((f"bess_controller_pt{lvl}",
                          f"PT{lvl} BESS Controller", f"PT{lvl}-BESS-Steuerung",
                          lvl, col, True, 30 + lvl, True, False))
    for lvl, col in ((7, 0xDDE5EE), (8, 0x79BAFF)):
        st_blocks.append((f"smes_controller_pt{lvl}",
                          f"PT{lvl} SMES Controller", f"PT{lvl}-SMES-Steuerung",
                          lvl, col, True, 40 + lvl, True, False))
    st_ids = []
    for bid, en, de, lvl, col, hv, tag_c, mb, c48 in st_blocks:
        _write_phase4_storage_block(bid, lvl, col, hv, tag_c, mb, compact_48v=c48)
        st_ids.append(bid)
        lang_en[f"block.{NS}.{bid}"] = en
        lang_de[f"block.{NS}.{bid}"] = de

    # Phase 4 translations (EN/DE parity, zero emojis)
    p4_lang = {
        f"block.{NS}.generator.hv_shock": ("Electric shock! Use insulated tools on live HV generators.",
                                           "Elektrischer Schlag! Isoliertes Werkzeug an spannungsfuehrenden HS-Generatoren nutzen."),
        f"block.{NS}.generator.fuel_filled": ("Fuel filled: %d / %d mB", "Brennstoff gefuellt: %d / %d mB"),
        f"block.{NS}.generator.fuel_full": ("Fuel tank full: %d / %d mB", "Brennstofftank voll: %d / %d mB"),
        f"block.{NS}.storage.hv_shock": ("Electric shock! Use insulated tools on live HV storage.",
                                         "Elektrischer Schlag! Isoliertes Werkzeug an spannungsfuehrenden HS-Speichern nutzen."),
        f"block.{NS}.storage.medium_filled": ("Medium filled: %d / %d mB", "Medium gefuellt: %d / %d mB"),
        f"block.{NS}.storage.medium_full": ("Medium tank full: %d / %d mB", "Mediumtank voll: %d / %d mB"),
        f"block.{NS}.storage.medium_drained": ("Medium drained: %d / %d mB", "Medium entnommen: %d / %d mB"),
        f"hmi.{NS}.generator.title": ("GENERATOR", "GENERATOR"),
        f"hmi.{NS}.generator.telemetry": ("TELEMETRY", "TELEMETRIE"),
        f"hmi.{NS}.generator.formed": ("[FORMED]", "[FORMIERT]"),
        f"hmi.{NS}.generator.incomplete": ("[INCOMPLETE]", "[UNVOLLST.]"),
        f"hmi.{NS}.generator.start": ("START", "START"),
        f"hmi.{NS}.generator.stop": ("STOP", "STOPP"),
        f"hmi.{NS}.generator.couple": ("COUPLE", "KUPPELN"),
        f"hmi.{NS}.generator.decouple": ("DECOUPLE", "TRENNEN"),
        f"hmi.{NS}.generator.auto": ("AUTO", "AUTO"),
        f"hmi.{NS}.generator.droop": ("DROOP", "STATIK"),
        f"hmi.{NS}.generator.isochron": ("ISOCHRON", "ISOCHRON"),
        f"hmi.{NS}.generator.reset": ("RESET", "RESET"),
        f"hmi.{NS}.generator.loto_locked": ("[LOTO] LOCKED", "[LOTO] GESPERRT"),
        f"hmi.{NS}.generator.loto_unlocked": ("[LOTO] UNLOCKED", "[LOTO] FREI"),
        f"hmi.{NS}.generator.lockout": ("Lockout: %s", "Sperre: %s"),
        f"hmi.{NS}.storage.title": ("ENERGY STORAGE", "ENERGIESPEICHER"),
        f"hmi.{NS}.storage.telemetry": ("TELEMETRY", "TELEMETRIE"),
        f"hmi.{NS}.storage.formed": ("[FORMED]", "[FORMIERT]"),
        f"hmi.{NS}.storage.incomplete": ("[INCOMPLETE]", "[UNVOLLST.]"),
        f"hmi.{NS}.storage.no_clamp": ("[NO 48V CLAMP]", "[OHNE 48V-KLEMME]"),
        f"hmi.{NS}.storage.mode": ("MODE", "MODUS"),
        f"hmi.{NS}.storage.mode.auto": ("AUTO", "AUTO"),
        f"hmi.{NS}.storage.mode.charge": ("CHARGE", "LADEN"),
        f"hmi.{NS}.storage.mode.discharge": ("DISCHARGE", "ENTLADEN"),
        f"hmi.{NS}.storage.mode.standby": ("STANDBY", "BEREIT"),
        f"hmi.{NS}.storage.reset": ("RESET", "RESET"),
        f"hmi.{NS}.storage.loto_locked": ("[LOTO] LOCKED", "[LOTO] GESPERRT"),
        f"hmi.{NS}.storage.loto_unlocked": ("[LOTO] UNLOCKED", "[LOTO] FREI"),
        f"hmi.{NS}.storage.lockout": ("Lockout: %s", "Sperre: %s"),
    }
    for k, (en, de) in p4_lang.items():
        lang_en[k] = en
        lang_de[k] = de

    # Phase 4 block & item tags
    struct_ids = [s[0] for s in structs]
    write_json(os.path.join(DATA, NS, "tags", "block", "generators.json"),
               {"replace": False, "values": [f"{NS}:{v}" for v in gen_ids]})
    write_json(os.path.join(DATA, NS, "tags", "item", "generators.json"),
               {"replace": False, "values": [f"{NS}:{v}" for v in gen_ids]})
    write_json(os.path.join(DATA, NS, "tags", "block", "energy_storages.json"),
               {"replace": False, "values": [f"{NS}:{v}" for v in st_ids]})
    write_json(os.path.join(DATA, NS, "tags", "item", "energy_storages.json"),
               {"replace": False, "values": [f"{NS}:{v}" for v in st_ids]})

    # Append Phase 4 blocks to mineable/pickaxe.json
    pickaxe_path = os.path.join(DATA, "minecraft", "tags", "block", "mineable", "pickaxe.json")
    with open(pickaxe_path, "r", encoding="utf-8") as f:
        pickaxe_data = json.load(f)
    for v in struct_ids + gen_ids + st_ids:
        entry = f"{NS}:{v}"
        if entry not in pickaxe_data["values"]:
            pickaxe_data["values"].append(entry)
    write_json(pickaxe_path, pickaxe_data)


# ──────────────────────────────────────────────────────────────────────
# Phase 5: Solar Park (T1..T4) & Wind Turbines (1x3x1 + 3x5x3 PT3..PT5)
# ──────────────────────────────────────────────────────────────────────

def _draw_solar_top_tex(name, cell_hex, grid_hex, frame_hex, hv_warn):
    """Opaque 16x16 top face texture for a solar panel module (zero #000000)."""
    img = Image.new("RGBA", (16, 16), rgba(cell_hex))
    px = img.load()
    cr = ramp(cell_hex)
    gr = ramp(grid_hex)
    fr = ramp(frame_hex)
    # Subtle wafer cell shading + conductor grid lines (no outer border baked in; borders are multipart overlays).
    for y in range(16):
        for x in range(16):
            if (x % 4 == 0) or (y % 4 == 0):
                px[x, y] = gr[2 if (x + y) % 2 == 0 else 1]
            elif (x + y) % 5 == 0:
                px[x, y] = cr[3]
            else:
                px[x, y] = cr[2]
    # Diagonal specular glints (top-left light source)
    for (gx, gy) in ((2, 2), (3, 1), (6, 2), (2, 6)):
        px[gx, gy] = cr[4]
    if hv_warn:
        # T4: subtle signal-blue busbar strips + HV warning corner pips
        for x in range(16):
            px[x, 0] = rgba(0x3B8DF8)
            px[x, 15] = rgba(0x3B8DF8)
        for (wx, wy) in ((1, 14), (2, 14), (13, 14), (14, 14)):
            px[wx, wy] = rgba(0xE0A82E if wx % 2 == 1 else 0x191F28)
    _save_opaque_block_png(name, img)


def _draw_solar_side_tex(name, frame_hex, accent_hex, hv_warn):
    """Opaque 16x16 side housing texture for the 6 px solar panel block."""
    img = Image.new("RGBA", (16, 16), rgba(frame_hex))
    px = img.load()
    fr = ramp(frame_hex)
    ar = ramp(accent_hex)
    for y in range(16):
        for x in range(16):
            if y < 10:
                px[x, y] = rgba(0x333D4D)
            elif y == 10:
                px[x, y] = fr[3]
            elif y in (11, 12):
                px[x, y] = ar[2] if not hv_warn else rgba(0xE0A82E if (x // 2) % 2 == 0 else 0x191F28)
            elif y == 15:
                px[x, y] = fr[0]
            else:
                px[x, y] = fr[2]
    _save_opaque_block_png(name, img)


def _draw_solar_border_overlay(name, edge, frame_hex, accent_hex):
    """Transparent 16x16 top-face border strip for one disconnected side."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = img.load()
    fr = rgba(frame_hex)
    ac = rgba(accent_hex)
    if edge == "north":
        for x in range(16):
            px[x, 0] = fr
            px[x, 1] = ac if x % 4 == 0 else fr
    elif edge == "south":
        for x in range(16):
            px[x, 15] = fr
            px[x, 14] = ac if x % 4 == 0 else fr
    elif edge == "west":
        for y in range(16):
            px[0, y] = fr
            px[1, y] = ac if y % 4 == 0 else fr
    elif edge == "east":
        for y in range(16):
            px[15, y] = fr
            px[14, y] = ac if y % 4 == 0 else fr
    _save_block_image(name, img)


def _write_solar_up_overlay(model_name, tex_name, y0, y1):
    write_json(os.path.join(ASSETS, "models", "block", model_name + ".json"), {
        "render_type": "minecraft:cutout",
        "textures": {"particle": f"{NS}:block/{tex_name}", "tex": f"{NS}:block/{tex_name}"},
        "elements": [{
            "from": [0, y0, 0], "to": [16, y1, 16],
            "faces": {"up": {"uv": [0, 0, 16, 16], "texture": "#tex"}},
        }],
    })


def _solar_deck_elements(include_all_rims=False, include_led=False):
    elems = [
        # Bottom mounting rails (left & right).
        box_elem(1, 0, 0, 3, 1.5, 16, "rail", omit=("up",), full_uv=True),
        box_elem(13, 0, 0, 15, 1.5, 16, "rail", omit=("up",), full_uv=True),
        # Underside conduit junction box (where canConnect(DOWN) == true).
        box_elem(5, 0, 5, 11, 1.5, 11, {"north": "side", "south": "side", "east": "side", "west": "side", "down": "bottom"}, full_uv=True),
        # Main PV module deck (y=1.5..5.2; zero ports on UP!).
        box_elem(0, 1.5, 0, 16, 5.2, 16, {"north": "side", "south": "side", "east": "side", "west": "side", "up": "top", "down": "bottom"},
                 uv_map={"north": [0, 10, 16, 16], "south": [0, 10, 16, 16], "east": [0, 10, 16, 16], "west": [0, 10, 16, 16],
                         "up": [0, 0, 16, 16], "down": [0, 0, 16, 16]}),
    ]
    if include_all_rims:
        elems += [
            box_elem(0, 5.2, 0, 16, 6.0, 1, "rim", omit=("down",), full_uv=True),
            box_elem(0, 5.2, 15, 16, 6.0, 16, "rim", omit=("down",), full_uv=True),
            box_elem(0, 5.2, 1, 1, 6.0, 15, "rim", omit=("down", "north", "south"), full_uv=True),
            box_elem(15, 5.2, 1, 16, 6.0, 15, "rim", omit=("down", "north", "south"), full_uv=True),
        ]
    if include_led:
        elems.append(box_elem(6.4, 5.2, 13.0, 7.8, 5.65, 14.2, "led_on", omit=("down",), full_uv=True))
    return elems


def _write_solar_panel(tier, cell_hex, grid_hex, frame_hex, hv_warn):
    bid = f"solar_panel_t{tier}"
    top_tex = f"{bid}_top"
    side_tex = f"{bid}_side"
    rim_tex = f"{bid}_rim"
    _draw_solar_top_tex(top_tex, cell_hex, grid_hex, frame_hex, hv_warn)
    _draw_solar_side_tex(side_tex, frame_hex, grid_hex, hv_warn)
    _draw_chassis_face(rim_tex, "bezel", frame_hex)

    base_tex = {
        "particle": f"{NS}:block/{top_tex}",
        "top": f"{NS}:block/{top_tex}",
        "side": f"{NS}:block/{side_tex}",
        "bottom": f"{NS}:block/solar_panel_bottom",
        "rail": f"{NS}:block/solar_rail_metal",
    }
    write_block_model(bid + "_base", base_tex, _solar_deck_elements())

    item_tex = dict(base_tex)
    item_tex["rim"] = f"{NS}:block/{rim_tex}"
    item_tex["led_on"] = f"{NS}:block/widget_led_online"
    write_block_model(bid + "_item_3d", item_tex, _solar_deck_elements(include_all_rims=True, include_led=True))

    # Disjoint 3D connected rim bars (y=5.2..6.0) matching ALL 16 (N,E,S,W) combinations with zero overlap.
    rim_tex_dict = {"particle": f"{NS}:block/{rim_tex}", "rim": f"{NS}:block/{rim_tex}"}
    write_block_model(f"solar_rim_t{tier}_north", rim_tex_dict,
                      [box_elem(0, 5.2, 0, 16, 6.0, 1, "rim", omit=("down",), full_uv=True)])
    write_block_model(f"solar_rim_t{tier}_south", rim_tex_dict,
                      [box_elem(0, 5.2, 15, 16, 6.0, 16, "rim", omit=("down",), full_uv=True)])
    write_block_model(f"solar_rim_t{tier}_west", rim_tex_dict,
                      [box_elem(0, 5.2, 1, 1, 6.0, 15, "rim", omit=("down",), full_uv=True)])
    write_block_model(f"solar_rim_t{tier}_east", rim_tex_dict,
                      [box_elem(15, 5.2, 1, 16, 6.0, 15, "rim", omit=("down",), full_uv=True)])
    write_block_model(f"solar_rim_t{tier}_nw", rim_tex_dict,
                      [box_elem(0, 5.2, 0, 1, 6.0, 1, "rim", omit=("down",), full_uv=True)])
    write_block_model(f"solar_rim_t{tier}_sw", rim_tex_dict,
                      [box_elem(0, 5.2, 15, 1, 6.0, 16, "rim", omit=("down",), full_uv=True)])
    write_block_model(f"solar_rim_t{tier}_ne", rim_tex_dict,
                      [box_elem(15, 5.2, 0, 16, 6.0, 1, "rim", omit=("down",), full_uv=True)])
    write_block_model(f"solar_rim_t{tier}_se", rim_tex_dict,
                      [box_elem(15, 5.2, 15, 16, 6.0, 16, "rim", omit=("down",), full_uv=True)])

    parts = [
        {"apply": {"model": f"{NS}:block/{bid}_base"}},
        {"when": {"north": "false"}, "apply": {"model": f"{NS}:block/solar_rim_t{tier}_north"}},
        {"when": {"south": "false"}, "apply": {"model": f"{NS}:block/solar_rim_t{tier}_south"}},
        {"when": {"west": "false"}, "apply": {"model": f"{NS}:block/solar_rim_t{tier}_west"}},
        {"when": {"east": "false"}, "apply": {"model": f"{NS}:block/solar_rim_t{tier}_east"}},
        {"when": {"west": "false", "north": "true"}, "apply": {"model": f"{NS}:block/solar_rim_t{tier}_nw"}},
        {"when": {"west": "false", "south": "true"}, "apply": {"model": f"{NS}:block/solar_rim_t{tier}_sw"}},
        {"when": {"east": "false", "north": "true"}, "apply": {"model": f"{NS}:block/solar_rim_t{tier}_ne"}},
        {"when": {"east": "false", "south": "true"}, "apply": {"model": f"{NS}:block/solar_rim_t{tier}_se"}},
    ]
    for led in ("off", "idle", "online", "overload", "lockout"):
        parts.append({"when": {"power_visual_state": led},
                      "apply": {"model": f"{NS}:block/solar_led_{led}"}})
    parts.append({"when": {"loto_locked": "true"}, "apply": {"model": f"{NS}:block/solar_loto_locked"}})
    write_json(os.path.join(ASSETS, "blockstates", bid + ".json"), {"multipart": parts})

    write_3d_block_item(bid, bid + "_item_3d", top_tex, gui_translation=(0, 2.0, 0))
    loot_self(bid)


def _draw_wind_textures():
    # Small turbine base (opaque)
    img = Image.new("RGBA", (16, 16), rgba(0x333D4D))
    px = img.load()
    for i in range(16):
        px[i, 0] = rgba(0x536073)
        px[i, 15] = rgba(0x191F28)
        px[0, i] = rgba(0x536073)
        px[15, i] = rgba(0x27303E)
    for x in range(3, 13):
        px[x, 3] = rgba(0xC87A42)
        px[x, 4] = rgba(0xE0A82E)
    for x in range(4, 12):
        for y in range(6, 12):
            px[x, y] = rgba(0x414D61)
    _save_opaque_block_png("small_wind_base", img)

    # Steel mast (opaque)
    img = Image.new("RGBA", (16, 16), rgba(0x65768F))
    px = img.load()
    for y in range(16):
        for x in range(16):
            if x < 4:
                px[x, y] = rgba(0x93A6C0)
            elif x > 11:
                px[x, y] = rgba(0x414E61)
            elif y % 8 == 0:
                px[x, y] = rgba(0x27303E)
    _save_opaque_block_png("wind_mast_steel", img)

    # Rotor blade texture with 2 px warning tip (#CBD9EB / #93A6C0 + #E0A82E)
    img = Image.new("RGBA", (16, 16), rgba(0xCBD9EB))
    px = img.load()
    for y in range(16):
        for x in range(16):
            if y < 2 or y > 13:
                px[x, y] = rgba(0xE0A82E)
            elif x in (0, 15):
                px[x, y] = rgba(0x93A6C0)
            elif x < 5:
                px[x, y] = rgba(0xDDE5EE)
            else:
                px[x, y] = rgba(0xCBD9EB)
    _save_opaque_block_png("wind_blade_tex", img)

    # Large wind turbine tower (opaque)
    img = Image.new("RGBA", (16, 16), rgba(0x93A6C0))
    px = img.load()
    for y in range(16):
        for x in range(16):
            if x == 0 or y in (0, 15):
                px[x, y] = rgba(0x414E61)
            elif x < 4:
                px[x, y] = rgba(0xCBD9EB)
            elif x > 12:
                px[x, y] = rgba(0x65768F)
            elif y == 7 and x in (3, 12):
                px[x, y] = rgba(0x27303E)
    _save_opaque_block_png("wind_turbine_tower", img)

    # Large wind turbine nacelle (opaque)
    img = Image.new("RGBA", (16, 16), rgba(0xCBD9EB))
    px = img.load()
    for i in range(16):
        px[i, 0] = rgba(0xDDE5EE)
        px[i, 15] = rgba(0x414E61)
        px[0, i] = rgba(0x93A6C0)
        px[15, i] = rgba(0x414E61)
    for x in range(2, 14):
        px[x, 3] = rgba(0x333D4D)
        px[x, 11] = rgba(0xE0A82E if (x // 2) % 2 == 0 else 0x191F28)
        px[x, 12] = rgba(0x191F28 if (x // 2) % 2 == 0 else 0xE0A82E)
    _save_opaque_block_png("wind_turbine_nacelle", img)


def _write_small_wind_turbine():
    # Stepped 3D inverter pedestal base (zero port on UP!).
    base_tex = {
        "particle": f"{NS}:block/small_wind_base",
        "base": f"{NS}:block/small_wind_base",
        "side": f"{NS}:block/machine_side_lv",
        "back": f"{NS}:block/machine_back_port_lv",
        "top": f"{NS}:block/machine_top_lv",
        "bottom": f"{NS}:block/machine_bottom_lv",
        "mast": f"{NS}:block/wind_mast_steel",
    }
    write_block_model("small_wind_turbine_base", base_tex, [
        box_elem(1, 0, 1, 15, 3, 15, {"north": "side", "south": "side", "east": "side", "west": "side", "up": "top", "down": "bottom"}, full_uv=True),
        box_elem(2.5, 3, 2.5, 13.5, 12.5, 13.5, {"north": "base", "south": "back", "east": "side", "west": "side", "up": "top", "down": "bottom"}, omit=("down",), full_uv=True),
        box_elem(4.5, 12.5, 4.5, 11.5, 16, 11.5, "mast", omit=("down",), full_uv=True),
    ])
    # Flanged tubular mast (stacked disjoint Y-slices).
    write_block_model("small_wind_turbine_mast", {
        "particle": f"{NS}:block/wind_mast_steel",
        "mast": f"{NS}:block/wind_mast_steel",
        "flange": f"{NS}:block/machine_bezel_t1",
    }, [
        box_elem(5.5, 0, 5.5, 10.5, 7, 10.5, "mast", full_uv=True),
        box_elem(4.5, 7, 4.5, 11.5, 9, 11.5, "flange", full_uv=True),
        box_elem(5.5, 9, 5.5, 10.5, 16, 10.5, "mast", full_uv=True),
    ])
    # Clean bearing & slip-ring spindle (disjoint Y-slices; zero static blade clipping against SmallWindTurbineRenderer!).
    write_block_model("small_wind_turbine_rotor", {
        "particle": f"{NS}:block/wind_mast_steel",
        "mast": f"{NS}:block/wind_mast_steel",
        "cap": f"{NS}:block/machine_bezel_t1",
    }, [
        box_elem(5.2, 0, 5.2, 10.8, 5, 10.8, "cap", full_uv=True),
        box_elem(6.4, 5, 6.4, 9.6, 12, 9.6, "mast", full_uv=True),
        box_elem(5.2, 12, 5.2, 10.8, 15.5, 10.8, "cap", full_uv=True),
    ])
    # Miniature 1-block-scaled 3D Darrieus wind turbine for inventory/hand item (strictly disjoint arms & blades).
    write_block_model("small_wind_turbine_item_3d", {
        "particle": f"{NS}:block/wind_blade_tex",
        "base": f"{NS}:block/small_wind_base",
        "mast": f"{NS}:block/wind_mast_steel",
        "blade": f"{NS}:block/wind_blade_tex",
    }, [
        box_elem(4, 0, 4, 12, 2.5, 12, "base", full_uv=True),
        box_elem(6.5, 2.5, 6.5, 9.5, 7.5, 9.5, "mast", omit=("down",), full_uv=True),
        box_elem(7.0, 7.5, 7.0, 9.0, 15.5, 9.0, "mast", omit=("down",), full_uv=True),
        # 4 disjoint horizontal strut arms butt-jointed to central shaft.
        box_elem(3.5, 10.5, 7.4, 7.0, 11.5, 8.6, "mast", omit=("east",), full_uv=True),
        box_elem(9.0, 10.5, 7.4, 12.5, 11.5, 8.6, "mast", omit=("west",), full_uv=True),
        box_elem(7.4, 10.5, 3.5, 8.6, 11.5, 7.0, "mast", omit=("south",), full_uv=True),
        box_elem(7.4, 10.5, 9.0, 8.6, 11.5, 12.5, "mast", omit=("north",), full_uv=True),
        # 4 outer vertical blades with warning tips.
        box_elem(2.2, 7.5, 7.2, 3.5, 15.0, 8.8, "blade", full_uv=True),
        box_elem(12.5, 7.5, 7.2, 13.8, 15.0, 8.8, "blade", full_uv=True),
        box_elem(7.2, 7.5, 2.2, 8.8, 15.0, 3.5, "blade", full_uv=True),
        box_elem(7.2, 7.5, 12.5, 8.8, 15.0, 13.8, "blade", full_uv=True),
    ])

    # Disjoint 3D LED & LOTO widgets on north face of middle pedestal (z=2.5).
    for led in ("off", "idle", "online", "overload", "lockout"):
        write_block_model(
            f"small_wind_led_{led}",
            {"particle": f"{NS}:block/widget_led_{led}", "led": f"{NS}:block/widget_led_{led}"},
            [box_elem(10.2, 10.2, 1.9, 11.8, 11.4, 2.5, "led", omit=("south",), full_uv=True)],
        )
    write_block_model(
        "small_wind_loto_locked",
        {
            "particle": f"{NS}:block/widget_loto_gold",
            "gold": f"{NS}:block/widget_loto_gold",
            "red": f"{NS}:block/widget_loto_red",
            "steel": f"{NS}:block/widget_steel",
        },
        [
            box_elem(4.2, 9.2, 1.8, 5.8, 9.9, 2.45, "red", omit=("up",), full_uv=True),
            box_elem(4.2, 9.9, 1.8, 5.8, 10.6, 2.45, "gold", omit=("down",), full_uv=True),
            box_elem(4.55, 10.6, 1.95, 5.45, 11.2, 2.30, "steel", omit=("down",), full_uv=True),
        ],
    )

    parts = []
    parts += _facing_parts(f"{NS}:block/small_wind_turbine_base", {"part": "base"})
    parts += _facing_parts(f"{NS}:block/small_wind_turbine_mast", {"part": "mast"})
    parts += _facing_parts(f"{NS}:block/small_wind_turbine_rotor", {"part": "rotor"})
    for led in ("off", "idle", "online", "overload", "lockout"):
        parts += _facing_parts(f"{NS}:block/small_wind_led_{led}", {"part": "base", "power_visual_state": led})
    parts += _facing_parts(f"{NS}:block/small_wind_loto_locked", {"part": "base", "loto_locked": "true"})
    write_json(os.path.join(ASSETS, "blockstates", "small_wind_turbine.json"), {"multipart": parts})

    write_3d_block_item("small_wind_turbine", "small_wind_turbine_item_3d", "wind_blade_tex")

    # Conditional loot table: ONLY part=base drops the item (no dupes on mast/rotor break).
    write_json(os.path.join(DATA, NS, "loot_table", "blocks", "small_wind_turbine.json"), {
        "type": "minecraft:block",
        "pools": [{
            "rolls": 1,
            "conditions": [{
                "condition": "minecraft:block_state_property",
                "block": f"{NS}:small_wind_turbine",
                "properties": {"part": "base"},
            }],
            "entries": [{"type": "minecraft:item", "name": f"{NS}:small_wind_turbine"}],
        }],
    })


def _write_wind_tower_and_nacelle():
    # 3D bolted octagonal steel tower segment.
    write_block_model("wind_turbine_tower", {
        "particle": f"{NS}:block/wind_turbine_tower",
        "tower": f"{NS}:block/wind_turbine_tower",
        "flange": f"{NS}:block/machine_bezel_t2",
    }, [
        box_elem(2, 0, 2, 14, 2, 14, "flange", full_uv=True),
        box_elem(4, 2, 2, 12, 14, 14, "tower", omit=("up", "down"), full_uv=True),
        box_elem(2, 2, 4, 4, 14, 12, "tower", omit=("east", "up", "down"), full_uv=True),
        box_elem(12, 2, 4, 14, 14, 12, "tower", omit=("west", "up", "down"), full_uv=True),
        box_elem(2, 14, 2, 14, 16, 14, "flange", full_uv=True),
    ])
    write_json(os.path.join(ASSETS, "blockstates", "wind_turbine_tower.json"),
               {"variants": {"": {"model": f"{NS}:block/wind_turbine_tower"}}})
    write_3d_block_item("wind_turbine_tower", "wind_turbine_tower", "wind_turbine_tower")
    loot_self("wind_turbine_tower")

    # 3D chamfered heavy nacelle housing (strictly inside [0..16]^3).
    write_block_model("wind_turbine_nacelle", {
        "particle": f"{NS}:block/wind_turbine_nacelle",
        "nacelle": f"{NS}:block/wind_turbine_nacelle",
        "top": f"{NS}:block/machine_top_hv",
        "bottom": f"{NS}:block/machine_bottom_hv",
        "frame": f"{NS}:block/machine_bezel_t2",
    }, [
        box_elem(0, 0, 0, 16, 2, 16, {"north": "frame", "south": "frame", "east": "frame", "west": "frame", "up": "frame", "down": "bottom"}, full_uv=True),
        box_elem(0.5, 2, 0.5, 15.5, 14.5, 15.5, "nacelle", omit=("down",), full_uv=True),
        box_elem(2, 14.5, 2, 14, 16, 14, "top", omit=("down",), full_uv=True),
    ])
    write_json(os.path.join(ASSETS, "blockstates", "wind_turbine_nacelle.json"),
               {"variants": {"": {"model": f"{NS}:block/wind_turbine_nacelle"}}})
    write_3d_block_item("wind_turbine_nacelle", "wind_turbine_nacelle", "wind_turbine_nacelle")
    loot_self("wind_turbine_nacelle")


def generate_phase5(lang_en, lang_de):
    # Shared disjoint 3D solar LED & LOTO widgets (sitting on top of deck y=5.2, clear of south rim z=15..16).
    for led in ("off", "idle", "online", "overload", "lockout"):
        write_block_model(
            f"solar_led_{led}",
            {"particle": f"{NS}:block/widget_led_{led}", "led": f"{NS}:block/widget_led_{led}"},
            [box_elem(6.4, 5.2, 13.0, 7.8, 5.65, 14.2, "led", omit=("down",), full_uv=True)],
        )
    write_block_model(
        "solar_loto_locked",
        {
            "particle": f"{NS}:block/widget_loto_gold",
            "gold": f"{NS}:block/widget_loto_gold",
            "red": f"{NS}:block/widget_loto_red",
        },
        [
            box_elem(8.4, 5.2, 12.8, 9.8, 5.55, 14.2, "red", omit=("down", "up"), full_uv=True),
            box_elem(8.4, 5.55, 12.8, 9.8, 5.80, 14.2, "gold", omit=("down",), full_uv=True),
        ],
    )

    # Solar panels T1..T4 (exact §2.D palette)
    solar_specs = [
        (1, 0x233247, 0xC87A42, 0x536073, False, "T1 Solar Panel", "T1-Solarmodul"),
        (2, 0x1A2638, 0x93A6C0, 0x7B8EA6, False, "T2 Solar Panel", "T2-Solarmodul"),
        (3, 0x1B2038, 0xD6A832, 0x28303D, False, "T3 MPPT Solar Panel", "T3-MPPT-Solarmodul"),
        (4, 0x151929, 0x3B8DF8, 0x1B2230, True, "T4 Multi-Junction Solar Panel", "T4-Mehrfach-Solarmodul"),
    ]
    solar_ids = []
    for tier, cell_h, grid_h, frame_h, hv, en, de in solar_specs:
        _write_solar_panel(tier, cell_h, grid_h, frame_h, hv)
        bid = f"solar_panel_t{tier}"
        solar_ids.append(bid)
        lang_en[f"block.{NS}.{bid}"] = en
        lang_de[f"block.{NS}.{bid}"] = de

    # Wind turbines & structures
    _draw_wind_textures()
    _write_small_wind_turbine()
    _write_wind_tower_and_nacelle()
    lang_en[f"block.{NS}.small_wind_turbine"] = "Small Vertical Wind Turbine (PT1)"
    lang_de[f"block.{NS}.small_wind_turbine"] = "Vertikale Kleinwindanlage (PT1)"
    lang_en[f"block.{NS}.wind_turbine_tower"] = "Wind Turbine Tower Segment"
    lang_de[f"block.{NS}.wind_turbine_tower"] = "Windturbinen-Turmsegment"
    lang_en[f"block.{NS}.wind_turbine_nacelle"] = "Wind Turbine Nacelle"
    lang_de[f"block.{NS}.wind_turbine_nacelle"] = "Windturbinen-Gondel"

    wind_ctrl_ids = []
    for lvl, col, tip in ((3, 0xD6A832, 51), (4, 0xD96B27, 52), (5, 0xC93B3B, 53)):
        bid = f"large_wind_turbine_controller_pt{lvl}"
        _write_phase4_generator_block(bid, lvl, col, lvl >= 4, tip, is_multiblock=True)
        wind_ctrl_ids.append(bid)
        lang_en[f"block.{NS}.{bid}"] = f"PT{lvl} Large Wind Turbine Controller"
        lang_de[f"block.{NS}.{bid}"] = f"PT{lvl}-Grosswindanlagen-Steuerung"

    # Phase 5 translations (EN/DE parity, zero emojis)
    p5_lang = {
        f"block.{NS}.renewable.hv_shock": (
            "Electric shock! Use insulated tools on live HV renewable equipment.",
            "Elektrischer Schlag! Isoliertes Werkzeug an spannungsfuehrenden HS-Erzeugern nutzen."),
        f"hmi.{NS}.renewable.solar_title": ("SOLAR PANEL", "SOLARMODUL"),
        f"hmi.{NS}.renewable.wind_title": ("WIND TURBINE", "WINDTURBINE"),
        f"hmi.{NS}.renewable.telemetry": ("TELEMETRY", "TELEMETRIE"),
        f"hmi.{NS}.renewable.controls": ("CONTROLS", "STEUERUNG"),
        f"hmi.{NS}.renewable.formed": ("[FORMED]", "[FORMIERT]"),
        f"hmi.{NS}.renewable.incomplete": ("[INCOMPLETE]", "[UNVOLLST.]"),
        f"hmi.{NS}.renewable.sky_ok": ("Sky: OK", "Himmel: OK"),
        f"hmi.{NS}.renewable.sky_blocked": ("Sky: NO", "Himmel: ZU"),
        f"hmi.{NS}.renewable.rotor_ok": ("Rotor: OK", "Rotor: OK"),
        f"hmi.{NS}.renewable.rotor_blocked": ("Rotor: BLOCK", "Rotor: ZU"),
        f"hmi.{NS}.renewable.feed_on": ("FEED: ON", "EINSPEIS.: EIN"),
        f"hmi.{NS}.renewable.feed_off": ("FEED: OFF", "EINSPEIS.: AUS"),
        f"hmi.{NS}.renewable.brake_on": ("STORM BRAKE: ON", "STURMBREMSE: EIN"),
        f"hmi.{NS}.renewable.brake_off": ("STORM BRAKE: OFF", "STURMBREMSE: AUS"),
        f"hmi.{NS}.renewable.reset": ("RESET LOCKOUT", "SPERRE RESET"),
        f"hmi.{NS}.renewable.loto_locked": ("[LOTO] LOCKED", "[LOTO] GESPERRT"),
        f"hmi.{NS}.renewable.loto_unlocked": ("[LOTO] UNLOCKED", "[LOTO] FREI"),
        f"hmi.{NS}.renewable.revalidate": ("REVALIDATE", "PRUEFEN"),
        f"hmi.{NS}.renewable.lockout": ("Lockout: %s", "Sperre: %s"),
    }
    for k, (en, de) in p5_lang.items():
        lang_en[k] = en
        lang_de[k] = de

    # Phase 5 tags
    wind_all = ["small_wind_turbine", "wind_turbine_tower", "wind_turbine_nacelle"] + wind_ctrl_ids
    write_json(os.path.join(DATA, NS, "tags", "block", "solar_panels.json"),
               {"replace": False, "values": [f"{NS}:{v}" for v in solar_ids]})
    write_json(os.path.join(DATA, NS, "tags", "item", "solar_panels.json"),
               {"replace": False, "values": [f"{NS}:{v}" for v in solar_ids]})
    write_json(os.path.join(DATA, NS, "tags", "block", "wind_turbines.json"),
               {"replace": False, "values": [f"{NS}:{v}" for v in wind_all]})
    write_json(os.path.join(DATA, NS, "tags", "item", "wind_turbines.json"),
               {"replace": False, "values": [f"{NS}:{v}" for v in wind_all]})

    # Append Phase 5 blocks to mineable/pickaxe.json
    pickaxe_path = os.path.join(DATA, "minecraft", "tags", "block", "mineable", "pickaxe.json")
    with open(pickaxe_path, "r", encoding="utf-8") as f:
        pickaxe_data = json.load(f)
    for v in solar_ids + wind_all:
        entry = f"{NS}:{v}"
        if entry not in pickaxe_data["values"]:
            pickaxe_data["values"].append(entry)
    write_json(pickaxe_path, pickaxe_data)


# ──────────────────────────────────────────────────────────────────────
# Phase 6: Kinetic white texture, soundscape, subtitles & survival recipes
# ──────────────────────────────────────────────────────────────────────

PHASE6_SOUNDS = {
    "breaker_click_lv": ("minecraft:block.lever.click", "LV breaker click", "NS-Schalter klickt"),
    "breaker_clunk_hv": ("minecraft:block.iron_trapdoor.close", "HV breaker clunks", "HS-Schalter schaltet"),
    "cabinet_door_open": ("minecraft:block.copper_door.open", "Cabinet door opens", "Schaltschranktuer oeffnet"),
    "cabinet_door_close": ("minecraft:block.copper_door.close", "Cabinet door closes", "Schaltschranktuer schliesst"),
    "loto_lock": ("minecraft:block.chain.place", "LOTO padlock latches", "LOTO-Schloss rastet ein"),
    "sync_engage_thump": ("minecraft:block.anvil.land", "Generator synchronizes", "Generator synchronisiert"),
    "arc_flash_bang": ("minecraft:entity.firework_rocket.large_blast", "Arc flash discharges", "Lichtbogen entlaedt sich"),
    "trip_alarm": ("minecraft:block.note_block.bit", "Protection trip alarm", "Schutz-Ausloesealarm"),
    "transformer_hum": ("minecraft:block.beacon.ambient", "Transformer hums", "Transformator brummt"),
    "corona_crackle": ("minecraft:block.conduit.ambient.short", "HV corona crackles", "HS-Korona knistert"),
    "generator_spin": ("minecraft:block.blastfurnace.fire_crackle", "Generator runs", "Generator laeuft"),
    "wind_blade_whoosh": ("minecraft:item.elytra.flying", "Wind turbine rotates", "Windrad rotiert"),
    "solar_inverter_hum": ("minecraft:block.beacon.ambient", "Solar inverter hums", "Solar-Wechselrichter brummt"),
}


def generate_phase6_recipes():
    recipe_dir = os.path.join(DATA, NS, "recipe")
    if os.path.isdir(recipe_dir):
        for fn in os.listdir(recipe_dir):
            if fn.endswith(".json"):
                os.remove(os.path.join(recipe_dir, fn))
    os.makedirs(recipe_dir, exist_ok=True)

    emitted_results = set()

    def P(item_id):
        return f"{NS}:{item_id}"

    def shaped(name, pattern, key, result_id, count=1, category="misc"):
        write_json(os.path.join(recipe_dir, name + ".json"), {
            "type": "minecraft:crafting_shaped",
            "category": category,
            "pattern": pattern,
            "key": key,
            "result": {"id": result_id, "count": count},
        })
        if result_id.startswith(NS + ":"):
            emitted_results.add(result_id.split(":", 1)[1])

    def shapeless(name, ingredients, result_id, count=1, category="misc"):
        write_json(os.path.join(recipe_dir, name + ".json"), {
            "type": "minecraft:crafting_shapeless",
            "category": category,
            "ingredients": ingredients,
            "result": {"id": result_id, "count": count},
        })
        if result_id.startswith(NS + ":"):
            emitted_results.add(result_id.split(":", 1)[1])

    def smelting(name, ingredient, result_id, exp=0.7, time=200):
        write_json(os.path.join(recipe_dir, name + ".json"), {
            "type": "minecraft:smelting",
            "category": "misc",
            "ingredient": ingredient,
            "result": {"id": result_id},
            "experience": exp,
            "cookingtime": time,
        })
        if result_id.startswith(NS + ":"):
            emitted_results.add(result_id.split(":", 1)[1])

    def blasting(name, ingredient, result_id, exp=0.7, time=100):
        write_json(os.path.join(recipe_dir, name + ".json"), {
            "type": "minecraft:blasting",
            "category": "misc",
            "ingredient": ingredient,
            "result": {"id": result_id},
            "experience": exp,
            "cookingtime": time,
        })
        if result_id.startswith(NS + ":"):
            emitted_results.add(result_id.split(":", 1)[1])

    # ---- 1. Materials (10 items) ----
    shapeless("electrical_steel_dust",
              ["#c:dusts/steel", "#c:dusts/silicon", "minecraft:coal"],
              P("electrical_steel_dust"), 2)
    smelting("electrical_steel_ingot_smelting", P("electrical_steel_dust"), P("electrical_steel_ingot"), 0.8, 200)
    blasting("electrical_steel_ingot_blasting", P("electrical_steel_dust"), P("electrical_steel_ingot"), 0.8, 100)
    shaped("electrical_steel_plate", ["EE"], {"E": P("electrical_steel_ingot")}, P("electrical_steel_plate"), 1)
    shaped("electrical_steel_foil", ["PP"], {"P": P("electrical_steel_plate")}, P("electrical_steel_foil"), 4)
    shaped("hv_porcelain_disc",
           ["CQ", "QC"],
           {"C": "minecraft:clay_ball", "Q": "#c:dusts/quartz"},
           P("hv_porcelain_disc"), 4)
    shaped("hv_insulation_tape",
           ["RDR", " S ", "RDR"],
           {"R": "syscore:rubber_sheet", "D": "syscore:dielectric_compound", "S": "syscore:silicone_sheet"},
           P("hv_insulation_tape"), 4)
    shaped("tungsten_copper_contact",
           ["TC", "CT"],
           {"T": "#c:ingots/tungsten", "C": "#c:ingots/copper"},
           P("tungsten_copper_contact"), 2)
    shaped("nbti_superconductor_ingot",
           ["NTN", "TCT", "NTN"],
           {"N": "#c:ingots/niobium", "T": "#c:ingots/titanium", "C": "minecraft:copper_ingot"},
           P("nbti_superconductor_ingot"), 2)
    shaped("nbti_superconductor_wire",
           ["I", "I"],
           {"I": P("nbti_superconductor_ingot")},
           P("nbti_superconductor_wire"), 4)
    shaped("nbti_superconductor_coil",
           ["WWW", "WPW", "WWW"],
           {"W": P("nbti_superconductor_wire"), "P": "syscore:ptfe_sheet"},
           P("nbti_superconductor_coil"), 1)

    # ---- 2. Fluids / Buckets (5 buckets) ----
    shapeless("molten_electrical_steel_bucket",
              ["minecraft:bucket", P("electrical_steel_dust"), P("electrical_steel_dust"),
               "minecraft:blaze_powder", "minecraft:coal"],
              P("molten_electrical_steel_bucket"), 1)
    shapeless("transformer_oil_bucket",
              ["minecraft:bucket", "syscore:raw_latex_bucket", "syscore:industrial_grease",
               "minecraft:coal", "syscore:dielectric_compound"],
              P("transformer_oil_bucket"), 1)
    shapeless("sf6_gas_bucket",
              ["minecraft:bucket", "syscore:liquid_fluorine_bucket", "#c:dusts/sulfur",
               "syscore:gas_canister"],
              P("sf6_gas_bucket"), 1)
    shapeless("battery_acid_bucket",
              ["minecraft:bucket", "syscore:sulfuric_acid_bucket", "minecraft:water_bucket",
               "#c:dusts/sulfur"],
              P("battery_acid_bucket"), 1)
    shapeless("lithium_electrolyte_bucket",
              ["minecraft:bucket", "syscore:lithium_pellet", "syscore:lithium_pellet",
               "syscore:dielectric_compound", "minecraft:water_bucket"],
              P("lithium_electrolyte_bucket"), 1)

    # ---- 3. Assemblies (18 items) ----
    shapeless("varnished_core_lamination",
              [P("electrical_steel_foil"), "syscore:dielectric_compound"],
              P("varnished_core_lamination"), 2)
    shaped("laminated_core_stack",
           ["LLL", "LSL", "LLL"],
           {"L": P("varnished_core_lamination"), "S": "#c:screws/steel"},
           P("laminated_core_stack"), 1)
    shaped("wound_transformer_coil",
           ["CTC", "TIT", "CTC"],
           {"C": "#c:coils/copper", "T": P("hv_insulation_tape"), "I": P("laminated_core_stack")},
           P("wound_transformer_coil"), 1)
    shaped("arc_chute",
           ["P P", "PBP", "PCP"],
           {"P": P("hv_porcelain_disc"), "B": "#c:plates/steel", "C": P("tungsten_copper_contact")},
           P("arc_chute"), 1)
    shaped("spring_trip_actuator",
           ["SRS", "PMP", " B "],
           {"S": "#c:springs/steel", "R": "#c:rods/steel", "P": "#c:plates/steel",
            "M": "syscore:motor_lv", "B": "#c:bolts/steel"},
           P("spring_trip_actuator"), 1)
    shaped("current_sensor_coil",
           [" W ", "WRW", " W "],
           {"W": "#c:wires/red_alloy", "R": "syscore:resistor"},
           P("current_sensor_coil"), 1)
    shaped("trip_relay_unit",
           ["SCS", "ABA", " D "],
           {"S": P("current_sensor_coil"), "C": "#c:circuits/lv", "A": P("spring_trip_actuator"),
            "B": "syscore:red_alloy_bus", "D": "syscore:dielectric_compound"},
           P("trip_relay_unit"), 1)
    shaped("stator_segment",
           ["CLC", "ELE", "CLC"],
           {"C": "#c:coils/copper", "L": P("laminated_core_stack"), "E": P("electrical_steel_plate")},
           P("stator_segment"), 1)
    shaped("rotor_assembly",
           [" S ", "ERE", " G "],
           {"S": P("stator_segment"), "E": P("electrical_steel_plate"),
            "R": "#c:rods/steel", "G": "syscore:ball_bearing"},
           P("rotor_assembly"), 1)
    shaped("exciter_unit",
           ["RCR", "QMQ", " B "],
           {"R": "syscore:resistor", "C": "syscore:capacitor", "Q": "syscore:quartz_oscillator",
            "M": "#c:coils/cupronickel", "B": "syscore:copper_clad_board"},
           P("exciter_unit"), 1)
    shaped("sync_governor_module",
           ["QCT", "EBE", " S "],
           {"Q": "syscore:quartz_oscillator", "C": "#c:circuits/mv", "T": P("trip_relay_unit"),
            "E": P("exciter_unit"), "B": "syscore:control_panel_lv", "S": "#c:screws/steel"},
           P("sync_governor_module"), 1)
    shaped("coated_electrode_foil",
           ["AGA", " L "],
           {"A": "#c:foils/aluminum", "G": "#c:dusts/graphite", "L": "syscore:lithium_pellet"},
           P("coated_electrode_foil"), 2)
    shaped("cell_separator",
           ["RRR", "DDD"],
           {"R": "syscore:rubber_sheet", "D": "syscore:dielectric_compound"},
           P("cell_separator"), 4)
    shaped("battery_cell",
           [" E ", "CSB", " E "],
           {"E": P("coated_electrode_foil"), "C": "#c:plates/copper",
            "S": P("cell_separator"), "B": "#c:plates/steel"},
           P("battery_cell"), 2)
    shaped("bms_controller_board",
           ["QCR", "PBP", " T "],
           {"Q": "syscore:quartz_oscillator", "C": "#c:circuits/lv", "R": "syscore:resistor",
            "P": "syscore:capacitor", "B": "syscore:phenolic_board", "T": P("current_sensor_coil")},
           P("bms_controller_board"), 1)
    shaped("copper_busbar",
           ["CCC", "BBB"],
           {"C": "#c:plates/copper", "B": "#c:bolts/brass"},
           P("copper_busbar"), 2)
    shaped("battery_module",
           ["CBC", "MSM", "CBC"],
           {"C": P("battery_cell"), "B": P("copper_busbar"),
            "M": P("bms_controller_board"), "S": "#c:plates/steel"},
           P("battery_module"), 1)
    shaped("battery_rack_unit",
           ["PMP", "MBM", "PMP"],
           {"P": "#c:plates/steel", "M": P("battery_module"), "B": P("copper_busbar")},
           P("battery_rack_unit"), 1)

    # ---- 4. Solar Chain (13 items) ----
    shaped("crude_solar_cell",
           ["GCG", "QSQ", "R R"],
           {"G": "#c:glass_panes", "C": "#c:wires/copper", "Q": "#c:dusts/quartz",
            "S": "#c:dusts/silicon", "R": "minecraft:redstone"},
           P("crude_solar_cell"), 2)
    shaped("solar_cell_matrix_t1",
           ["CCC", "CBC", "CCC"],
           {"C": P("crude_solar_cell"), "B": "syscore:red_alloy_bus"},
           P("solar_cell_matrix_t1"), 1)
    shaped("junction_box_lv",
           ["PCP", "RWR", "PSP"],
           {"P": "#c:plates/iron", "C": "syscore:lapis_capacitor",
            "R": "syscore:rubber_ring", "W": "syscore:insulated_copper_cable", "S": "#c:screws/iron"},
           P("junction_box_lv"), 1)
    shaped("doped_silicon_cell",
           ["GLG", "RWR", "CSC"],
           {"G": "#c:glass_panes", "L": "#c:dusts/lapis", "R": "minecraft:redstone",
            "W": "#c:wafers/silicon", "C": "#c:foils/silver", "S": "#c:dusts/silicon"},
           P("doped_silicon_cell"), 2)
    shaped("solar_cell_matrix_t2",
           ["DDD", "DWD", "DDD"],
           {"D": P("doped_silicon_cell"), "W": "syscore:insulated_silver_cable"},
           P("solar_cell_matrix_t2"), 1)
    shaped("tempered_solar_glass",
           ["GQG", "QSQ", "GQG"],
           {"G": "#c:glass_blocks", "Q": "#c:dusts/quartz", "S": "#c:plates/silicone"},
           P("tempered_solar_glass"), 4)
    shaped("junction_box_mv",
           ["PCP", "TWT", "PBP"],
           {"P": "#c:plates/aluminum", "C": "syscore:capacitor", "T": P("hv_insulation_tape"),
            "W": "syscore:insulated_gold_cable", "B": P("junction_box_lv")},
           P("junction_box_mv"), 1)
    shaped("tandem_solar_cell",
           ["TWT", "GDC", "TWT"],
           {"T": P("tempered_solar_glass"), "W": "#c:wafers/germanium", "G": "#c:foils/gold",
            "D": P("doped_silicon_cell"), "C": "#c:circuits/mv"},
           P("tandem_solar_cell"), 2)
    shaped("solar_cell_matrix_t3",
           ["TTT", "TGT", "TTT"],
           {"T": P("tandem_solar_cell"), "G": "#c:wires/gold"},
           P("solar_cell_matrix_t3"), 1)
    shaped("mppt_micro_inverter",
           ["QCT", "EBE", "S S"],
           {"Q": "syscore:quartz_oscillator", "C": "#c:circuits/mv", "T": "syscore:tantalum_capacitor",
            "E": P("junction_box_mv"), "B": "syscore:copper_clad_board", "S": "#c:foils/silver"},
           P("mppt_micro_inverter"), 1)
    shaped("multi_junction_cell",
           ["ATA", "CMC", "ATA"],
           {"A": P("anti_reflective_optics"), "T": P("tandem_solar_cell"),
            "C": "#c:circuits/hv", "M": "syscore:ptfe_quantum_board"},
           P("multi_junction_cell"), 2)
    shaped("solar_cell_matrix_t4",
           ["MMM", "MNM", "MMM"],
           {"M": P("multi_junction_cell"), "N": P("nbti_superconductor_wire")},
           P("solar_cell_matrix_t4"), 1)
    shaped("anti_reflective_optics",
           ["PQP", "QTQ", "PQP"],
           {"P": "syscore:ptfe_sheet", "Q": "minecraft:quartz", "T": P("tempered_solar_glass")},
           P("anti_reflective_optics"), 2)

    # ---- 5. Power Cables (7 cables) ----
    shaped("power_cable_600v",
           ["RRR", "CCC", "RRR"],
           {"R": "syscore:rubber_sheet", "C": "syscore:power_cable_230v"},
           P("power_cable_600v"), 2)
    shaped("power_cable_1kv",
           ["RRR", "CTC", "RRR"],
           {"R": "syscore:rubber_sheet", "C": P("power_cable_600v"), "T": "#c:wires/tin"},
           P("power_cable_1kv"), 2)
    shaped("power_cable_20kv",
           ["ITI", "SCS", "ITI"],
           {"I": P("hv_insulation_tape"), "T": "syscore:silicone_sheet",
            "S": "#c:wires/silver", "C": P("power_cable_1kv")},
           P("power_cable_20kv"), 2)
    shaped("power_cable_20kv_heavy",
           ["III", "CBC", "III"],
           {"I": P("hv_insulation_tape"), "C": P("power_cable_20kv"), "B": P("copper_busbar")},
           P("power_cable_20kv_heavy"), 2)
    shaped("power_cable_110kv",
           ["IPI", "ACA", "IPI"],
           {"I": P("hv_insulation_tape"), "P": "syscore:ptfe_sheet",
            "A": "#c:wires/aluminum", "C": P("power_cable_20kv_heavy")},
           P("power_cable_110kv"), 2)
    shaped("power_cable_380kv",
           ["IPI", "NCN", "IPI"],
           {"I": P("hv_insulation_tape"), "P": P("hv_porcelain_disc"),
            "N": P("nbti_superconductor_wire"), "C": P("power_cable_110kv")},
           P("power_cable_380kv"), 2)
    shaped("power_cable_380kv_ultra",
           ["PQP", "NCN", "PQP"],
           {"P": "syscore:ptfe_sheet", "Q": "syscore:liquid_helium_bucket",
            "N": P("nbti_superconductor_coil"), "C": P("power_cable_380kv")},
           P("power_cable_380kv_ultra"), 2)

    # ---- 6. Terminal Clamps (8 items) ----
    shaped("feed_through_clamp",
           [" B ", "PCP", " S "],
           {"B": "#c:bolts/brass", "P": "#c:plates/copper", "C": "syscore:power_cable_230v", "S": "#c:screws/iron"},
           P("feed_through_clamp"), 2)
    shaped("breaker_clamp",
           ["RTR", "ACA", " S "],
           {"R": "syscore:red_alloy_bus", "T": P("trip_relay_unit"),
            "A": P("spring_trip_actuator"), "C": P("feed_through_clamp"), "S": "#c:screws/steel"},
           P("breaker_clamp"), 1)
    shaped("metering_clamp",
           ["QCQ", "SFS", " B "],
           {"Q": "syscore:quartz_oscillator", "C": P("current_sensor_coil"),
            "S": "#c:wires/silver", "F": P("feed_through_clamp"), "B": "syscore:phenolic_board"},
           P("metering_clamp"), 1)
    shaped("it_ups_feed_clamp",
           ["BUB", "DFD", " C "],
           {"B": "syscore:red_alloy_bus", "U": "syscore:psu_lv",
            "D": "syscore:dielectric_compound", "F": P("feed_through_clamp"), "C": "#c:circuits/lv"},
           P("it_ups_feed_clamp"), 1)
    shaped("exotic_48v_converter_clamp",
           ["RCR", "DFD", " B "],
           {"R": "syscore:resistor", "C": "syscore:capacitor",
            "D": "syscore:dielectric_compound", "F": P("feed_through_clamp"), "B": "syscore:copper_clad_board"},
           P("exotic_48v_converter_clamp"), 1)
    shaped("hv_feed_through_clamp",
           ["PIP", "BFB", " T "],
           {"P": P("hv_porcelain_disc"), "I": P("hv_insulation_tape"),
            "B": P("copper_busbar"), "F": P("feed_through_clamp"), "T": "#c:bolts/steel"},
           P("hv_feed_through_clamp"), 1)
    shaped("hv_breaker_clamp",
           ["ATA", "CFC", " R "],
           {"A": P("arc_chute"), "T": P("trip_relay_unit"),
            "C": P("tungsten_copper_contact"), "F": P("hv_feed_through_clamp"), "R": P("spring_trip_actuator")},
           P("hv_breaker_clamp"), 1)
    shaped("isolator_loto_clamp",
           ["P P", "CFC", " L "],
           {"P": P("hv_porcelain_disc"), "C": P("tungsten_copper_contact"),
            "F": P("hv_feed_through_clamp"), "L": "minecraft:lever"},
           P("isolator_loto_clamp"), 1)

    # ---- 7. Doors & E-Stop (5 items) ----
    shaped("switchboard_door_small_solid",
           ["PP", "PP", "SB"],
           {"P": "#c:plates/steel", "S": "#c:screws/steel", "B": "#c:bolts/steel"},
           P("switchboard_door_small_solid"), 1)
    shaped("switchboard_door_small_windowed",
           ["PP", "PG", "SB"],
           {"P": "#c:plates/steel", "G": "#c:glass_panes", "S": "#c:screws/steel", "B": "#c:bolts/steel"},
           P("switchboard_door_small_windowed"), 1)
    shaped("switchboard_door_tall_solid",
           ["D", "P", "D"],
           {"D": P("switchboard_door_small_solid"), "P": "#c:plates/steel"},
           P("switchboard_door_tall_solid"), 1)
    shaped("switchboard_door_tall_windowed",
           ["D", "G", "D"],
           {"D": P("switchboard_door_small_windowed"), "G": "#c:glass_panes"},
           P("switchboard_door_tall_windowed"), 1)
    shaped("e_stop_pillar",
           [" R ", "PSP", " B "],
           {"R": "minecraft:redstone_block", "P": "#c:plates/steel",
            "S": "syscore:red_alloy_bus", "B": "minecraft:lever"},
           P("e_stop_pillar"), 1)

    # ---- 8. Switchboards PT1..PT8 (8 blocks) ----
    sb_mats = [
        (1, "syscore:machine_frame_lv", "#c:plates/iron", P("feed_through_clamp"), "syscore:power_cable_230v", "#c:circuits/primitive"),
        (2, "syscore:machine_frame_lv", "#c:plates/steel", P("breaker_clamp"), P("power_cable_600v"), "#c:circuits/lv"),
        (3, "syscore:machine_frame_mv", "#c:plates/steel", P("breaker_clamp"), P("power_cable_1kv"), "#c:circuits/lv"),
        (4, "syscore:machine_frame_mv", "#c:plates/aluminum", P("hv_breaker_clamp"), P("power_cable_20kv"), "#c:circuits/mv"),
        (5, "syscore:machine_frame_hv", "#c:plates/aluminum", P("hv_breaker_clamp"), P("power_cable_20kv_heavy"), "#c:circuits/mv"),
        (6, "syscore:machine_frame_hv", "#c:plates/titanium", P("hv_breaker_clamp"), P("power_cable_110kv"), "#c:circuits/hv"),
        (7, "syscore:machine_frame_ev", "#c:plates/titanium", P("isolator_loto_clamp"), P("power_cable_380kv"), "#c:circuits/ev"),
        (8, "syscore:machine_frame_ev", "#c:plates/tungsten", P("isolator_loto_clamp"), P("power_cable_380kv_ultra"), "#c:circuits/ev"),
    ]
    for lvl, frame, plate, clamp, cable, circ in sb_mats:
        shaped(f"switchboard_pt{lvl}",
               ["PCP", "KFK", "PBP"],
               {"P": plate, "C": circ, "K": clamp, "F": frame, "B": cable},
               P(f"switchboard_pt{lvl}"), 1)

    # ---- 9. Transformer Structure Blocks & Bushings (10 blocks) ----
    shaped("transformer_tank_casing",
           ["PEP", "ESE", "PEP"],
           {"P": "#c:plates/steel", "E": P("electrical_steel_plate"), "S": "#c:screws/steel"},
           P("transformer_tank_casing"), 4)
    shaped("transformer_core_block",
           ["LLL", "LBL", "LLL"],
           {"L": P("laminated_core_stack"), "B": P("copper_busbar")},
           P("transformer_core_block"), 2)
    shaped("transformer_radiator",
           ["PIP", "RIR", "PIP"],
           {"P": "#c:plates/steel", "I": "minecraft:iron_bars", "R": "syscore:rubber_hose"},
           P("transformer_radiator"), 2)
    shaped("transformer_conservator",
           [" P ", "GTG", " P "],
           {"P": P("transformer_tank_casing"), "G": "#c:glass_blocks", "T": "syscore:rubber_hose"},
           P("transformer_conservator"), 1)
    bushings = [
        ("transformer_bushing_230v", "syscore:rubber_ring", "syscore:power_cable_230v", "#c:rods/copper"),
        ("transformer_bushing_600v", "syscore:rubber_sheet", P("power_cable_600v"), "#c:rods/copper"),
        ("transformer_bushing_1kv", "syscore:silicone_ring", P("power_cable_1kv"), "#c:rods/steel"),
        ("transformer_bushing_20kv", P("hv_porcelain_disc"), P("power_cable_20kv"), "#c:rods/aluminum"),
        ("transformer_bushing_110kv", P("hv_porcelain_disc"), P("power_cable_110kv"), "#c:rods/titanium"),
        ("transformer_bushing_380kv", P("hv_porcelain_disc"), P("power_cable_380kv"), "#c:rods/tungsten"),
    ]
    for bid, ins, cab, rod in bushings:
        shaped(bid,
               [" R ", "ICI", " B "],
               {"R": rod, "I": ins, "C": cab, "B": P("copper_busbar")},
               P(bid), 2)

    # ---- 10. Transformer Controllers PT1..PT8 (8 blocks) ----
    tr_specs = [
        (1, P("switchboard_pt1"), P("transformer_bushing_230v"), P("wound_transformer_coil"), "#c:circuits/primitive"),
        (2, P("switchboard_pt2"), P("transformer_bushing_600v"), P("wound_transformer_coil"), "#c:circuits/lv"),
        (3, P("switchboard_pt3"), P("transformer_bushing_1kv"), P("wound_transformer_coil"), "#c:circuits/lv"),
        (4, P("switchboard_pt4"), P("transformer_bushing_20kv"), P("transformer_core_block"), "#c:circuits/mv"),
        (5, P("switchboard_pt5"), P("transformer_bushing_20kv"), P("transformer_core_block"), "#c:circuits/mv"),
        (6, P("switchboard_pt6"), P("transformer_bushing_110kv"), P("transformer_core_block"), "#c:circuits/hv"),
        (7, P("switchboard_pt7"), P("transformer_bushing_380kv"), P("nbti_superconductor_coil"), "#c:circuits/ev"),
        (8, P("switchboard_pt8"), P("transformer_bushing_380kv"), P("nbti_superconductor_coil"), "#c:circuits/ev"),
    ]
    for lvl, sb, bush, coil, circ in tr_specs:
        shaped(f"transformer_controller_pt{lvl}",
               ["BCT", "KSK", "WFW"],
               {"B": bush, "C": circ, "T": P("trip_relay_unit"), "K": P("transformer_tank_casing"),
                "S": sb, "W": coil, "F": "syscore:control_panel_lv"},
               P(f"transformer_controller_pt{lvl}"), 1)

    # ---- 11. FE Converter Structure Blocks & Controllers PT1..PT8 (12 blocks) ----
    shaped("converter_casing",
           ["PAP", "ASA", "PAP"],
           {"P": "#c:plates/aluminum", "A": P("electrical_steel_plate"), "S": "#c:screws/steel"},
           P("converter_casing"), 4)
    shaped("converter_power_module",
           ["QCT", "EBE", " C "],
           {"Q": "syscore:quartz_oscillator", "C": "#c:circuits/lv", "T": "syscore:capacitor",
            "E": P("copper_busbar"), "B": "syscore:copper_clad_board"},
           P("converter_power_module"), 2)
    shaped("converter_heatsink",
           ["APA", "APA", "APA"],
           {"A": "#c:plates/aluminum", "P": "#c:rods/aluminum"},
           P("converter_heatsink"), 2)
    shaped("fe_converter_port",
           ["PBP", "RCR", "PBP"],
           {"P": P("converter_casing"), "B": P("copper_busbar"),
            "R": "syscore:red_alloy_bus", "C": "syscore:cable_harness_lv"},
           P("fe_converter_port"), 1)
    for lvl in range(1, 9):
        circ = ("#c:circuits/primitive" if lvl == 1
                else "#c:circuits/lv" if lvl <= 3
                else "#c:circuits/mv" if lvl <= 5
                else "#c:circuits/hv" if lvl == 6
                else "#c:circuits/ev")
        core = P("nbti_superconductor_coil") if lvl >= 7 else P("converter_power_module")
        shaped(f"fe_converter_controller_pt{lvl}",
               ["MCH", "KSK", "PFP"],
               {"M": core, "C": circ, "H": P("converter_heatsink"), "K": P("converter_casing"),
                "S": P(f"switchboard_pt{lvl}"), "P": P("fe_converter_port"), "F": "syscore:control_panel_lv"},
               P(f"fe_converter_controller_pt{lvl}"), 1)

    # ---- 12. Generators, Turbines & Condenser (9 blocks) ----
    shaped("turbine_casing",
           ["PSP", "EFE", "PSP"],
           {"P": "#c:plates/steel", "S": "#c:screws/steel",
            "E": P("electrical_steel_plate"), "F": "syscore:machine_frame_mv"},
           P("turbine_casing"), 4)
    shaped("turbine_rotor_housing",
           ["CGC", "SRS", "CGC"],
           {"C": P("turbine_casing"), "G": "syscore:precision_gearbox",
            "S": P("stator_segment"), "R": P("rotor_assembly")},
           P("turbine_rotor_housing"), 2)
    shaped("diesel_generator_pt1",
           ["PSP", "MRM", "EFE"],
           {"P": "syscore:piston_lv", "S": P("stator_segment"), "M": "syscore:motor_lv",
            "R": P("rotor_assembly"), "E": P("exciter_unit"), "F": "syscore:machine_frame_lv"},
           P("diesel_generator_pt1"), 1)
    shaped("diesel_generator_pt2",
           ["PGP", "SDE", "BFB"],
           {"P": "syscore:pump_lv", "G": "syscore:precision_gearbox", "S": P("sync_governor_module"),
            "D": P("diesel_generator_pt1"), "E": P("exciter_unit"), "B": P("copper_busbar"),
            "F": "syscore:machine_frame_mv"},
           P("diesel_generator_pt2"), 1)
    shaped("synchronous_condenser_pt4",
           ["SGS", "RFR", "ECE"],
           {"S": P("stator_segment"), "G": P("sync_governor_module"), "R": P("rotor_assembly"),
            "F": "syscore:heavy_chassis_t1b", "E": P("exciter_unit"), "C": P("switchboard_pt4")},
           P("synchronous_condenser_pt4"), 1)
    for lvl in (3, 4, 5, 6):
        circ = "#c:circuits/lv" if lvl == 3 else ("#c:circuits/mv" if lvl <= 5 else "#c:circuits/hv")
        shaped(f"sync_turbine_controller_pt{lvl}",
               ["GCG", "TSK", "EWE"],
               {"G": P("sync_governor_module"), "C": circ, "T": P("turbine_rotor_housing"),
                "S": P(f"switchboard_pt{lvl}"), "K": P("turbine_casing"),
                "E": P("exciter_unit"), "W": P("wound_transformer_coil")},
               P(f"sync_turbine_controller_pt{lvl}"), 1)

    # ---- 13. Energy Storage Blocks & Controllers (12 blocks) ----
    shaped("bess_casing",
           ["PSP", "ERE", "PSP"],
           {"P": "#c:plates/steel", "S": "#c:screws/steel",
            "E": "#c:plates/aluminum", "R": "syscore:rubber_sheet"},
           P("bess_casing"), 4)
    shaped("bess_rack_block",
           ["CBC", "RMR", "CBC"],
           {"C": P("bess_casing"), "B": P("copper_busbar"),
            "R": P("battery_rack_unit"), "M": P("bms_controller_board")},
           P("bess_rack_block"), 2)
    shaped("smes_cryo_casing",
           ["PTP", "SHS", "PTP"],
           {"P": "#c:plates/titanium", "T": "syscore:ptfe_sheet",
            "S": P("bess_casing"), "H": "syscore:liquid_helium_bucket"},
           P("smes_cryo_casing"), 4)
    shaped("online_ups_230v",
           ["PMP", "BSB", "FCF"],
           {"P": "#c:plates/steel", "M": P("bms_controller_board"), "B": P("battery_module"),
            "S": "syscore:psu_lv", "F": P("it_ups_feed_clamp"), "C": "#c:circuits/lv"},
           P("online_ups_230v"), 1)
    shaped("exotic_ups_48v",
           ["PMP", "BSB", "FCF"],
           {"P": "#c:plates/aluminum", "M": P("bms_controller_board"), "B": P("battery_cell"),
            "S": "syscore:dielectric_compound", "F": P("exotic_48v_converter_clamp"), "C": "#c:circuits/primitive"},
           P("exotic_ups_48v"), 1)
    shaped("cabinet_battery_pt2",
           ["PBP", "RSR", "PAP"],
           {"P": "#c:plates/steel", "B": P("bms_controller_board"), "R": P("battery_module"),
            "S": P("switchboard_pt2"), "A": P("battery_acid_bucket")},
           P("cabinet_battery_pt2"), 1)
    shaped("cabinet_battery_pt3",
           ["PBP", "RSR", "PLP"],
           {"P": "#c:plates/aluminum", "B": P("bms_controller_board"), "R": P("battery_rack_unit"),
            "S": P("switchboard_pt3"), "L": P("lithium_electrolyte_bucket")},
           P("cabinet_battery_pt3"), 1)
    for lvl in (4, 5, 6):
        circ = "#c:circuits/mv" if lvl <= 5 else "#c:circuits/hv"
        shaped(f"bess_controller_pt{lvl}",
               ["MCM", "RSR", "BKB"],
               {"M": P("bms_controller_board"), "C": circ, "R": P("bess_rack_block"),
                "S": P(f"switchboard_pt{lvl}"), "B": P("copper_busbar"), "K": P("bess_casing")},
               P(f"bess_controller_pt{lvl}"), 1)
    for lvl in (7, 8):
        shaped(f"smes_controller_pt{lvl}",
               ["NCN", "KSK", "BMB"],
               {"N": P("nbti_superconductor_coil"), "C": "#c:circuits/ev", "K": P("smes_cryo_casing"),
                "S": P(f"switchboard_pt{lvl}"), "B": P("copper_busbar"), "M": P("bms_controller_board")},
               P(f"smes_controller_pt{lvl}"), 1)

    # ---- 14. Solar Panels T1..T4 & Wind Turbines (10 blocks) ----
    shaped("solar_panel_t1",
           ["GGG", "MMM", "PJP"],
           {"G": "#c:glass_panes", "M": P("solar_cell_matrix_t1"),
            "P": "#c:plates/iron", "J": P("junction_box_lv")},
           P("solar_panel_t1"), 1)
    shaped("solar_panel_t2",
           ["TTT", "MMM", "PJP"],
           {"T": P("tempered_solar_glass"), "M": P("solar_cell_matrix_t2"),
            "P": "#c:plates/aluminum", "J": P("junction_box_lv")},
           P("solar_panel_t2"), 1)
    shaped("solar_panel_t3",
           ["TTT", "MMM", "IJI"],
           {"T": P("tempered_solar_glass"), "M": P("solar_cell_matrix_t3"),
            "I": P("mppt_micro_inverter"), "J": P("junction_box_mv")},
           P("solar_panel_t3"), 1)
    shaped("solar_panel_t4",
           ["AAA", "MMM", "IJI"],
           {"A": P("anti_reflective_optics"), "M": P("solar_cell_matrix_t4"),
            "I": P("mppt_micro_inverter"), "J": P("switchboard_pt4")},
           P("solar_panel_t4"), 1)
    shaped("small_wind_turbine",
           [" P ", "PRP", "GBG"],
           {"P": "#c:plates/aluminum", "R": P("rotor_assembly"),
            "G": "syscore:basic_gearbox", "B": "syscore:machine_frame_lv"},
           P("small_wind_turbine"), 1)
    shaped("wind_turbine_tower",
           ["P P", "PSP", "P P"],
           {"P": "#c:plates/steel", "S": "#c:rods/steel"},
           P("wind_turbine_tower"), 4)
    shaped("wind_turbine_nacelle",
           ["TGT", "SRS", "PMP"],
           {"T": P("wind_turbine_tower"), "G": "syscore:heavy_gearbox_mv",
            "S": P("stator_segment"), "R": P("rotor_assembly"),
            "P": "#c:plates/aluminum", "M": "syscore:motor_mv"},
           P("wind_turbine_nacelle"), 1)
    for lvl in (3, 4, 5):
        circ = "#c:circuits/lv" if lvl == 3 else "#c:circuits/mv"
        shaped(f"large_wind_turbine_controller_pt{lvl}",
               ["GCG", "NSN", "TWT"],
               {"G": P("sync_governor_module"), "C": circ, "N": P("wind_turbine_nacelle"),
                "S": P(f"switchboard_pt{lvl}"), "T": P("wind_turbine_tower"), "W": P("trip_relay_unit")},
               P(f"large_wind_turbine_controller_pt{lvl}"), 1)

    # Assert 100% coverage over every client item JSON.
    items_dir = os.path.join(ASSETS, "items")
    all_items = {os.path.splitext(fn)[0] for fn in os.listdir(items_dir) if fn.endswith(".json")}
    missing = sorted(all_items - emitted_results)
    if missing:
        raise RuntimeError(f"Phase 6 recipes missing for items: {missing}")
    print(f"Generated {len(emitted_results)} unique item recipes covering 100% of {len(all_items)} items.")


def generate_milestone4_compat_and_gametest(lang_en, lang_de):
    import gzip

    # Jade config & tooltip keys (ASCII / Industrial Slate, 0 emojis, 100% EN/DE parity)
    jade_pairs = {
        f"config.jade.plugin_{NS}.power_telemetry": ("Power Telemetry", "Netz-Telemetrie"),
        f"config.jade.plugin_{NS}.power_safety": ("Safety & Lockouts", "Sicherheit & Sperren"),
        f"config.jade.plugin_{NS}.client_tooltip": ("Power & Grid Tooltip", "Power & Grid Tooltip"),
        f"config.jade.plugin_{NS}.server_data": ("Power & Grid Telemetry Data", "Power & Grid Telemetriedaten"),
        "config.jade.plugin_syscore.client_tooltip": ("SysCore Core Tooltip", "SysCore Core Tooltip"),
        "config.jade.plugin_syscore.server_data": ("SysCore Core Telemetry Data", "SysCore Core Telemetriedaten"),
        f"jade.{NS}.status.formed": ("[FORMED]", "[FORMIERT]"),
        f"jade.{NS}.status.incomplete": ("[INCOMPLETE]", "[UNVOLLSTAENDIG]"),
        f"jade.{NS}.badge": ("[%s | %s]", "[%s | %s]"),
        f"jade.{NS}.bushing.badge": ("[%s] %s", "[%s] %s"),
        f"jade.{NS}.bushing.bound": ("BOUND", "GEKOPPELT"),
        f"jade.{NS}.bushing.unbound": ("UNBOUND", "UNBELEGT"),
        f"jade.{NS}.bushing.volts": ("V: %s", "U: %s"),
        f"jade.{NS}.estop.triggered": ("[E-STOP TRIGGERED]", "[NOT-AUS AUSGELOEST]"),
        f"jade.{NS}.estop.armed": ("[ARMED]", "[BEREIT]"),
        f"jade.{NS}.estop.coupled": ("Coupled bays: %s", "Gekoppelte Felder: %s"),
        f"jade.{NS}.power_line": ("P: %s / %s | %s Hz", "P: %s / %s | %s Hz"),
        f"jade.{NS}.n1_ok": ("[N-1]", "[N-1]"),
        f"jade.{NS}.n1_radial": ("[RADIAL]", "[RADIAL]"),
        f"jade.{NS}.switchboard.details": ("[%s] %s | Clamps %s/%s", "[%s] %s | Klemmen %s/%s"),
        f"jade.{NS}.switchboard.ufls": ("UFLS: %s", "UFLS: %s"),
        f"jade.{NS}.storage.soc": ("SoC: %s%% (%s / %s)", "SoC: %s%% (%s / %s)"),
        f"jade.{NS}.converter.fe": ("%s | %s / %s FE", "%s | %s / %s FE"),
        f"jade.{NS}.wind.rpm": ("Rotor: %s RPM", "Rotor: %s U/min"),
        f"jade.{NS}.fluid": ("Tank: %s / %s mB", "Tank: %s / %s mB"),
        f"jade.{NS}.temp": ("Temp: %s C", "Temp: %s C"),
        f"jade.{NS}.safety.hv_live": ("[HV LIVE]", "[HS AKTIV]"),
        f"jade.{NS}.safety.loto": ("[LOTO]", "[LOTO]"),
        f"jade.{NS}.safety.lockout": ("Lockout: %s", "Sperre: %s"),
    }
    for k, (en, de) in jade_pairs.items():
        lang_en[k] = en
        lang_de[k] = de

    # JEI / EMI category, media, and ingredient info keys
    jei_pairs = {
        f"jei.{NS}.category.multiblocks": ("Multiblock Blueprints", "Multiblock-Bauplaene"),
        f"jei.{NS}.category.media": ("Grid Fluids & Fuels", "Netzmedien & Treibstoffe"),
        f"jei.{NS}.bom_label": ("Required Structure Blocks:", "Benoetigte Strukturbloecke:"),
        f"jei.{NS}.medium.none": ("Medium: None", "Medium: Keines"),
        f"jei.{NS}.medium.dry_air": ("Cooling: Dry Air", "Kuehlung: Luft"),
        f"jei.{NS}.medium.transformer_oil": ("Cooling: Transformer Oil", "Kuehlung: Trafo-Oel"),
        f"jei.{NS}.medium.sf6_cryo": ("Cryo/Insul: SF6 Gas", "Kryo/Isol: SF6-Gas"),
        f"jei.{NS}.medium.battery_acid": ("Electrolyte: Battery Acid", "Elektrolyt: Batteriesaeure"),
        f"jei.{NS}.medium.lithium_electrolyte": ("Electrolyte: Lithium", "Elektrolyt: Lithium"),
        f"jei.{NS}.medium.fuel": ("Drive: Liquid Fuel", "Antrieb: Fluessigbrennstoff"),
        f"jei.{NS}.medium.wind": ("Drive: Wind / Sky Access", "Antrieb: Wind / Himmel"),
        f"jei.{NS}.media.title.fuel": ("Generator Fuel", "Generator-Treibstoff"),
        f"jei.{NS}.media.min": ("Min: %s mB", "Min: %s mB"),
        f"jei.{NS}.media.trip": ("Trip: %s", "Ausl.: %s"),
        f"jei.{NS}.media.group.transformer": ("Oil Transformers", "Oel-Transformatoren"),
        f"jei.{NS}.media.group.hv_cryo": ("SF6 / Cryo HV", "SF6 / Kryo HS"),
        f"jei.{NS}.media.group.cabinet_bat": ("Cabinet Battery", "Schrankbatterie"),
        f"jei.{NS}.media.group.bess": ("Li-Ion / BESS", "Li-Ion / BESS"),
        f"jei.{NS}.media.group.generators": ("Generators & Turbines", "Generatoren & Turbinen"),
        f"jei.{NS}.media.role.cooling": ("Cooling", "Kuehlung"),
        f"jei.{NS}.media.role.cryo": ("Cryo / Arc", "Kryo / Lichtb."),
        f"jei.{NS}.media.role.electrolyte": ("Electrolyte", "Elektrolyt"),
        f"jei.{NS}.media.role.fuel": ("Fuel", "Brennstoff"),
        f"jei.{NS}.info.cable": (
            "Power Cable [%s | %s]. Rating: %s, Loss/block: %s, Heavy double-stripe: %s. Route inside syscore:cable_tray.",
            "Stromkabel [%s | %s]. Nennleistung: %s, Verlust/Block: %s, Schwer-Doppelstreifen: %s. Verlegung in syscore:cable_tray.",
        ),
        f"jei.{NS}.info.clamp.feed_through_clamp": (
            "LV terminal clamp (PT1-PT3). Passes power through switchboard bays without switching protection.",
            "NS-Durchgangsklemme (PT1-PT3). Fuehrt Leistung ohne eigenen Leistungsschalter durch das Feld.",
        ),
        f"jei.{NS}.info.clamp.breaker_clamp": (
            "LV breaker clamp (PT1-PT3). Enables remote/manual switching, watt-trip overload protection, and UFLS shedding.",
            "NS-Leistungsschalterklemme (PT1-PT3). Aktiviert Schalten, Ueberlastschutz und UFLS-Lastabwurf.",
        ),
        f"jei.{NS}.info.clamp.metering_clamp": (
            "LV metering clamp (PT1-PT3). Enables precision voltage, current, and power telemetry in the HMI and SCADA.",
            "NS-Messklemme (PT1-PT3). Liefert praezise Spannungs-, Strom- und Leistungsmessung fuer HMI und SCADA.",
        ),
        f"jei.{NS}.info.clamp.it_ups_feed_clamp": (
            "230V IT/UPS feed clamp (PT1 AC_230V only). Prioritized backup feed for Online-UPS and IT server racks.",
            "230V-IT/USV-Speiseklemme (nur PT1 AC_230V). Priorisierte Notstrom-Einspeisung fuer Online-USV und IT-Racks.",
        ),
        f"jei.{NS}.info.clamp.exotic_48v_converter_clamp": (
            "230V-to-48V converter clamp (PT1 AC_230V only). Couples an adjacent exotic_ups_48v onto the 230V bus for charging and backup.",
            "230V-zu-48V-Wandlerklemme (nur PT1 AC_230V). Koppelt eine angrenzende exotic_ups_48v zum Laden und Stuetzen auf den 230V-Bus.",
        ),
        f"jei.{NS}.info.clamp.hv_feed_through_clamp": (
            "HV feed-through clamp (PT4-PT8, >= 20 kV). High-voltage bus pass-through inside full-block HV cabinets.",
            "HS-Durchgangsklemme (PT4-PT8, >= 20 kV). Hochspannungs-Durchfuehrung in Vollblock-HS-Schaltfeldern.",
        ),
        f"jei.{NS}.info.clamp.hv_breaker_clamp": (
            "HV breaker clamp (PT4-PT8, >= 20 kV). Enables HV switching, arc-flash protection, and UFLS priority stages P1-P4.",
            "HS-Leistungsschalterklemme (PT4-PT8, >= 20 kV). Aktiviert HS-Schalten, Lichtbogenschutz und UFLS P1-P4.",
        ),
        f"jei.{NS}.info.clamp.isolator_loto_clamp": (
            "HV isolator & LOTO clamp (PT4-PT8, >= 20 kV). Required for secure physical LOTO isolation and safe HV maintenance.",
            "HS-Trenner-/LOTO-Klemme (PT4-PT8, >= 20 kV). Ermoeglicht sicheres Freischalten und LOTO-Wartung.",
        ),
        f"jei.{NS}.info.e_stop_pillar": (
            "Emergency Stop Pillar. Couple switchboard bays to this pillar; pressing triggers an instant E_STOP trip across the entire zone.",
            "Not-Aus-Saeule. Schaltfelder auf diese Saeule koppeln; Betaetigen loest sofort E_STOP in der gesamten Zone aus.",
        ),
    }
    for k, (en, de) in jei_pairs.items():
        lang_en[k] = en
        lang_de[k] = de

    # Deterministic 16x16x16 empty air structure template for MC 26.1.2 (DataVersion 4790) GameTests.
    empty_nbt_raw = bytes.fromhex(
        "0a000009000473697a650300000003000000100000001000000010"
        "090008656e7469746965730000000000"
        "090006626c6f636b730a00000001090003706f73030000000300000000000000000000000003000573746174650000000000"
        "09000770616c657474650a000000010800044e616d65000d6d696e6563726166743a61697200"
        "03000b4461746156657273696f6e000012b600"
    )
    struct_path = os.path.join(DATA, NS, "structure", "empty_16x16x16.nbt")
    os.makedirs(os.path.dirname(struct_path), exist_ok=True)
    with open(struct_path, "wb") as f:
        f.write(gzip.compress(empty_nbt_raw, mtime=0))


def generate_phase6(lang_en, lang_de):
    # Opaque 16x16 white texture for BER kinetic geometry (vertex tinting, zero #000000).
    white = Image.new("RGBA", (16, 16), (255, 255, 255, 255))
    _save_opaque_block_png("kinetic_white", white)

    # sounds.json mapped strictly to verified vanilla MC 26.1.2 SoundEvents (no missing .ogg files).
    sounds_json = {}
    for sid, (vanilla_event, sub_en, sub_de) in PHASE6_SOUNDS.items():
        sounds_json[sid] = {
            "subtitle": f"subtitles.{NS}.{sid}",
            "sounds": [
                {"name": vanilla_event, "type": "event"}
            ],
        }
        lang_en[f"subtitles.{NS}.{sid}"] = sub_en
        lang_de[f"subtitles.{NS}.{sid}"] = sub_de
    write_json(os.path.join(ASSETS, "sounds.json"), dict(sorted(sounds_json.items())))

    generate_phase6_recipes()
    generate_milestone4_compat_and_gametest(lang_en, lang_de)


if __name__ == "__main__":
    main()


