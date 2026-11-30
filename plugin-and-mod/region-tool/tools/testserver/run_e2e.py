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

SERVER = ROOT / "run/testserver"
RESULT = ROOT / "regiontool/run-test/autopilot-result.txt"


def main() -> int:
    subprocess.run([sys.executable, str(ROOT / "tools/testserver/setup_testserver.py")], check=True)
    log = open(SERVER / "e2e-server.log", "w", encoding="utf-8")
    server = subprocess.Popen(["java", "-Xms1G", "-Xmx2G", "-jar", "paper.jar", "--nogui"], cwd=SERVER,
                              stdin=subprocess.PIPE, stdout=log, stderr=subprocess.STDOUT)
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
        info = r.cmd("regiontool region rt_town world")
        print("> regiontool region rt_town world\n" + info)
        want = "region rt_town: polygon y-64..319 [-25,-20, -9,20, 45,25, 40,-20] priority 5"
        if not info.startswith(want):
            print(f"WorldGuard check failed: expected '{want}'")
            ok = False
        # Every region, every block column, through WorldGuard's own lookup.
        # (load: every region's chunks are loaded, so WorldGuard's per-chunk lists are what gets tested)
        verify = r.cmd("regiontool verify world load")
        print("> regiontool verify world load\n" + verify)
        if " 0 unexplained), 0 shared between neighbours" not in verify:
            print("WorldGuard verify failed")
            ok = False
        for town in ("harbour", "serpentine", "comb_a", "comb_b", "ring_town", "core_town", "coast_town", "star_town"):
            line = r.cmd(f"regiontool region {town} world")
            if not line.startswith(f"region {town}: polygon"):
                print(f"missing strange town {town}: {line}")
                ok = False
        if not r.cmd("regiontool region bad_town world").endswith(": none"):
            print("bad_town should have been refused")
            ok = False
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
