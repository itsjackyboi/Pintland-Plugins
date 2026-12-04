# Game Night

Players vote on which minigame to play next. Game Night keeps the rotation going, sends players to the
right place, and keeps score: every 10 games it crowns a round champion (most wins) and announces who got
the most kills and the most deaths. Paper 1.21.11, Java 21. Optional: WorldGuard (for cities).

Games plug themselves in: any plugin that registers a `GameNightGame` shows up in the vote. Right now
that's **MoleHunt** (1.6.0+) and **Shoot or Die** (1.1.0+). **Hunger Games** joins once it implements the
API in [docs/GAME-NIGHT-API.md](../../docs/GAME-NIGHT-API.md).

## Build and install

```
gradlew.bat build
```

1. Copy `build/libs/PintlandGameNight-1.0.0.jar` and the game jars (`PintlandMoleHunt-1.6.0.jar`,
   `ShootOrDie-1.1.0.jar`, ...) into the server's `plugins/` folder and restart.
2. `/gn games` should list every game as **ready**.
3. Optional: stand where players should wait between games and run `/gn sethub`.
4. For city games: add your city regions to `config.yml` under `cities`, `/gn reload`, then `/gn cities`.

## How a night runs

1. Players type `/gn join` (any time, even before it starts).
2. An admin runs `/gn start`. Everyone on the server gets a clickable "Game Night is on!" message.
3. Once `min-players` (2) queued players are online, a **vote menu** opens for each of them with up to
   3 random games. They click to vote and can change their vote until the timer ends. A boss bar shows
   the time left, and the menu shows live vote counts. When everyone has voted, the vote wraps up after
   3 seconds. Closing the menu by accident reopens it once; after that `/gn vote` (or the clickable
   chat line) reopens it.
4. The winning game is shown as a big title. Ties are settled at random. If nobody votes, a random
   game from the vote is picked.
5. **City games** (Hunger Games): a second vote picks one of 3 random cities.
6. **Random-spot games** (MoleHunt, Shoot or Die): Game Night finds one safe spot in the wild (its own
   /rtp, no RTP plugin needed) and teleports every player there. Then the game starts.
7. When the game ends, everyone gets the result and the top 5 of the round in chat. Players are sent
   to the hub (or back to where they were when the game was picked). After a short break the next vote
   opens.
8. After the 10th game of a round: server-wide results, a champion title and fireworks, then round 2
   starts with the next game.

Rounds carry on across sessions and restarts: if a night ends after 6 games, the next night picks up at
game 7. A game that's stopped or cancelled doesn't count.

### Scoring

- **Win**: every winner of a game gets one (in MoleHunt, the whole winning side: all moles or all runners).
- **Kill / death**: every elimination is a death. It's also a kill for the player who caused it (if one did).
- **Champion**: most wins. Ties go to most kills, then fewest deaths. A complete tie means co-champions.
- **Most kills** and **most deaths** are announced alongside, ties included.

## Commands

`/gamenight` or `/gn`. Players need `gamenight.play` (everyone by default), admins `gamenight.admin` (ops).

| Command | Who | What it does |
|---|---|---|
| `/gn join` / `/gn leave` | players | Join or leave the queue |
| `/gn vote` | players | Reopen the vote menu |
| `/gn stats [all]` | players | This round's standings |
| `/gn history` | players | Champions of past rounds |
| `/gn status` | players | Phase, queue, round progress, current game |
| `/gn start` / `/gn stop` | admin | Start or end the session (stop also ends a running game) |
| `/gn skip` | admin | Cancel the current vote, or stop the current game (not recorded) |
| `/gn next <game\|clear>` | admin | Make the next game skip the vote |
| `/gn games` | admin | Installed games and whether each can start |
| `/gn cities` | admin | Configured cities and whether their WorldGuard region was found |
| `/gn sethub` / `/gn clearhub` | admin | Where players return after each game |
| `/gn round [end\|reset]` | admin | Crown the champion now, or wipe this round's games |
| `/gn reload` | admin | Reload `config.yml` |

## config.yml

| Key | Default | Meaning |
|---|---|---|
| `min-players` | `2` | Queued online players needed before a vote opens |
| `games-per-round` | `10` | Games per round |
| `vote.choices` / `vote.seconds` | `3` / `30` | Games offered, and how long the vote lasts |
| `vote.hurry-seconds` | `3` | Once everyone has voted, the vote ends this much later |
| `vote.avoid-repeat` | `true` | Don't offer the game just played, if there are enough others |
| `vote.skip-if-one-choice` | `true` | Only one game can start: skip the vote |
| `city-vote.choices` / `city-vote.seconds` | `3` / `20` | The city vote |
| `timing.announce-seconds` | `4` | Winner title before players are sent |
| `timing.intermission-seconds` | `12` | Break before the next vote |
| `timing.max-match-minutes` | `120` | A longer match is stopped and not counted (0 = never) |
| `timing.finale-seconds` | `12` | Champion celebration length |
| `disabled-games` | `[]` | Game ids left out of votes |
| `hub` | (unset) | Written by `/gn sethub` |
| `random-location.*` | | World, centre, min/max radius, attempts, `avoid-regions` (WorldGuard), `avoid-biomes` |
| `cities.<id>` | | `name`, `region` (WorldGuard id), `world`, `icon` |
| `champion-commands` | `[]` | Console commands run for each champion, `{player}` = name |
| `messages.*` | | Every message, in MiniMessage |

The random spot is always on solid ground with two free blocks above. It avoids water, lava, leaves,
ice, cactus, magma, the biomes in `avoid-biomes` (by name, default oceans and rivers), any WorldGuard
region when `avoid-regions` is on, and anywhere outside the world border.

## Files on the server

- `config.yml`: settings, cities, hub, messages
- `stats.yml`: the current round's games (players, winners, kills, deaths) and past round summaries.
  It holds player UUIDs and names, so it's server data: never commit it.

## Adding a game

A game plugin implements `com.pintland.gamenight.api.GameNightGame` and registers it with Bukkit's
services manager when Game Night is installed. See [docs/GAME-NIGHT-API.md](../../docs/GAME-NIGHT-API.md).
No change to Game Night is needed; it picks up new games on the next vote.

## Not covered yet

- No sidebar scoreboard: MoleHunt hides names with scoreboard teams, and a per-player sidebar would
  break that. Standings are in chat (`/gn stats`, and after every game).
- Player counts above a game's maximum: the first players in the queue play and the rest sit out.
