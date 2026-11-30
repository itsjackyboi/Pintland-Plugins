"""Build a local Paper 1.21.11 test server for the Captain's Log in run/testserver.

Uses jars you already have (default: your Downloads folder), never downloads anything:
  paper-1.21.11-*.jar, worldguard-bukkit-7.0.15.jar, worldedit-bukkit-7.4.2.jar,
  plus PintlandSeasons from the Seasons project and the freshly built PintlandLog jar.

The server is offline-mode (so the dev client can join as "LogTester"), on port 25566 with
RCON on 25586, superflat, and has two WorldGuard regions pre-made:
  aleforge   around spawn (-150..150), so the first-visit entry fires on join
  rum_ridge    at 900..1100, reached with /tp LogTester 1000 -60 1000
  shanty_town  at -1100..-900, for the creative-vs-survival check (see TESTING.md)
Travel only counts in survival by default, so the server's default game mode is survival.

Re-running only refreshes the plugin jars and the region file; the world is kept.

Usage (from the "Pintland Captains Log" folder, after ./gradlew build):
  python tools/testserver/setup_testserver.py [--jars C:/path/to/jars]
"""
from __future__ import annotations

import argparse
import glob
import shutil
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SERVER = ROOT / "run/testserver"
SEASONS_JAR = ROOT.parent / "Seasons Plugin 1.1.0/build/libs/PintlandSeasons-1.1.0.jar"

PROPERTIES = """\
# Local Captain's Log test server. Offline mode: never expose this to the internet.
online-mode=false
# The dev client has no Mojang profile keys; without this it refuses to send chat or commands.
enforce-secure-profile=false
server-port=25566
enable-rcon=true
rcon.port=25586
rcon.password=pintlandtest
level-type=minecraft\\:flat
gamemode=survival
spawn-protection=0
view-distance=6
simulation-distance=4
motd=Captain's Log test server
generate-structures=false
spawn-monsters=false
"""

REGIONS = """\
regions:
    aleforge:
        type: cuboid
        min: {x: -150.0, y: -64.0, z: -150.0}
        max: {x: 150.0, y: 320.0, z: 150.0}
        priority: 0
        flags: {}
        owners: {}
        members: {}
    rum_ridge:
        type: cuboid
        min: {x: 900.0, y: -64.0, z: 900.0}
        max: {x: 1100.0, y: 320.0, z: 1100.0}
        priority: 0
        flags: {}
        owners: {}
        members: {}
    shanty_town:
        type: cuboid
        min: {x: -1100.0, y: -64.0, z: -1100.0}
        max: {x: -900.0, y: 320.0, z: -900.0}
        priority: 0
        flags: {}
        owners: {}
        members: {}
"""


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
    if SEASONS_JAR.exists():
        shutil.copy2(SEASONS_JAR, plugins)
    else:
        print("note: PintlandSeasons jar not found, dates will read 'Unknown date'")
    essentials = sorted(jars.glob("EssentialsX-2.*.jar"))
    if essentials:
        shutil.copy2(essentials[-1], plugins)  # optional: mail arrives as sealed letters
    else:
        print("note: EssentialsX jar not found, mail letters and Duckets entries won't fire")
    shutil.copy2(one("PintlandLog-*.jar", ROOT / "pintland-log-server/build/libs"), plugins)

    props = SERVER / "server.properties"
    if not props.exists():
        props.write_text(PROPERTIES, "utf-8")
    else:
        text = props.read_text("utf-8")
        if "enforce-secure-profile=true" in text:
            props.write_text(text.replace("enforce-secure-profile=true", "enforce-secure-profile=false"), "utf-8")
    eula = SERVER / "eula.txt"
    if not eula.exists():
        eula.write_text("# Minecraft EULA: https://aka.ms/MinecraftEULA\neula=true\n", "utf-8")
    regions = plugins / "WorldGuard/worlds/world"
    regions.mkdir(parents=True, exist_ok=True)
    (regions / "regions.yml").write_text(REGIONS, "utf-8")
    (SERVER / "run.bat").write_text("@echo off\r\njava -Xms1G -Xmx2G -jar paper.jar --nogui\r\npause\r\n", "utf-8")
    print(f"Test server ready in {SERVER}")


if __name__ == "__main__":
    main()
