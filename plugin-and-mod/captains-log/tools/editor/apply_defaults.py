"""Turn the Defaults Editor's saved rows back into the plugin's YAML files.

1. Claude dumps the editor's database (ArtifactData list with out_dir) into a folder:
   <dump>/<collection>/<doc id>.json
2. python tools/editor/apply_defaults.py <dump> <out>
   writes templates.yml, profiles/events.yml and profiles/kings/*.yml into <out>,
   plus notable-items.yml (the block to paste under events.notable-item in config.yml),
   field-guide.yml, and tab-intros.yml (each tab's intro, to set in layout.yml).
3. Diff <out> against pintland-log-server/src/main/resources and review before copying.

Nothing in the project is overwritten by this script. The header comments of templates.yml
and events.yml are kept from the current files.
"""
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
RES = ROOT / "pintland-log-server" / "src" / "main" / "resources"


def load(dump, coll):
    out = {}
    folder = dump / coll
    if not folder.exists():
        return out
    for f in folder.glob("*.json"):
        d = json.loads(f.read_text(encoding="utf-8"))
        if isinstance(d, dict) and isinstance(d.get("data"), dict):
            d = d["data"]
        out[f.stem] = d
    return out


def ordered(docs):
    return sorted(docs.items(), key=lambda kv: (kv[1].get("order", 999), kv[0]))


def q(s):
    return json.dumps("" if s is None else str(s), ensure_ascii=False)


def block(text, indent):
    pad = " " * indent
    lines = ("" if text is None else str(text)).split("\n")
    return "|\n" + "\n".join(pad + l if l else "" for l in lines)


def header(path, first_key):
    """Everything before the first top-level key: the file's explanatory comments."""
    text = path.read_text(encoding="utf-8")
    m = re.search(r"^" + re.escape(first_key) + r":", text, re.M)
    return text[: m.start()] if m else ""


def templates(dump):
    entries, regions, causes = load(dump, "entries"), load(dump, "regions"), load(dump, "causes")
    subjects, custom, settings = load(dump, "subjects"), load(dump, "custom"), load(dump, "settings")
    y = header(RES / "templates.yml", "first-visit")
    for key, d in ordered(entries):
        y += f"{key}:\n" + ("" if d.get("reviewed") else "  # DRAFT\n")
        lines = d.get("lines") or []
        y += "".join(f"  - {q(l)}\n" for l in lines) if lines else "  []\n"
        y += "\n"
    y += "first-visit-regions:\n"
    for _, d in ordered(regions):
        y += f"  {d.get('region')}:\n" + ("" if d.get("reviewed") else "    # DRAFT\n")
        y += "".join(f"    - {q(l)}\n" for l in d.get("lines") or [])
    y += "\ndeath-causes:\n" + ("" if all(d.get("reviewed") for d in causes.values()) else "  # DRAFT\n")
    for _, d in ordered(causes):
        y += f"  {d.get('cause')}: [" + ", ".join(q(p) for p in d.get("phrases") or []) + "]\n"
    y += "\n# Photo and sketch field notes. A specific mob or tree id wins over the generic kinds.\nsubject-notes:\n"
    for key, d in ordered(subjects):
        y += f"  {key}:\n    kind: {d.get('kind', 'animal')}\n    label: {q(d.get('label', key))}\n"
        y += ("" if d.get("reviewed") else "    # DRAFT\n") + "    lines:\n"
        y += "".join(f"      - {q(l)}\n" for l in d.get("lines") or [])
    npc = settings.get("npc-box") or {}
    y += "\n# Hint shown inside the blank box placed beside a photo of an NPC.\n"
    y += ("" if npc.get("reviewed") else "# DRAFT\n") + f"npc-box-hint: {q(npc.get('hint', 'Describe {npc} in your own words...'))}\n"
    y += "\n# Events added in the Defaults Editor.\ncustom-events:" + ("\n" if custom else " {}\n")
    for key, d in ordered(custom):
        y += f"  {d.get('key') or key}:\n" + ("" if d.get("reviewed") else "    # DRAFT\n")
        y += f"    title: {q(d.get('title'))}\n    trigger: {d.get('trigger', 'command')}\n    value: {q(d.get('value', ''))}\n"
        y += f"    tab: {d.get('tab', 'log')}\n    icon: pintland_log:gui/{d.get('icon', 'icon_star')}\n"
        y += f"    once: {'false' if str(d.get('once', 'true')) == 'false' else 'true'}\n    lines:\n"
        y += "".join(f"      - {q(l)}\n" for l in d.get("lines") or [])
    return y


def events(dump):
    concepts, settings = load(dump, "concepts"), load(dump, "settings")
    sec = settings.get("concept-sections") or {}
    y = header(RES / "profiles" / "events.yml", "blank-pages-per-event")
    y += f"blank-pages-per-event: {sec.get('blank-pages-per-event', 2)}\n\nsections:\n"
    for k, v in (sec.get("sections") or {}).items():
        y += f"  {k}: {q(v)}\n"
    y += "\nevents:\n"
    for _, d in ordered(concepts):
        y += ("" if d.get("reviewed") else "  # DRAFT\n")
        y += f"  - id: {d.get('id')}\n    kind: {d.get('kind', 'concept')}\n    title: {q(d.get('title'))}\n"
        y += f"    summary: {block(d.get('summary'), 6)}\n"
        reports = d.get("reports") or {}
        if reports:
            y += "    reports:\n" + "".join(f"      {k}: {block(v, 8)}\n" for k, v in reports.items())
        else:
            y += "    reports: {}\n"
        y += "\n"
    return y


def king(d):
    y = ("" if d.get("reviewed") else "# DRAFT\n")
    y += f"id: {d.get('id')}\nname: {q(d.get('name'))}\nplayed-by: {q(d.get('playedBy'))}\nblurb: {q(d.get('blurb'))}\norder: {d.get('order', 0)}\n\npages:\n"
    for p in d.get("pages") or []:
        y += f"  - key: {p.get('key')}\n    section: {q(p.get('section'))}\n    title: {q(p.get('title'))}\n"
        y += f"    text: {block(p.get('text'), 6)}\n    fill: {'true' if p.get('fill') else 'false'}\n"
    log = d.get("log") or []
    if log:
        y += "\nlog:\n"
        for entry in log:
            items = list(entry.items())
            for i, (k, v) in enumerate(items):
                y += ("  - " if i == 0 else "    ") + f"{k}: {q(v) if isinstance(v, str) else json.dumps(v)}\n"
    return y


def notable(dump):
    rules = (load(dump, "settings").get("notable") or {}).get("match") or []
    y = "    match:\n"
    for r in rules:
        parts = []
        for k, v in r.items():
            parts.append(f"{k}: {v if isinstance(v, (bool, int)) and not isinstance(v, str) else q(v)}".replace("True", "true").replace("False", "false"))
        y += "      - { " + ", ".join(parts) + " }\n"
    return y


def field_guide(dump):
    nl = chr(10)
    y = header(RES / "field-guide.yml", "categories") + "categories:" + nl
    for key, d in ordered(load(dump, "fieldguide")):
        y += f"  {key}:{nl}    section: {q(d.get('section'))}{nl}    name: {q(d.get('name'))}{nl}"
        y += "    ids: [" + ", ".join(d.get("ids") or []) + "]" + nl
    return y


def tab_intros(dump):
    nl = chr(10)
    y = "# Each tab's intro, to set under tabs: in layout.yml." + nl
    for key, d in ordered(load(dump, "tabintros")):
        y += f"{key}: {q(d.get('intro'))}{nl}"
    return y


def main():
    dump, out = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2])
    (out / "profiles" / "kings").mkdir(parents=True, exist_ok=True)
    (out / "templates.yml").write_text(templates(dump), encoding="utf-8")
    (out / "profiles" / "events.yml").write_text(events(dump), encoding="utf-8")
    for key, d in load(dump, "kings").items():
        (out / "profiles" / "kings" / f"{d.get('id', key)}.yml").write_text(king(d), encoding="utf-8")
    (out / "notable-items.yml").write_text(notable(dump), encoding="utf-8")
    if load(dump, "fieldguide"):
        (out / "field-guide.yml").write_text(field_guide(dump), encoding="utf-8")
    if load(dump, "tabintros"):
        (out / "tab-intros.yml").write_text(tab_intros(dump), encoding="utf-8")
    bad = [str(p) for p in out.rglob("*.yml") if chr(0x2014) in p.read_text(encoding="utf-8")]
    print("wrote", out, "| em dashes found in:" if bad else "| no em dashes", *bad)


if __name__ == "__main__":
    main()
