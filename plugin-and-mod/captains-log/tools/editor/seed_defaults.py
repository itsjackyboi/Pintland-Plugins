"""Turn the plugin's default writing into documents for the Defaults Editor artifact.

Reads templates.yml, config.yml (notable items), profiles/events.yml and profiles/kings/*.yml
and writes one JSON file per editor document into an output folder, plus batches.json, a list of
batches (50 writes at most each) ready for the ArtifactData batch call.

    python tools/editor/seed_defaults.py <out_dir>

Nothing in the project is changed. apply_defaults.py does the reverse.
"""
import json
import pathlib
import re
import sys

import yaml

ROOT = pathlib.Path(__file__).resolve().parents[2]
RES = ROOT / "pintland-log-server" / "src" / "main" / "resources"

# Event groups the editor shows, in order, with the placeholders each one fills in.
EVENTS = [
    ("first-visit", "First visit to a place", "Written the first time a player steps into a region.", ["location", "player", "date"]),
    ("death", "Death", "Written when the player dies. {cause} comes from the death causes list.", ["cause", "killer", "location", "player", "date"]),
    ("notable-item", "Notable item", "Written once per player per notable item (see Notable items).", ["item", "location", "player", "date"]),
    ("duckets-in", "Duckets earned", "Written when the player's purse grows past the threshold.", ["amount", "location", "player", "date"]),
    ("duckets-out", "Duckets spent", "Written when the player's purse shrinks past the threshold.", ["amount", "location", "player", "date"]),
    ("npc-met", "NPC met", "Written the first time a player talks to a Citizens NPC.", ["npc", "location", "player", "date"]),
    ("gm", "GM note frame", "Wraps a GM's own words. Usually just {text}.", ["text", "from", "player", "date"]),
    ("received-note", "Note from another player", "Header above a note someone sent.", ["from", "player", "date"]),
    ("quote-saved", "Saved quote", "Shown under a quote saved from chat.", ["location", "player", "date"]),
    ("specimen-fauna", "Field guide: creature", "First creature of each kind a player bests.", ["name", "latin", "location", "player", "date"]),
    ("specimen-flora", "Field guide: plant", "First flower or sapling of each kind a player picks.", ["name", "latin", "location", "player", "date"]),
]

SUBJECT_PLACEHOLDERS = ["animal", "tree", "plant", "biome", "location", "date", "time", "weather"]

# DRAFT field notes for photos and sketches. Specific keys win over the generic ones.
SUBJECTS = [
    ("animal", "generic", "Any animal", [
        "A {animal}, going about its business near {location}. Paid me no mind. Rude, but fair.",
        "Caught a {animal} in the act of being a {animal}. Riveting stuff, this island life.",
        "{animal}, spotted at {time}. Looked at me like I owed it Duckets.",
    ]),
    ("hostile", "generic", "Any hostile creature", [
        "A {animal}. Drew it fast and from a distance. The drawing is shaky. So was I.",
        "{animal} near {location}, in the {weather}. Did not stop to ask its intentions.",
    ]),
    ("tree", "generic", "Any tree", [
        "A {tree} tree near {location}. Good timber. Better shade. Best for napping under.",
        "{tree}, standing proud in {biome}. Would make a fine mast, or a finer bonfire.",
    ]),
    ("plant", "generic", "Any plant or flower", [
        "{plant}, growing wild near {location}. Pretty enough to press, sturdy enough to survive the crew.",
        "Found {plant} in {biome}. Smells better than most taverns.",
    ]),
    ("biome", "generic", "A view with nothing in particular", [
        "{biome}, at {time}. The kind of view that makes a sailor forget his debts. Briefly.",
        "Took in {biome} near {location}, {weather}. Wrote it down so I'd believe it later.",
    ]),
    ("fox", "animal", "Fox", ["A fox, bold as a customs officer, eyed my rations. Did not pay duty."]),
    ("wolf", "animal", "Wolf", ["A wolf. Showed it a bone and my best smile. It took the bone."]),
    ("cat", "animal", "Cat", ["A cat, who has clearly never worked a day. Envy is a sin, they say."]),
    ("parrot", "animal", "Parrot", ["A parrot. Every captain needs one. This one needs a captain with more crackers."]),
    ("pig", "animal", "Pig", ["A pig, round and content. Holt would call it family."]),
    ("cow", "animal", "Cow", ["A cow. Milk, leather and steak, all on four legs. A floating tavern."]),
    ("sheep", "animal", "Sheep", ["A sheep. Wool for my coat, if it would only hold still."]),
    ("chicken", "animal", "Chicken", ["A chicken, plotting something. They are always plotting something."]),
    ("horse", "animal", "Horse", ["A horse. Not Peg Butt. No horse will ever be Peg Butt."]),
    ("dolphin", "animal", "Dolphin", ["A dolphin raced the hull. Lost. Sore loser, splashed me."]),
    ("turtle", "animal", "Turtle", ["A sea turtle, older than the Isles by the look of it. Wiser than me by every look."]),
    ("bee", "animal", "Bee", ["A bee, hard at work. Someone on this island should be."]),
    ("axolotl", "animal", "Axolotl", ["An axolotl, smiling at nothing. Much like Finch after the third pint."]),
    ("frog", "animal", "Frog", ["A frog. Wren must never see this page."]),
    ("squid", "animal", "Squid", ["A squid. Ink for days. Shall I ask it for a refill?"]),
    ("zombie", "hostile", "Zombie", ["A zombie, shambling like the crew at dawn. Kept my distance all the same."]),
    ("skeleton", "hostile", "Skeleton", ["A skeleton with a bow. Bones and bad manners."]),
    ("creeper", "hostile", "Creeper", ["A creeper. Drew it from very, very far away."]),
    ("spider", "hostile", "Spider", ["A spider the size of a rum barrel. Shall be sleeping with the lamp lit."]),
    ("drowned", "hostile", "Drowned", ["One of the drowned, still wearing what the sea left it. A warning to sailors."]),
    ("oak", "tree", "Oak", ["Oak. Honest wood. Builds ships, barrels and grudges."]),
    ("birch", "tree", "Birch", ["Birch, pale as Reed after a night at the Tankard. Good for little but kindling and regret."]),
    ("spruce", "tree", "Spruce", ["Spruce, tall and gloomy. Smells like a cold harbour morning."]),
    ("jungle", "tree", "Jungle", ["Jungle wood, wrapped in vines. Something in there is watching me draw it."]),
    ("acacia", "tree", "Acacia", ["Acacia, crooked as a Roto smuggler. Pretty, though."]),
    ("dark_oak", "tree", "Dark oak", ["Dark oak, thick enough to hide a tavern under. Someone probably has."]),
    ("cherry", "tree", "Cherry", ["Cherry blossom. Even the hardest pirate goes quiet under one."]),
    ("mangrove", "tree", "Mangrove", ["Mangrove, standing in the water like it is waiting for a ship. Same, friend."]),
    ("pale_oak", "tree", "Pale oak", ["Pale oak. Something about it raises the hair on my neck."]),
]

NPC_BOX_HINT = "Describe {npc} in your own words..."

TRIGGERS_DOC = {
    "types": [
        {"id": "advancement", "label": "Earns an advancement", "value": "advancement id, e.g. minecraft:story/mine_diamond", "var": "advancement"},
        {"id": "biome", "label": "First visit to a biome", "value": "biome id, e.g. minecraft:cherry_grove", "var": "biome"},
        {"id": "kill", "label": "First kill of a mob type", "value": "mob id, e.g. minecraft:warden", "var": "mob"},
        {"id": "craft", "label": "First craft of an item", "value": "item id, e.g. minecraft:spyglass", "var": "item"},
        {"id": "fish", "label": "Catches a fish", "value": "item id, or blank for any catch", "var": "item"},
        {"id": "region", "label": "Enters a region", "value": "WorldGuard region id", "var": "location"},
        {"id": "command", "label": "/log trigger command", "value": "nothing needed; GMs and command blocks fire it", "var": "text"},
    ]
}


def read_yaml(path):
    with open(path, encoding="utf-8") as f:
        return yaml.safe_load(f)


def is_draft(path, key):
    """True when the block for this top-level key is still marked # DRAFT."""
    text = path.read_text(encoding="utf-8")
    m = re.search(r"^" + re.escape(key) + r":\s*\n((?:[ \t].*\n|\s*\n)*)", text, re.M)
    return bool(m and "# DRAFT" in m.group(1))


def slug(s):
    return re.sub(r"[^A-Za-z0-9_\-]", "-", s)[:120]


def build():
    docs = []  # (collection, id, data)
    tpl_path = RES / "templates.yml"
    tpl = read_yaml(tpl_path)
    for order, (key, label, help_text, ph) in enumerate(EVENTS):
        lines = tpl.get(key) or []
        docs.append(("entries", key, {"label": label, "help": help_text, "placeholders": ph,
                                     "lines": [str(l) for l in lines], "order": order,
                                     "reviewed": not is_draft(tpl_path, key)}))
    for region, lines in (tpl.get("first-visit-regions") or {}).items():
        docs.append(("regions", slug(region), {"region": region, "lines": [str(l) for l in lines], "reviewed": True}))
    causes_draft = is_draft(tpl_path, "death-causes")
    for order, (cause, phrases) in enumerate((tpl.get("death-causes") or {}).items()):
        docs.append(("causes", slug(cause), {"cause": cause, "phrases": [str(p) for p in phrases], "order": order,
                                            "reviewed": not causes_draft}))
    existing_subjects = tpl.get("subject-notes") or {}
    for order, (key, kind, label, lines) in enumerate(SUBJECTS):
        lines = existing_subjects.get(key, lines)
        docs.append(("subjects", key, {"kind": kind, "label": label, "lines": lines, "order": order, "reviewed": False}))
    for key, ev in (tpl.get("custom-events") or {}).items():
        docs.append(("custom", slug(key), {"key": key, **ev}))

    cfg = read_yaml(RES / "config.yml")
    match = (((cfg.get("events") or {}).get("notable-item") or {}).get("match")) or []
    docs.append(("settings", "notable", {"match": match}))
    docs.append(("settings", "npc-box", {"hint": tpl.get("npc-box-hint", NPC_BOX_HINT), "reviewed": False}))
    docs.append(("settings", "triggers", TRIGGERS_DOC))

    ev_path = RES / "profiles" / "events.yml"
    ev = read_yaml(ev_path)
    docs.append(("settings", "concept-sections", {"sections": ev.get("sections", {}),
                                                  "blank-pages-per-event": ev.get("blank-pages-per-event", 2)}))
    for order, e in enumerate(ev.get("events") or []):
        docs.append(("concepts", slug(e["id"]), {"id": e["id"], "kind": e.get("kind", "concept"), "title": e.get("title", ""),
                                                "summary": (e.get("summary") or "").rstrip("\n"),
                                                "reports": {k: (v or "").rstrip("\n") for k, v in (e.get("reports") or {}).items()},
                                                "order": order, "reviewed": False}))
    for kp in sorted((RES / "profiles" / "kings").glob("*.yml")):
        k = read_yaml(kp)
        pages = [{"key": p.get("key", ""), "section": p.get("section", ""), "title": p.get("title", ""),
                  "text": (p.get("text") or "").rstrip("\n"), "fill": bool(p.get("fill", False))} for p in k.get("pages") or []]
        docs.append(("kings", slug(k["id"]), {"id": k["id"], "name": k.get("name", ""), "playedBy": k.get("played-by", ""),
                                             "blurb": k.get("blurb", ""), "order": k.get("order", 0), "pages": pages,
                                             "log": k.get("log") or [], "reviewed": False}))
    layout = read_yaml(RES / "layout.yml")
    for order, t in enumerate(layout.get("tabs") or []):
        if isinstance(t, dict) and t.get("intro") and t.get("kind") != "trash":
            docs.append(("tabintros", slug(t["id"]), {"title": t.get("title", t["id"]), "intro": t["intro"], "order": order,
                                                      "reviewed": True}))
    fg = read_yaml(RES / "field-guide.yml")
    for order, (cid, c) in enumerate((fg.get("categories") or {}).items()):
        docs.append(("fieldguide", slug(cid), {"section": c.get("section", ""), "name": c.get("name", ""),
                                               "ids": [str(i) for i in c.get("ids") or []], "order": order, "reviewed": True}))
    return docs


def main():
    out = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "editor-seed")
    out.mkdir(parents=True, exist_ok=True)
    docs = build()
    writes = []
    for coll, doc_id, data in docs:
        f = out / coll / (doc_id + ".json")
        f.parent.mkdir(parents=True, exist_ok=True)
        f.write_text(json.dumps(data, ensure_ascii=False, indent=1), encoding="utf-8")
        writes.append({"op": "set", "collection": coll, "doc_id": doc_id, "file_path": str(f)})
    batches = [writes[i:i + 50] for i in range(0, len(writes), 50)]
    (out / "batches.json").write_text(json.dumps(batches, indent=1), encoding="utf-8")
    print(f"{len(docs)} documents in {len(batches)} batch(es) under {out}")


if __name__ == "__main__":
    main()
