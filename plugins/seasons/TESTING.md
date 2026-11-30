# Testing PintlandSeasons

Three tiers, cheapest first. Tier 1 needs no server at all.

> **Status:** all three tiers have been run against Paper **1.21.11** — 45 unit assertions and 20 runtime checks, all passing. Measured results are in [Verified results](#verified-results) at the bottom. The only behaviour not covered automatically is the Veilfrost sleep skip, which needs a real player in a bed (§3b).

## ⚠️ Gamerule names changed in 1.21.11

Minecraft renamed the gamerules to namespaced ids at some point after 1.21.4:

| Old name | 1.21.11 name |
|---|---|
| `doWeatherCycle` | `advance_weather` |
| `doDaylightCycle` | `advance_time` |

`/gamerule doWeatherCycle` returns *"Incorrect argument for command"* on 1.21.11 — that is the server rejecting the old spelling, **not** a plugin fault. Use whichever name your version knows.

The plugin itself is unaffected: it goes through Bukkit's `GameRule.DO_WEATHER_CYCLE` constant, which maps onto the renamed rule automatically. This was confirmed by reading `level.dat` directly — see `tools/read_gamerules.py`.

---

## Tier 1 — Calendar math (no server, ~20 seconds)

```bash
./gradlew test
```

45 assertions covering the anchor date, keg drift across all 360 days, season boundaries, cycle arithmetic, and dates before the anchor. This is the part that would fail *silently* in game — a drifting keg looks perfectly plausible for months — so it is worth running after any change to `PintlandDate`.

---

## Tier 2 — Does it load and know the date? (~2 minutes)

Start a Paper 1.21.x server with the jar in `plugins/`. On boot the console should print:

```
[PintlandSeasons] Pintland calendar online: Mooringday in the 12th Keg of Goldsun, Cycle 94, Year 466 (day 217/360).
[PintlandSeasons] Season: Goldsun.
```

If the date on that line matches today's real date mapped through the anchor, the calendar is wired up correctly. Then in game:

```
/pintland date
```

You should see the date, the season, the wet chance for the season, and a per-world weather line.

**Verify the plugin actually took control of the gamerules:**

```
/gamerule advance_weather
```

(On 1.21.4–1.21.x builds that predate the rename, use `/gamerule doWeatherCycle`.)

Should report `false` — the plugin has taken over. `advance_time` / `doDaylightCycle` stays `true` outside Veilfrost, which is correct: vanilla handles the clock in Stormtide and Goldsun.

Query it a second or two after boot. The plugin flips the rule on its first scheduled tick, so a query issued in the same instant the server finishes starting can still catch the old value.

---

## Tier 3 — Does the behaviour actually change? (~5 minutes)

### 3a. The Veilfrost clock — the precise test

This is the most satisfying one to verify, because it produces an exact number.

```
/pintland override veilfrost
/gamerule advance_time
```

Should now report `false` — the plugin is driving the clock by hand.

Now measure the rate. Run this, wait exactly 60 seconds, run it again:

```
/time query daytime
```

Compare the difference against the table. The three cases are far enough apart that you cannot mistake one for another:

| Situation | Game ticks per real minute |
|---|---|
| Vanilla (Stormtide / Goldsun) | **1200** |
| Veilfrost, during the day (`daytime` < 12000) | **~1714** |
| Veilfrost, during the night (`daytime` ≥ 12000) | **~400** |

The day figure is `12000 ÷ 7 minutes`; the night figure is `12000 ÷ 30 minutes`. If you see roughly 1714 while the sun is up and roughly 400 after dusk, the 7/30 split is working.

To jump straight to the night half without waiting:

```
/time set 12100
```

...then sample `/time query daytime` twice more. You should now see ~400/minute.

### 3b. Sleep skip during Veilfrost

Still overridden to Veilfrost, at night, get in a bed. You should wake at dawn with a clear sky. This is the case that would otherwise be broken — with `doDaylightCycle` off, vanilla will not skip the night on its own, so this is testing the plugin's own reimplementation, not Minecraft's.

If you are alone on the server it works immediately. With others online it respects `playersSleepingPercentage`.

### 3c. Weather bias

Weather is probabilistic, so a single observation proves nothing — you need several rolls. Force them:

```
/pintland override stormtide
/pintland weather
```

Each `/pintland weather` is one independent roll at the season's odds. Run it ten times in Stormtide and you should see rain roughly seven times; run it ten times in Goldsun and you should expect zero or one. If you get a dry Stormtide roll, that is the 30% — roll again.

To watch it happen on its own rather than forcing it, drop the durations so rolls come once a minute. In `plugins/PintlandSeasons/config.yml`:

```yaml
weather:
  stormtide:
    wet-duration-minutes:   { min: 1, max: 1 }
    clear-duration-minutes: { min: 1, max: 1 }
```

Then `/pintland reload` and watch for twenty minutes — about fourteen of those minutes should be wet.

**Snow vs. rain:** fly to a snowy biome (`/tp` to a Snowy Taiga or Ice Spikes) during a wet roll and confirm it is snowing there while it rains in temperate biomes. This is vanilla behaviour the plugin deliberately leaves alone, so it is really a check that the plugin did *not* break it.

### 3d. Join title

Log in. One second after you spawn you should get the date centre-screen — day name on top in the season's colour, keg and season beneath:

```
              Tidecall
      in the 12th Keg of Goldsun
```

Relog to see it again. To check the other seasons' colours, `/pintland override veilfrost` then relog — the title should come up purple and read `in the 12th Keg of Veilfrost`.

If nothing appears, raise `join-title.delay-ticks` — a slow client can still be loading in at one second.

### 3e. Join and quit messages

Log in with a second account, or watch the console, and the "joined the game" line should be one of the `join-quit-messages` lines instead. Log out to see a quit line. To check lines without relogging:

```
/pintland messages
```

Run it a few times: it never repeats a line back to back.

If joins still show the Essentials message, the console will have logged a warning at startup: set `custom-join-message: "none"` in `plugins/Essentials/config.yml` and run `/essentials reload`.

### 3f. Release the override

```
/pintland override off
/pintland date
```

Should return to the real calendar — Goldsun, until 2026-08-23.

---

## Fast-forwarding the calendar

Waiting until 2026-08-23 for real Veilfrost is a poor test loop. Two options:

**Change the anchor** so today lands wherever you want. To make today the first day of Veilfrost, set in `config.yml`:

```yaml
calendar:
  anchor-real-date: "<today's date>"
  anchor-year: 466
  anchor-day-of-year: 235
```

Then `/pintland reload`. Day 235 is the first day of Veilfrost; day 352 is the first day of the Holiday Keg; day 117 is the last day of Stormtide, which is useful for watching a real season turnover happen the next day.

**Or speed up time** with `calendar.pintland-days-per-real-day`. This does not help you see a turnover *today*, but it is how you would run a live server that does not want a four-month night.

To watch an actual automatic season change (banner broadcast and forced weather re-roll), set the anchor to day 117 with `anchor-real-date` set to yesterday — the plugin will roll into Goldsun on the next tick and announce it.

---

## Throwaway test server

Make a local Paper 1.21.11 test server outside any cloud-synced folder (the sync client fights with the server over region files). Put the plugin jar in `plugins/`, accept `eula.txt`, and use a `server.properties` tuned for fast startup: creative, view distance 6, no spawn protection, RCON on port 25585 with a test-only password.

---

## Automated runtime suite

`tools/` holds a harness that drives a live server over RCON and checks every behaviour end to end, so you do not have to sit and watch a 37-minute day.

Requirements: Python 3, and RCON enabled in `server.properties`:

```properties
enable-rcon=true
rcon.port=25585
rcon.password=pintlandtest
```

With the server running:

```bash
python tools/runtime_test.py
```

It takes about six minutes — most of that is two 30-second clock samples and 800 weather rolls. Override host/port/password with `PINTLAND_RCON_HOST` / `_PORT` / `_PASSWORD`.

`tools/read_gamerules.py` reads gamerule values straight out of `level.dat`, which is how the gamerule behaviour was confirmed despite `/gamerule` being unreliable over RCON on 1.21.11:

```bash
PINTLAND_LEVEL_DAT=path/to/world/level.dat python tools/read_gamerules.py
```

---

## Verified results

Run against Paper 1.21.11 on 2026-08-05. Every check passed.

**Clock rates** — sampled over 30 real seconds via `/time query daytime`:

| Mode | Predicted | Measured |
|---|---|---|
| Vanilla (Goldsun) | 1200 ticks/min | **1200** |
| Veilfrost, day | 1714 ticks/min | **1714** |
| Veilfrost, night | 400 ticks/min | **400** |
| day ÷ night ratio | 4.286 | **4.29** |

The measured rates are the plugin's rates *alone*, not stacked on top of vanilla's — which is itself proof the gamerule was flipped. Had `advance_time` still been `true`, the day figure would have come out near 2914.

**Weather bias** — 200 forced rolls per season:

| Season | Configured | Observed |
|---|---|---|
| Stormtide | 70% | 69.0% (138/200) |
| Goldsun | 5% | 5.0% (10/200) |
| Veilfrost | 25% | 25.0% (50/200) |
| Holiday Keg | 10% | 5.5% (11/200) |

Holiday Keg landed low, but 11/200 against an expected 20 is about 2σ on a binomial — ordinary sampling noise across four simultaneous tests, not a bias. A prior run of the same test gave 11.5%.

**Gamerule lifecycle** — read directly from `level.dat` at each stage:

| Stage | `advance_weather` | `advance_time` |
|---|---|---|
| Goldsun (no override) | `false` | `true` |
| Veilfrost | `false` | `false` |
| Override released | `false` | `true` |
| After plugin disable | `true` | `true` |

The last row confirms `restore-gamerules-on-disable` works — pulling the jar leaves the world in a normal state.

**Not covered automatically:** the Veilfrost sleep skip (§3b). It needs a real player in a bed, so it has not been exercised. Worth a manual check, since it is the one piece of behaviour that reimplements something vanilla would otherwise do.
