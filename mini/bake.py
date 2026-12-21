#!/usr/bin/env python3
"""Trae la escena horneada de pixel-desk-android a mini/ (sprites y scene.h).

Los sprites los genera allí tools/export a partir de la escena 3D de web/.
Solo hace falta repetirlo si cambia la escena:

    mini/bake.py ../../pixel-desk-android
"""
import json
import shutil
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
src = Path(sys.argv[1]) / "app/src/main/assets"
LIGHTS, SHEETS = ("day", "dusk", "night"), ("room", "wall", "desk", "deck", "cat")
spec = {t: json.loads((src / t / "scene.json").read_text()) for t in ("dark", "light")}
a, b = ({k: v for k, v in spec[t].items() if k != "colors"} for t in ("dark", "light"))
assert a == b, "los dos temas deben compartir cuadros y posiciones"

shutil.rmtree(HERE / "sprites", ignore_errors=True)
res = []
for t in spec:
    for l in LIGHTS:
        (HERE / "sprites" / t / l).mkdir(parents=True)
        for s in SHEETS:
            f = f"sprites/{t}/{l}/{s}.png"
            shutil.copy(src / t / l / f"{s}.png", HERE / f)
            res.append(f)

out = ["/* Generado por bake.py: no editar. */", "#include <stdint.h>"]
for name in ("wall", "desk", "sky", "page", "crt"):
    out.append(f"enum {{ {name.upper()}_X = {a[name]['x']}, {name.upper()}_Y = {a[name]['y']} }};")
out.append(f"enum {{ ROOM_Y = {a['room']['y']} }};")
out.append("static const short Z_AT[2][2] = {%s};" % ", ".join("{%d, %d}" % (z["x"], z["y"]) for z in a["z"]))
for name, key in (("CAT_FRAMES", "frames"), ("DECK_FRAMES", "deckFrames")):
    rows = ",\n  ".join("{%s}" % ", ".join(map(str, f)) for f in a[key])
    out.append(f"/* x, y, ancho y alto en el atlas; posición en la escena. */\nstatic const short {name}[][6] = {{\n  {rows}\n}};")
out.append("typedef struct { const uint8_t *f; int n; } Anim;")
for k, v in a["anim"].items():
    out.append(f"static const uint8_t anim_{k}[] = {{{', '.join(map(str, v))}}};")
cols = list(spec["dark"]["colors"])
out.append("enum { %s };" % ", ".join("C_" + c.upper() for c in cols))
out.append("static const uint32_t COLORS[2][%d] = {" % len(cols))
for t in ("dark", "light"):
    out.append("  {%s}," % ", ".join("0xff" + spec[t]["colors"][c][1:] for c in cols))
out.append("};")
(HERE / "scene.h").write_text("\n".join(out) + "\n")
(HERE / "mini.gresource.xml").write_text(
    '<?xml version="1.0" encoding="UTF-8"?>\n<gresources>\n  <gresource prefix="/pixeldesk">\n'
    + "".join(f"    <file>{f}</file>\n" for f in res)
    + '    <file alias="VT323.ttf">../web/assets/fonts/VT323-Regular.ttf</file>\n  </gresource>\n</gresources>\n')
print(len(res), "sprites")
