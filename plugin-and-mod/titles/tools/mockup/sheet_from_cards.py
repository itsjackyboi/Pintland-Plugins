"""Put the plugin's rendered cards on their screenshots, to compare with the editor by eye.

The plugin's CardRendererTest writes full cards (transparent PNGs) to
pintland-titles-server/build/cards/. This lays each one over its place's background screenshot
and writes one PNG per card plus a contact sheet to mockups/plugin-render/.

Usage (from the "Pintland Titles" folder, after ./gradlew :pintland-titles-server:test):
  python tools/mockup/sheet_from_cards.py [scale]
"""
from __future__ import annotations

import sys
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
CARDS = ROOT / "pintland-titles-server/build/cards"
BG = ROOT / "mockups/backgrounds"
OUT = ROOT / "mockups/plugin-render"

# Same backgrounds the editor previews each place on.
BACKGROUND = {
    "aleforge": "aleforge", "providence": "providence", "owe_block": "providence", "shanty_town": "shanty-town",
    "roto_kaiishi": "rotto", "fenwick": "fenwick", "name": "new-haven", "sackbeards_tavern": "tavern",
    "hoegaarden_library": "hoegaarden-hall", "the_cloister": "cloister", "remember_the_alamo": "shanty-town",
    "gilded_tankard": "aleforge",
}


def background(place: str) -> Image.Image:
    name = BACKGROUND.get(place, "open-world")
    path = next((p for p in BG.iterdir() if p.stem == name), None)
    im = Image.open(path).convert("RGBA") if path else Image.new("RGBA", (640, 360), (70, 80, 90, 255))
    r = max(640 / im.width, 360 / im.height)
    im = im.resize((round(im.width * r), round(im.height * r)), Image.LANCZOS)
    left, top = (im.width - 640) // 2, (im.height - 360) // 2
    return im.crop((left, top, left + 640, top + 360))


def main() -> None:
    scale = int(sys.argv[1]) if len(sys.argv) > 1 else 1
    OUT.mkdir(parents=True, exist_ok=True)
    shots = []
    for card in sorted(CARDS.glob("*.png")):
        place = card.stem.rsplit("-", 1)[0]
        im = background(place)
        im.alpha_composite(Image.open(card).convert("RGBA"))
        im = im.resize((640 * scale, 360 * scale), Image.NEAREST)
        im.save(OUT / card.name)
        shots.append(im)
    cols = 2
    rows = (len(shots) + cols - 1) // cols
    w, h = 640 * scale, 360 * scale
    sheet = Image.new("RGBA", (cols * w, rows * h), (20, 20, 20, 255))
    for i, im in enumerate(shots):
        sheet.paste(im, ((i % cols) * w, (i // cols) * h))
    sheet.save(OUT / "_sheet.png")
    print(f"{len(shots)} cards in {OUT}")


if __name__ == "__main__":
    main()
