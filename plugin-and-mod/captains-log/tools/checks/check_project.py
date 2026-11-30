"""Project checks. Exits non-zero on any failure.

  1. No em dashes (U+2014) in any text file we write: templates, layout,
     docs, credits, sample data and tools.
  2. Every shipped bundle asset (font, texture, sound) is named in CREDITS.md.
  3. Every font in the bundle has its licence text (OFL or Apache) in licenses/.
  Scrapbook pieces (textures/scrap) are credited by id in CREDITS-SCRAPBOOK.md.

Usage (from the "Pintland Captains Log" folder):
  python tools/checks/check_project.py
"""
from __future__ import annotations

import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
BUNDLE = ROOT / "pintland-log-server/src/main/resources/bundle"
TEXT_EXT = {".yml", ".yaml", ".md", ".json", ".py", ".mcmeta", ".txt", ".kts", ".java"}
SKIP_DIRS = {"assets-src", "licenses", "build", ".gradle", "mockups", "run", "run-test"}  # run*: test servers/clients hold other plugins' files
EM_DASH = chr(0x2014)

FONT_LICENSE = {  # bundle font file -> license file
    "imfell.ttf": "OFL-imfell.txt", "kalam.ttf": "OFL-kalam.txt", "patrickhand.ttf": "OFL-patrickhand.txt",
    "caveat.ttf": "OFL-caveat.txt", "cedarville.ttf": "OFL-cedarville.txt", "pixelify.ttf": "OFL-pixelify.txt",
    "monocraft.ttf": "OFL-monocraft.txt", "reenie.ttf": "OFL-reenie.txt", "nothingyou.ttf": "OFL-nothingyou.txt",
    "amatic.ttf": "OFL-amatic.txt", "labelle.ttf": "OFL-labelle.txt", "sacramento.ttf": "OFL-sacramento.txt",
    "delafield.ttf": "OFL-delafield.txt", "courgette.ttf": "OFL-courgette.txt", "cinzel.ttf": "OFL-cinzel.txt",
    "courier.ttf": "OFL-courier.txt", "unifraktur.ttf": "OFL-unifraktur.txt", "pirata.ttf": "OFL-pirata.txt",
    "homemade.ttf": "Apache-homemade.txt", "rocksalt.ttf": "Apache-rocksalt.txt", "specialelite.ttf": "Apache-specialelite.txt",
}


def main() -> int:
    failures: list[str] = []

    for path in ROOT.rglob("*"):
        if not path.is_file() or path.suffix not in TEXT_EXT:
            continue
        if any(part in SKIP_DIRS for part in path.relative_to(ROOT).parts):
            continue
        for n, line in enumerate(path.read_text("utf-8", errors="replace").splitlines(), 1):
            if EM_DASH in line:
                failures.append(f"em dash: {path.relative_to(ROOT)}:{n}")

    credits = (ROOT / "CREDITS.md").read_text("utf-8")
    # scrapbook pieces are credited by id (case-insensitive) in their own file
    scrap_credits = (ROOT / "CREDITS-SCRAPBOOK.md").read_text("utf-8").lower() if (ROOT / "CREDITS-SCRAPBOOK.md").exists() else ""
    for path in BUNDLE.rglob("*"):
        if path.suffix in {".ttf", ".png", ".ogg"}:
            stem = path.stem
            in_scrap = path.parent.name == "scrap" and f"| {stem.lower()} |" in scrap_credits
            if path.name not in credits and stem not in credits and not in_scrap:
                failures.append(f"not in CREDITS.md: {path.relative_to(BUNDLE)}")
        if path.suffix == ".ttf":
            lic = FONT_LICENSE.get(path.name)
            if not lic or not (ROOT / "licenses" / lic).exists():
                failures.append(f"missing license text for font: {path.name}")

    for f in failures:
        print("FAIL", f)
    print("OK, all checks passed" if not failures else f"{len(failures)} problem(s)")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
