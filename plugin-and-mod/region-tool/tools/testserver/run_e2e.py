"""Runs the whole end-to-end check: sets up the test server, starts it, runs the autopilot client,
then asks WorldGuard over RCON whether the region really exists with the right shape and priority.

Usage (from the "Pintland Region Tool" folder):
  ./gradlew build
  python tools/testserver/run_e2e.py

Screenshots land in regiontool/run-test/screenshots/, the client's own check list in
regiontool/run-test/autopilot-result.txt.
"""
from __future__ import annotations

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
RESULT = ROOT / "regiontool/run-test/autopilot-result.txt"


def start(log) -> subprocess.Popen:
    return subprocess.Popen(["java", "-Xms1G", "-Xmx2G", "-jar", "paper.jar", "--nogui"], cwd=SERVER,
                            stdin=subprocess.PIPE, stdout=log, stderr=subprocess.STDOUT)


def main() -> int:
    subprocess.run([sys.executable, str(ROOT / "tools/testserver/setup_testserver.py")], check=True)
    log = open(SERVER / "e2e-server.log", "w", encoding="utf-8")
    server = start(log)
    try:
        r = rcon.connect_with_retry(attempts=90, delay=2.0)
        print("server up:", r.cmd("regiontool status"))
        if RESULT.exists():
            RESULT.unlink()
        gradlew = str(ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew"))
        subprocess.run([gradlew, ":regiontool:runTestClient", "--console=plain"], cwd=ROOT, check=False)

        ok = True
        if RESULT.exists():
            text = RESULT.read_text("utf-8")
            print(text)
            ok = "RESULT ALL PASSED" in text
        else:
            print("The client wrote no result file.")
            ok = False

        r = rcon.connect_with_retry()
        # Read the region back from WorldGuard (rg info answers in the background, which RCON never sees).
        info = r.cmd(f"regiontool region rt_town {WORLD}")
        print("> regiontool region rt_town world\n" + info)
        want = "region rt_town: polygon y-64..2031 [-25,-20, -9,20, 45,25, 40,-20] priority 5"
        if not info.startswith(want):
            print(f"WorldGuard check failed: expected '{want}'")
            ok = False
        # Every region, every block column, through WorldGuard's own lookup.
        # (load: every region's chunks are loaded, so WorldGuard's per-chunk lists are what gets tested)
        verify = r.cmd(f"regiontool verify {WORLD} load")
        print("> regiontool verify world load\n" + verify)
        if " 0 unexplained), 0 shared between neighbours" not in verify:
            print("WorldGuard verify failed")
            ok = False
        for town in ("harbour", "serpentine", "comb_a", "comb_b", "ring_town", "core_town", "coast_town", "star_town"):
            line = r.cmd(f"regiontool region {town} {WORLD}")
            if not line.startswith(f"region {town}: polygon"):
                print(f"missing strange town {town}: {line}")
                ok = False
        if not r.cmd(f"regiontool region bad_town {WORLD}").endswith(": none"):
            print("bad_town should have been refused")
            ok = False
        shapes = {"1030 -30 30": "underhill", "1030 300 30": "hilltown", "1030 -62 30": "hilltown", "960 100 30": "underhill"}

        def towns(when: str) -> bool:
            good = True
            for block, owner in shapes.items():
                said = r.cmd(f"regiontool at {block} {WORLD}")
                if said != f"at {block}: {owner}":
                    print(f"{when}: expected {owner}, got '{said}'")
                    good = False
            print(f"Underhill and Hilltown {when}: {'right' if good else 'WRONG'}")
            return good

        ok &= towns("after defining")
        # WorldGuard only has plain outlines on file. Its own reload, then a full restart: the shapes must come back.
        r.cmd("rg load")
        time.sleep(4)
        ok &= towns("after /rg load")
        r.cmd("stop")
        r.close()
        server.wait(timeout=60)
        server = start(log)
        r = rcon.connect_with_retry(attempts=90, delay=2.0)
        ok &= towns("after a restart")
        verify = r.cmd(f"regiontool verify {WORLD} load")
        print("> after the restart: " + verify)
        ok &= " 0 unexplained), 0 shared between neighbours" in verify
        # Hilltown's carving only exists because of towns.json: with it out of the way verify must notice the overlap,
        # and putting it back must bring the carving back.
        towns_file = SERVER / "plugins/PintlandRegionTool/towns.json"
        kept = towns_file.read_text("utf-8")
        towns_file.write_text('{"worlds":{}}', "utf-8")
        r.cmd("regiontool reload")
        r.cmd("rg load")
        time.sleep(3)
        blind = r.cmd(f"regiontool verify {WORLD} load")
        if " 0 shared between neighbours" in blind:
            print("verify missed a real overlap: " + blind)
            ok = False
        towns_file.write_text(kept, "utf-8")
        r.cmd("regiontool reload")
        time.sleep(3)
        ok &= towns("after towns.json was lost and restored")
        print("END TO END:", "PASSED" if ok else "FAILED")
        r.cmd("stop")
        r.close()
        return 0 if ok else 1
    finally:
        try:
            server.wait(timeout=60)
        except subprocess.TimeoutExpired:
            server.kill()
        log.close()


if __name__ == "__main__":
    sys.exit(main())
