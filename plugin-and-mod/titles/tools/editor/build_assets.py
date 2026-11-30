"""Pack card textures, mockup backgrounds and shared/looks/ into assets.js for the editor page.

The editor artifact can't load files from disk, so this writes them as data URIs
into one script the page loads next to itself.

Usage:  python tools/editor/build_assets.py
"""
from __future__ import annotations

import base64
import io
import json
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
TEX = ROOT / "pintland-titles/src/main/resources/assets/pintland_titles/textures/card"
BG = ROOT / "mockups/backgrounds"
LOOKS = ROOT / "shared/looks"
OUT = Path(__file__).resolve().parent / "assets.js"


def png_uri(path: Path) -> str:
    return "data:image/png;base64," + base64.b64encode(path.read_bytes()).decode()


def jpeg_uri(path: Path) -> str:
    im = Image.open(path).convert("RGB")
    r = max(1280 / im.width, 720 / im.height)
    im = im.resize((round(im.width * r), round(im.height * r)), Image.LANCZOS)
    left, top = (im.width - 1280) // 2, (im.height - 720) // 2
    im = im.crop((left, top, left + 1280, top + 720))
    buf = io.BytesIO()
    im.save(buf, "JPEG", quality=80, optimize=True)
    return "data:image/jpeg;base64," + base64.b64encode(buf.getvalue()).decode()


def looks() -> dict:
    """shared/looks/ as one object: fonts, the seven towns, the POI template, the scroll and chapter cards."""
    files = {p.stem: json.loads(p.read_text(encoding="utf-8")) for p in sorted(LOOKS.glob("*.json"))}
    special = {"fonts", "poi", "scroll", "chapter", "day", "tavern"}
    return {
        "fonts": files["fonts"]["fonts"],
        "towns": {k: v for k, v in files.items() if k not in special},
        "poi": files["poi"], "scroll": files["scroll"], "chapter": files["chapter"], "day": files["day"], "tavern": files["tavern"],
    }


def main() -> None:
    data = {
        "textures": {p.stem: png_uri(p) for p in sorted(TEX.glob("*.png"))},
        "backgrounds": {p.stem: jpeg_uri(p) for p in sorted(BG.iterdir()) if p.suffix in {".png", ".webp", ".jpg"}},
        "looks": looks(),
    }
    OUT.write_text("window.PINTLAND_ASSETS = " + json.dumps(data) + ";\n", encoding="utf-8")
    print(f"{OUT.name}: {OUT.stat().st_size // 1024} KB, "
          f"{len(data['textures'])} textures, {len(data['backgrounds'])} backgrounds")


if __name__ == "__main__":
    main()
