# Shoot or Die changelog

The jar is named to match: `build/libs/ShootOrDie-<version>.jar`.

## 1.1.0
- Works with the new **Game Night** plugin (optional): Shoot or Die shows up in Game Night's vote. When it
  wins, Game Night teleports everyone to a random spot and Shoot or Die builds a temporary arena there
  (trident at the spot, players on a ring, border `game-night.border-size`). It's never saved to
  `arenas.yml` and disappears when the match ends. Every elimination (and who threw the killing trident)
  and the winner are reported to Game Night for its round stats. Without Game Night nothing changes.
- New config section `game-night` (`border-size`, 0 = `border.default-size`).

## 1.0.0
- First build (renamed from HotTrident).
