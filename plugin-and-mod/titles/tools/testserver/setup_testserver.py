"""Build a local Paper 1.21.11 test server for the title cards in run/testserver.

Uses jars you already have (default: your Downloads folder), never downloads anything:
  paper-1.21.11-*.jar, worldguard-bukkit-7.0.15.jar, worldedit-bukkit-7.4.2.jar,
  plus PintlandSeasons from the Seasons project and the freshly built PintlandTitles jar.

The server is offline-mode (so the dev client can join as "TitleTester", who is made op so the
autopilot can teleport and preview), on port 25567 with RCON on 25587, superflat, with regions:
  aleforge  around spawn (-150..150), so Aleforge's first-visit card shows on join
  rotto     at 900..1100, Roto Kaiishi, reached with /tp TitleTester 1000 -60 1000
  cloister  at -1100..-900, The Cloister (a point of interest)
Re-running refreshes the plugin jars, the region file and places.json; the world is kept.

Usage (from the "Pintland Titles" folder, after ./gradlew build):
  python tools/testserver/setup_testserver.py [--jars C:/path/to/jars]
"""
from __future__ import annotations

import argparse
import glob
import hashlib
import json
import shutil
import uuid
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SERVER = ROOT / "run/testserver"
SEASONS_LIBS = ROOT.parent / "Seasons Plugin 1.1.0/build/libs"
TESTER = "TitleTester"

PROPERTIES = """\
# Local title cards test server. Offline mode: never expose this to the internet.
online-mode=false
server-port=25567
enable-rcon=true
rcon.port=25587
rcon.password=pintlandtest
level-type=minecraft\\:flat
gamemode=creative
spawn-protection=0
view-distance=6
simulation-distance=4
motd=Pintland Titles test server
generate-structures=false
spawn-monsters=false
"""


def cuboid(name: str, x0: int, x1: int) -> str:
    return f"""    {name}:
        type: cuboid
        min: {{x: {x0}.0, y: -64.0, z: {x0}.0}}
        max: {{x: {x1}.0, y: 320.0, z: {x1}.0}}
        priority: 0
        flags: {{}}
        owners: {{}}
        members: {{}}
"""


REGIONS = "regions:\n" + cuboid("aleforge", -150, 150) + cuboid("rotto", 900, 1100) + cuboid("cloister", -1100, -900)


def offline_uuid(name: str) -> str:
    """The UUID an offline-mode server gives a player: name-based v3 of 'OfflinePlayer:<name>'."""
    h = bytearray(hashlib.md5(f"OfflinePlayer:{name}".encode()).digest())
    h[6] = (h[6] & 0x0F) | 0x30
    h[8] = (h[8] & 0x3F) | 0x80
    return str(uuid.UUID(bytes=bytes(h)))


def one(pattern: str, where: Path) -> Path:
    found = sorted(glob.glob(str(where / pattern)))
    if not found:
        raise SystemExit(f"Missing {pattern} in {where}")
    return Path(found[-1])


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--jars", default=str(Path.home() / "Downloads"), help="folder holding the server and plugin jars")
    jars = Path(ap.parse_args().jars)

    plugins = SERVER / "plugins"
    plugins.mkdir(parents=True, exist_ok=True)
    shutil.copy2(one("paper-1.21.11-*.jar", jars), SERVER / "paper.jar")
    for old in plugins.glob("*.jar"):
        old.unlink()  # only jars this script copied in last time
    shutil.copy2(jars / "worldguard-bukkit-7.0.15.jar", plugins)
    shutil.copy2(jars / "worldedit-bukkit-7.4.2.jar", plugins)
    seasons = sorted(SEASONS_LIBS.glob("PintlandSeasons-*.jar"), key=lambda p: [int(x) for x in p.stem.split("-")[1].split(".")])
    if seasons:
        shutil.copy2(seasons[-1], plugins)  # the newest: 1.1.1 and up leave the join title to the mod
    else:
        print("note: PintlandSeasons jar not found, cards will have no date line")
    shutil.copy2(one("PintlandTitles-*.jar", ROOT / "pintland-titles-server/build/libs"), plugins)

    data = plugins / "PintlandTitles"
    data.mkdir(exist_ok=True)
    shutil.copy2(ROOT / "pintland-titles-server/src/main/resources/places.json", data / "places.json")

    props = SERVER / "server.properties"
    if not props.exists():
        props.write_text(PROPERTIES, "utf-8")
    eula = SERVER / "eula.txt"
    if not eula.exists():
        eula.write_text("# Minecraft EULA: https://aka.ms/MinecraftEULA\neula=true\n", "utf-8")
    (SERVER / "ops.json").write_text(json.dumps([{"uuid": offline_uuid(TESTER), "name": TESTER, "level": 4,
                                                   "bypassesPlayerLimit": False}], indent=2), "utf-8")
    regions = plugins / "WorldGuard/worlds/world"
    regions.mkdir(parents=True, exist_ok=True)
    (regions / "regions.yml").write_text(REGIONS, "utf-8")
    (SERVER / "run.bat").write_text("@echo off\r\njava -Xms1G -Xmx2G -jar paper.jar --nogui\r\npause\r\n", "utf-8")
    print(f"Test server ready in {SERVER}")


if __name__ == "__main__":
    main()
