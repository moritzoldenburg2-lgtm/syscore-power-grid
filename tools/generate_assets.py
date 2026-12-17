#!/usr/bin/env python3
"""
Asset generator for SysCore: Power & Grid (Phase 1).

Produces, from the catalogue below (mirrors PowerGridContent.java; a unit test keeps both in sync):
  - 16x16 item textures (Industrial Slate / JAPPA: 5-step ramps, top-left light, cool shadows, no #000000,
    strict alpha 0/255, 1px outline #27303E)
  - item models, client items, block states/models for liquid blocks
  - en_us.json and de_de.json (full parity)
  - c:* item and fluid tags

Run:  python3 tools/generate_assets.py
"""
import json
import os
from PIL import Image

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources")
NS = "syscore_power"
ASSETS = os.path.join(ROOT, "assets", NS)
DATA = os.path.join(ROOT, "data")
OUTLINE = (0x27, 0x30, 0x3E, 255)


def rgb(h):
    return ((h >> 16) & 255, (h >> 8) & 255, h & 255)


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


# ---------------------------------------------------------------- templates
def t_ingot(c, col, acc):
    px = []
    for y in range(5, 12):
        s = (11 - y) // 2
        px += [(x, y) for x in range(2 + s, 11 + s)]
    c.add(px, col)


def t_dust(c, col, acc):
    px = []
    rows = {6: (7, 8), 7: (6, 9), 8: (5, 10), 9: (4, 11), 10: (3, 12), 11: (3, 12), 12: (3, 12)}
    for y, (a, b) in rows.items():
        px += [(x, y) for x in range(a, b + 1)]
    c.add(px, col)
    c.px(5, 11, col, 3)
    c.px(9, 9, col, 4)


def t_plate(c, col, acc):
    c.rect(2, 5, 13, 11, col)
    for p in ((4, 7), (11, 7), (4, 9), (11, 9)):
        c.px(p[0], p[1], col, 1)


def t_foil(c, col, acc):
    c.rect(3, 4, 12, 7, col)
    c.rect(4, 8, 13, 11, col)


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
    c.add([(x, y) for y in range(5, 13) for x in range(4 + (y - 5) // 4 * 0, 12)], STEEL)
    c.add([(x, y) for y in range(6, 9) for x in range(5, 11)], col)
    c.rect(4, 3, 11, 4, TUNGSTEN)


def t_cable(c, col, acc):
    c.add(disc(7.5, 7.5, 6.0, 2.2), col)
    c.rect(11, 11, 14, 14, col)
    for p in ((7, 2), (7, 12), (2, 7), (12, 7)):
        c.px(p[0], p[1], acc, 3)


def t_cable_heavy(c, col, acc):
    t_cable(c, col, acc)
    c.px(4, 4, 0xF0F5FA, 2)
    c.px(5, 3, 0xF0F5FA, 2)
    c.px(11, 4, 0xF0F5FA, 2)
    c.px(12, 5, 0xF0F5FA, 2)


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


def write(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)


def write_json(path, obj):
    write(path, json.dumps(obj, indent=2, ensure_ascii=False, sort_keys=False) + "\n")


def save_png(name, canvas):
    path = os.path.join(ASSETS, "textures", "item", name + ".png")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    canvas.render().save(path)


def item_files(item_id):
    write_json(os.path.join(ASSETS, "items", item_id + ".json"),
               {"model": {"type": "minecraft:model", "model": f"{NS}:item/{item_id}"}})
    write_json(os.path.join(ASSETS, "models", "item", item_id + ".json"),
               {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/{item_id}"}})


def main():
    lang_en = {f"itemGroup.{NS}.power_grid": "SysCore: Power & Grid"}
    lang_de = {f"itemGroup.{NS}.power_grid": "SysCore: Power & Grid"}

    for item_id, (en, de, tpl, col, acc) in ITEMS.items():
        c = Canvas()
        tpl(c, col, acc)
        save_png(item_id, c)
        item_files(item_id)
        lang_en[f"item.{NS}.{item_id}"] = en
        lang_de[f"item.{NS}.{item_id}"] = de

    for cid, (en, de, col, heavy) in CABLES.items():
        c = Canvas()
        (t_cable_heavy if heavy else t_cable)(c, col, STEEL)
        save_png(cid, c)
        item_files(cid)
        lang_en[f"item.{NS}.{cid}"] = en
        lang_de[f"item.{NS}.{cid}"] = de

    for fid, (en, de, col) in FLUIDS.items():
        c = Canvas()
        t_bucket(c, col, STEEL)
        save_png(fid + "_bucket", c)
        item_files(fid + "_bucket")
        lang_en[f"item.{NS}.{fid}_bucket"] = en + " Bucket"
        lang_de[f"item.{NS}.{fid}_bucket"] = de + "-Eimer"
        lang_en[f"fluid.{NS}.{fid}"] = en
        lang_de[f"fluid.{NS}.{fid}"] = de
        lang_en[f"block.{NS}.{fid}_block"] = en
        lang_de[f"block.{NS}.{fid}_block"] = de
        write_json(os.path.join(ASSETS, "models", "block", fid + "_block.json"),
                   {"textures": {"particle": "minecraft:block/water_still"}})
        write_json(os.path.join(ASSETS, "blockstates", fid + "_block.json"),
                   {"variants": {"": {"model": f"{NS}:block/{fid}_block"}}})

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

    print(f"items={len(ITEMS)} cables={len(CABLES)} fluids={len(FLUIDS)} lockouts={len(LOCKOUTS)}")


if __name__ == "__main__":
    main()
