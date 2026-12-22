"""Draws the app icon and writes it into app/icons.py as base64.

Committed as data rather than as .png files on purpose: the NAS deployment story
is "copy the code folder, restart", and that stays true only if the app is one
kind of thing. A handful of binary assets that must also be copied, in the right
place, is exactly the sort of small extra step that goes wrong once and then is
hard to see.

The exceptions are files other programs read: `store/icon.png` and `icon.ico`
for DevStore, and `windows/PhotoManager.ico`, written beside the launcher.
Windows wants a real file for a shortcut's icon and for the tray, and it wants
each size drawn for that size: a 256px picture shrunk to 16px by Explorer is a
blue smudge. So every size an .ico is asked for is drawn here, at that size.

Run this only when the icon changes:  python tools/make_icon.py
"""

import base64
import io
import math
import os

from PIL import Image, ImageDraw

OUT = os.path.join(os.path.dirname(__file__), "..", "app", "icons.py")
ICO = os.path.join(os.path.dirname(__file__), "..", "windows", "PhotoManager.ico")

# What Windows asks an .ico for: 16 to 32 in the tray and in lists (more at
# higher display scaling), 48 for desktop icons, 256 for Explorer's large views.
ICO_SIZES = (16, 20, 24, 32, 40, 48, 64, 128, 256)

STORE = os.path.join(os.path.dirname(__file__), "..", "store", "icon.png")
ROOT_ICO = os.path.join(os.path.dirname(__file__), "..", "icon.ico")

# The mark is "Drawn from the index" (docs/design/icon/README.md). The colours
# and the shapes are the SVG's there and the Android launcher's, on the same
# 108-unit canvas; change one and change all three.
PAPER = (236, 235, 231)
NIGHT = (31, 33, 64)
GREEN = (13, 127, 98)
ORANGE = (217, 100, 10)
SHADOW = (199, 198, 194)      # the SVG's 18% black, already laid on the paper

# Corners as (x, y, radius), clockwise.
BACK = [(26, 41, 4), (61.2, 41, 0), (65, 35.5, 3), (82, 35.5, 4),
        (82, 78, 4), (26, 78, 4)]
FRONT = [(26, 52.5, 4), (42.9, 52.5, 3), (48, 58, 0), (82, 58, 4),
         (82, 81, 4), (26, 81, 4)]
RIDGE = [(39.5, 52.4), (46.9, 44.1), (51.9, 51.1), (56.5, 46), (62.5, 53.7),
         (62.5, 70), (39.5, 70)]

# Up to this size there are too few pixels for the picture: the mark is drawn
# larger, with a bigger sun and no hills or shadow.
SMALL = 24


def rounded(corners) -> list:
    """The corners as a polygon, each one cut by an arc of its own radius."""
    out = []
    for i, (x, y, r) in enumerate(corners):
        if not r:
            out.append((x, y))
            continue
        px, py, _ = corners[i - 1]
        nx, ny, _ = corners[(i + 1) % len(corners)]
        a = math.atan2(py - y, px - x)
        b = math.atan2(ny - y, nx - x)
        half = abs((b - a + math.pi) % (2 * math.pi) - math.pi) / 2
        reach = r / math.tan(half)
        away = r / math.sin(half)
        mid = math.atan2(math.sin(a) + math.sin(b), math.cos(a) + math.cos(b))
        cx, cy = x + away * math.cos(mid), y + away * math.sin(mid)
        start = math.atan2(y + reach * math.sin(a) - cy, x + reach * math.cos(a) - cx)
        end = math.atan2(y + reach * math.sin(b) - cy, x + reach * math.cos(b) - cx)
        turn = (end - start + math.pi) % (2 * math.pi) - math.pi
        out += [(cx + r * math.cos(start + turn * k / 12),
                 cy + r * math.sin(start + turn * k / 12)) for k in range(13)]
    return out


def draw(size: int) -> Image.Image:
    """Two folders with one photo drawn up between them. Legible down to 16px.

    Drawn at 8x and shrunk, which is the cheap way to get smooth curves out of
    Pillow's non-antialiased shape drawing.
    """
    s = size * 8
    small = size <= SMALL
    im = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)

    # the rounded-square ground: the middle 72 units of the canvas
    d.rounded_rectangle([0, 0, s - 1, s - 1], radius=int(s * 0.22), fill=PAPER)

    grow = 1.1 if small else 0.93
    gap = 3.0 if small else 2.2         # the paper line round the front shapes

    def at(x, y):
        return (((x - 54) * grow + 36) / 72 * s, ((y - 53.6) * grow + 36) / 72 * s)

    def poly(points, fill):
        d.polygon([at(*p) for p in points], fill=fill)

    def box(x0, y0, x1, y1, r, fill):
        d.rounded_rectangle([*at(x0, y0), *at(x1, y1)],
                            radius=r * grow / 72 * s, fill=fill)

    def disc(x, y, rx, ry, fill):
        d.ellipse([*at(x - rx, y - ry), *at(x + rx, y + ry)], fill=fill)

    # the folder behind
    poly(rounded(BACK), GREEN)

    # the photo drawn up out of it: a sun over hills
    box(39.5 - gap, 25.5 - gap, 62.5 + gap, 70, 3.4 + gap, PAPER)
    box(39.5, 25.5, 62.5, 70, 3.4, ORANGE)
    if small:
        disc(51, 39, 5.6, 5.6, PAPER)
    else:
        disc(51, 36.4, 4.6, 4.6, PAPER)
        poly(RIDGE, NIGHT)

    # the folder in front, with a line of paper round it
    front = rounded(FRONT)
    edge = [at(*p) for p in front]
    poly(front, PAPER)
    d.line(edge + edge[:1], fill=PAPER, width=round(2 * gap * grow / 72 * s))
    for x, y in front:              # Pillow leaves slits where thick lines meet
        disc(x, y, gap, gap, PAPER)
    if not small:
        disc(54, 81.4, 24, 2, SHADOW)
    poly(front, NIGHT)

    return im.resize((size, size), Image.LANCZOS)


def encoded(size: int) -> str:
    buf = io.BytesIO()
    draw(size).save(buf, "PNG", optimize=True)
    return base64.b64encode(buf.getvalue()).decode("ascii")


def wrap(name: str, data: str) -> str:
    lines = [data[i:i + 76] for i in range(0, len(data), 76)]
    body = "\n".join(f'    "{line}"' for line in lines)
    return f"{name} = base64.b64decode(\n{body}\n)\n"


def write_ico(path: str) -> None:
    """Every size drawn at that size, then packed into one .ico."""
    biggest, *rest = [draw(n) for n in sorted(ICO_SIZES, reverse=True)]
    biggest.save(path, format="ICO", sizes=[(n, n) for n in ICO_SIZES],
                 append_images=rest)


def main() -> None:
    parts = [
        '"""The app icon, as bytes. Generated by tools/make_icon.py - do not edit.\n\n'
        'Kept in code so that deploying stays "copy the folder, restart" with no\n'
        'binary assets to place separately.\n"""\n\n'
        "import base64\n\n",
    ]
    for name, size in (("ICON_32", 32), ("ICON_192", 192), ("ICON_512", 512)):
        parts.append(wrap(name, encoded(size)))
        parts.append("\n")
    with open(os.path.abspath(OUT), "w", encoding="utf-8") as fh:
        fh.write("".join(parts))
    print(f"wrote {os.path.abspath(OUT)}")
    for size in (32, 192, 512):
        print(f"  {size}px  {len(encoded(size)) * 3 // 4:,} bytes")
    # DevStore builds the PC program with the .ico at the root, and shows the
    # picture in store/, so both follow the launcher's.
    for path in (ICO, ROOT_ICO):
        write_ico(os.path.abspath(path))
        print(f"wrote {os.path.abspath(path)}  "
              f"({os.path.getsize(os.path.abspath(path)):,} bytes, "
              f"{', '.join(str(n) for n in ICO_SIZES)} px)")
    draw(256).save(os.path.abspath(STORE), "PNG", optimize=True)
    print(f"wrote {os.path.abspath(STORE)}")


if __name__ == "__main__":
    main()
