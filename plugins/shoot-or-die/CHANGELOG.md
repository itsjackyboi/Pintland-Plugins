# Shoot or Die changelog

The jar is named to match: `build/libs/ShootOrDie-<version>.jar`.

## 1.2.1
- A picture for the vote screen of the minigames hub 2.3.0. Nothing else changed, and older hubs ignore it.

## 1.2.0
- Uses the minigames hub's version 2 API: in matches from the vote, the minigames hub saves and restores the players and cleans up
  cobwebs, wool and drops. Arenas and `/sod` work as before.
- Players in a match can't use NPCs or start impersonating one. Someone who already was one before it can play.
- The config section `game-night` is now called `minigames`. The old name still works.

## 1.1.0
- Works with the new **Game Night** plugin (optional): Shoot or Die shows up in Game Night's vote. When it
  wins, Game Night teleports everyone to a random spot and Shoot or Die builds a temporary arena there
  (trident at the spot, players on a ring, border `game-night.border-size`). It's never saved to
  `arenas.yml` and disappears when the match ends. Every elimination (and who threw the killing trident)
  and the winner are reported to Game Night for its round stats. Without Game Night nothing changes.
- New config section `game-night` (`border-size`, 0 = `border.default-size`).

## 1.0.0
- First build (renamed from HotTrident).
