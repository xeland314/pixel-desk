#!/usr/bin/env python3
"""Genera scene.h y mini.gresource.xml a partir de la escena horneada de android/.

Los sprites salen de la escena 3D de web/ con android/tools/export/export.mjs;
aquí se usan los mismos archivos, sin copiarlos. Hay que repetirlo si cambian:

    node android/tools/export/export.mjs && mini/bake.py
"""
import json
from pathlib import Path

HERE = Path(__file__).resolve().parent
src = HERE.parent / "android/app/src/main/assets"
LIGHTS, SHEETS = ("day", "dusk", "night"), ("room", "wall", "desk", "deck", "cat")
spec = {t: json.loads((src / t / "scene.json").read_text()) for t in ("dark", "light")}
a, b = ({k: v for k, v in spec[t].items() if k != "colors"} for t in ("dark", "light"))
assert a == b, "los dos temas deben compartir cuadros y posiciones"

# Los gatos de serie y dónde está cada cuadro en el atlas (look.c).
cats = json.loads((src / "cats.json").read_text())
c = ["/* Generado por bake.py: no editar. */", "#include <stdint.h>", "static const struct { const char *name, *json; } CATS[] = {"]
for cat in cats:
    text = json.dumps({"v": 2, **cat}, ensure_ascii=False)
    c.append("  {%s, %s}," % (json.dumps(cat["name"], ensure_ascii=False), json.dumps(text, ensure_ascii=False)))
c += ["};", "static const short CAT_AT[][4] = {%s};" % ", ".join("{%d, %d, %d, %d}" % tuple(f[:4]) for f in a["frames"])]
(HERE / "cats.h").write_text("\n".join(c) + "\n")

res = ["cat-roles.png"] + [f"{t}/{l}/{s}.png" for t in spec for l in LIGHTS for s in SHEETS]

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
    + "".join(f"    <file alias=\"sprites/{f}\">{f}</file>\n" for f in res)
    + '    <file alias="VT323.ttf">VT323-Regular.ttf</file>\n  </gresource>\n</gresources>\n')
print(len(res), "sprites")
