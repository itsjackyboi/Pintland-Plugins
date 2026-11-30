# PintlandSeasons

Drives Minecraft's weather and day/night cycle from the Pintland calendar. Paper 1.21.x, Java 21+.

## The calendar

| Unit | Length |
|---|---|
| Keg (week) | 9 days |
| Season (month) | 13 kegs = 117 days |
| Year | 3 seasons (351 days) + a 9-day Holiday Keg = 360 days |
| Cycle | 5 years |

**Days of the keg:** Mooringday, Brewsday, Tidecall, Grogsnap, Beastwatch, Lagerhorn, Bloodwake, Keeldrift, Hangover.

Because 360, 117 and 9 all divide evenly, the day-of-keg never drifts — day-of-year 1 is always Mooringday, and so is every ninth day after it, forever.

### Day-of-year layout

| Days | Season |
|---|---|
| 1–117 | Stormtide |
| 118–234 | Goldsun |
| 235–351 | Veilfrost |
| 352–360 | Holiday Keg |

> **Note on the Holiday Keg.** The original spec said "from day 351 to 360", but that is 10 days, and 3 × 117 = 351 means day 351 is the last day of Veilfrost. The plugin uses **352–360**, a proper 9-day keg, so the arithmetic closes.

### Anchor

One real-world day = one Pintland day. The anchor is:

> **2026-08-05** = Mooringday in the 12th Keg of Goldsun, Cycle 94, Year 466 (day-of-year **217**)

This checks out two independent ways: `117 + (11 × 9) + 1 = 217`, and `(217 − 1) mod 9 = 0` → Mooringday. The cycle is derived from the year, not stored: cycle 94 covers years 466–470.

Upcoming turnovers on this anchor:

| Real date | Event |
|---|---|
| 2026-08-23 | Veilfrost begins |
| 2026-12-18 | Holiday Keg begins |
| 2026-12-27 | Year 467, Stormtide begins |
| 2027-04-23 | Goldsun 467 begins |

## What it actually does

**Weather.** Vanilla's `doWeatherCycle` is switched off and replaced with a season-weighted roll. Each roll picks wet or clear, then holds it for a random stretch of real minutes.

| Season | Wet chance | Thunder (of wet rolls) | Wet duration | Clear duration |
|---|---|---|---|---|
| Stormtide | 70% | 35% | 8–25 min | 4–10 min |
| Goldsun | 5% | 5% | 3–8 min | 20–60 min |
| Veilfrost | 25% | 15% | 6–15 min | 10–30 min |
| Holiday Keg | 10% | 10% | 4–10 min | 15–45 min |

Rain vs. snow is **not** configured — Minecraft decides it per biome from temperature and altitude. Turning the storm on gives rain in temperate biomes, snow in cold ones, and dry skies in deserts, all simultaneously. That is the biome-dependent behaviour you want, for free.

**Daylight.** Stormtide and Goldsun run the normal vanilla 10-minute day / 10-minute night. During Veilfrost the plugin takes the clock over and runs the two halves at different speeds:

```
day   = 12000 game ticks over  7 min (8400 real ticks)  -> 1.4286x
night = 12000 game ticks over 30 min (36000 real ticks) -> 0.3333x
```

That is a 37-minute Minecraft day that is 81% night.

**Join title.** On login the player gets the date front and centre — the day name as the title, the keg and season as the subtitle beneath it, since the whole date is too long for one line:

```
              Tidecall
      in the 12th Keg of Goldsun
```

The title takes the season's colour (Stormtide blue, Goldsun yellow, Veilfrost purple, Holiday Keg gold). It fires one second after join, because titles sent in the same tick are routinely swallowed while the client is still loading in. Timings and the whole feature are configurable under `join-title`.

**Join and quit messages.** "Steve joined the game" and "Steve left the game" are replaced with a line picked at random from `join-quit-messages` in `config.yml`, never the same line twice in a row. Lines take `&` colour codes and the placeholders `{player}`, `{username}`, `{online}`, `{season}` and `{day}` (any capitalisation). The plugin rewrites the server's own join/quit message rather than broadcasting a second one, so a vanished or silent join stays hidden.

If EssentialsX is installed, its `custom-join-message` / `custom-quit-message` must be `"none"`, or Essentials replaces these lines with its own. The console warns on startup and on `/pintland reload` when either is set.

**Sleeping during Veilfrost.** With `doDaylightCycle` off, vanilla will not skip the night when players sleep — they would be stuck in bed for the full 30 minutes. The plugin reimplements the skip: once enough players are deeply asleep (respecting the `playersSleepingPercentage` gamerule) the clock jumps to dawn and the sky clears, as in vanilla. Set `daylight.allow-sleep-skip: false` to make the long night unskippable.

## Commands

| Command | Permission | Effect |
|---|---|---|
| `/pintland` or `/pintland date` | `pintland.date` (everyone) | Current date, season, weather odds, per-world state |
| `/pintland reload` | `pintland.admin` (op) | Re-read `config.yml` |
| `/pintland override <season\|off>` | `pintland.admin` | Force a season for testing; `off` returns to the real calendar |
| `/pintland weather` | `pintland.admin` | Force an immediate weather re-roll |
| `/pintland messages` | `pintland.admin` | Show yourself a sample join and quit line |

`/pintcal` is an alias. `/pintland override veilfrost` is the fastest way to see the long-night behaviour without waiting until 2026-08-23.

## Build

```bash
./gradlew build
```

The jar lands in `build/libs/PintlandSeasons-1.1.0.jar`. Drop it in `plugins/`, start the server once to generate `plugins/PintlandSeasons/config.yml`, then tune and `/pintland reload`.

Compiled against `paper-api:1.21.4`, targeting Java 21 — the jar loads on any 1.21.x Paper server. To move to a newer API, bump the version in `build.gradle.kts`.

## Config notes

- `worlds: []` manages every normal (overworld-type) world. The Nether and End are skipped regardless — neither has weather or a sky.
- `calendar.pintland-days-per-real-day` speeds the calendar up if 117 real days of Veilfrost is more commitment than you had in mind. Set it to `3` and a year takes about four months.
- `calendar.timezone` decides when the date rolls over. `system` uses the server's own zone; otherwise use an IANA id like `UTC`.
- `update-interval-ticks: 20` matches how often the server syncs time to clients, so there is nothing to gain from lowering it.
- `restore-gamerules-on-disable: true` puts `doWeatherCycle` and `doDaylightCycle` back to `true` on unload, so pulling the jar leaves your worlds normal.
