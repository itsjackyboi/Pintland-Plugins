"""Build the Captain's Log GUI textures for the asset bundle.

Sources (all CC0, originals kept in assets-src/, see CREDITS.md):
  * assets-src/textures/parchment_1.png              "Old Parchment Paper" by cron (OpenGameArt)
  * assets-src/textures/synth-leather_01-128x128.png  Synthetic Texture Pack, Screaming Brain Studios (OpenGameArt)

The sourced photos/renders are box-downsampled to Minecraft's 1 texel = 1 GUI
pixel density and palette-reduced so they read as pixel art. Small pieces
(icons, tab and ribbon shapes, corner brass, stains) are original pixel art
drawn here with fixed seeds and released CC0.

Usage (from the "Pintland Captains Log" folder):
  python tools/assets/prepare_textures.py
"""
from __future__ import annotations

import math
import random
from pathlib import Path

import numpy as np
import yaml
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / "assets-src/textures"
BUNDLE = ROOT / "pintland-log-server/src/main/resources/bundle/assets/pintland_log"
GUI = BUNDLE / "textures/gui"
EFFECT = BUNDLE / "textures/effect"
LAYOUT = yaml.safe_load((ROOT / "pintland-log-server/src/main/resources/layout.yml").read_text("utf-8"))


# ------------------------------------------------------------------ helpers

def quantize(img: Image.Image, colors: int) -> Image.Image:
    """Palette-reduce RGB(A) art so downsampled photos read as pixel art."""
    alpha = img.getchannel("A") if img.mode == "RGBA" else None
    q = img.convert("RGB").quantize(colors, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE).convert("RGB")
    if alpha is not None:
        q.putalpha(alpha)
    return q


def tile(src: Image.Image, w: int, h: int) -> Image.Image:
    out = Image.new(src.mode, (w, h))
    for y in range(0, h, src.height):
        for x in range(0, w, src.width):
            out.paste(src, (x, y))
    return out


def shade(img: Image.Image, factor: np.ndarray) -> Image.Image:
    """Multiply RGB by a per-pixel factor array (h, w)."""
    a = np.asarray(img.convert("RGBA")).astype(np.float32)
    a[..., :3] *= factor[..., None]
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")


def edge_falloff(w: int, h: int, width: float, strength: float) -> np.ndarray:
    ys, xs = np.mgrid[0:h, 0:w].astype(np.float32)
    d = np.minimum.reduce([xs, ys, w - 1 - xs, h - 1 - ys])
    return 1.0 - strength * np.clip(1.0 - d / width, 0, 1) ** 2


def round_corners(img: Image.Image, r: int) -> Image.Image:
    mask = Image.new("L", img.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, img.width - 1, img.height - 1), r, fill=255)
    out = img.convert("RGBA")
    out.putalpha(Image.composite(out.getchannel("A"), mask, mask))
    return out


def leather_tile() -> Image.Image:
    src = Image.open(SRC / "synth-leather_01-128x128.png").convert("RGB")
    return src.resize((64, 64), Image.Resampling.BOX)  # seamless 128 tile -> seamless 64 tile


def parchment(w: int, h: int, crop: tuple[int, int, int, int]) -> Image.Image:
    src = Image.open(SRC / "parchment_1.png").convert("RGB").crop(crop)
    small = src.resize((w, h), Image.Resampling.BOX)
    # Lift and warm it slightly so ink reads well, keep the stains subtle.
    a = np.asarray(small).astype(np.float32)
    mean = a.mean(axis=(0, 1))
    a = mean + (a - mean) * 0.55          # soften contrast: text must stay readable
    a = a * np.array([1.10, 1.07, 1.00]) + 8
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGB").convert("RGBA")


BRASS = [(74, 52, 20), (138, 102, 38), (196, 156, 62), (236, 206, 120)]


def brass_corner(size: int = 11) -> Image.Image:
    """Triangular brass corner piece for the top-left corner (flip for others)."""
    im = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    px = im.load()
    for y in range(size):
        for x in range(size):
            if x + y <= size - 1:
                edge = x == 0 or y == 0 or x + y == size - 1
                c = BRASS[0] if x + y == size - 1 else BRASS[3] if (x == 0 or y == 0) else BRASS[2] if x + y < 4 else BRASS[1]
                px[x, y] = c + (255,)
    for (x, y) in [(3, 3)]:
        px[x, y] = BRASS[0] + (255,)   # rivet
        px[x + 1, y] = BRASS[3] + (255,)
    return im


def corners(img: Image.Image, inset: int = 0) -> None:
    c = brass_corner()
    w, h = img.size
    img.alpha_composite(c, (inset, inset))
    img.alpha_composite(c.transpose(Image.Transpose.FLIP_LEFT_RIGHT), (w - c.width - inset, inset))
    img.alpha_composite(c.transpose(Image.Transpose.FLIP_TOP_BOTTOM), (inset, h - c.height - inset))
    img.alpha_composite(c.transpose(Image.Transpose.ROTATE_180), (w - c.width - inset, h - c.height - inset))


# ------------------------------------------------------------------ cover

# Minecraft-style cover: drawn on a half-size canvas with a small fixed palette,
# hard 1-texel bevels and no gradients, then doubled with nearest-neighbour so
# every texel is a chunky 2x2 GUI block, like an item or block texture.
LEATHER = [(36, 18, 10), (62, 32, 18), (86, 46, 26), (110, 60, 34), (138, 80, 46), (166, 104, 62)]
GOLD = [(84, 52, 8), (170, 118, 20), (226, 178, 44), (252, 230, 118)]
STITCH = (196, 146, 88)
COVER_PANEL = (16, 22, 15, 50)  # half-res: left, top, right inset, bottom. The mod draws the title inside.

ANCHOR = """
......#......
.....#.#.....
......#......
....#####....
......#......
......#......
......#......
#.....#.....#
##....#....##
.#....#....#.
..#...#...#..
...#######...
.....###....."""


def make_cover() -> Image.Image:
    W, H = LAYOUT["book"]["cover-width"] // 2, LAYOUT["book"]["cover-height"] // 2
    # Leather grain: the CC0 leather tile shrunk to 16x16 and snapped to the ramp.
    grain = Image.open(SRC / "synth-leather_01-128x128.png").convert("L").resize((16, 16), Image.Resampling.BOX)
    g = np.asarray(tile(grain, W, H)).astype(np.float32)
    # Mostly one tone with sparse light and dark flecks, like vanilla leather.
    level = np.full(g.shape, 2, int)
    level[g > np.percentile(g, 72)] = 3
    level[g > np.percentile(g, 95)] = 4
    level[g < np.percentile(g, 12)] = 1
    level[:, 1:7] = np.maximum(level[:, 1:7] - 1, 1)      # spine
    for yb in (12, H - 14):                                # raised spine bands
        level[yb, 1:7] += 2
        level[yb + 1, 1:7] -= 1
    sx = W - 11                                            # strap on the fore-edge
    level[:, sx:sx + 6] -= 1
    px0, py0, px1, py1 = COVER_PANEL[0], COVER_PANEL[1], W - COVER_PANEL[2], COVER_PANEL[3]
    level[py0 + 1:py1, px0 + 1:px1] -= 1                   # recessed title panel
    level = np.clip(level, 0, len(LEATHER) - 1)
    # Hard bevels: light top/left, dark bottom/right, darkest outline.
    level[1, 1:-1] = np.minimum(level[1, 1:-1] + 1, 5)
    level[1:-1, 1] = np.minimum(level[1:-1, 1] + 1, 5)
    level[-2, 1:-1] = np.maximum(level[-2, 1:-1] - 1, 0)
    level[1:-1, -2] = np.maximum(level[1:-1, -2] - 1, 0)
    rgb = np.array(LEATHER, np.uint8)[level]
    im = Image.fromarray(rgb, "RGB").convert("RGBA")
    d = ImageDraw.Draw(im)
    d.rectangle((0, 0, W - 1, H - 1), outline=LEATHER[0])
    d.line((7, 1, 7, H - 2), fill=LEATHER[0])                         # spine hinge
    d.line((sx - 1, 1, sx - 1, H - 2), fill=LEATHER[0])               # strap edges
    d.line((sx + 6, 1, sx + 6, H - 2), fill=LEATHER[1])
    # Panel: inverted bevel so it reads as pressed in.
    d.line((px0, py0, px1, py0), fill=LEATHER[0]); d.line((px0, py0, px0, py1), fill=LEATHER[0])
    d.line((px0, py1, px1, py1), fill=LEATHER[4]); d.line((px1, py0, px1, py1), fill=LEATHER[4])
    # Stitching, every other texel, 3 in from the edge.
    for x in range(10, sx - 2, 2):
        d.point((x, 3), STITCH); d.point((x, H - 4), STITCH)
    for y in range(5, H - 4, 2):
        d.point((10, y), STITCH)
    # Gold anchor emblem with a 1-texel drop shadow.
    rows = ANCHOR.strip("\n").splitlines()
    ax, ay = (px0 + px1) // 2 - 6, py1 + 9
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch == "#":
                d.point((ax + x + 1, ay + y + 1), LEATHER[0])
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch == "#":
                d.point((ax + x, ay + y), GOLD[3] if (x + y) % 5 == 0 else GOLD[2] if y < 7 else GOLD[1])
    # Gold clasp on the strap.
    cy = H // 2
    d.rectangle((sx - 2, cy - 5, sx + 7, cy + 5), fill=GOLD[1], outline=GOLD[0])
    d.line((sx - 1, cy - 4, sx + 6, cy - 4), fill=GOLD[3]); d.line((sx - 1, cy - 4, sx - 1, cy + 4), fill=GOLD[2])
    d.rectangle((sx + 2, cy - 1, sx + 3, cy + 1), fill=GOLD[0])
    # Stepped gold corner caps.
    cap = [(0, 0, 3), (0, 1, 3), (1, 0, 3), (0, 2, 2), (2, 0, 2), (1, 1, 2), (0, 3, 1), (3, 0, 1), (1, 2, 1), (2, 1, 1), (0, 4, 0), (4, 0, 0), (1, 3, 0), (3, 1, 0), (2, 2, 0)]
    for (cx, cyy, shade_i) in cap:
        for fx, fy in ((cx, cyy), (W - 1 - cx, cyy), (cx, H - 1 - cyy), (W - 1 - cx, H - 1 - cyy)):
            d.point((fx, fy), GOLD[shade_i])
    return im.resize((W * 2, H * 2), Image.Resampling.NEAREST)


# ------------------------------------------------------------------ open spread

def make_spread() -> Image.Image:
    b = LAYOUT["book"]
    w, h = b["width"], b["height"]
    base = tile(leather_tile(), w, h).convert("RGBA")
    base = shade(base, edge_falloff(w, h, 10, 0.5))
    base = round_corners(quantize(base, 14), 4)

    mid = w // 2
    top, bottom = 6, h - 6
    page_w = mid - 2 - 8
    # Stacked page edges under each page (2 visible sheets).
    edge_cols = [(188, 166, 122, 255), (206, 186, 142, 255)]
    d = ImageDraw.Draw(base)
    for i, col in enumerate(edge_cols):
        o = 2 - i
        d.rectangle((8 - o, top + o, mid - 2, bottom + o), fill=col)
        d.rectangle((mid + 2, top + o, w - 9 + o, bottom + o), fill=col)
    for side, x0, crop in (("L", 8, (20, 30, 300, 450)), ("R", mid + 2, (330, 25, 610, 445))):
        page = parchment(page_w, bottom - top, crop)
        ys, xs = np.mgrid[0:page.height, 0:page.width].astype(np.float32)
        gx = (page.width - 1 - xs) if side == "L" else xs   # distance from gutter
        f = 1.0 - 0.26 * np.clip(1.0 - gx / 26.0, 0, 1) ** 2.2
        f *= edge_falloff(page.width, page.height, 7, 0.10)
        page = quantize(shade(page, f), 12)
        base.alpha_composite(page, (x0, top))
    # Gutter crease.
    d.line((mid - 1, top - 1, mid - 1, bottom), fill=(70, 46, 26, 255))
    d.line((mid, top - 1, mid, bottom), fill=(52, 30, 16, 255))
    d.line((mid + 1, top - 1, mid + 1, bottom), fill=(70, 46, 26, 255))
    return base


# ------------------------------------------------------------------ tabs, ribbon, fields

def make_tab() -> Image.Image:
    """Greyscale leather tab marker. The mod tints it with the tab colour."""
    t = LAYOUT["book"]["tab-marker"]
    w, h = t["width"], t["height"]
    g = tile(leather_tile(), w, h).convert("L")
    g = Image.eval(g, lambda v: int(150 + (v - 90) * 0.9))
    im = Image.merge("RGBA", (g, g, g, Image.new("L", (w, h), 255)))
    im = shade(im, edge_falloff(w, h, 4, 0.35))
    mask = Image.new("L", (w, h), 0)
    ImageDraw.Draw(mask).rounded_rectangle((-6, 0, w - 1, h - 1), 4, fill=255)
    im.putalpha(mask)
    d = ImageDraw.Draw(im)
    d.rounded_rectangle((-6, 0, w - 1, h - 1), 4, outline=(40, 40, 40, 255))
    d.line((0, 1, w - 6, 1), fill=(235, 235, 235, 255))  # top highlight
    return quantize(im, 10)


def make_ribbon() -> Image.Image:
    w, h = 7, 52
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    px = im.load()
    for y in range(h):
        for x in range(w):
            notch = y >= h - 4 and abs(x - 3) < (y - (h - 5))
            if notch:
                continue
            v = 170 + (25 if x == 1 else -30 if x in (0, w - 1) else 0) + (8 if y % 4 == 0 else 0)
            px[x, y] = (v, v, v, 255)
    return im


def make_field() -> Image.Image:
    """Search box / text field, 9-slice friendly (3px border)."""
    w, h = 32, 14
    im = Image.new("RGBA", (w, h), (234, 219, 180, 255))
    d = ImageDraw.Draw(im)
    d.rectangle((0, 0, w - 1, h - 1), outline=(92, 64, 38, 255))
    d.line((1, 1, w - 2, 1), fill=(176, 150, 108, 255))
    d.line((1, 1, 1, h - 2), fill=(176, 150, 108, 255))
    return im


def make_slot() -> Image.Image:
    """Toolbar slot / sketch frame, 9-slice friendly."""
    w = h = 16
    im = Image.new("RGBA", (w, h), (222, 204, 160, 255))
    d = ImageDraw.Draw(im)
    d.rectangle((0, 0, w - 1, h - 1), outline=(92, 64, 38, 255))
    d.line((1, h - 2, w - 2, h - 2), fill=(176, 150, 108, 255))
    d.line((w - 2, 1, w - 2, h - 2), fill=(176, 150, 108, 255))
    d.line((1, 1, w - 3, 1), fill=(246, 236, 206, 255))
    return im


# ------------------------------------------------------------------ icons (9x9, white, tinted by the mod)

ICONS = {
    "icon_log": """
....#....
...#.#...
....#....
..#####..
....#....
....#....
#...#...#
.#..#..#.
..#####..""",
    "icon_journal": """
.......##
......###
.....###.
....###..
...###...
..###....
..##.....
.#.......
#........""",
    "icon_sketch": """
......##.
.....#..#
....#..#.
...#..#..
..#..#...
.#..#....
.##.#....
.###.....
#........""",
    "icon_place": """
...###...
..#...#..
.#..#..#.
.#.###.#.
.#..#..#.
..#...#..
...#.#...
....#....
.........""",
    "icon_people": """
...###...
..#####..
..#####..
...###...
.........
.#######.
#########
#########
.........""",
    "icon_quote": """
.........
.##..##..
.##..##..
..#...#..
.#...#...
.........
.........
.........
.........""",
    "icon_ledger": """
..#####..
.#.....#.
#..###..#
#..#....#
#..###..#
#....#..#
#..###..#
.#.....#.
..#####..""",
    "icon_trash": """
...###...
.#######.
..#####..
..#.#.#..
..#.#.#..
..#.#.#..
..#.#.#..
..#####..
.........""",
    "icon_search": """
.###.....
#...#....
#...#....
#...#....
.###.....
....#....
.....#...
......##.
.......#.""",
    "tool_charcoal": """
.........
......##.
.....###.
....###..
...###...
..###....
.###.....
.##......
.........""",
    "tool_eraser": """
.........
....####.
...#..##.
..#..#.#.
.#..#.#..
#####.#..
#...##...
#####....
.........""",
    "tool_undo": """
.........
..#......
.##......
#######..
.##....#.
..#.....#
........#
.......#.
...####..""",
    "tool_clear": """
#.......#
.#.....#.
..#...#..
...#.#...
....#....
...#.#...
..#...#..
.#.....#.
#.......#""",
    "tool_camera": """
.........
..###....
#########
#...#...#
#..#.#..#
#...#...#
#########
.........
.........""",
    "tool_layer": """
.........
.........
..#####..
.#..#..#.
#..###..#
.#..#..#.
..#####..
.........
.........""",
    "tool_discord": """
.........
.#######.
#.......#
#..#.#..#
#.......#
.###.###.
...#.#...
....#....
.........""",
    "tool_settings": """
...#.#...
.#.###.#.
..#...#..
###.#.###
..#...#..
.#.###.#.
...#.#...
.........
.........""",
    "icon_skull": """
..#####..
.#######.
#########
##..#..##
##..#..##
.#######.
..##.##..
..#.#.#..
.........""",
    "icon_star": """
....#....
....#....
...###...
#########
.#######.
..#####..
..##.##..
.##...##.
.#.....#.""",
    "icon_letter": """
.........
#########
##.....##
#.#...#.#
#..#.#..#
#...#...#
#.......#
#########
.........""",
    "icon_leaf": """
......##.
....####.
...#####.
..######.
..#####..
.#.###...
.#.......
#........
.........""",
    "icon_ship": """
....#....
....##...
....###..
....####.
....#....
#########
.#######.
..#####..
.........""",
    "tool_redo": """
.........
......#..
......##.
..#######
.#....##.
#.....#..
#........
.#.......
..####...""",
}


def make_icon(art: str) -> Image.Image:
    rows = [r for r in art.strip("\n").splitlines()]
    im = Image.new("RGBA", (9, 9), (0, 0, 0, 0))
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch == "#":
                im.putpixel((x, y), (255, 255, 255, 255))
    return im


# ------------------------------------------------------------------ cosmetic effect overlays

def blot(size: int, seed: int, lobes: int) -> np.ndarray:
    rng = random.Random(seed)
    ys, xs = np.mgrid[0:size, 0:size].astype(np.float32)
    field = np.zeros((size, size), np.float32)
    for _ in range(lobes):
        cx, cy = rng.uniform(0.3, 0.7) * size, rng.uniform(0.3, 0.7) * size
        r = rng.uniform(0.12, 0.3) * size
        field += np.exp(-(((xs - cx) ** 2 + (ys - cy) ** 2) / (2 * r * r)))
    return field / field.max()


def make_water() -> Image.Image:
    s = 48
    f = blot(s, 7, 6)
    ring = np.clip(1 - np.abs(f - 0.32) / 0.07, 0, 1)        # tide line
    fill = (f > 0.32) * 0.28
    a = np.clip(ring * 0.85 + fill, 0, 1)
    rgba = np.zeros((s, s, 4), np.uint8)
    rgba[..., :3] = (120, 96, 60)
    rgba[..., 3] = (np.round(a * 4) / 4 * 255).astype(np.uint8)  # 4 alpha steps, pixel look
    return Image.fromarray(rgba, "RGBA")


def make_blood() -> Image.Image:
    s = 32
    rng = random.Random(13)
    im = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    for _ in range(7):
        x, y, r = rng.randint(3, s - 4), rng.randint(3, s - 4), rng.choice([0, 1, 1, 2, 3])
        d.ellipse((x - r, y - r, x + r, y + r), fill=(110, 14, 10, 210))
        if r >= 2:
            d.point((x - r + 1, y - r + 1), fill=(150, 30, 22, 230))
    return im


def make_ale() -> Image.Image:
    """A tankard ring: an uneven brown circle, darker on one side."""
    s = 40
    im = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    px = im.load()
    rng = random.Random(31)
    for y in range(s):
        for x in range(s):
            d = math.hypot(x - s / 2, y - s / 2)
            ring = abs(d - 15)
            if ring < 1.6 + rng.random() * 0.8:
                a = 120 if x < s / 2 else 70
                px[x, y] = (110, 70, 30, a)
    return im


def make_smudge() -> Image.Image:
    s = 32
    f = blot(s, 21, 4)
    rgba = np.zeros((s, s, 4), np.uint8)
    rgba[..., :3] = (40, 26, 16)
    rgba[..., 3] = (np.round(np.clip(f - 0.25, 0, 1) * 3) / 3 * 120).astype(np.uint8)
    return Image.fromarray(rgba, "RGBA")


# ------------------------------------------------------------------ main

def main() -> None:
    GUI.mkdir(parents=True, exist_ok=True)
    EFFECT.mkdir(parents=True, exist_ok=True)
    out = {
        GUI / "cover.png": make_cover(),
        GUI / "spread.png": make_spread(),
        GUI / "tab.png": make_tab(),
        GUI / "ribbon.png": make_ribbon(),
        GUI / "field.png": make_field(),
        GUI / "slot.png": make_slot(),
        EFFECT / "water.png": make_water(),
        EFFECT / "blood.png": make_blood(),
        EFFECT / "smudge.png": make_smudge(),
        EFFECT / "ale.png": make_ale(),
    }
    for name, art in ICONS.items():
        out[GUI / f"{name}.png"] = make_icon(art)
    for path, im in out.items():
        im.save(path)
        print(f"{path.relative_to(ROOT)}  {im.size[0]}x{im.size[1]}")


if __name__ == "__main__":
    main()
