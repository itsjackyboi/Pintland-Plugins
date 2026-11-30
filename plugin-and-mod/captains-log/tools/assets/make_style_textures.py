"""Draw the journal's Minecraft-style art: cover materials, papers, metal corners, bookmarks,
frames for pictures, and the book frame.

Everything here is drawn by this script (our own work, CC0 like the rest of the generated art),
except the parchment paper, which is derived from "Old Parchment Paper" by cron (CC0, see
CREDITS.md). Nothing is copied from Minecraft: the look is matched by hand with a 16-texel grid,
small palettes and light from the top left.

    python tools/assets/make_style_textures.py

Writes into pintland-log-server/src/main/resources/bundle/assets/pintland_log/textures/gui/style/.
Run tools/assets/prepare_textures.py first only if you change the parchment source.
"""
import pathlib
import random

from PIL import Image, ImageDraw

ROOT = pathlib.Path(__file__).resolve().parents[2]
OUT = ROOT / "pintland-log-server/src/main/resources/bundle/assets/pintland_log/textures/gui/style"
SRC = ROOT / "assets-src/textures"
PAGE_W, PAGE_H = 138, 172
BOOK_W, BOOK_H = 340, 210


def rng(seed):
    return random.Random(seed)


def shade(c, f):
    return tuple(max(0, min(255, int(v * f))) for v in c[:3]) + ((c[3],) if len(c) > 3 else (255,))


def save(img, name):
    OUT.mkdir(parents=True, exist_ok=True)
    img.save(OUT / name)


# ---- cover materials: 32x32 tiles, drawn at GUI pixel scale -----------------------------------

def planks(base, seed):
    """Wooden boards like a plank block: four boards a tile, grain streaks, dark seams."""
    r = rng(seed)
    img = Image.new("RGBA", (32, 32))
    px = img.load()
    for y in range(32):
        board = y // 8
        offset = (board * 11) % 32
        for x in range(32):
            f = 1.0 + r.uniform(-0.05, 0.05)
            if (x + offset) % 32 in (0,) and y % 8 != 0:
                f = 0.78  # board end
            if y % 8 == 0:
                f = 0.7  # seam
            elif y % 8 == 7:
                f *= 0.9
            px[x, y] = shade(base, f)
    for _ in range(26):  # grain streaks
        x, y = r.randrange(32), r.randrange(32)
        if y % 8 == 0:
            continue
        for k in range(r.randrange(3, 8)):
            if (x + k) < 32:
                px[x + k, y] = shade(base, 0.86)
    return img


def leather(seed):
    """Grey leather, tinted at runtime with a dye colour like leather armour."""
    r = rng(seed)
    img = Image.new("RGBA", (32, 32))
    px = img.load()
    for y in range(32):
        for x in range(32):
            v = 200 + r.randint(-14, 10)
            if r.random() < 0.06:
                v -= 28  # pores
            px[x, y] = (v, v, v, 255)
    return img


def stone(base, seed, speck=None, speck_rate=0.0):
    r = rng(seed)
    img = Image.new("RGBA", (32, 32))
    px = img.load()
    for y in range(32):
        for x in range(32):
            f = 1.0 + r.choice([-0.12, -0.06, 0, 0, 0.05, 0.08])
            px[x, y] = shade(base, f)
            if speck and r.random() < speck_rate:
                px[x, y] = speck
    # a few cracks, deepslate-style horizontal bands
    for y in range(3, 32, 8):
        for x in range(32):
            if r.random() < 0.55:
                px[x, y] = shade(base, 0.72)
    return img


def canvas_cloth(seed):
    r = rng(seed)
    img = Image.new("RGBA", (32, 32))
    px = img.load()
    for y in range(32):
        for x in range(32):
            v = 196 + (12 if (x + y) % 2 == 0 else -6) + r.randint(-6, 6)
            px[x, y] = (v, v, v, 255)
    return img


MATERIALS = {
    "leather": lambda: leather(1),
    "canvas": lambda: canvas_cloth(2),
    "oak": lambda: planks((162, 130, 78), 3),
    "spruce": lambda: planks((114, 84, 48), 4),
    "birch": lambda: planks((196, 178, 123), 5),
    "dark_oak": lambda: planks((66, 43, 20), 6),
    "cherry": lambda: planks((226, 178, 172), 7),
    "crimson": lambda: planks((101, 48, 70), 8),
    "warped": lambda: planks((43, 104, 99), 9),
    "deepslate": lambda: stone((80, 80, 86), 10),
    "prismarine": lambda: stone((99, 156, 151), 11, (60, 110, 120, 255), 0.08),
    "amethyst": lambda: stone((132, 96, 186), 12, (205, 168, 240, 255), 0.05),
}


# ---- metal corners and clasp --------------------------------------------------------------------

METALS = {
    "iron": [(240, 240, 240), (198, 198, 198), (140, 140, 140), (90, 90, 90)],
    "gold": [(255, 252, 140), (240, 200, 60), (190, 140, 30), (120, 80, 20)],
    "copper": [(240, 160, 120), (200, 110, 74), (150, 74, 50), (96, 46, 32)],
    "copper_exposed": [(200, 160, 130), (160, 128, 100), (120, 110, 90), (80, 76, 64)],
    "copper_weathered": [(120, 190, 150), (100, 160, 120), (80, 130, 110), (50, 90, 80)],
    "copper_oxidized": [(110, 200, 170), (80, 170, 140), (60, 130, 110), (40, 90, 80)],
    "netherite": [(110, 100, 110), (76, 68, 76), (52, 46, 52), (30, 26, 30)],
}


def corner(pal):
    """A triangular cap over a book corner, 12x12, top-left orientation (flip for the others)."""
    img = Image.new("RGBA", (12, 12), (0, 0, 0, 0))
    px = img.load()
    for y in range(12):
        for x in range(12):
            if x + y > 12:
                continue
            edge = x + y in (11, 12) or x == 0 or y == 0
            c = pal[3] if x + y >= 11 else pal[0] if (x == 1 or y == 1) else pal[1]
            if edge and x + y < 11:
                c = pal[2]
            px[x, y] = c + (255,)
    for (x, y) in ((3, 3), (5, 2)):  # rivets
        px[x, y] = pal[3] + (255,)
    return img


def clasp(pal):
    img = Image.new("RGBA", (14, 22), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rectangle([2, 0, 11, 21], fill=pal[2] + (255,))
    d.rectangle([3, 1, 10, 20], fill=pal[1] + (255,))
    d.line([3, 1, 10, 1], fill=pal[0] + (255,))
    d.rectangle([5, 8, 8, 13], fill=pal[3] + (255,))
    d.point([6, 10], fill=(20, 20, 20, 255))
    return img


# ---- papers ----------------------------------------------------------------------------------------

def parchment_base():
    src = SRC / "parchment_1.png"
    if src.exists():
        im = Image.open(src).convert("RGB").resize((PAGE_W, PAGE_H), Image.Resampling.BOX)
        return im.quantize(colors=24).convert("RGBA")
    return Image.new("RGBA", (PAGE_W, PAGE_H), (232, 214, 172, 255))


def flat_paper(color, seed, noise=8, foxing=0):
    r = rng(seed)
    img = Image.new("RGBA", (PAGE_W, PAGE_H))
    px = img.load()
    for y in range(PAGE_H):
        for x in range(PAGE_W):
            n = r.randint(-noise, noise)
            px[x, y] = tuple(max(0, min(255, c + n)) for c in color) + (255,)
    for _ in range(foxing):  # age spots
        cx, cy, rad = r.randrange(PAGE_W), r.randrange(PAGE_H), r.randint(1, 3)
        for y in range(cy - rad, cy + rad + 1):
            for x in range(cx - rad, cx + rad + 1):
                if 0 <= x < PAGE_W and 0 <= y < PAGE_H and (x - cx) ** 2 + (y - cy) ** 2 <= rad * rad:
                    px[x, y] = shade(px[x, y], 0.86)
    # darker deckle at the edges
    for y in range(PAGE_H):
        for x in range(PAGE_W):
            d = min(x, y, PAGE_W - 1 - x, PAGE_H - 1 - y)
            if d < 2:
                px[x, y] = shade(px[x, y], 0.9 + d * 0.04)
    return img


def papers():
    out = {"parchment": parchment_base()}
    out["cream"] = flat_paper((238, 230, 210), 21, 5)
    out["kraft"] = flat_paper((178, 140, 98), 22, 9)
    out["aged"] = flat_paper((222, 198, 150), 23, 10, foxing=40)
    out["slate"] = flat_paper((70, 74, 78), 24, 6)
    out["ledger"] = flat_paper((226, 228, 204), 25, 5)
    out["sky"] = flat_paper((214, 226, 232), 26, 5)
    return out


# ---- bookmarks, frames, book frame ------------------------------------------------------------------

def bookmark():
    """A cloth ribbon tab, 64x17, greyscale so it takes any dye colour, with a notched tail."""
    img = Image.new("RGBA", (64, 17), (0, 0, 0, 0))
    px = img.load()
    r = rng(30)
    for y in range(17):
        for x in range(64):
            if x > 58 and abs(y - 8) < (x - 58):
                continue  # notch at the tail
            v = 214 + (10 if y % 2 == 0 else -4) + r.randint(-4, 4)
            if y in (0, 16):
                v = 150
            elif y == 1:
                v = 236
            px[x, y] = (v, v, v, 255)
    for x in range(2, 56, 3):  # stitching
        px[x, 3] = (120, 120, 120, 255)
        px[x, 13] = (120, 120, 120, 255)
    return img


def tape():
    img = Image.new("RGBA", (24, 8), (0, 0, 0, 0))
    px = img.load()
    r = rng(31)
    for y in range(8):
        for x in range(24):
            if (x == 0 or x == 23) and r.random() < 0.5:
                continue
            px[x, y] = (236, 228, 200, 170 + r.randint(-10, 10))
    return img


def photo_corner():
    img = Image.new("RGBA", (8, 8), (0, 0, 0, 0))
    px = img.load()
    for y in range(8):
        for x in range(8):
            if x + y <= 7:
                px[x, y] = (40, 30, 24, 255) if x + y < 7 else (90, 70, 56, 255)
    return img


def pin():
    img = Image.new("RGBA", (7, 9), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.ellipse([0, 0, 6, 6], fill=(176, 46, 38, 255))
    d.point([2, 2], fill=(240, 150, 140, 255))
    d.line([3, 6, 3, 8], fill=(150, 150, 150, 255))
    return img


def paperclip():
    img = Image.new("RGBA", (6, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rounded_rectangle([0, 0, 5, 15], radius=2, outline=(170, 170, 176, 255))
    d.rounded_rectangle([1, 3, 4, 13], radius=1, outline=(130, 130, 136, 255))
    return img


def book_frame():
    """The open book's boards and spine, greyscale for tinting; pages are drawn on top."""
    img = Image.new("RGBA", (BOOK_W, BOOK_H), (0, 0, 0, 0))
    px = img.load()
    r = rng(40)
    for y in range(BOOK_H):
        for x in range(BOOK_W):
            edge = min(x, y, BOOK_W - 1 - x, BOOK_H - 1 - y)
            v = 255
            if edge == 0:
                v = 90
            elif edge == 1:
                v = 235
            elif edge < 4:
                v = 200 + r.randint(-6, 6)
            px[x, y] = (v, v, v, 255 if edge < 4 else 0)
    # spine stitching down the middle
    mid = BOOK_W // 2
    for y in range(4, BOOK_H - 4, 4):
        px[mid - 1, y] = (110, 110, 110, 255)
        px[mid, y + 1] = (110, 110, 110, 255)
    return img


def page_edges():
    """Stacked page edges peeking under each page: a few lines of off-white."""
    img = Image.new("RGBA", (PAGE_W + 6, PAGE_H + 6), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    for i, c in enumerate([(160, 146, 116), (210, 196, 166), (186, 172, 140)]):
        d.rectangle([i, i + 1, PAGE_W + 5 - i, PAGE_H + 5 - i], outline=c + (255,))
    return img


def main():
    for name, make in MATERIALS.items():
        save(make(), f"cover_{name}.png")
    for name, pal in METALS.items():
        save(corner(pal), f"corner_{name}.png")
        save(clasp(pal), f"clasp_{name}.png")
    for name, img in papers().items():
        save(img, f"paper_{name}.png")
    save(bookmark(), "bookmark.png")
    save(tape(), "tape.png")
    save(photo_corner(), "photo_corner.png")
    save(pin(), "pin.png")
    save(paperclip(), "paperclip.png")
    save(book_frame(), "book_frame.png")
    save(page_edges(), "page_edges.png")
    print("wrote", len(list(OUT.glob("*.png"))), "textures to", OUT)


if __name__ == "__main__":
    main()
