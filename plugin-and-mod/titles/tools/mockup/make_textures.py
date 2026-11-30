"""Generate the card decoration textures as original pixel art.

Every texture here is drawn by code with a fixed seed, so re-running the script
gives identical PNGs. They are original work for this project (CC0), which keeps
CREDITS.md simple and avoids any third-party art.

Textures are authored at GUI pixel size: one texture pixel = one Minecraft GUI
pixel, so at GUI scale 3 each becomes a 3x3 block on screen.

Usage:  python tools/mockup/make_textures.py
"""
from __future__ import annotations

import math
import random
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "pintland-titles/src/main/resources/assets/pintland_titles/textures/card"


def rgba(hex_: str, a: int = 255) -> tuple[int, int, int, int]:
    h = hex_.lstrip("#")
    return int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), a


def smooth_noise(rng: random.Random, n: int, step: int) -> list[float]:
    """1D value noise in [-1, 1], interpolated every `step` samples."""
    knots = [rng.uniform(-1, 1) for _ in range(n // step + 3)]
    out = []
    for i in range(n):
        k, t = divmod(i, step)
        t /= step
        t = t * t * (3 - 2 * t)
        out.append(knots[k] * (1 - t) + knots[k + 1] * t)
    return out


# ------------------------------------------------------------------ hop vine

def hop_vine() -> Image.Image:
    """Symmetric vine with leaves and hanging hop cones, for Aleforge."""
    w, h = 151, 20
    im = Image.new("RGBA", (w, h))
    px = im.load()
    stem, stem_hi = rgba("#3F6B22"), rgba("#6E9E3A")
    leaf, leaf_hi = rgba("#4F8A2A"), rgba("#86C04B")
    cone, cone_dk = rgba("#C9DB7A"), rgba("#8FA645")
    mid = w // 2

    def put(x, y, c):
        if 0 <= x < w and 0 <= y < h:
            px[x, y] = c

    for x in range(w):
        d = abs(x - mid)
        if d < 6:
            continue  # gap for the centre knot
        y = int(round(6 + 2.2 * math.sin(d / 7.0)))
        put(x, y, stem)
        put(x, y - 1, stem_hi)
        # leaves every 14 px, alternating above/below
        if d % 14 == 9:
            up = (d // 14) % 2 == 0
            dy = -1 if up else 1
            for i, (lx, ly) in enumerate([(0, 2), (1, 2), (-1, 3), (0, 3), (1, 3), (0, 4)]):
                put(x + lx, y + dy * ly, leaf_hi if i < 2 else leaf)
        # hop cones every 28 px, hanging down
        if d % 28 == 20:
            for yy in range(y + 1, y + 4):
                put(x, yy, stem)
            top = y + 4
            for r, half in enumerate([1, 2, 2, 2, 1, 1, 0]):
                for xx in range(-half, half + 1):
                    c = cone_dk if (xx + r) % 2 else cone
                    put(x + xx, top + r, c)
    # centre knot: a little hop flower
    for dx, dy, c in [(0, 4, cone), (-1, 5, cone), (1, 5, cone), (0, 5, cone_dk), (-2, 6, cone),
                      (2, 6, cone), (0, 6, cone), (-1, 7, cone_dk), (1, 7, cone_dk), (0, 8, cone),
                      (-1, 3, leaf_hi), (1, 3, leaf_hi), (-3, 5, leaf), (3, 5, leaf)]:
        put(mid + dx, dy, c)
    return im


# ------------------------------------------------------------------ driftwood

def driftwood() -> Image.Image:
    """Four weathered boards with ragged ends. Drawn as a 3-slice: 16 px caps."""
    rng = random.Random(7)
    w, h = 240, 64
    im = Image.new("RGBA", (w, h))
    px = im.load()
    boards = [(0, 16), (16, 32), (32, 48), (48, 64)]
    base = [rgba("#8C7B66"), rgba("#7F705D"), rgba("#93836D"), rgba("#867560")]
    for bi, (y0, y1) in enumerate(boards):
        ragged_l = [rng.randint(0, 9) for _ in range(y1 - y0)]
        ragged_r = [rng.randint(0, 9) for _ in range(y1 - y0)]
        grain = smooth_noise(rng, w, 9)
        for y in range(y0, y1):
            for x in range(w):
                if x < ragged_l[y - y0] or x >= w - ragged_r[y - y0]:
                    continue
                r, g, b, _ = base[bi]
                n = rng.randint(-7, 7)
                # long grain streaks
                if abs(math.sin((x * 0.05) + y * 1.7 + grain[x] * 2)) > 0.93:
                    n -= 22
                if y == y0:
                    n += 20   # bleached top edge
                if y == y1 - 1:
                    n -= 35   # seam shadow
                px[x, y] = (max(0, min(255, r + n)), max(0, min(255, g + n)), max(0, min(255, b + n)), 255)
        # nail heads near each end
        for nx in (13, w - 14):
            ny = (y0 + y1) // 2
            px[nx, ny] = rgba("#3A3631")
            px[nx + 1, ny] = rgba("#5A544B")
    # knots
    for _ in range(4):
        kx, ky = rng.randint(30, w - 30), rng.randint(4, h - 5)
        for dx, dy in [(0, 0), (1, 0), (0, 1), (1, 1), (-1, 0), (2, 1)]:
            if 0 <= kx + dx < w and 0 <= ky + dy < h and px[kx + dx, ky + dy][3]:
                px[kx + dx, ky + dy] = rgba("#5B4C3C")
    return im


# ------------------------------------------------------------------ ink splatter

def splatter(seed: int) -> Image.Image:
    rng = random.Random(seed)
    s = 36
    im = Image.new("RGBA", (s, s))
    d = ImageDraw.Draw(im)
    ink = rgba("#120B06", 235)
    c = s // 2
    d.ellipse((c - 6, c - 5, c + 6, c + 6), fill=ink)
    for _ in range(7):
        a = rng.uniform(0, math.tau)
        dist = rng.uniform(5, 9)
        r = rng.uniform(1.5, 3.5)
        x, y = c + math.cos(a) * dist, c + math.sin(a) * dist
        d.ellipse((x - r, y - r, x + r, y + r), fill=ink)
    for _ in range(12):
        a = rng.uniform(0, math.tau)
        dist = rng.uniform(10, 16)
        x, y = c + math.cos(a) * dist, c + math.sin(a) * dist
        r = rng.choice([0.6, 1.0, 1.4])
        d.ellipse((x - r, y - r, x + r, y + r), fill=ink)
    # snap to hard pixels
    a = im.getchannel("A").point(lambda v: 235 if v > 110 else 0)
    im.putalpha(a)
    return im


# ------------------------------------------------------------------ brush swipe

def brush_swipe() -> Image.Image:
    """Ragged red ink stroke for Roto Kaiishi. 3-slice with 24 px caps."""
    rng = random.Random(11)
    w, h = 260, 56
    im = Image.new("RGBA", (w, h))
    px = im.load()
    top_n = smooth_noise(rng, w, 13)
    bot_n = smooth_noise(rng, w, 11)
    streaks = {y: rng.random() for y in range(h)}
    for x in range(w):
        t = x / (w - 1)
        # taper: blunt start on the left, dry flick on the right
        thick = 1.0 if t < 0.85 else max(0.0, 1 - (t - 0.85) / 0.15)
        if t < 0.04:
            thick = t / 0.04
        half = (h / 2 - 3) * thick
        top = h / 2 - half + top_n[x] * 2.5
        bot = h / 2 + half + bot_n[x] * 2.5
        for y in range(h):
            if not (top <= y <= bot):
                continue
            # dry brush gaps get stronger toward the right
            gap = streaks[y] < (0.08 + 0.55 * max(0, t - 0.55))
            if gap and rng.random() < 0.85:
                continue
            shade = rng.randint(-10, 10)
            edge = min(y - top, bot - y)
            r = 178 + shade - (14 if edge < 1.5 else 0)
            px[x, y] = (max(0, r), 34 + shade // 2, 30, 255)
    return im


def seal() -> Image.Image:
    """Red merchant seal with a holed coin mark (the Ducket)."""
    s = 18
    im = Image.new("RGBA", (s, s))
    d = ImageDraw.Draw(im)
    red, light = rgba("#B3221C"), rgba("#F4E6CF")
    d.rectangle((0, 0, s - 1, s - 1), fill=red)
    d.rectangle((1, 1, s - 2, s - 2), outline=light)
    d.ellipse((4, 4, s - 5, s - 5), outline=light)
    d.rectangle((7, 7, 10, 10), fill=light)
    d.rectangle((8, 8, 9, 9), fill=red)
    # chipped corners so it reads as stamped, not printed
    for x, y in [(0, 0), (s - 1, 0), (0, s - 1), (s - 1, s - 1), (6, 0), (s - 1, 11), (3, s - 1)]:
        im.putpixel((x, y), (0, 0, 0, 0))
    return im


# ------------------------------------------------------------------ mist

def mist() -> Image.Image:
    rng = random.Random(23)
    w, h = 200, 40
    im = Image.new("RGBA", (w, h))
    d = ImageDraw.Draw(im)
    for _ in range(14):
        rx, ry = rng.uniform(16, 38), rng.uniform(3, 6)
        x, y = rng.uniform(rx + 8, w - rx - 8), rng.uniform(12, h - 12)
        d.ellipse((x - rx, y - ry, x + rx, y + ry), fill=(214, 232, 206, rng.randint(40, 80)))
    im = im.filter(ImageFilter.GaussianBlur(3))
    # quantise alpha to 4 steps so it still looks pixel-made when scaled up
    a = im.getchannel("A").point(lambda v: (v // 24) * 24)
    im.putalpha(a)
    return im


# ------------------------------------------------------------------ return-visit scroll

def scroll_paper() -> Image.Image:
    """Parchment strip for the return-visit scroll. Tiles horizontally.

    Height 48: 4 px of curled, darker edge top and bottom around 40 px of
    writing room. The left and right 8 px are the shaded part tucked under
    each roller.
    """
    rng = random.Random(31)
    w, h = 96, 48
    im = Image.new("RGBA", (w, h))
    px = im.load()
    edge_top = smooth_noise(rng, w, 7)
    edge_bot = smooth_noise(rng, w, 9)
    for x in range(w):
        t0 = 2 + round(edge_top[x])        # ragged top edge, 1..3
        t1 = h - 3 + round(edge_bot[x])    # ragged bottom edge
        for y in range(t0, t1):
            base = (233, 214, 170)
            n = rng.randint(-6, 6)
            if y < t0 + 3 or y > t1 - 4:
                n -= 26 - 7 * min(y - t0, t1 - 1 - y)   # curled edge shadow
            if rng.random() < 0.035:
                n -= 18                                   # fibre flecks
            px[x, y] = (base[0] + n, base[1] + n, base[2] + n - 4, 255)
        px[x, t0] = (150, 118, 72, 255)
        px[x, t1 - 1] = (140, 108, 64, 255)
    return im


def scroll_roller() -> Image.Image:
    """Wooden roller with turned knobs, drawn at each end of the scroll."""
    rows = [
        "..oooo..",
        ".oOOOOo.",
        ".oOhhOo.",
        "..oooo..",
        "...dd...",
    ] + [".dWWWWd."] * 2 + [".dWwWWd."] + [".dWWWWd."] * 2 + [".dWWwWd."] + [".dWWWWd."] * 2 + [
        ".dWwWWd.", ".dWWWWd.", ".dWWWWd.", ".dWWWwd.", ".dWWWWd.", ".dWWWWd.", ".dWwWWd.",
        ".dWWWWd.", ".dWWWWd.", ".dWWwWd.", ".dWWWWd.", ".dWWWWd.", ".dWwWWd.", ".dWWWWd.",
        ".dWWWWd.", ".dWWWwd.", ".dWWWWd.", ".dWWWWd.", ".dWwWWd.", ".dWWWWd.", ".dWWWWd.",
        ".dWWwWd.", ".dWWWWd.", ".dWWWWd.", ".dWwWWd.", ".dWWWWd.", ".dWWWWd.", ".dWWWWd.",
        ".dWWWWd.", ".dWWWWd.", ".dWWWWd.", ".dWWWWd.",
        "...dd...",
        "..oooo..",
        ".oOOOOo.",
        ".oOhhOo.",
        "..oooo..",
    ]
    return sprite(rows, {
        "o": rgba("#4A2C14"), "O": rgba("#8A5A2B"), "h": rgba("#C08A4E"),
        "d": rgba("#3A2210"), "W": rgba("#7A4E26"), "w": rgba("#5E3A1A"),
    })


# ------------------------------------------------------------------ icons

def bell() -> Image.Image:
    rows = [
        "...##...",
        "..#++#..",
        ".#++++#.",
        ".#++++#.",
        ".#++++#.",
        "#++++++#",
        "########",
        "...##...",
    ]
    return sprite(rows, {"#": rgba("#2A2620"), "+": rgba("#D8D2C2")})


def anchor() -> Image.Image:
    rows = [
        "...#...",
        "..#.#..",
        "...#...",
        ".#####.",
        "...#...",
        "...#...",
        "...#...",
        "#..#..#",
        ".#.#.#.",
        "..###..",
    ]
    return sprite(rows, {"#": rgba("#CFC3A6")})


# ------------------------------------------------------------------ season sigils (day card)
# 12x12, dark outline. Drawn white-ish so the day card can show them as they are on any cloth.

def sigil_stormtide() -> Image.Image:
    """A curling wave."""
    rows = [
        "....####....",
        "..##++++##..",
        ".#++####++#.",
        "#++#....#+#.",
        "#+#..##.#+#.",
        "#+#.#++##+#.",
        "#++#+##++#..",
        ".#++++++#...",
        "..######..##",
        "##.......#+#",
        "#+########+#",
        "############",
    ]
    return sprite(rows, {"#": rgba("#0E2236"), "+": rgba("#DCEBFA")})


def sigil_goldsun() -> Image.Image:
    """A rayed sun."""
    rows = [
        ".....##.....",
        "..#..##..#..",
        "...#....#...",
        "....####....",
        "...#++++#...",
        "##.#++++#.##",
        "##.#++++#.##",
        "...#++++#...",
        "....####....",
        "...#....#...",
        "..#..##..#..",
        ".....##.....",
    ]
    return sprite(rows, {"#": rgba("#4A3208"), "+": rgba("#FFF2B0")})


def sigil_veilfrost() -> Image.Image:
    """A crescent moon with a star."""
    rows = [
        "...####.....",
        "..#++++#..#.",
        ".#++###..#+#",
        "#++#......#.",
        "#+#.........",
        "#+#.........",
        "#+#.........",
        "#++#........",
        ".#++###...#.",
        "..#++++####.",
        "...######...",
        "............",
    ]
    return sprite(rows, {"#": rgba("#1E1030"), "+": rgba("#EDE2FF")})


def sigil_holiday() -> Image.Image:
    """A foaming tankard."""
    rows = [
        "..######....",
        ".#oooooo#...",
        "#oooooooo#..",
        "#########...",
        "#++++++#.##.",
        "#++++++##+#.",
        "#++++++#.+#.",
        "#++++++#.+#.",
        "#++++++##+#.",
        "#++++++#.##.",
        "########....",
        "............",
    ]
    return sprite(rows, {"#": rgba("#3A1C08"), "+": rgba("#F2B65A"), "o": rgba("#FFF8EC")})


# ------------------------------------------------------------------ tavern emblems (16x16)

def emblem_tankard() -> Image.Image:
    """A foaming tankard of ale."""
    rows = [
        "................",
        "...#########....",
        "..#ooooooooo#...",
        "..#ooooooooo#...",
        "..###########...",
        "..#+=++=++=+#.#.",
        "..#+=++=++=+###.",
        "..#+=++=++=+#.#.",
        "..#+=++=++=+#.#.",
        "..#+=++=++=+#.#.",
        "..#+=++=++=+###.",
        "..#+++++++++#...",
        "..#+++++++++#...",
        "..###########...",
        "................",
        "................",
    ]
    return sprite(rows, {"#": rgba("#2E1A0C"), "o": rgba("#FFF6E0"), "+": rgba("#E2A13C"), "=": rgba("#F7CF72")})


def emblem_bottle() -> Image.Image:
    """A corked bottle with a label."""
    rows = [
        ".......##.......",
        "......#cc#......",
        ".......##.......",
        "......#++#......",
        "......#++#......",
        ".....#++++#.....",
        "....#++++++#....",
        "....#+=++++#....",
        "....#+=++++#....",
        "....#oooooo#....",
        "....#oooooo#....",
        "....#oooooo#....",
        "....#++++++#....",
        "....#++++++#....",
        "....########....",
        "................",
    ]
    return sprite(rows, {"#": rgba("#10220E"), "c": rgba("#9C6B3A"), "+": rgba("#3E8E4A"), "=": rgba("#A6E6AE"), "o": rgba("#E8D9B0")})


def emblem_dice() -> Image.Image:
    """Two dice, one tumbling."""
    rows = [
        "................",
        ".#######........",
        ".#wwwww#........",
        ".#wpwww#........",
        ".#wwpww#........",
        ".#wwwpw#........",
        ".#wwwww#........",
        ".#######.######.",
        "........#wwwww#.",
        "........#pwwwp#.",
        "........#wwpww#.",
        "........#pwwwp#.",
        "........#wwwww#.",
        "........#######.",
        "................",
        "................",
    ]
    return sprite(rows, {"#": rgba("#1A1A1A"), "w": rgba("#F2EEE4"), "p": rgba("#A3201A")})


def emblem_skull() -> Image.Image:
    """A bone-white skull."""
    rows = [
        "................",
        "....########....",
        "...#wwwwwwww#...",
        "..#wwwwwwwwww#..",
        "..#wwwwwwwwww#..",
        "..#w###ww###w#..",
        "..#w###ww###w#..",
        "..#wwwwwwwwww#..",
        "...#wwww#www#...",
        "....#wwwwww#....",
        "....#w#w#w#.....",
        "....#######.....",
        "................",
        "................",
        "................",
        "................",
    ]
    return sprite(rows, {"#": rgba("#241A12"), "w": rgba("#EDE4CF")})


def outlined(rows: list[str], palette: dict, outline: str = "#1E140A") -> Image.Image:
    """A 16x16 sprite from fill rows, with a 1px dark outline added round it like a Minecraft item."""
    im = sprite(rows, palette)
    w, h = im.size
    edge = rgba(outline)
    solid = {(x, y) for y in range(h) for x in range(w) if im.getpixel((x, y))[3]}
    for y in range(h):
        for x in range(w):
            if (x, y) not in solid and any((x + dx, y + dy) in solid for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                im.putpixel((x, y), edge)
    return im


def pad16(rows: list[str]) -> list[str]:
    rows = [r.ljust(16, ".")[:16] for r in rows]
    return (rows + ["." * 16] * 16)[:16]


def emblem_lion() -> Image.Image:
    """A lion rampant, the sign-painter's favourite."""
    rows = pad16([
        "................",
        "....mmm.........",
        "...mmmmm........",
        "..mmbbbmm.......",
        "..mmbebbm.......",
        "...mbbbbr.......",
        "...mmbbb........",
        "..mmbbbbb..b....",
        ".bb.bbbbbb.bb...",
        ".b..bbbbbb..b...",
        "....bbbbbbbbb...",
        "....bb..bbb.....",
        "...bb....bb.....",
        "..bb......bb....",
    ])
    return outlined(rows, {"m": rgba("#A8641C"), "b": rgba("#E2B04A"), "e": rgba("#2A1A06"), "r": rgba("#C0392B")})


def emblem_hog() -> Image.Image:
    """A hog's head, for The Hogs Hog and the like."""
    rows = pad16([
        "................",
        "................",
        "...p......p.....",
        "..ppp....ppp....",
        "..pppppppppp....",
        ".pppppppppppp...",
        ".pppeppppeppp...",
        ".pppppppppppp...",
        ".ppppnnnnnpppp..",
        "..pppnenennppp..",
        "...ppnnnnnnpp...",
        "....pppppppp....",
        ".....pppppp.....",
    ])
    return outlined(rows, {"p": rgba("#E8A6A0"), "n": rgba("#C97670"), "e": rgba("#2A1414")})


def emblem_kraken() -> Image.Image:
    """A kraken rising."""
    rows = pad16([
        "................",
        ".....kkkkk......",
        "....kkkkkkk.....",
        "...kkkkkkkkk....",
        "...kkekkkekk....",
        "...kkkkkkkkk....",
        "....kkkkkkk.....",
        "...k.kk.kk.k....",
        "..k..k..k..k....",
        "..k.k...k.k.k...",
        ".k..k..k..k..k..",
        ".k.k...k...k.k..",
        "..k....k....k...",
    ])
    return outlined(rows, {"k": rgba("#A8445E"), "e": rgba("#F2E86A")})


def emblem_ship() -> Image.Image:
    """A three-cornered sail on a hull."""
    rows = pad16([
        "................",
        ".......m........",
        "......wm........",
        ".....wwmw.......",
        "....wwwmww......",
        "...wwwwmwww.....",
        "..wwwwwmwwww....",
        ".......m........",
        ".hhhhhhhhhhhhh..",
        "..hhhhhhhhhhh...",
        "...hhhhhhhhh....",
        "..ss.ss.ss.ss...",
    ])
    return outlined(rows, {"m": rgba("#6A4422"), "w": rgba("#F2EEE0"), "h": rgba("#8A5A2E"), "s": rgba("#4A8CC8")})


def emblem_crown() -> Image.Image:
    """A king's crown."""
    rows = pad16([
        "................",
        "................",
        "................",
        "..g....g....g...",
        "..gg..ggg..gg...",
        "..ggggggggggg...",
        "..ggrgggbgggr...",
        "..ggggggggggg...",
        "..yyyyyyyyyyy...",
        "..ggggggggggg...",
    ])
    return outlined(rows, {"g": rgba("#F2C14E"), "y": rgba("#B8862A"), "r": rgba("#C0392B"), "b": rgba("#3A6AC8")})


def emblem_swords() -> Image.Image:
    """Two crossed cutlasses."""
    rows = pad16([
        "................",
        ".s............s.",
        "..s..........s..",
        "...s........s...",
        "....s......s....",
        ".....s....s.....",
        "......s..s......",
        ".......ss.......",
        ".......ss.......",
        "......h..h......",
        ".....g....g.....",
        "....hh....hh....",
        "...h........h...",
    ])
    return outlined(rows, {"s": rgba("#D8DCE4"), "h": rgba("#6A4422"), "g": rgba("#E2B04A")})


def emblem_fish() -> Image.Image:
    """A fish, for the dockside taverns."""
    rows = pad16([
        "................",
        "................",
        "................",
        "................",
        ".....ffff.......",
        "...ffffffff...t.",
        "..fefffffffft.t.",
        ".ffffllllllffttt",
        "..ffffffffffft.t",
        "...ffffffff...t.",
        ".....ffff.......",
    ])
    return outlined(rows, {"f": rgba("#6AA8C8"), "l": rgba("#B8E0F0"), "e": rgba("#1A1A1A"), "t": rgba("#4A88A8")})


def emblem_hop() -> Image.Image:
    """A hop cone with its leaf."""
    rows = pad16([
        "................",
        ".......s........",
        "......ss.LL.....",
        ".....hhhLLLL....",
        "....hHhhhLL.....",
        "....hhHhhh......",
        "...hHhhHhhh.....",
        "...hhhHhhhh.....",
        "....hHhhHh......",
        "....hhhHhh......",
        ".....hHhh.......",
        "......hh........",
    ])
    return outlined(rows, {"s": rgba("#5A3A1C"), "h": rgba("#8CC84A"), "H": rgba("#5E9A2E"), "L": rgba("#3E7A28")})


def emblem_barrel() -> Image.Image:
    """A barrel, side on."""
    rows = pad16([
        "................",
        "....wwwwwww.....",
        "...wwwwwwwww....",
        "...iiiiiiiii....",
        "..wwWwwWwwWww...",
        "..wwWwwWwwWww...",
        "..iiiiiiiiiii...",
        "..wwWwwWwwWww...",
        "..wwWwwWwwWww...",
        "...iiiiiiiii....",
        "...wwwwwwwww....",
        "....wwwwwww.....",
    ])
    return outlined(rows, {"w": rgba("#A8743C"), "W": rgba("#7A5228"), "i": rgba("#6E6E78")})


def emblem_goblet() -> Image.Image:
    """A goblet of red wine."""
    rows = pad16([
        "................",
        "................",
        "....ggggggg.....",
        "....grrrrrg.....",
        "....grrrrrg.....",
        ".....grrrg......",
        "......ggg.......",
        ".......g........",
        ".......g........",
        "......ggg.......",
        ".....ggggg......",
    ])
    return outlined(rows, {"g": rgba("#E2C66A"), "r": rgba("#9E1E2E")})


def lantern() -> Image.Image:
    """A hanging iron lantern with a warm flame, 8x12."""
    rows = [
        "...##...",
        "...#....",
        "..####..",
        ".#oooo#.",
        ".#oyyo#.",
        ".#oyyo#.",
        ".#oooo#.",
        ".######.",
        "........",
    ]
    rows = [r for r in rows] + ["........"] * 3
    return sprite(rows[:12], {"#": rgba("#2E2A2A"), "o": rgba("#F0A030"), "y": rgba("#FFE89A")})


# ------------------------------------------------------------------ New Haven

def amethyst_cluster() -> Image.Image:
    """Amethyst crystals of three heights, lit from the left. 14x18, for the left of the name."""
    im = Image.new("RGBA", (14, 18))
    edge, dark, mid, light, glint = rgba("#160A28"), rgba("#5A3290"), rgba("#9A6AD8"), rgba("#D9C2FF"), rgba("#FFFFFF")
    for x0, w, top in ((1, 4, 6), (5, 5, 1), (10, 3, 9)):
        for x in range(x0, x0 + w):
            tip = top + abs(x - (x0 + (w - 1) / 2)) * 1.2
            for y in range(int(tip), 18):
                c = light if x == x0 else dark if x == x0 + w - 1 else mid
                im.putpixel((x, y), c)
            im.putpixel((x, int(tip)), edge if x in (x0, x0 + w - 1) else light)
        im.putpixel((x0 + 1, top + 3), glint)
    for x in range(14):
        if im.getpixel((x, 17))[3]:
            im.putpixel((x, 17), edge)
    return im


def aether_stars() -> Image.Image:
    """A loose band of tiny stars and two four-point glints, 96x14."""
    rng = random.Random(41)
    im = Image.new("RGBA", (96, 14))
    for _ in range(26):
        x, y = rng.randrange(96), rng.randrange(14)
        im.putpixel((x, y), rgba("#F4ECFF", rng.choice((140, 200, 255))))
    for cx, cy in ((22, 6), (73, 8)):
        for d in (-2, -1, 1, 2):
            im.putpixel((cx + d, cy), rgba("#D9C2FF", 220))
            im.putpixel((cx, cy + d), rgba("#D9C2FF", 220))
        im.putpixel((cx, cy), rgba("#FFFFFF"))
    return im


def sprite(rows: list[str], palette: dict) -> Image.Image:
    im = Image.new("RGBA", (len(rows[0]), len(rows)))
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch in palette:
                im.putpixel((x, y), palette[ch])
    return im


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    textures = {
        "hop_vine": hop_vine(),
        "driftwood": driftwood(),
        "splatter_a": splatter(3),
        "splatter_b": splatter(9),
        "brush_swipe": brush_swipe(),
        "seal": seal(),
        "mist": mist(),
        "bell": bell(),
        "anchor": anchor(),
        "scroll_paper": scroll_paper(),
        "scroll_roller": scroll_roller(),
        "sigil_stormtide": sigil_stormtide(),
        "sigil_goldsun": sigil_goldsun(),
        "sigil_veilfrost": sigil_veilfrost(),
        "sigil_holiday": sigil_holiday(),
        "emblem_tankard": emblem_tankard(),
        "emblem_bottle": emblem_bottle(),
        "emblem_dice": emblem_dice(),
        "emblem_skull": emblem_skull(),
        "emblem_lion": emblem_lion(),
        "emblem_hog": emblem_hog(),
        "emblem_kraken": emblem_kraken(),
        "emblem_ship": emblem_ship(),
        "emblem_crown": emblem_crown(),
        "emblem_swords": emblem_swords(),
        "emblem_fish": emblem_fish(),
        "emblem_hop": emblem_hop(),
        "emblem_barrel": emblem_barrel(),
        "emblem_goblet": emblem_goblet(),
        "lantern": lantern(),
        # doubled, so its pixels match the chunky 2x lettering beside the big town name
        "amethyst_cluster_l": amethyst_cluster().resize((28, 36), Image.NEAREST),
        "amethyst_cluster_r": amethyst_cluster().transpose(Image.FLIP_LEFT_RIGHT).resize((28, 36), Image.NEAREST),
        "aether_stars": aether_stars(),
    }
    for name, im in textures.items():
        im.save(OUT / f"{name}.png")
        print(f"{name}.png {im.size}")


if __name__ == "__main__":
    main()
