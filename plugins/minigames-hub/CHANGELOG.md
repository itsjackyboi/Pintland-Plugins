# Changelog

## 2.0.0
- **Renamed**: Game Night is now the minigames hub (`PintlandMinigamesHub`), and `/minigames` is its only command. On the
  first start it copies the settings and stats from the old `PintlandGameNight` folder. Remove the old jar. Its
  permissions are now `minigames.play` and `minigames.admin`.
- Any player can type `/minigames start`; everything after that is clicks: join, vote on a
  game, its options and a place, play, then **Play again** or **Leave**.
- **Shared rules for every game**: towns can't be changed or left, NPCs and bystanders are left alone, and everyone's
  things are saved to disk first and given back. After a crash the world and the players are put right.
- Any town shape works. The play area always fits inside the town's WorldGuard region.
- `/minigames games`: a pop-up of every installed game, ready or not and why. Click to switch one on or off.
- `/minigames test <game>`: try a game alone, with all the rules on.
- A game that throws, hangs or never ends no longer stops the night. After two failures in a row it's switched off.
- Game API version 2, a starting class and toolkit for new games, and the template `templates/minigame`. Because
  of the rename, games made for version 1 must be updated.
- `config.yml` is updated once. The old file is kept as `config-1.0-backup.yml`. Towns, hub, wild range, round length
  and champion commands carry over; vote times and messages start from the new defaults.

## 1.0.0 (as Game Night)
- First version: opt-in queue (`/gn join`), admin-run sessions (`/gn start` / `/gn stop`), chest-menu game
  vote with live counts, boss bar timer and early finish, city vote for city games (WorldGuard regions),
  built-in random spot for rtp games, results after every game, 10-game rounds with champion, most kills
  and most deaths, `stats.yml` that survives restarts, `/gn stats`, `/gn history`, hub, admin skip/next/
  round controls.
- Game API (`com.pintland.gamenight.api`, version 1): games register a `GameNightGame` service and report
  deaths, the result or an abort through `GameNightMatch`.
