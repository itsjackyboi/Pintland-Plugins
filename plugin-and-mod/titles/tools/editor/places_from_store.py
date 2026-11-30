"""Build places.json from a saved copy of the editor's store, without opening the editor.

The editor's "Download server file" button is the normal way to make places.json.
This does the same job from a folder of saved place documents (the files the
ArtifactData tool writes with out_dir), so Claude can pull your edits into the
project. Its output must match the editor's export: same rules, same order.

Usage (from the "Pintland Titles" folder):
  python tools/editor/places_from_store.py <folder of place .json files> [out.json]
Default out: pintland-titles-server/src/main/resources/places.json
"""
from __future__ import annotations

import json
import re
import sys
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
EDITOR = ROOT / "tools/editor/title-card-editor.html"
LOOKS = ROOT / "shared/looks"
DEFAULT_OUT = ROOT / "pintland-titles-server/src/main/resources/places.json"
RET_LIMIT = 30
LETTERING = {"classic", "carved", "atlas", "wordmark", "plaque"}
DASH = re.compile("[–—]")


def editor_tables() -> dict:
    """Place ids, names and region defaults, read from the editor so there is one list."""
    src = EDITOR.read_text(encoding="utf-8")
    def block(start: str) -> str:
        a = src.index(start)
        return src[a:src.index("\n];", a)]
    entry = re.compile(r'\{ id: "([a-z0-9_]+)", name: "((?:[^"\\]|\\.)*)"')
    towns = entry.findall(block("const TOWN_CONTENT = ["))
    pois = entry.findall(block("const POIS = ["))
    taverns = entry.findall(block("const TAVERNS_SEED = ["))
    drafts = dict(re.findall(r'(\w+): "([a-z0-9_]+)"', re.search(r"const REGION_DRAFTS = \{(.*?)\};", src).group(1)))
    audio = {}
    for pid, body in re.findall(r"(\w+): \{ id: \"([^\"]+)\"(?:, live: true)? \}", re.search(r"const AUDIO_REGIONS = \{(.*?)\};", src, re.S).group(1)):
        audio[pid] = body
    live = set(re.findall(r'(\w+): \{ id: "[^"]+", live: true \}', src))
    return {"towns": towns, "pois": pois, "taverns": taverns, "drafts": drafts, "audio": audio, "live": live}


def load_store(folder: Path) -> dict:
    out = {}
    for p in folder.glob("*.json"):
        doc = json.loads(p.read_text(encoding="utf-8"))
        out[p.stem] = doc.get("data", doc)
    return out


def blank(kind: str, town_look: dict | None) -> dict:
    s = {"tagline": "", "rumors": ["", "", ""], "law": "", "ret": ["", "", ""],
         "show": {"date": kind == "town", "rumor": True, "law": True}, "notes": "", "region": ""}
    if town_look:
        s["font"] = town_look["fonts"][0]
        s["palette"] = next(iter(town_look["palettes"]))
    return s


def colours(pal: dict) -> dict:
    return {k: v for k, v in pal.items() if k != "label"}


def build(store: dict) -> tuple[dict, list[str]]:
    t = editor_tables()
    fonts = json.loads((LOOKS / "fonts.json").read_text(encoding="utf-8"))["fonts"]
    poi_look = json.loads((LOOKS / "poi.json").read_text(encoding="utf-8"))
    town_looks = {pid: json.loads((LOOKS / f"{pid}.json").read_text(encoding="utf-8")) for pid, _ in t["towns"]}

    tpl = {"template": "panel", "font": "silkscreen", "palette": "white", **store.get("poi_template", {})}
    issues: list[str] = []
    places: dict = {}
    entries = ([(pid, name, "town") for pid, name in t["towns"]] + [(pid, name, "tavern") for pid, name in t["taverns"]]
               + [(pid, name, "poi") for pid, name in t["pois"]])
    # Places added in the editor carry their own meta and come after the seed places of their kind.
    custom = [(pid, d["meta"]["name"], d["meta"]["kind"]) for pid, d in store.items()
              if isinstance(d.get("meta"), dict) and pid not in {e[0] for e in entries}]
    entries = [x for kind in ("town", "tavern", "poi") for x in [e for e in entries if e[2] == kind] + [c for c in custom if c[2] == kind]]
    tav_look = json.loads((LOOKS / "tavern.json").read_text(encoding="utf-8"))

    for pid, name, kind in entries:
        d = store.get(pid, {})
        meta = d.get("meta") or {}
        look_id = meta.get("base") if meta else pid
        look = town_looks.get(look_id) if kind == "town" else None
        if kind == "town" and look is None:
            look = json.loads((LOOKS / f"{look_id}.json").read_text(encoding="utf-8"))
        s = {**blank(kind, look), **d}
        s["rumors"] = [(d.get("rumors") or [])[i] if i < len(d.get("rumors") or []) else "" for i in range(3)]
        s["show"] = {**blank(kind, None)["show"], **(d.get("show") or {})}
        clean = lambda v: (v or "").strip()

        typed = clean(s.get("region"))
        if typed:
            region, src = typed, "typed"
        elif pid in t["audio"]:
            region, src = t["audio"][pid], ("audio-live" if pid in t["live"] else "audio-check")
        else:
            region, src = t["drafts"].get(pid, pid), "placeholder"
        e = {"kind": kind, "name": meta.get("name", name), "region": region}
        if src == "placeholder":
            e["regionIsPlaceholder"] = True
            issues.append(f"{e['name']}: region id is still a placeholder")
        if src == "audio-check":
            e["regionUnconfirmed"] = True
            issues.append(f'{e["name"]}: check region "{region}" with /rg list')
        e["tagline"] = clean(s["tagline"])
        e["rumors"] = [clean(r) for r in s["rumors"] if clean(r)]
        e["show"] = {"date": bool(s["show"]["date"]), "rumor": bool(s["show"]["rumor"])}
        e["returnLines"] = [clean(r) for r in (s.get("ret") or []) if clean(r)]
        if kind != "town":  # taverns and points of interest: one line in, one line back
            e["rumors"] = []
            e["show"] = {"date": False, "rumor": False}
            e["returnLines"] = [clean(x) for x in (s.get("ret") or [""])[:1] if clean(x)]
        if kind == "tavern":
            td = tav_look["defaults"]
            art = s.get("emblemArt") if isinstance(s.get("emblemArt"), str) and re.fullmatch(r"[0-9a-f.]{256}", s.get("emblemArt")) else None
            e["emblem"] = s.get("emblem") if s.get("emblem") in tav_look["emblems"] or (s.get("emblem") == "custom" and art) else td["emblem"]
            if e["emblem"] == "custom":
                e["emblemArt"] = art
            e["field"] = s.get("field") if s.get("field") in tav_look["fields"] else td["field"]
            e["tone"] = s.get("tone") if s.get("tone") in tav_look["tones"] else td["tone"]
        if kind == "town":
            font = s["font"] if s["font"] in fonts else look["fonts"][0]
            pal = s["palette"] if s["palette"] in look["palettes"] else next(iter(look["palettes"]))
            e["look"] = look_id
            e["lettering"] = s.get("lettering") if s.get("lettering") in LETTERING else "classic"
            e["font"] = font
            e["fontFamily"] = fonts[font]["family"]
            e["palette"] = {"id": pal, **colours(look["palettes"][pal])}
        if clean(s.get("notes")):
            e["notes"] = clean(s["notes"])
        if not e["tagline"]:
            issues.append(f"{e['name']}: no tagline yet")
        if not e["returnLines"]:
            issues.append(f"{e['name']}: no return-visit lines yet")
        if any(DASH.search(x) for x in [e["name"], e["tagline"], *e["rumors"], *e["returnLines"]]):
            issues.append(f"{e['name']}: has an em dash")
        if any(len(x) > RET_LIMIT for x in e["returnLines"]):
            issues.append(f"{e['name']}: a return line is over {RET_LIMIT} characters")
        places[pid] = e

    day_look = json.loads((LOOKS / "day.json").read_text(encoding="utf-8"))
    dd = {**day_look["defaults"], **store.get("day_card", {})}
    day_font = dd["font"] if dd["font"] in fonts else day_look["defaults"]["font"]
    day_card = {"style": dd["style"] if dd["style"] in day_look["styles"] else "banner",
                "shape": dd["shape"] if dd["shape"] in day_look["shapes"] else "swallowtail",
                "font": day_font, "fontFamily": fonts[day_font]["family"],
                "showYear": bool(dd.get("showYear")), "showDaysLeft": bool(dd.get("showDaysLeft"))}

    tt = {**tav_look["defaults"], **store.get("tavern_template", {})}
    tt_font = tt["font"] if tt["font"] in fonts else "fellsc"
    tt_pal = tt["palette"] if tt["palette"] in tav_look["palettes"] else next(iter(tav_look["palettes"]))
    tavern_template = {"style": tt["style"] if tt["style"] in tav_look["styles"] else "sign", "font": tt_font,
                       "fontFamily": fonts[tt_font]["family"], "palette": {"id": tt_pal, **colours(tav_look["palettes"][tt_pal])}}

    data = {
        "format": "pintland-titles-places", "version": 3,
        "generated": datetime.now(timezone.utc).isoformat(timespec="milliseconds").replace("+00:00", "Z"),
        "note": "Made by the Pintland title card editor. Edit there, not here. Drop this file in plugins/PintlandTitles/ and run /titles reload.",
        "poiTemplate": {"backing": tpl["template"], "font": tpl["font"], "fontFamily": fonts[tpl["font"]]["family"],
                        "palette": {"id": tpl["palette"], **colours(poi_look["palettes"][tpl["palette"]])}},
        "tavernTemplate": tavern_template,
        "dayCard": day_card,
        "places": places,
    }
    return data, issues


def main() -> None:
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    data, issues = build(load_store(Path(sys.argv[1])))
    out = Path(sys.argv[2]) if len(sys.argv) > 2 else DEFAULT_OUT
    out.write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"{out.name}: {len(data['places'])} places, {len(issues)} notes")
    for i in issues:
        print("  " + i)


if __name__ == "__main__":
    main()
