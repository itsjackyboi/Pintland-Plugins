"""Runs the whole end-to-end check: sets up the test server, starts it, runs the autopilot client,
then asks the server over RCON whether everything really is as it should be.

It has two parts. "regions" is everything about WorldGuard regions; "arenas" is the play areas, drawn
in the towns the first part made, and the proof that no region noticed them.

Usage (from the "Pintland Region Tool" folder):
  ./gradlew build
  python tools/testserver/run_e2e.py
  python tools/testserver/run_e2e.py --parts arenas --keep      only the second part, on the world as it is
  python tools/testserver/run_e2e.py --parts regions --plugin C:/old/PintlandRegionTool-0.2.1.jar
  python tools/testserver/run_e2e.py --parts regions --client "C:/old/source/folder"

Screenshots land in regiontool/run-test/screenshots/, the client's own check list in
regiontool/run-test/autopilot-result.txt.
"""
from __future__ import annotations

import argparse
import os
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(Path(__file__).resolve().parent))
import rcon  # noqa: E402
from setup_testserver import WORLD  # noqa: E402

SERVER = ROOT / "run/testserver"
DATA = SERVER / "plugins/PintlandRegionTool"
UNTOUCHED = {"regions.yml": SERVER / "plugins/WorldGuard/worlds" / WORLD / "regions.yml",
             "towns.json": DATA / "towns.json", "borders.yml": DATA / "borders.yml"}


class Run:
    def __init__(self, client: Path, log):
        self.client, self.log, self.ok = client, log, True
        self.server = self.r = None

    def start(self) -> None:
        self.server = subprocess.Popen(["java", "-Xms1G", "-Xmx2G", "-jar", "paper.jar", "--nogui"], cwd=SERVER,
                                       stdin=subprocess.PIPE, stdout=self.log, stderr=subprocess.STDOUT)
        self.r = rcon.connect_with_retry(attempts=90, delay=2.0)

    def stop(self) -> None:
        self.r.cmd("stop")
        self.r.close()
        self.server.wait(timeout=60)

    def expect(self, good: bool, what: str) -> None:
        print(("PASS " if good else "FAIL ") + what, flush=True)
        self.ok &= bool(good)

    def play(self, part: str) -> str:
        """Lets the autopilot client do one part. Gives back its check list."""
        result = self.client / "regiontool/run-test/autopilot-result.txt"
        result.unlink(missing_ok=True)
        gradlew = str(self.client / ("gradlew.bat" if os.name == "nt" else "gradlew"))
        self.r.close()
        subprocess.run([gradlew, ":regiontool:runTestClient", "--console=plain", "-q", f"-PtestPart={part}"], cwd=self.client, check=False,
                       stdout=open(SERVER / f"e2e-client-{part}.log", "w", encoding="utf-8"), stderr=subprocess.STDOUT)
        self.r = rcon.connect_with_retry()
        text = result.read_text("utf-8") if result.exists() else "The client wrote no result file."
        print(text)
        self.expect("RESULT ALL PASSED" in text, f"the autopilot's own checks ({part})")
        return text


def regions(run: Run) -> None:
    # Read the region back from WorldGuard (rg info answers in the background, which RCON never sees).
    info = run.r.cmd(f"regiontool region rt_town {WORLD}")
    want = "region rt_town: polygon y-64..2031 [-25,-20, -9,20, 45,25, 40,-20] priority 5"
    run.expect(info.startswith(want), "WorldGuard has the test town: " + info)

    def verify(when: str) -> None:
        # Every region, every block column, through WorldGuard's own lookup.
        # (load: every region's chunks are loaded, so WorldGuard's per-chunk lists are what gets tested)
        said = run.r.cmd(f"regiontool verify {WORLD} load")
        run.expect(" 0 unexplained), 0 shared between neighbours" in said, f"{when}: {said}")

    verify("WorldGuard agrees")
    for town in ("harbour", "serpentine", "comb_a", "comb_b", "ring_town", "core_town", "coast_town", "star_town"):
        run.expect(run.r.cmd(f"regiontool region {town} {WORLD}").startswith(f"region {town}: polygon"), f"strange town {town} is there")
    run.expect(run.r.cmd(f"regiontool region bad_town {WORLD}").endswith(": none"), "bad_town was refused")
    shapes = {"1030 -30 30": "underhill", "1030 300 30": "hilltown", "1030 -62 30": "hilltown", "960 100 30": "underhill"}

    def towns(when: str) -> None:
        wrong = [f"{b}: {said}" for b, owner in shapes.items() if (said := run.r.cmd(f"regiontool at {b} {WORLD}")) != f"at {b}: {owner}"]
        run.expect(not wrong, f"Underhill and Hilltown {when}" + (f": {wrong}" if wrong else ""))

    towns("after defining")
    # WorldGuard only has plain outlines on file. Its own reload, then a full restart: the shapes must come back.
    run.r.cmd("rg load")
    time.sleep(4)
    towns("after /rg load")
    run.stop()
    run.start()
    towns("after a restart")
    verify("after the restart")
    # Hilltown's carving only exists because of towns.json: with it out of the way verify must notice the overlap,
    # and putting it back must bring the carving back.
    kept = UNTOUCHED["towns.json"].read_bytes()
    UNTOUCHED["towns.json"].write_text('{"worlds":{}}', "utf-8")
    run.r.cmd("regiontool reload")
    run.r.cmd("rg load")
    time.sleep(3)
    run.expect(" 0 shared between neighbours" not in run.r.cmd(f"regiontool verify {WORLD} load"), "verify notices a real overlap")
    UNTOUCHED["towns.json"].write_bytes(kept)
    run.r.cmd("regiontool reload")
    time.sleep(3)
    towns("after towns.json was lost and restored")


def files() -> dict:
    return {name: p.read_bytes() if p.exists() else None for name, p in UNTOUCHED.items()}


def arenas(run: Run, before: dict) -> None:
    def same(when: str) -> None:
        now = files()
        for name, was in before.items():
            run.expect(now[name] == was, f"{name} is the same, byte for byte, {when}" + ("" if was else " (there was none, and there is none)"))

    def listed() -> dict:
        lines = [x.split(" | ") for x in run.r.cmd("arenaprobe list").splitlines() if x.startswith("probe ") and " | " in x]
        return {x[0].split()[1]: x[1:] for x in lines}

    same("after drawing play areas")
    first = listed()
    for a, v in first.items():
        print("   ", a, v)
    run.expect(set(first) == {"underhill", "hilltown", "council_rooms", "back_streets"}, "another plugin sees all four, by their ids")
    run.expect(first["council_rooms"][:6] == ["Council Hall", "Hilltown", "part", "on", "probe_race", "world"], "name, town, games and world of a small one")
    run.expect(first["council_rooms"][6] == "1010,-61,12..1041,-39,49", "its bounds: lowest corner in, highest corner out")
    run.expect(first["underhill"][1:6] == ["Underhill", "full", "on", "all", "world"], "Underhill is a full town, for all games")
    events = [x for x in run.r.cmd("arenaprobe events").splitlines() if x.startswith("event ")]
    print("   ", events)
    run.expect(events[:4] == [f"event main {x}=on" for x in ("underhill", "hilltown", "council_rooms", "back_streets")]
               and "event main council_hall_copy=off" in events and "event main council_hall_copy=gone" in events
               and all(x.startswith("event main ") for x in events), "it was told of every change, on the main thread")
    for a in ("underhill", "hilltown"):
        said = run.r.cmd(f"arenaprobe compare {a} {a}")
        run.expect(" 0 wrong, on 4 threads" in said and " 0 inside" not in said, said)
    on_file = (DATA / "arenas.json").read_bytes()
    run.stop()
    run.start()
    run.expect(listed() == first, "after a restart another plugin sees exactly the same")
    run.expect((DATA / "arenas.json").read_bytes() == on_file, "and arenas.json is the same")
    same("after a restart")

    # the regions change and go; their copies stay as they were
    run.r.cmd("arenaprobe hold")
    print("   ", run.r.cmd("arenaprobe shrink hilltown"), "|", run.r.cmd("arenaprobe remove underhill"))
    run.expect(listed() == first, "one region changed, the other deleted: the play areas are exactly as before")
    run.expect(" 0 wrong" not in run.r.cmd("arenaprobe compare hilltown hilltown"), "(and the region really did change)")
    print("   ", run.r.cmd("arenaprobe remove hilltown"))
    run.expect(listed() == first, "both deleted: still the same")

    # an arena handed out earlier never changes: edit the file, reload, and look at the old objects
    text = on_file.decode("utf-8")
    (DATA / "arenas.json").write_text(text.replace('"Council Hall"', '"Town Hall"').replace('"minY": -61', '"minY": -60'), "utf-8")
    run.r.cmd("regiontool reload")
    now = listed()
    run.expect(now["council_rooms"][0] == "Town Hall" and now["council_rooms"] != first["council_rooms"], "a changed file is picked up by /regiontool reload")
    held = run.r.cmd("arenaprobe held")
    run.expect("4 of 4 unchanged" in held and " 0 replaced" not in held, "arenas handed out before that didn't change: " + held)
    (DATA / "arenas.json").write_text("{ broken", "utf-8")
    run.r.cmd("regiontool reload")
    run.expect((DATA / "arenas.json").read_text("utf-8") == "{ broken", "a broken file is left alone")
    (DATA / "arenas.json").write_bytes(on_file)
    run.r.cmd("regiontool reload")
    run.expect(listed() == first, "and with the good one back, so is everything")


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--parts", default="regions,arenas")
    ap.add_argument("--keep", action="store_true", help="don't reset the regions; only play areas start afresh")
    ap.add_argument("--plugin", help="an older region tool jar for the server")
    ap.add_argument("--client", default=str(ROOT), help="another source folder to run the client from")
    args = ap.parse_args()
    parts = args.parts.split(",")
    setup = [sys.executable, str(ROOT / "tools/testserver/setup_testserver.py")]
    if args.plugin:
        setup += ["--plugin", args.plugin]
    kept = files() if args.keep else {}
    subprocess.run(setup, check=True)
    for name, data in kept.items():
        if data is not None:
            UNTOUCHED[name].write_bytes(data)
    log = open(SERVER / "e2e-server.log", "w", encoding="utf-8")
    run = Run(Path(args.client).resolve(), log)
    try:
        run.start()
        print("server up:", run.r.cmd("regiontool status"))
        if "regions" in parts:
            text = run.play("regions")
            if args.plugin:
                run.expect("INFO play areas on this server: false" in text, "no play areas with the older plugin")
            regions(run)
        if "arenas" in parts:
            before = files()
            run.play("arenas")
            arenas(run, before)
        run.r.cmd("stop")
        run.r.close()
        return 0 if run.ok else 1
    except Exception as e:
        run.ok = False
        print("STOPPED:", repr(e))
        raise
    finally:
        print("END TO END:", "PASSED" if run.ok else "FAILED", flush=True)
        try:
            run.server.wait(timeout=60)
        except subprocess.TimeoutExpired:
            run.server.kill()
        log.close()


if __name__ == "__main__":
    sys.exit(main())
