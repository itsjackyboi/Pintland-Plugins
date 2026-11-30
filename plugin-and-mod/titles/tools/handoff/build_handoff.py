"""Gather every title card's art into one folder for working on the art in another session.

Writes handoff/title-assets/ (and a zip of it) with:
  renders/   every card as the plugin draws it today: exact transparent PNGs in each folder's cards/, and JPEG
             previews on its screenshot, plus _*-sheet.jpg overviews
  art/       every card texture (originals) plus 6x previews on a checkerboard
  looks/     shared/looks, the files that set fonts, colours, decorations, motion and sounds
  places.json, backgrounds/, INDEX.md (what each title uses) and HANDOFF-PROMPT.md

Run CardRendererTest first so pintland-titles-server/build/cards/ is fresh:
  ./gradlew :pintland-titles-server:test
  python tools/handoff/build_handoff.py
"""
from __future__ import annotations

import json
import shutil
import zipfile
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
CARDS = ROOT / "pintland-titles-server/build/cards"
TEX = ROOT / "pintland-titles/src/main/resources/assets/pintland_titles/textures/card"
FONTS = ROOT / "pintland-titles/src/main/resources/assets/pintland_titles/font"
LOOKS = ROOT / "shared/looks"
BG = ROOT / "mockups/backgrounds"
PLACES = ROOT / "pintland-titles-server/src/main/resources/places.json"
OUT = ROOT / "handoff/title-assets"

TOWN_BG = {"aleforge": "aleforge", "providence": "providence", "owe_block": "providence", "shanty_town": "shanty-town",
           "roto_kaiishi": "rotto", "fenwick": "fenwick", "name": "open-world", "new_haven": "new-haven"}
POI_BG = {"the_cloister": "cloister", "hoegaarden_library": "hoegaarden-hall", "lagendale_keep": "hoegaarden-hall",
          "the_ancient_lagendale_dungeon": "hoegaarden-hall", "horrors_in_hoegaarden": "hoegaarden-hall"}


def background(name: str) -> Image.Image:
    path = next((p for p in BG.iterdir() if p.stem == name), None)
    im = Image.open(path).convert("RGBA") if path else Image.new("RGBA", (640, 360), (70, 80, 90, 255))
    r = max(640 / im.width, 360 / im.height)
    im = im.resize((round(im.width * r), round(im.height * r)), Image.LANCZOS)
    left, top = (im.width - 640) // 2, (im.height - 360) // 2
    return im.crop((left, top, left + 640, top + 360))


def composite(card: Path, bg: str, dest: Path) -> Path:
    """The exact card as a transparent PNG (cards/), and a JPEG preview of it on its screenshot. Returns the preview."""
    exact = dest.parent / "cards" / dest.name
    exact.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(card, exact)  # canvas size, transparent: one image pixel is one card pixel
    im = background(bg)
    im.alpha_composite(Image.open(card).convert("RGBA"))
    preview = dest.with_suffix(".jpg")
    im.convert("RGB").save(preview, quality=90)
    return preview


def checker(w: int, h: int, cell: int = 6) -> Image.Image:
    im = Image.new("RGBA", (w, h), (200, 200, 200, 255))
    for y in range(0, h, cell):
        for x in range(0, w, cell):
            if (x // cell + y // cell) % 2:
                im.paste((235, 235, 235, 255), (x, y, x + cell, y + cell))
    return im


def sheet(images: list[Path], dest: Path, cols: int = 3, scale: float = 0.5) -> None:
    if not images:
        return
    ims = [Image.open(p).convert("RGB") for p in images]
    w, h = int(ims[0].width * scale), int(ims[0].height * scale)
    rows = (len(ims) + cols - 1) // cols
    out = Image.new("RGB", (w * cols, h * rows), (24, 24, 24))
    for i, im in enumerate(ims):
        out.paste(im.resize((w, h), Image.LANCZOS), ((i % cols) * w, (i // cols) * h))
    out.save(dest, quality=88)


def textures_used(pid: str, place: dict, looks: dict) -> list[str]:
    used: list[str] = []
    if place["kind"] == "town":
        look = looks.get(place.get("look", pid), {})
        for d in look.get("look", {}).get("decos", []) + look.get("look", {}).get("back", []):
            if "tex" in d:
                used.append(d["tex"])
        emblem = look.get("lettering", {}).get("emblem")
        if emblem and place.get("lettering") == "plaque":
            used.append(emblem)
    elif place["kind"] == "tavern":
        tav = looks["tavern"]
        e = place.get("emblem", "tankard")
        used.append("painted in the editor" if e == "custom" else tav["emblems"].get(e, {}).get("tex", "emblem_tankard"))
        used.append("lantern (lantern sign and tavern front styles)")
    return used


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    for child in OUT.iterdir():  # this script's own output, rebuilt from scratch each run
        shutil.rmtree(child) if child.is_dir() else child.unlink()
    data = json.loads(PLACES.read_text(encoding="utf-8"))
    looks = {p.stem: json.loads(p.read_text(encoding="utf-8")) for p in LOOKS.glob("*.json")}

    # renders
    groups: dict[str, list[Path]] = {"towns": [], "taverns": [], "pois": []}
    for pid, place in data["places"].items():
        kind = place["kind"]
        bg = TOWN_BG.get(pid, "open-world") if kind == "town" else "tavern" if kind == "tavern" else POI_BG.get(pid, "open-world")
        folder = {"town": "towns", "tavern": "taverns", "poi": "pois"}[kind]
        for which in ("first", "return"):
            src = CARDS / f"{pid}-{which}.png"
            if src.exists():
                preview = composite(src, bg, OUT / "renders" / folder / f"{pid}-{which}.png")
                if which == "first":
                    groups[folder].append(preview)
    for src in sorted(CARDS.glob("day-*.png")):
        composite(src, "aleforge", OUT / "renders/day-card" / src.name)
    for src in sorted(CARDS.glob("tavern-*.png")):
        composite(src, "tavern", OUT / "renders/tavern-styles" / src.name)
    for name, items in groups.items():
        sheet(items, OUT / "renders" / f"_{name}-sheet.jpg")
    sheet(sorted((OUT / "renders/day-card").glob("*.jpg")), OUT / "renders/_day-card-sheet.jpg")
    sheet(sorted((OUT / "renders/tavern-styles").glob("*.jpg")), OUT / "renders/_tavern-styles-sheet.jpg")

    # art
    (OUT / "art/textures").mkdir(parents=True)
    (OUT / "art/previews").mkdir(parents=True)
    for p in sorted(TEX.glob("*.png")):
        shutil.copy2(p, OUT / "art/textures" / p.name)
        im = Image.open(p).convert("RGBA")
        k = 6 if max(im.size) <= 64 else 3
        big = im.resize((im.width * k, im.height * k), Image.NEAREST)
        bgc = checker(big.width, big.height)
        bgc.alpha_composite(big)
        bgc.save(OUT / "art/previews" / p.name)

    shutil.copytree(LOOKS, OUT / "looks")
    shutil.copytree(BG, OUT / "backgrounds")
    shutil.copy2(PLACES, OUT / "places.json")

    # index
    lines = ["# Title card assets", "",
             "What each title uses today. Renders are in `renders/`, the art in `art/` (originals in `art/textures`, enlarged in `art/previews`), and the looks in `looks/`.", "",
             "## Shared", "",
             "- **Day card** (on join): look `looks/day.json`; sigils `sigil_stormtide`, `sigil_goldsun`, `sigil_veilfrost`, `sigil_holiday`. Picked style: "
             + f"{data.get('dayCard', {}).get('style')} in {data.get('dayCard', {}).get('fontFamily')}.",
             f"- **Tavern template**: look `looks/tavern.json`; style {data.get('tavernTemplate', {}).get('style')}, font {data.get('tavernTemplate', {}).get('fontFamily')}, wood {data.get('tavernTemplate', {}).get('palette', {}).get('id')}. Re-entries always use the heraldic corner sign.",
             f"- **Point of interest template**: look `looks/poi.json`; backing {data.get('poiTemplate', {}).get('backing')}, font {data.get('poiTemplate', {}).get('fontFamily')}, colours {data.get('poiTemplate', {}).get('palette', {}).get('id')}.",
             "- **Return scroll** (towns and points of interest): `looks/scroll.json`; `scroll_paper`, `scroll_roller`.", ""]
    for kind, title in (("town", "Towns"), ("tavern", "Taverns"), ("poi", "Points of interest")):
        lines += [f"## {title}", "", "| Title | Region | Look | Art it uses | Renders |", "|---|---|---|---|---|"]
        for pid, p in data["places"].items():
            if p["kind"] != kind:
                continue
            if kind == "town":
                lookd = f"look `{p.get('look')}`, lettering {p.get('lettering')}, {p.get('fontFamily')}, colours {p.get('palette', {}).get('id')}"
            elif kind == "tavern":
                lookd = f"emblem {p.get('emblem')}, shield {p.get('field')}, {p.get('tone')}"
            else:
                lookd = "POI template"
            region = p["region"] + (" (placeholder)" if p.get("regionIsPlaceholder") else "")
            used = ", ".join(f"`{u}`" if " " not in u else u for u in textures_used(pid, p, looks)) or "text only"
            folder = {"town": "towns", "tavern": "taverns", "poi": "pois"}[kind]
            lines.append(f"| {p['name']} | `{region}` | {lookd} | {used} | `renders/{folder}/cards/{pid}-first.png`, `-return.png` |")
        lines.append("")
    lines += ["## Fonts", "", "All SIL Open Font License, shipped in the plugin. Files (not copied here): "
              + ", ".join(f"`{p.name}`" for p in sorted(FONTS.glob("*.ttf"))) + f", in `{FONTS.relative_to(ROOT).as_posix()}/`.", ""]
    (OUT / "INDEX.md").write_text("\n".join(lines), encoding="utf-8")

    prompt = ROOT / "tools/handoff/HANDOFF-PROMPT.md"
    shutil.copy2(prompt, OUT / "HANDOFF-PROMPT.md")

    zpath = OUT.parent / "title-assets.zip"
    if zpath.exists():
        zpath.unlink()  # the previous zip this script made
    with zipfile.ZipFile(zpath, "w", zipfile.ZIP_DEFLATED) as z:
        for p in sorted(OUT.rglob("*")):
            if p.is_file():
                z.write(p, p.relative_to(OUT.parent))
    count = sum(1 for p in OUT.rglob("*") if p.is_file())
    print(f"{count} files in {OUT}, zipped to {zpath} ({zpath.stat().st_size // 1024} KB)")


if __name__ == "__main__":
    main()
