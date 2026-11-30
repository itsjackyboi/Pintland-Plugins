"""Contact sheet of handwriting font candidates, rendered the way Minecraft draws
a TTF font provider at GUI scale 3: glyphs rasterised at (size * scale) pixels
with oversample matching the GUI scale, so text is smooth at screen resolution.

Usage (from the "Pintland Captains Log" folder):
  python tools/preview/font_sheet.py
"""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[2]
FONTS = ROOT / "assets-src/fonts"
OUT = ROOT / "mockups/out/00_font_candidates.png"

SCALE = 3
CANDIDATES = [
    # file stem, label, GUI size (Minecraft "size" in the font provider)
    ("kalam", "Kalam", 9),
    ("patrickhand", "Patrick Hand", 10),
    ("caveat", "Caveat", 11),
    ("cedarville", "Cedarville Cursive", 10),
    ("imfell", "IM Fell English", 10),
    ("shadows", "Shadows Into Light", 10),
    ("gochi", "Gochi Hand", 10),
    ("architects", "Architects Daughter", 9),
    ("reenie", "Reenie Beanie", 12),
]
LABEL_FONT = ("pixelify", 8)
SAMPLE = "Fell from Rum Ridge. My pride is bruised worse than my ribs."
SAMPLE2 = "Paid 1,250 Duckets for a hat. 0123456789 ?!:,"

INK = (52, 34, 20)
PAPER = (232, 214, 172)


def main() -> None:
    row_h = 30 * SCALE
    w, h = 1920, 80 + row_h * len(CANDIDATES)
    img = Image.new("RGB", (w, h), (60, 38, 24))
    d = ImageDraw.Draw(img)
    label = ImageFont.truetype(str(FONTS / f"{LABEL_FONT[0]}.ttf"), LABEL_FONT[1] * SCALE)
    d.text((24, 20), "Handwriting candidates at GUI scale 3", font=label, fill=PAPER)
    y = 80
    for stem, name, size in CANDIDATES:
        d.rectangle((16, y, w - 16, y + row_h - 8), fill=PAPER)
        d.text((28, y + 8), name, font=label, fill=(120, 40, 30))
        f = ImageFont.truetype(str(FONTS / f"{stem}.ttf"), size * SCALE)
        d.text((360, y + 4), SAMPLE, font=f, fill=INK)
        d.text((360, y + 4 + size * SCALE + 10), SAMPLE2, font=f, fill=INK)
        y += row_h
    OUT.parent.mkdir(parents=True, exist_ok=True)
    img.save(OUT)
    print("wrote", OUT)


if __name__ == "__main__":
    main()
