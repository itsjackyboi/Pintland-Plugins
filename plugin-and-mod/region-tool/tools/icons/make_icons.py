"""Draws the region tool's icon sheet: 18 original 16x16 pixel icons in a 4-wide grid (64x80 PNG).

Run from the "Pintland Region Tool" folder:
  python tools/icons/make_icons.py
Writes regiontool/src/main/resources/assets/pintland_regiontool/textures/gui/icons.png and a 6x
preview next to this script. Every icon is drawn here, pixel by pixel; nothing is copied.

Order (index = row * 4 + column) must match Icons.java in the mod.
"""
from __future__ import annotations

from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "regiontool/src/main/resources/assets/pintland_regiontool/textures/gui/icons.png"

W = (242, 245, 250, 255)      # main white
S = (120, 132, 150, 255)      # soft grey
A = (127, 200, 255, 255)      # accent blue
AF = (127, 200, 255, 110)     # accent fill
Y = (255, 213, 79, 255)       # corner yellow
R = (255, 107, 107, 255)      # red
G = (124, 255, 138, 255)      # green

NAMES = ["polygon", "box", "move", "pick", "send", "load", "define", "undo",
         "redo", "regions", "clear", "snap", "crosshair", "add_corner", "remove_corner", "close",
         "highlight_all", "height"]


class Icon:
    def __init__(self):
        self.img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))

    def px(self, x, y, c):
        if 0 <= x < 16 and 0 <= y < 16:
            self.img.putpixel((x, y), c)

    def line(self, x0, y0, x1, y1, c):
        dx, dy = abs(x1 - x0), -abs(y1 - y0)
        sx, sy = (1 if x0 < x1 else -1), (1 if y0 < y1 else -1)
        err = dx + dy
        while True:
            self.px(x0, y0, c)
            if x0 == x1 and y0 == y1:
                break
            e2 = 2 * err
            if e2 >= dy:
                err += dy
                x0 += sx
            if e2 <= dx:
                err += dx
                y0 += sy

    def rect(self, x0, y0, x1, y1, c, fill=None):
        if fill:
            for y in range(y0 + 1, y1):
                for x in range(x0 + 1, x1):
                    self.px(x, y, fill)
        self.line(x0, y0, x1, y0, c)
        self.line(x0, y1, x1, y1, c)
        self.line(x0, y0, x0, y1, c)
        self.line(x1, y0, x1, y1, c)

    def dot(self, x, y, c, size=2):
        for dy in range(size):
            for dx in range(size):
                self.px(x + dx, y + dy, c)

    def poly(self, pts, c):
        for i in range(len(pts)):
            self.line(*pts[i], *pts[(i + 1) % len(pts)], c)

    def fill_poly(self, pts, c):
        """Even-odd fill at pixel centres."""
        for y in range(16):
            for x in range(16):
                px, py, inside = x + 0.5, y + 0.5, False
                for i in range(len(pts)):
                    (x0, y0), (x1, y1) = pts[i], pts[(i + 1) % len(pts)]
                    if (y0 > py) != (y1 > py) and px < (x1 - x0) * (py - y0) / (y1 - y0) + x0:
                        inside = not inside
                if inside:
                    self.px(x, y, c)


def arrow_head(ic, x, y, d, c):
    """A small arrow head pointing d ('u','d','l','r') with its tip at x, y."""
    for i in range(3):
        if d == "u":
            ic.line(x - i, y + i, x + i, y + i, c)
        elif d == "d":
            ic.line(x - i, y - i, x + i, y - i, c)
        elif d == "l":
            ic.line(x + i, y - i, x + i, y + i, c)
        else:
            ic.line(x - i, y - i, x - i, y + i, c)


def polygon():
    ic = Icon()
    pts = [(2, 11), (3, 4), (9, 2), (14, 7), (11, 13)]
    ic.fill_poly(pts, AF)
    ic.poly(pts, W)
    for x, y in pts:
        ic.dot(x - 1 if x > 2 else x, y - 1 if y > 2 else y, Y)
    return ic


def box():
    ic = Icon()
    ic.rect(2, 6, 10, 14, W, fill=AF)
    ic.line(2, 6, 6, 2, W)
    ic.line(10, 6, 14, 2, W)
    ic.line(10, 14, 14, 10, W)
    ic.line(6, 2, 14, 2, W)
    ic.line(14, 2, 14, 10, W)
    ic.line(6, 2, 6, 3, S)
    return ic


def move():
    ic = Icon()
    ic.line(8, 2, 8, 13, W)
    ic.line(2, 8, 13, 8, W)
    arrow_head(ic, 8, 1, "u", A)
    arrow_head(ic, 8, 14, "d", A)
    arrow_head(ic, 1, 8, "l", A)
    arrow_head(ic, 14, 8, "r", A)
    ic.dot(7, 7, Y)
    return ic


def pick():
    ic = Icon()
    for y in range(16):
        for x in range(16):
            d = ((x - 7.5) ** 2 + (y - 6.0) ** 2) ** 0.5
            if 3.2 <= d <= 4.6:
                ic.px(x, y, W)
            elif d < 3.2:
                ic.px(x, y, AF)
    ic.line(5, 9, 7, 14, W)
    ic.line(10, 9, 8, 14, W)
    ic.dot(7, 5, Y)
    return ic


def tray(ic):
    ic.line(2, 10, 2, 13, W)
    ic.line(13, 10, 13, 13, W)
    ic.line(2, 13, 13, 13, W)


def send():
    ic = Icon()
    tray(ic)
    ic.line(7, 1, 7, 9, A)
    ic.line(8, 1, 8, 9, A)
    for i in range(4):
        ic.line(7 - i, 9 - i, 8 + i, 9 - i, A) if i else None
    arrow_head(ic, 7, 11, "d", A)
    arrow_head(ic, 8, 11, "d", A)
    return ic


def load():
    ic = Icon()
    tray(ic)
    ic.line(7, 3, 7, 11, A)
    ic.line(8, 3, 8, 11, A)
    arrow_head(ic, 7, 1, "u", A)
    arrow_head(ic, 8, 1, "u", A)
    return ic


def define():
    ic = Icon()
    ic.line(3, 1, 3, 14, W)
    ic.line(2, 14, 6, 14, S)
    flag = [(4, 2), (13, 3), (11, 6), (13, 9), (4, 8)]
    ic.fill_poly(flag, A)
    ic.poly(flag, W)
    return ic


def curved(mirror):
    ic = Icon()
    pts = [(12, 12), (13, 10), (13, 8), (12, 6), (10, 5), (8, 5), (5, 5), (3, 5)]
    for i in range(len(pts) - 1):
        (x0, y0), (x1, y1) = pts[i], pts[i + 1]
        if mirror:
            x0, x1 = 15 - x0, 15 - x1
        ic.line(x0, y0, x1, y1, W)
        ic.line(x0, y0 + 1, x1, y1 + 1, W)
    if mirror:
        arrow_head(ic, 13, 5, "r", A)
        arrow_head(ic, 13, 6, "r", A)
    else:
        arrow_head(ic, 2, 5, "l", A)
        arrow_head(ic, 2, 6, "l", A)
    return ic


def regions():
    ic = Icon()
    for y in range(16):
        for x in range(16):
            e = ((x - 7.5) / 6.6) ** 2 + ((y - 7.5) / 3.9) ** 2
            if 0.72 <= e <= 1.05:
                ic.px(x, y, W)
            d = ((x - 7.5) ** 2 + (y - 7.5) ** 2) ** 0.5
            if d <= 2.3:
                ic.px(x, y, A)
    ic.dot(7, 7, (20, 30, 45, 255))
    return ic


def clear():
    ic = Icon()
    ic.line(3, 4, 12, 4, W)
    ic.line(6, 2, 9, 2, W)
    ic.line(6, 2, 6, 3, W)
    ic.line(9, 2, 9, 3, W)
    ic.rect(4, 5, 11, 14, W, fill=(255, 107, 107, 70))
    ic.line(6, 7, 6, 12, S)
    ic.line(9, 7, 9, 12, S)
    return ic


def snap():
    ic = Icon()
    for y in range(16):
        for x in range(16):
            d = ((x - 7.5) ** 2 + (y - 8.0) ** 2) ** 0.5
            if y >= 8 and 3.0 <= d <= 5.6:
                ic.px(x, y, W)
    for y in range(2, 8):
        for x in (2, 3, 4):
            ic.px(x, y, W if y > 4 else R)
        for x in (11, 12, 13):
            ic.px(x, y, W if y > 4 else A)
    return ic


def crosshair():
    ic = Icon()
    ic.line(8, 1, 8, 5, W)
    ic.line(8, 10, 8, 14, W)
    ic.line(1, 8, 5, 8, W)
    ic.line(10, 8, 14, 8, W)
    ic.px(8, 8, A)
    ic.px(7, 8, A)
    ic.px(8, 7, A)
    ic.px(7, 7, A)
    return ic


def add_corner():
    ic = Icon()
    ic.dot(3, 9, Y, 4)
    ic.line(3, 12, 14, 12, S)
    ic.line(11, 2, 11, 8, G)
    ic.line(12, 2, 12, 8, G)
    ic.line(8, 5, 15, 5, G)
    ic.line(8, 4, 15, 4, G)
    return ic


def remove_corner():
    ic = Icon()
    ic.dot(3, 9, Y, 4)
    ic.line(3, 12, 14, 12, S)
    ic.line(8, 4, 15, 4, R)
    ic.line(8, 5, 15, 5, R)
    return ic


def highlight_all():
    """Three overlapping outlines in different colours: every region at once."""
    ic = Icon()
    ic.rect(1, 1, 8, 8, (255, 107, 107, 255), fill=(255, 107, 107, 90))
    ic.rect(7, 4, 14, 11, (124, 255, 138, 255), fill=(124, 255, 138, 90))
    ic.rect(3, 8, 10, 14, A, fill=AF)
    return ic


def height():
    """A floor and a ceiling with an arrow between them."""
    ic = Icon()
    ic.line(2, 1, 13, 1, A)
    ic.line(2, 14, 13, 14, Y)
    ic.line(7, 5, 7, 10, W)
    ic.line(8, 5, 8, 10, W)
    arrow_head(ic, 7, 3, "u", W)
    arrow_head(ic, 8, 3, "u", W)
    arrow_head(ic, 7, 12, "d", W)
    arrow_head(ic, 8, 12, "d", W)
    return ic


def close():
    ic = Icon()
    for i in range(10):
        ic.dot(3 + i, 3 + i, W)
        ic.dot(12 - i, 3 + i, W)
    return ic


def main() -> None:
    makers = [polygon, box, move, pick, send, load, define, lambda: curved(False),
              lambda: curved(True), regions, clear, snap, crosshair, add_corner, remove_corner, close, highlight_all, height]
    sheet = Image.new("RGBA", (64, 80), (0, 0, 0, 0))
    for i, make in enumerate(makers):
        sheet.paste(make().img, ((i % 4) * 16, (i // 4) * 16))
    OUT.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(OUT)
    preview = Image.new("RGBA", (64, 80), (32, 52, 84, 255))
    preview.alpha_composite(sheet)
    preview.resize((384, 480), Image.NEAREST).save(Path(__file__).with_name("icons-preview.png"))
    print(f"wrote {OUT}")


if __name__ == "__main__":
    main()
