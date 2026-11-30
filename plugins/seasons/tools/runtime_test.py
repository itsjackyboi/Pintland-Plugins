"""End-to-end runtime verification of PintlandSeasons against a live Paper server."""
import re
import sys
import time

from rcon import connect_with_retry

SECTION = re.compile("§.")
failures = []


def strip(text):
    return SECTION.sub("", text)


def check(label, ok, detail):
    status = "PASS" if ok else "FAIL"
    if not ok:
        failures.append(label)
    print(f"{status}  {label:<52} {detail}")


def last_int(text):
    nums = re.findall(r"-?\d+", strip(text))
    return int(nums[-1]) if nums else None


# Minecraft 1.21.11 renamed the gamerules to namespaced ids:
#   doWeatherCycle  -> advance_weather
#   doDaylightCycle -> advance_time
# Bukkit's GameRule.DO_WEATHER_CYCLE still maps onto them, so the plugin is unaffected --
# but the /gamerule command only answers to the spelling its own version knows.
GAMERULE_ALIASES = {
    "doWeatherCycle": ["doWeatherCycle", "advance_weather"],
    "doDaylightCycle": ["doDaylightCycle", "advance_time"],
}


def gamerule(r, name):
    for alias in GAMERULE_ALIASES.get(name, [name]):
        out = strip(r.cmd(f"gamerule {alias}")).strip()
        if "currently set to" in out:
            return out.split(":")[-1].strip()
    return f"<unreadable: {name}>"


def sample_rate(r, label, seconds=30):
    """Measures how many game ticks pass per real minute."""
    t0 = time.monotonic()
    a = last_int(r.cmd("time query daytime"))
    time.sleep(seconds)
    b = last_int(r.cmd("time query daytime"))
    elapsed = time.monotonic() - t0
    delta = (b - a) % 24000
    per_min = delta * 60.0 / elapsed
    print(f"      {label}: {a} -> {b} over {elapsed:.1f}s = {per_min:.0f} game ticks/min")
    return per_min


def main():
    r = connect_with_retry()
    print("connected via RCON\n")

    print("--- 1. plugin loaded, calendar resolves ---")
    date = strip(r.cmd("pintland date"))
    print(date)
    check("date line present", "12th Keg of Goldsun" in date, "Goldsun keg 12")
    check("cycle and year correct", "Cycle 94, Year 466" in date, "Cycle 94, Year 466")
    check("day of year", "Day 217/360" in date.replace("  ", " "), "217/360")
    check("season is Goldsun", "Goldsun" in date, "Goldsun")

    print("\n--- 2. gamerules taken over correctly ---")
    weather_rule = gamerule(r, "doWeatherCycle")
    daylight_rule = gamerule(r, "doDaylightCycle")
    check("doWeatherCycle disabled (plugin drives weather)", weather_rule == "false", weather_rule)
    check("doDaylightCycle left alone outside Veilfrost", daylight_rule == "true", daylight_rule)

    print("\n--- 3. vanilla clock rate in Goldsun (baseline) ---")
    r.cmd("time set 1000")
    vanilla = sample_rate(r, "Goldsun day")
    check("vanilla runs at ~1200 ticks/min", 1100 < vanilla < 1300, f"{vanilla:.0f}")

    print("\n--- 4. Veilfrost takes over the clock ---")
    print(strip(r.cmd("pintland override veilfrost")))
    time.sleep(2)
    daylight_rule = gamerule(r, "doDaylightCycle")
    check("doDaylightCycle disabled during Veilfrost", daylight_rule == "false", daylight_rule)

    print("\n--- 5. Veilfrost day should run FAST (7 min -> ~1714 ticks/min) ---")
    r.cmd("time set 1000")
    time.sleep(1)
    day_rate = sample_rate(r, "Veilfrost day")
    check("Veilfrost day ~1714 ticks/min", 1600 < day_rate < 1830, f"{day_rate:.0f}")
    check("Veilfrost day is faster than vanilla", day_rate > vanilla * 1.25, f"{day_rate:.0f} vs {vanilla:.0f}")

    print("\n--- 6. Veilfrost night should run SLOW (30 min -> ~400 ticks/min) ---")
    r.cmd("time set 13000")
    time.sleep(1)
    night_rate = sample_rate(r, "Veilfrost night")
    check("Veilfrost night ~400 ticks/min", 340 < night_rate < 470, f"{night_rate:.0f}")
    check("Veilfrost night is slower than vanilla", night_rate < vanilla * 0.5, f"{night_rate:.0f} vs {vanilla:.0f}")

    ratio = day_rate / night_rate
    check("day/night ratio ~4.29 (30min/7min)", 3.7 < ratio < 5.0, f"{ratio:.2f}")

    print("\n--- 7. clock is handed back when Veilfrost ends ---")
    print(strip(r.cmd("pintland override goldsun")))
    time.sleep(2)
    daylight_rule = gamerule(r, "doDaylightCycle")
    check("doDaylightCycle restored after Veilfrost", daylight_rule == "true", daylight_rule)

    print("\n--- 8. weather bias: 200 rolls per season ---")
    expectations = {"stormtide": 0.70, "goldsun": 0.05, "veilfrost": 0.25, "holiday-keg": 0.10}
    for season, expected in expectations.items():
        r.cmd(f"pintland override {season}")
        time.sleep(0.3)
        wet = 0
        trials = 200
        for _ in range(trials):
            # /pintland weather reports what it rolled, one line per managed world.
            rolled = strip(r.cmd("pintland weather"))
            if "Precipitation" in rolled or "Thunderstorm" in rolled:
                wet += 1
        observed = wet / trials
        # 200 trials: 3 sigma is at most ~0.106, so a generous +/-0.09 band still
        # separates every configured season from its neighbours.
        ok = abs(observed - expected) < 0.09
        check(f"{season} wet rate ~{expected:.0%}", ok, f"observed {observed:.1%} ({wet}/{trials})")

    print("\n--- 9. override releases back to the real calendar ---")
    print(strip(r.cmd("pintland override off")))
    date = strip(r.cmd("pintland date"))
    check("back on real calendar (Goldsun)", "Goldsun" in date and "overridden" not in date, "Goldsun")

    print("\n--- 10. reload works ---")
    out = strip(r.cmd("pintland reload"))
    print(out)
    check("reload succeeds", "reloaded" in out.lower(), out[:40])

    print()
    if failures:
        print(f"{len(failures)} CHECK(S) FAILED: {', '.join(failures)}")
    else:
        print("ALL RUNTIME CHECKS PASSED")

    r.cmd("save-all")
    r.close()
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
