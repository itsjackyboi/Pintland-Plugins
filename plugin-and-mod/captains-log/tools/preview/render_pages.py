"""Render Captain's Log mockups to 1920x1080 PNGs.

Reads the same files the real system uses:
  * fonts, textures and font JSONs from the asset bundle the plugin streams to the mod
  * layout.yml and templates.yml from the plugin's resources
  * sample player data from tools/preview/sample_log.json

Composition copies how Minecraft draws a GUI screen at GUI scale 4 (the "Auto"
scale at 1920x1080): textures are drawn 1 texel = 1 GUI pixel and blown up with
nearest-neighbour, TTF text is rasterised at screen resolution (oversample),
and cosmetic effect overlays are composited last, on top of the text, so the
text underneath is never changed.

Usage (from the "Pintland Captains Log" folder):
  python tools/preview/render_pages.py
"""
from __future__ import annotations

import json
import math
import random
from dataclasses import dataclass
from pathlib import Path

import numpy as np
import yaml
from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parents[2]
RES = ROOT / "pintland-log-server/src/main/resources"
BUNDLE = RES / "bundle/assets/pintland_log"
OUT = ROOT / "mockups/out"
BACKGROUNDS = ROOT / "mockups/backgrounds"

SCALE = 4
SW, SH = 1920, 1080
GW, GH = SW // SCALE, SH // SCALE

LAYOUT = yaml.safe_load((RES / "layout.yml").read_text("utf-8"))
DATA = json.loads((ROOT / "tools/preview/sample_log.json").read_text("utf-8"))
COL = LAYOUT["colors"]
BOOK = LAYOUT["book"]


# ------------------------------------------------------------------ assets

def hexc(h: str, a: int = 255) -> tuple[int, int, int, int]:
    h = h.lstrip("#")
    return int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), a


def tex(ident: str) -> Image.Image:
    _, path = ident.split(":")
    return Image.open(BUNDLE / "textures" / f"{path}.png").convert("RGBA")


def tint(img: Image.Image, color: tuple) -> Image.Image:
    solid = Image.new("RGBA", img.size, color[:3] + (255,))
    out = ImageChops.multiply(img, solid)
    out.putalpha(img.getchannel("A"))
    return out


@dataclass
class Font:
    font: ImageFont.FreeTypeFont
    size: float  # GUI pixels (Minecraft font-provider "size")

    @property
    def line(self) -> float:
        return self.size + 1.5

    def width(self, s: str) -> float:
        return self.font.getlength(s) / SCALE


_font_cache: dict[tuple, Font] = {}


def font(ident: str, mult: float = 1.0) -> Font:
    key = (ident, mult)
    if key not in _font_cache:
        _, path = ident.split(":")
        spec = json.loads((BUNDLE / "font" / f"{path}.json").read_text("utf-8"))
        ttf = next(p for p in spec["providers"] if p["type"] == "ttf")
        size = ttf["size"] * mult
        file = ttf["file"].split(":")[1]
        _font_cache[key] = Font(ImageFont.truetype(str(BUNDLE / "font" / file), round(size * SCALE)), size)
    return _font_cache[key]


def hand(hid: str | None = None, mult: float = 1.0) -> Font:
    hid = hid or DATA.get("hand") or LAYOUT["fonts"]["default-hand"]
    entry = next(h for h in LAYOUT["fonts"]["hands"] if h["id"] == hid)
    return font(entry["font"], mult)


LABEL = lambda mult=1.0: font(LAYOUT["fonts"]["label"], mult)  # noqa: E731


# ------------------------------------------------------------------ screen

class Screen:
    """Three layers, like Minecraft: GUI textures, text, then overlays."""

    def __init__(self, background: str = "tavern.webp"):
        bg = Image.open(BACKGROUNDS / background).convert("RGB").resize((SW, SH), Image.Resampling.LANCZOS)
        bg = bg.filter(ImageFilter.GaussianBlur(8))
        self.bg = Image.eval(bg, lambda v: int(v * 0.42)).convert("RGBA")  # menu background dim
        self.gui = Image.new("RGBA", (GW, GH), (0, 0, 0, 0))
        self.text = Image.new("RGBA", (SW, SH), (0, 0, 0, 0))
        self.over = Image.new("RGBA", (GW, GH), (0, 0, 0, 0))
        self.td = ImageDraw.Draw(self.text)

    def blit(self, img: Image.Image, x: float, y: float, layer: str = "gui") -> None:
        getattr(self, layer).alpha_composite(img, (int(round(x)), int(round(y))))

    def nine(self, img: Image.Image, x: int, y: int, w: int, h: int, b: int = 3) -> None:
        out = Image.new("RGBA", (w, h))
        iw, ih = img.size
        cols = [(0, b, 0, b), (b, iw - b, b, w - b), (iw - b, iw, w - b, w)]
        rows = [(0, b, 0, b), (b, ih - b, b, h - b), (ih - b, ih, h - b, h)]
        for sx0, sx1, dx0, dx1 in cols:
            for sy0, sy1, dy0, dy1 in rows:
                piece = img.crop((sx0, sy0, sx1, sy1)).resize((dx1 - dx0, dy1 - dy0), Image.Resampling.NEAREST)
                out.paste(piece, (dx0, dy0))
        self.blit(out, x, y)

    def write(self, x: float, y: float, s: str, f: Font, color: tuple, shadow: tuple | None = None,
              anchor: str = "la") -> None:
        pos = (x * SCALE, y * SCALE)
        if shadow:
            self.td.text((pos[0] + SCALE * 0.75, pos[1] + SCALE * 0.75), s, font=f.font, fill=shadow, anchor=anchor)
        self.td.text(pos, s, font=f.font, fill=color, anchor=anchor)

    def finish(self, path: Path, caption: str | None = None) -> Image.Image:
        if caption:
            self.write(6, GH - 10, caption, LABEL(0.8), (235, 222, 190, 200), shadow=(0, 0, 0, 160))
        up = lambda im: im.resize((SW, SH), Image.Resampling.NEAREST)  # noqa: E731
        img = self.bg.copy()
        img.alpha_composite(up(self.gui))
        img.alpha_composite(self.text)
        img.alpha_composite(up(self.over))
        img = img.convert("RGB")
        path.parent.mkdir(parents=True, exist_ok=True)
        img.save(path)
        print("wrote", path.relative_to(ROOT))
        return img


def wrap(s: str, f: Font, width: float, first_width: float | None = None) -> list[str]:
    """Greedy word wrap. first_width leaves room on line 1 (for a timestamp)."""
    lines: list[str] = []
    for para in s.split("\n"):
        if not para.strip():
            lines.append("")
            continue
        cur = ""
        for word in para.split(" "):
            trial = f"{cur} {word}".strip()
            limit = first_width if (first_width and not lines) else width
            if f.width(trial) <= limit or not cur:
                cur = trial
            else:
                lines.append(cur)
                cur = word
        lines.append(cur)
    return lines


# ------------------------------------------------------------------ book frame

BX = (GW - BOOK["width"]) // 2
BY = (GH - BOOK["height"]) // 2 + 1


def page_rect(side: str) -> tuple[int, int, int, int]:
    p = BOOK["left-page" if side == "L" else "right-page"]
    return BX + p["x"], BY + p["y"], p["width"], p["height"]


def draw_book(scr: Screen, active: str, search: str = "") -> None:
    tm = BOOK["tab-marker"]
    tab_img = tex(tm["texture"])
    tabs = [t for t in LAYOUT["tabs"] if t.get("enabled", True)]
    # Tabs go behind the spread so they look tucked between the pages.
    for i, t in enumerate(tabs):
        on = t["id"] == active
        poke = tm["active-poke"] if on else tm["poke"]
        x = BX + BOOK["width"] - (tm["width"] - poke) - 2
        y = BY + tm["top"] + i * (tm["height"] + tm["gap"])
        col = hexc(t["color"])
        timg = tint(tab_img, col if on else tuple(int(c * 0.8) for c in col[:3]) + (255,))
        scr.blit(timg, x, y)
        ix = BX + BOOK["width"] + 1
        icon = tint(tex(t["icon"]), (242, 230, 200))
        scr.blit(icon, ix, y + 4)
        if on:
            scr.write(ix + 12, y + 4.5, t["title"], LABEL(), (246, 236, 210, 255), shadow=(30, 16, 8, 200))
    # Drop shadow, then the spread.
    shadow = Image.new("RGBA", (BOOK["width"] + 8, BOOK["height"] + 8), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle((4, 6, BOOK["width"] + 3, BOOK["height"] + 5), 6, fill=(0, 0, 0, 110))
    scr.blit(shadow.filter(ImageFilter.GaussianBlur(2)), BX - 4, BY - 3)
    scr.blit(tex(BOOK["spread-texture"]), BX, BY)
    # Ribbon bookmark hanging from the bottom edge of the right page.
    rib = tint(tex(BOOK["ribbon-texture"]), hexc("#7A1E1E")).crop((0, 8, 7, 52))
    scr.blit(rib, BX + 268, BY + BOOK["height"] - 5)
    # Search bar above the book.
    sw = 200
    sx, sy = (GW - sw) // 2, BY - 20
    scr.nine(tex("pintland_log:gui/field"), sx, sy, sw, 14)
    scr.blit(tint(tex("pintland_log:gui/icon_search"), hexc(COL["ink-faded"])), sx + 4, sy + 3)
    if search:
        scr.write(sx + 16, sy + 3.5, search, LABEL(), hexc(COL["ink"]))
        cw = LABEL().width(search)
        ImageDraw.Draw(scr.gui).line((sx + 17 + cw, sy + 3, sx + 17 + cw, sy + 10), fill=hexc(COL["ink"]))
    else:
        scr.write(sx + 16, sy + 3.5, "Search every tab...", LABEL(), hexc(COL["ink-faded"], 200))
    # Bottom bar: settings, page counter.
    by = BY + BOOK["height"] + 6
    scr.blit(tint(tex("pintland_log:gui/tool_settings"), (230, 214, 180)), BX + 2, by)
    scr.write(GW / 2, by + 0.5, "<   Pages 1 - 2 of 6   >", LABEL(), (230, 214, 180, 255), shadow=(0, 0, 0, 150), anchor="ma")


def rule(scr: Screen, x: float, y: float, w: float, color: tuple, dotted: bool = True) -> None:
    d = ImageDraw.Draw(scr.gui)
    for i in range(int(w)):
        if not dotted or i % 2 == 0:
            d.point((x + i, y), fill=color)


# ------------------------------------------------------------------ page flow

class Flow:
    """Lays content down the left page, then continues on the right page."""

    def __init__(self, scr: Screen, start_y: float = 0):
        self.scr = scr
        self.pages = [page_rect("L"), page_rect("R")]
        self.page = 0
        self.y = self.pages[0][1] + start_y

    @property
    def rect(self):
        return self.pages[self.page]

    def room(self, h: float) -> bool:
        x, y, w, ph = self.rect
        if self.y + h <= y + ph:
            return True
        if self.page + 1 < len(self.pages):
            self.page += 1
            self.y = self.pages[self.page][1]
            return True
        return False


def entry_style(etype: str) -> dict:
    return LAYOUT["entry-types"].get(etype, {})


def render_entries(flow: Flow, groups: list[dict], ink_fn=None) -> list[tuple]:
    """Draw dated groups of log entries. Returns positions for effect placement."""
    scr = flow.scr
    hf = hand()
    small = hand(mult=0.82)
    placed = []
    for g in groups:
        if not flow.room(small.line + 6):
            break
        x, _, w, _ = flow.rect
        for ln in wrap(g["date"], small, w):
            scr.write(x, flow.y, ln, small, hexc(COL["heading"]))
            flow.y += small.line
        flow.y += 1
        rule(scr, x, flow.y, w, hexc(COL["date-rule"]))
        flow.y += 4
        for e in g["entries"]:
            st = entry_style(e["type"])
            ink = hexc(COL["gm-ink"]) if st.get("style") == "gm" else hexc(COL["ink"])
            lines = wrap(e["text"], hf, w - 13, first_width=w - 13 - 20)
            need = hf.line * len(lines) + 3
            if not flow.room(need):
                return placed
            x, _, w, _ = flow.rect
            icon = tint(tex(st.get("icon", "pintland_log:gui/icon_log")), hexc(st.get("tint", COL["ink"])))
            scr.blit(icon, x, flow.y + 1)
            if st.get("style") == "gm":
                scr.write(x + 0.5, flow.y + 11, "GM", LABEL(0.75), hexc(COL["gm-ink"]))
            y0 = flow.y
            for ln in lines:
                if ink_fn:
                    ink_fn(x + 13, flow.y, ln, hf, ink)
                else:
                    scr.write(x + 13, flow.y, ln, hf, ink)
                flow.y += hf.line
            scr.write(x + w, y0 - 0.5, e["time"], LABEL(0.75), hexc(COL["ink-faded"], 220), anchor="ra")
            placed.append((e["type"], x, y0, w, flow.y - y0))
            flow.y += 3
        flow.y += 3
    return placed


def page_header(scr: Screen, side: str, title: str) -> float:
    x, y, w, _ = page_rect(side)
    f = hand(mult=1.25)
    scr.write(x + w / 2, y - 2, title, f, hexc(COL["heading"]), anchor="ma")
    return f.line + 1


# ------------------------------------------------------------------ sketch helpers

def pencil_sketch(src: Image.Image, w: int, h: int, strength: float = 0.55) -> Image.Image:
    """The 'sketch from life' filter: grayscale + edge detection, faint graphite."""
    g = src.convert("L")
    # crop to aspect
    ar = w / h
    sw, sh = g.size
    if sw / sh > ar:
        nw = int(sh * ar)
        g = g.crop(((sw - nw) // 2, 0, (sw - nw) // 2 + nw, sh))
    else:
        nh = int(sw / ar)
        g = g.crop((0, (sh - nh) // 2, sw, (sh - nh) // 2 + nh))
    g = g.resize((w, h), Image.Resampling.LANCZOS)
    a = np.asarray(g.filter(ImageFilter.GaussianBlur(0.7))).astype(np.float32)
    gx = np.zeros_like(a); gy = np.zeros_like(a)
    gx[:, 1:-1] = a[:, 2:] - a[:, :-2]
    gy[1:-1, :] = a[2:, :] - a[:-2, :]
    edges = np.clip(np.hypot(gx, gy) / 90.0, 0, 1)
    tone = np.clip((150 - a) / 150, 0, 1) * 0.35                  # light shading in dark areas
    hatch = ((np.add.outer(np.arange(h), np.arange(w)) % 4) == 0)  # diagonal hatching
    val = np.clip(edges + tone * hatch, 0, 1) * strength
    rgba = np.zeros((h, w, 4), np.uint8)
    rgba[..., :3] = (64, 56, 50)
    rgba[..., 3] = (val * 255).astype(np.uint8)
    return Image.fromarray(rgba, "RGBA")


def ink_stroke(scr: Screen, pts: list[tuple[float, float]], color: tuple, width: float, seed: int) -> None:
    rng = random.Random(seed)
    full = []
    for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
        n = max(2, int(math.hypot(x1 - x0, y1 - y0) * 2))
        for i in range(n):
            t = i / n
            full.append(((x0 + (x1 - x0) * t) * SCALE + rng.uniform(-0.6, 0.6),
                         (y0 + (y1 - y0) * t) * SCALE + rng.uniform(-0.6, 0.6)))
    full.append((pts[-1][0] * SCALE, pts[-1][1] * SCALE))
    scr.td.line(full, fill=color, width=int(width * SCALE), joint="curve")


def ellipse_pts(cx, cy, rx, ry, start=0.2, end=6.6, n=40):
    return [(cx + rx * math.cos(start + (end - start) * i / n), cy + ry * math.sin(start + (end - start) * i / n)) for i in range(n + 1)]


# ------------------------------------------------------------------ the mockups

def closed_book() -> Image.Image:
    scr = Screen()
    cover = tex(BOOK["cover-texture"])
    cx, cy = (GW - cover.width) // 2, (GH - cover.height) // 2
    sh = Image.new("RGBA", (cover.width + 10, cover.height + 10), (0, 0, 0, 0))
    ImageDraw.Draw(sh).rounded_rectangle((5, 7, cover.width + 4, cover.height + 6), 5, fill=(0, 0, 0, 120))
    scr.blit(sh.filter(ImageFilter.GaussianBlur(2)), cx - 5, cy - 4)
    scr.blit(cover, cx, cy)
    gold, dark = (232, 200, 120, 255), (30, 12, 6, 200)
    # Title panel on the cover texture is texels (16, 22) to (W-15, 50) at half size, so x 32..146, y 44..100.
    mid = cx + (32 + cover.width - 30) / 2
    scr.write(mid, cy + 47, "Captain's Log", hand("caveat", 1.75), gold, shadow=dark, anchor="ma")
    scr.write(mid, cy + 71, DATA["player"], hand("caveat", 1.05), (226, 192, 120, 255), shadow=dark, anchor="ma")
    scr.write(mid, cy + 85, "of the Pintland Isles", hand("caveat", 0.85), (200, 160, 96, 255), shadow=dark, anchor="ma")
    scr.write(GW / 2, cy + cover.height + 8, "J  to open      K  to save a quote", LABEL(), (230, 214, 180, 230), shadow=(0, 0, 0, 160), anchor="ma")
    return scr.finish(OUT / "01_closed_book.png", "Mockup: closed log book")


def log_tab(effect: str | None = None) -> Image.Image:
    scr = Screen()
    draw_book(scr, "log")
    flow = Flow(scr, page_header(scr, "L", "The Log"))
    ink_fn = None
    if effect == "nausea":
        def ink_fn(x, y, s, f, ink):
            # Render-time only: ghost copies drift a little, stored text untouched.
            for dx, dy, a in ((1.6, 0.4, 70), (-0.9, -0.3, 50)):
                scr.write(x + dx, y + dy, s, f, ink[:3] + (a,))
            scr.write(x, y, s, f, ink)
    placed = render_entries(flow, DATA["log"], ink_fn)
    if effect == "nausea":
        sm = tex("pintland_log:effect/smudge")
        for i, (_, x, y, w, h) in enumerate(placed[:4]):
            scr.blit(sm.resize((48, 24), Image.Resampling.NEAREST), x + 30 + (i * 23) % 60, y - 4, "over")
    elif effect == "water":
        stain = tex("pintland_log:effect/water").resize((96, 96), Image.Resampling.NEAREST)
        x, y = page_rect("L")[:2]
        scr.blit(stain, x + 30, y + 6, "over")
    elif effect == "blood":
        drops = tex("pintland_log:effect/blood")
        for t, x, y, w, h in placed:
            if t == "death":
                scr.blit(drops.resize((64, 64), Image.Resampling.NEAREST), x + w - 70, y - 22, "over")
                scr.blit(drops.transpose(Image.Transpose.ROTATE_90), x + 4, y + h - 10, "over")
    names = {None: ("02_log_tab.png", "Mockup: Log tab, newest first, grouped by Pintland date"),
             "nausea": ("07_effect_nausea.png", "Cosmetic effect: Nausea ink smudge. Stored text unchanged. Players can switch it off."),
             "water": ("08_effect_water.png", "Cosmetic effect: water stain after swimming. Stored text unchanged. Players can switch it off."),
             "blood": ("09_effect_blood.png", "Cosmetic effect: blood spots after heavy damage. Stored text unchanged. Players can switch it off.")}
    fn, cap = names[effect]
    return scr.finish(OUT / fn, cap)


def journal_page() -> Image.Image:
    scr = Screen()
    draw_book(scr, "journal")
    j = DATA["journal"]
    hf = hand()
    lx, ly, lw, lh = page_rect("L")
    scr.write(lx, ly - 2, "Hand: Ship's Clerk  v", LABEL(0.8), hexc(COL["ink-faded"]))
    scr.write(lx + lw, ly - 2, "Saved", LABEL(0.8), hexc("#2F5A3A"), anchor="ra")
    y = ly + 9
    for ln in wrap(j["title"], hand(mult=1.2), lw):
        scr.write(lx, y, ln, hand(mult=1.2), hexc(COL["heading"]))
        y += hand(mult=1.2).line
    for ln in wrap(j["date"], hand(mult=0.8), lw):
        scr.write(lx, y, ln, hand(mult=0.8), hexc(COL["ink-faded"]))
        y += hand(mult=0.8).line
    y += 3
    lines = wrap(j["text"], hf, lw)
    flow = Flow(scr)
    flow.y = y
    last = None
    sel_word = "Shanty Town flats"
    for ln in lines:
        if not flow.room(hf.line):
            break
        x = flow.rect[0]
        if sel_word in ln:  # show a text selection
            pre = ln[: ln.index(sel_word)]
            sx0 = x + hf.width(pre)
            ImageDraw.Draw(scr.gui).rectangle((sx0, flow.y + 1, sx0 + hf.width(sel_word), flow.y + hf.size + 1), fill=(150, 180, 210, 150))
        scr.write(x, flow.y, ln, hf, hexc(COL["ink"]))
        last = (x + hf.width(ln), flow.y)
        flow.y += hf.line
    if last:  # caret
        ImageDraw.Draw(scr.gui).line((last[0] + 1, last[1] + 1, last[0] + 1, last[1] + hf.size + 1), fill=hexc(COL["ink"]))
    for side, n in (("L", "3"), ("R", "4")):
        x, y0, w, h = page_rect(side)
        scr.write(x + w / 2, y0 + h + 1, n, LABEL(0.8), hexc(COL["ink-faded"]), anchor="ma")
    rx, ry, rw, rh = page_rect("R")
    scr.write(rx + rw, ry + rh + 1, "1,204 / 20,000", LABEL(0.7), hexc(COL["ink-faded"], 200), anchor="ra")
    return scr.finish(OUT / "03_journal_page.png", "Mockup: Journal, free writing with cursor and selection, autosaves")


def sketches_page() -> Image.Image:
    scr = Screen()
    draw_book(scr, "sketches")
    lx, ly, lw, lh = page_rect("L")
    slot = tex("pintland_log:gui/slot")
    ink = hexc(COL["ink"])
    tools_r1 = ["icon_journal", "tool_charcoal", "tool_eraser", "size1", "size2", "size3", "tool_camera"]
    tools_r2 = ["#2A1A10", "#5A3A1E", "#8C1E14", "#1F3F6B", "tool_undo", "tool_redo", "tool_clear"]
    for r, row in enumerate((tools_r1, tools_r2)):
        for i, t in enumerate(row):
            x, y = lx + i * 19 + 2, ly + r * 19
            scr.nine(slot, x, y, 17, 17)
            if (r, i) in ((0, 0), (1, 0), (0, 4)):
                ImageDraw.Draw(scr.gui).rectangle((x, y, x + 16, y + 16), outline=hexc(COL["heading"]))
            if t.startswith("#"):
                ImageDraw.Draw(scr.gui).rectangle((x + 4, y + 4, x + 12, y + 12), fill=hexc(t))
            elif t.startswith("size"):
                rr = int(t[-1])
                ImageDraw.Draw(scr.gui).ellipse((x + 8 - rr, y + 8 - rr, x + 8 + rr, y + 8 + rr), fill=ink)
            else:
                scr.blit(tint(tex(f"pintland_log:gui/{t}"), ink), x + 4, y + 4)
    y = ly + 42
    f = hand(mult=0.85)
    scr.write(lx, y, "Layers", hand(mult=1.0), hexc(COL["heading"])); y += 12
    for name, eye in (("Sketch from life (faint)", True), ("My own strokes", True)):
        scr.blit(tint(tex("pintland_log:gui/tool_layer"), ink), lx, y + 1)
        scr.write(lx + 13, y, name, f, ink); y += f.line
    scr.write(lx, y + 2, "Attached to: Places, Aleforge", f, hexc(COL["ink-faded"])); y += f.line + 8
    scr.write(lx, y, "Other sketches", hand(mult=1.0), hexc(COL["heading"])); y += 12
    src = Image.open(BACKGROUNDS / "tavern.webp")
    for i, s in enumerate(DATA["sketches"]):
        tx = lx + i * 70
        scr.nine(slot, tx, y, 64, 44)
        thumb = pencil_sketch(Image.open(BACKGROUNDS / ("aleforge.png" if i == 0 else "tavern.webp")), 60, 40, 0.8)
        scr.blit(thumb, tx + 2, y + 2)
        for k, ln in enumerate(wrap(s["title"], hand(mult=0.7), 64)[:2]):
            scr.write(tx, y + 46 + k * hand(mult=0.7).line, ln, hand(mult=0.7), ink)
    # Right page: the canvas, with the sketch-from-life layer and the player's strokes.
    rx, ry, rw, rh = page_rect("R")
    scr.write(rx + rw / 2, ry - 2, DATA["sketches"][0]["title"], hand(mult=1.0), hexc(COL["heading"]), anchor="ma")
    cy0 = ry + 13
    ch = rh - 16
    life = pencil_sketch(Image.open(BACKGROUNDS / "aleforge.png"), rw * 2, ch * 2, 0.5)
    life_up = life.resize((rw * SCALE, ch * SCALE), Image.Resampling.NEAREST)
    scr.text.alpha_composite(life_up, (rx * SCALE, cy0 * SCALE))
    sepia = hexc("#3A2414")
    ink_stroke(scr, ellipse_pts(rx + 92, cy0 + 70, 22, 14), sepia, 0.9, 1)
    ink_stroke(scr, [(rx + 40, cy0 + 120), (rx + 58, cy0 + 100), (rx + 70, cy0 + 82)], sepia, 0.9, 2)
    ink_stroke(scr, [(rx + 63, cy0 + 84), (rx + 70, cy0 + 82), (rx + 70, cy0 + 90)], sepia, 0.9, 3)
    ink_stroke(scr, [(rx + 10, cy0 + 30), (rx + 30, cy0 + 22), (rx + 52, cy0 + 26), (rx + 76, cy0 + 18)], hexc("#8C1E14"), 0.7, 4)
    scr.write(rx + 6, cy0 + 124, "barrel went this way?", hand("caveat", 1.0), sepia)
    return scr.finish(OUT / "04_sketches_page.png", "Mockup: Sketches. Pen, charcoal, inks, sizes, eraser, undo/redo, clear, sketch from life")


def places_tab() -> Image.Image:
    scr = Screen()
    draw_book(scr, "places")
    flow = Flow(scr, page_header(scr, "L", "Places"))
    hf = hand(mult=0.95)
    small = hand(mult=0.75)
    slot = tex("pintland_log:gui/slot")
    for i, p in enumerate(DATA["places"][:6]):
        x, _, w, _ = flow.rect
        if not flow.room(25):
            break
        y = flow.y
        scr.write(x, y, p["name"], hf, hexc(COL["heading"]))
        first = wrap("First visit " + p["first"], small, w - 30)[0]  # one line, clear of the sketch slot
        scr.write(x, y + hf.line - 1, first, small, hexc(COL["ink-faded"]))
        scr.write(x, y + hf.line + small.line - 1.5, p["coords"], LABEL(0.65), hexc(COL["ink-faded"], 200))
        sx = x + w - 26
        scr.nine(slot, sx, y + 1, 26, 20)
        if p["sketch"]:
            scr.blit(pencil_sketch(Image.open(BACKGROUNDS / "aleforge.png"), 22, 16, 0.9), sx + 2, y + 3)
        else:
            scr.write(sx + 13, y + 6, "+", LABEL(), hexc(COL["ink-faded"]), anchor="ma")
        flow.y = y + 26
    # Right page: today's route map.
    rx, ry, rw, rh = page_rect("R")
    scr.write(rx + rw / 2, ry - 2, "Route, Mooringday", hand(mult=1.1), hexc(COL["heading"]), anchor="ma")
    scr.write(rx + rw / 2, ry + 12, "12th Keg of Goldsun", small, hexc(COL["ink-faded"]), anchor="ma")
    rng = random.Random(466)
    stops = [(rx + 20, ry + 150, "Sackbeard's"), (rx + 38, ry + 108, "Aleforge"), (rx + 96, ry + 72, None),
             (rx + 112, ry + 40, "Rum Ridge")]
    pts = []
    for (x0, y0, _), (x1, y1, _) in zip(stops, stops[1:]):
        for i in range(12):
            t = i / 12
            pts.append((x0 + (x1 - x0) * t + rng.uniform(-4, 4), y0 + (y1 - y0) * t + rng.uniform(-3, 3)))
    pts.append(stops[-1][:2])
    ink = hexc(COL["ink"], 230)
    for k, (a, b) in enumerate(zip(pts, pts[1:])):
        if k % 2 == 0:  # dashed, like a hand-drawn track
            ink_stroke(scr, [a, b], ink, 0.8, k)
    for x, y, name in stops:
        ink_stroke(scr, [(x - 3, y - 3), (x + 3, y + 3)], hexc(COL["heading"]), 0.9, int(x))
        ink_stroke(scr, [(x - 3, y + 3), (x + 3, y - 3)], hexc(COL["heading"]), 0.9, int(y))
        if name:
            scr.write(x + 6, y - 4, name, hand("kalam", 0.75), hexc(COL["ink"]))
    skull = tint(tex("pintland_log:gui/icon_skull"), hexc("#6E1A12"))
    scr.blit(skull, stops[-1][0] - 4, stops[-1][1] + 6)
    # Compass rose.
    cx, cy = rx + rw - 18, ry + rh - 26
    for ang, ln in ((0, 10), (math.pi / 2, 7), (math.pi, 7), (3 * math.pi / 2, 7)):
        ink_stroke(scr, [(cx, cy), (cx + ln * math.sin(ang), cy - ln * math.cos(ang))], ink, 0.6, 9)
    scr.write(cx, cy - 20, "N", LABEL(0.7), hexc(COL["ink"]), anchor="ma")
    scr.write(rx, ry + rh - 2, "Tracking: on", LABEL(0.7), hexc(COL["ink-faded"]))
    return scr.finish(OUT / "05_places_tab.png", "Mockup: Places, first visits with sketch slots, and today's route map")


def quotes_tab() -> Image.Image:
    scr = Screen()
    draw_book(scr, "quotes")
    flow = Flow(scr, page_header(scr, "L", "Quotes"))
    hf = hand()
    small = hand(mult=0.75)
    qicon = tint(tex("pintland_log:gui/icon_quote"), hexc(COL["ink-faded"]))
    for q in DATA["quotes"]:
        x, _, w, _ = flow.rect
        lines = wrap(q["text"], hf, w - 12)
        if not flow.room(hf.line * len(lines) + small.line * 2 + 6):
            break
        x, _, w, _ = flow.rect
        scr.blit(qicon, x, flow.y + 1)
        for ln in lines:
            scr.write(x + 12, flow.y, ln, hf, hexc(COL["ink"]))
            flow.y += hf.line
        scr.write(x + w, flow.y, q["who"], hand(mult=0.85), hexc(COL["heading"]), anchor="ra")
        flow.y += small.line + 1
        scr.write(x + w, flow.y, f"at {q['where']}, {q['date']}", small, hexc(COL["ink-faded"]), anchor="ra")
        flow.y += small.line + 6
        rule(scr, x + 30, flow.y - 3, w - 60, hexc(COL["date-rule"]))
    rx, ry, rw, rh = page_rect("R")
    scr.write(rx + rw / 2, ry + rh - 8, "K  saves a line from chat", LABEL(0.75), hexc(COL["ink-faded"]), anchor="ma")
    return scr.finish(OUT / "06_quotes_tab.png", "Mockup: Quotes, saved word for word with who, where and when")


def contact_sheet(images: list[Image.Image]) -> None:
    cols, tw = 3, 620
    th = int(tw * SH / SW)
    rows = math.ceil(len(images) / cols)
    sheet = Image.new("RGB", (cols * tw + (cols + 1) * 10, rows * th + (rows + 1) * 10), (24, 18, 14))
    for i, im in enumerate(images):
        sheet.paste(im.resize((tw, th), Image.Resampling.LANCZOS), (10 + (i % cols) * (tw + 10), 10 + (i // cols) * (th + 10)))
    sheet.save(OUT / "00_contact_sheet.png")
    print("wrote", (OUT / "00_contact_sheet.png").relative_to(ROOT))


def main() -> None:
    imgs = [closed_book(), log_tab(), journal_page(), sketches_page(), places_tab(), quotes_tab(),
            log_tab("nausea"), log_tab("water"), log_tab("blood")]
    contact_sheet(imgs)


if __name__ == "__main__":
    main()
