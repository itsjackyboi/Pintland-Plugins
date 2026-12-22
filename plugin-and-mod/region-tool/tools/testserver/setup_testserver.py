"""Build a local Paper 1.21.11 test server for the region tool in run/testserver.

Uses jars you already have (default: your Downloads folder), never downloads anything:
  paper-1.21.11-*.jar, worldedit-bukkit-7.4.2.jar, worldguard-bukkit-7.0.16-beta-01.jar,
  plus the freshly built PintlandRegionTool jar.

The server is offline mode (so the dev client can join as "RegionTester", who is made op), on port
25568 with RCON on 25588, superflat (ground blocks at y = -61), with two regions:
  west_town  polygon, priority 0, x -60..-10, z -30..30. Its east edge (x = -10) is the border
             the autopilot's test town snaps against.
  tavern     box, priority 10, x 20..30, z 0..10. It sits inside the test town on purpose: a
             different priority means it is not a neighbour, so it is no overlap.
Re-running refreshes the plugin jars and the region file (removing any rt_town the last run made);
the world is kept.

Usage (from the "Pintland Region Tool" folder, after ./gradlew build):
  python tools/testserver/setup_testserver.py [--jars C:/path/to/jars]
      [--server run/testserver] [--port 25568]   another folder and port, to run two at once
      [--plugin C:/path/to/PintlandRegionTool-x.jar]   an older plugin (then without the ArenaProbe test plugin)
"""
from __future__ import annotations

import argparse
import glob
import hashlib
import json
import shutil
import uuid
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
TESTER = "RegionTester"
# as awkward as the live server's: a name with spaces once broke setting the priority
WORLD = "Pintland's Test Isle (World 1)-2"
OUR_JAR_PREFIX = "PintlandRegionTool-"
THIRD_PARTY = ["worldedit-bukkit-7.4.2.jar", "worldguard-bukkit-7.0.16-beta-01.jar"]

PROPERTIES = """\
# Local region tool test server. Offline mode: never expose this to the internet.
online-mode=false
server-port=25568
enable-rcon=true
rcon.port=25588
rcon.password=pintlandtest
level-type=minecraft\\:flat
gamemode=creative
spawn-protection=0
view-distance=8
simulation-distance=4
motd=Pintland Region Tool test server
generate-structures=false
spawn-monsters=false
"""

REGIONS = """\
regions:
    west_town:
        type: poly2d
        min-y: -64
        max-y: 319
        points:
        - {x: -60, z: -30}
        - {x: -10, z: -30}
        - {x: -10, z: 30}
        - {x: -60, z: 30}
        priority: 0
        flags: {}
        owners: {}
        members: {}
    tavern:
        type: cuboid
        min: {x: 20.0, y: -64.0, z: 0.0}
        max: {x: 30.0, y: 319.0, z: 10.0}
        priority: 10
        flags: {}
        owners: {}
        members: {}
"""


def tall_world(server: Path) -> None:
    """Raise the overworld to y 2031, Minecraft's own limit, the way a very tall live server does.

    Minecraft's own overworld settings are read from the server jar and only the height is changed.
    """
    for jar in sorted(server.glob("versions/*/*.jar")):
        with zipfile.ZipFile(jar) as z:
            try:
                dim = json.loads(z.read("data/minecraft/dimension_type/overworld.json"))
                version = json.loads(z.read("version.json"))["pack_version"]
            except KeyError:
                continue
        dim["min_y"], dim["height"] = -64, 2096
        pack = server / WORLD / "datapacks/tall"
        out = pack / "data/minecraft/dimension_type/overworld.json"
        out.parent.mkdir(parents=True, exist_ok=True)
        out.write_text(json.dumps(dim, indent=2), "utf-8")
        major = version["data_major"] if "data_major" in version else version["data"]
        (pack / "pack.mcmeta").write_text(json.dumps({"pack": {"description": "Very tall overworld for testing",
                                                              "pack_format": major, "min_format": major, "max_format": major}}), "utf-8")
        print("Overworld height set to -64..2031")
        return
    raise SystemExit("Start the test server once first (run/testserver/run.bat), then run this again: the tall world needs its files.")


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
    ap.add_argument("--server", default=str(ROOT / "run/testserver"))
    ap.add_argument("--port", type=int, default=25568, help="the game's port; RCON is 20 higher")
    ap.add_argument("--plugin", help="use this region tool jar instead of the one just built")
    args = ap.parse_args()
    jars, server = Path(args.jars), Path(args.server).resolve()

    plugins = server / "plugins"
    plugins.mkdir(parents=True, exist_ok=True)
    shutil.copy2(one("paper-1.21.11-*.jar", jars), server / "paper.jar")
    # Only replace jars this script put there itself.
    for old in plugins.glob("*.jar"):
        if old.name.startswith((OUR_JAR_PREFIX, "ArenaProbe-")) or old.name in THIRD_PARTY:
            old.unlink()
    for name in THIRD_PARTY:
        shutil.copy2(jars / name, plugins)
    if args.plugin:
        shutil.copy2(args.plugin, plugins)
    else:
        version = next(x.split("=")[1].strip() for x in (ROOT / "gradle.properties").read_text("utf-8").splitlines() if x.startswith("project_version="))
        shutil.copy2(ROOT / f"regiontool-server/build/libs/{OUR_JAR_PREFIX}{version}.jar", plugins)
        shutil.copy2(ROOT / f"regiontool-probe/build/libs/ArenaProbe-{version}.jar", plugins)

    props = server / "server.properties"
    if not props.exists():
        props.write_text(PROPERTIES, "utf-8")
    lines = [x for x in props.read_text("utf-8").splitlines() if not x.startswith(("level-name=", "server-port=", "rcon.port="))]
    props.write_text("\n".join(lines + [f"level-name={WORLD}", f"server-port={args.port}", f"rcon.port={args.port + 20}"]) + "\n", "utf-8")
    eula = server / "eula.txt"
    if not eula.exists():
        eula.write_text("# Minecraft EULA: https://aka.ms/MinecraftEULA\neula=true\n", "utf-8")
    (server / "ops.json").write_text(json.dumps([{"uuid": offline_uuid(TESTER), "name": TESTER, "level": 4,
                                                   "bypassesPlayerLimit": False}], indent=2), "utf-8")
    regions = plugins / "WorldGuard/worlds" / WORLD
    regions.mkdir(parents=True, exist_ok=True)
    (regions / "regions.yml").write_text(REGIONS, "utf-8")
    towns = plugins / "PintlandRegionTool/towns.json"
    if towns.exists():
        towns.unlink()  # the towns the last run made
    for name in ("arenas.json", "arenas.json.bak"):
        (plugins / "PintlandRegionTool" / name).unlink(missing_ok=True)
    borders = plugins / "PintlandRegionTool/borders.yml"
    if borders.exists():
        borders.unlink()  # start each run with every region on "auto"
    (server / "run.bat").write_text("@echo off\r\njava -Xms1G -Xmx2G -jar paper.jar --nogui\r\npause\r\n", "utf-8")
    tall_world(server)
    print(f"Test server ready in {server}")


if __name__ == "__main__":
    main()
