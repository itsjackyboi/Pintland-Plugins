# Changelog

## 1.0.0
- First version: opt-in queue (`/gn join`), admin-run sessions (`/gn start` / `/gn stop`), chest-menu game
  vote with live counts, boss bar timer and early finish, city vote for city games (WorldGuard regions),
  built-in random spot for rtp games, results after every game, 10-game rounds with champion, most kills
  and most deaths, `stats.yml` that survives restarts, `/gn stats`, `/gn history`, hub, admin skip/next/
  round controls.
- Game API (`com.pintland.gamenight.api`, version 1): games register a `GameNightGame` service and report
  deaths, the result or an abort through `GameNightMatch`.
