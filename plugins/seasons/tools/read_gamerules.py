"""Reads the game_rules compound out of level.dat.

Necessary because Minecraft 1.21.11 renamed gamerules to namespaced ids (doWeatherCycle ->
minecraft:advance_weather), and /gamerule over RCON rejects both the old and new spellings on
this build. Reading the saved world data sidesteps the command entirely.
"""
import gzip
import os
import struct
import sys

WORLD = os.environ.get("PINTLAND_LEVEL_DAT", "testserver/world/level.dat")

TAG_END, TAG_BYTE, TAG_SHORT, TAG_INT, TAG_LONG = 0, 1, 2, 3, 4
TAG_FLOAT, TAG_DOUBLE, TAG_STRING = 5, 6, 8

FIXED = {TAG_BYTE: 1, TAG_SHORT: 2, TAG_INT: 4, TAG_LONG: 8, TAG_FLOAT: 4, TAG_DOUBLE: 8}


def parse_flat_compound(blob, pos):
    """Parses a compound of scalar tags, which is all game_rules ever contains."""
    out = {}
    while True:
        kind = blob[pos]
        pos += 1
        if kind == TAG_END:
            return out, pos
        (name_len,) = struct.unpack(">H", blob[pos:pos + 2])
        name = blob[pos + 2:pos + 2 + name_len].decode("utf8")
        pos += 2 + name_len
        if kind == TAG_STRING:
            (vlen,) = struct.unpack(">H", blob[pos:pos + 2])
            out[name] = blob[pos + 2:pos + 2 + vlen].decode("utf8")
            pos += 2 + vlen
        elif kind in FIXED:
            width = FIXED[kind]
            raw = blob[pos:pos + width]
            pos += width
            if kind == TAG_BYTE:
                out[name] = bool(raw[0])
            elif kind == TAG_INT:
                out[name] = struct.unpack(">i", raw)[0]
            else:
                out[name] = int.from_bytes(raw, "big")
        else:
            raise ValueError(f"unexpected tag {kind} for {name}")


def read_rules(path=WORLD):
    with gzip.open(path, "rb") as fh:
        blob = fh.read()
    marker = b"\x0a\x00\x0agame_rules"
    idx = blob.find(marker)
    if idx == -1:
        raise SystemExit("game_rules compound not found")
    rules, _ = parse_flat_compound(blob, idx + len(marker))
    return rules


if __name__ == "__main__":
    rules = read_rules()
    booleans = {k: v for k, v in rules.items() if isinstance(v, bool)}
    print(f"{len(rules)} gamerules in level.dat\n")

    interesting = ["minecraft:advance_weather", "minecraft:advance_time",
                   "minecraft:daylight_cycle", "minecraft:advance_daylight"]
    for key in sorted(rules):
        if any(w in key for w in ("weather", "time", "daylight", "cycle", "sleep")):
            print(f"   {key:<45} = {rules[key]}")

    if len(sys.argv) > 2:
        want_weather, want_daylight = sys.argv[1] == "true", sys.argv[2] == "true"
        weather_key = "minecraft:advance_weather"
        time_key = next((k for k in rules if "advance_time" in k or "daylight" in k), None)
        ok = True
        got = rules.get(weather_key)
        good = got == want_weather
        ok &= good
        print(f"\n{'PASS' if good else 'FAIL'}  {weather_key} = {got} (expected {want_weather})")
        if time_key:
            got = rules.get(time_key)
            good = got == want_daylight
            ok &= good
            print(f"{'PASS' if good else 'FAIL'}  {time_key} = {got} (expected {want_daylight})")
        sys.exit(0 if ok else 1)
