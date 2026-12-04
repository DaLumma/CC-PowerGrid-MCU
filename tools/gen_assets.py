"""Generates textures, models and data files for ccpowergridmcu."""
import json, os, random, sys
from PIL import Image

ROOT = sys.argv[1]
A = os.path.join(ROOT, "src/main/resources/assets/ccpowergridmcu")
D = os.path.join(ROOT, "src/main/resources/data")
random.seed(42)

def save_json(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w") as f:
        json.dump(obj, f, indent=2)
        f.write("\n")

def img(path, w, h, fn):
    im = Image.new("RGBA", (w, h))
    for y in range(h):
        for x in range(w):
            im.putpixel((x, y), fn(x, y))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    im.save(path)

def noise(base, amt):
    d = random.randint(-amt, amt)
    return tuple(max(0, min(255, c + d)) for c in base) + (255,)

PACKAGES = [8, 16]
CHIPS = [("t8", 8, (220, 220, 220)), ("t8w", 8, (90, 220, 120)), ("s16", 16, (90, 170, 255)), ("s16e", 16, (200, 110, 255))]

# ---------- block (component) textures ----------
tb = os.path.join(A, "textures/block/component")
img(f"{tb}/socket.png", 16, 16, lambda x, y: noise((52, 52, 58), 4) if 0 < x < 15 and 0 < y < 15 else (35, 35, 40, 255))
img(f"{tb}/socket_hole.png", 16, 16, lambda x, y: (200, 170, 70, 255) if 5 <= x <= 10 and 5 <= y <= 10 else noise((40, 40, 45), 3))
img(f"{tb}/chip.png", 16, 16, lambda x, y: noise((26, 26, 30), 3))
img(f"{tb}/chip_burnt.png", 16, 16, lambda x, y: noise((48, 34, 26), 12) if random.random() < 0.6 else noise((15, 12, 10), 4))
img(f"{tb}/pin.png", 16, 16, lambda x, y: noise((190, 195, 200), 10))
img(f"{tb}/marking.png", 16, 16, lambda x, y: (150, 150, 155, 255))
img(f"{tb}/led_green.png", 16, 16, lambda x, y: (90, 255, 110, 255))

def cube(frm, to, tex, faces=("north", "east", "south", "west", "up", "down")):
    return {"from": frm, "to": to,
            "faces": {f: {"uv": [0, 0, 16, 16], "texture": tex} for f in faces}}

def component_models():
    for pins in PACKAGES:
        half = pins // 2
        base = f"ccpowergridmcu:block/component/"
        tex = {"socket": base + "socket", "hole": base + "socket_hole", "chip": base + "chip",
               "burnt": base + "chip_burnt", "pin": base + "pin", "mark": base + "marking",
               "led": base + "led_green", "particle": base + "socket"}
        socket = [cube([0.1, 0, 0.1], [3.9, 0.8, half - 0.1], "#socket")]
        # contact holes, one per pin
        for i in range(half):
            for x0 in (0.25, 3.25):
                socket.append(cube([x0, 0.8, i + 0.25], [x0 + 0.5, 0.82, i + 0.75], "#hole", ("up",)))
        name = f"dip{pins}_socket"
        mdir = os.path.join(A, "models/component")
        save_json(f"{mdir}/{name}.json", {"textures": tex, "elements": socket})

        def chip(body_tex, extra=()):
            els = list(socket)
            els.append(cube([0.85, 1.2, 0.15], [3.15, 2.2, half - 0.15], body_tex))
            for i in range(half):
                # legs: horizontal part out of the body, then down into the socket
                els.append(cube([0.45, 1.5, i + 0.35], [0.85, 1.7, i + 0.65], "#pin"))
                els.append(cube([0.45, 0.8, i + 0.35], [0.65, 1.7, i + 0.65], "#pin"))
                els.append(cube([3.15, 1.5, i + 0.35], [3.55, 1.7, i + 0.65], "#pin"))
                els.append(cube([3.35, 0.8, i + 0.35], [3.55, 1.7, i + 0.65], "#pin"))
            # pin 1 marker dot
            els.append(cube([1.1, 2.2, 0.4], [1.5, 2.25, 0.8], "#mark", ("up",)))
            els.extend(extra)
            return els

        save_json(f"{mdir}/{name}_chip.json", {"textures": tex, "elements": chip("#chip")})
        save_json(f"{mdir}/{name}_running.json", {"textures": tex, "elements": chip("#chip", [
            {**cube([2.4, 2.2, 0.4], [2.8, 2.27, 0.8], "#led", ("up",)), "shade": False}])})
        save_json(f"{mdir}/{name}_burnt.json", {"textures": tex, "elements": chip("#burnt")})

component_models()

# ---------- item textures ----------
ti = os.path.join(A, "textures/item")

def chip_item(pins, accent):
    half = pins // 2
    length = {4: 6, 8: 10, 14: 14}[half]
    top = (16 - length) // 2
    def px(x, y):
        if top <= y < top + length:
            if 4 <= x <= 11:
                if (x, y) == (5, top + 1):
                    return (160, 160, 165, 255)
                if x in (7, 8) and y == top:
                    return (12, 12, 14, 255)  # notch
                if 6 <= x <= 9 and top + 3 <= y < top + length - 3 and (y - top) % 2 == 1:
                    return accent + (255,)
                return noise((28, 28, 32), 3)
            leg_rows = [top + int((i + 0.5) * length / half) for i in range(half)]
            if (x in (2, 3) or x in (12, 13)) and y in leg_rows:
                return (200, 204, 210, 255) if x in (3, 12) else (150, 154, 160, 255)
        return (0, 0, 0, 0)
    return px

def socket_item(pins):
    half = pins // 2
    length = {4: 6, 8: 10, 14: 14}[half]
    top = (16 - length) // 2
    def px(x, y):
        if top <= y < top + length and 3 <= x <= 12:
            if 6 <= x <= 9 and top + 1 <= y < top + length - 1:
                return (0, 0, 0, 0)  # open centre
            rows = [top + int((i + 0.5) * length / half) for i in range(half)]
            if x in (4, 11) and y in rows:
                return (210, 180, 80, 255)
            return noise((60, 60, 66), 4)
        return (0, 0, 0, 0)
    return px

for tid, pins, accent in CHIPS:
    img(f"{ti}/mcu_{tid}.png", 16, 16, chip_item(pins, accent))
for pins in PACKAGES:
    img(f"{ti}/dip{pins}_socket.png", 16, 16, socket_item(pins))
for name in [f"mcu_{c[0]}" for c in CHIPS] + [f"dip{p}_socket" for p in PACKAGES]:
    if True:
        save_json(os.path.join(A, f"models/item/{name}.json"),
                  {"parent": "minecraft:item/generated", "textures": {"layer0": f"ccpowergridmcu:item/{name}"}})

# ---------- data ----------
values = []
for pins in PACKAGES:
    name = f"dip{pins}_socket"
    save_json(os.path.join(D, f"ccpowergridmcu/powergrid/component_items/{name}.json"), {"item": f"ccpowergridmcu:{name}"})
    values.append(f"ccpowergridmcu:{name}")
save_json(os.path.join(D, "powergrid/tags/item/circuit_component.json"), {"replace": False, "values": values})
