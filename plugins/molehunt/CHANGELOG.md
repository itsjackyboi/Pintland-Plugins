# Pintland MoleHunt changelog

Each update gets the next version number (1.1.0, 1.2.0, ...), and the jar is named to match:
`build/libs/PintlandMoleHunt-<version>.jar`.

## 1.2.0
- The blaze powder recipe is gone. New shaped **blaze rod** recipe instead:
  ```
  Redstone     Redstone       Redstone
  Orange Dye   Golden Carrot  Orange Dye
  Redstone     Redstone       Redstone
  ```
  → 1 Blaze Rod. Rods give powder (for Eyes of Ender) and brewing stands. Set in `config.yml` under
  `blazeRodRecipe`. The old `blazePowderRecipe` section is no longer read and can be deleted.
- Messages added in an update now work even if the server's `config.yml` was made by an older version.

## 1.1.0
- New `/mh test [mole|runner|random] [fast]`: a solo game with only you, to check every feature with one
  player online. It leaves the saved roster and other players alone. `fast` runs the border phases 10x faster.
- `/mh status` shows when a solo test is running.

## 1.0.0
- First build: roster-only games, hidden roles, personal (per-player) shrinking border, shared skin,
  hidden nametags/tab/chat names, inventory snapshots, Nether lock, blaze powder recipe, optional End
  portal frame, Simple Voice Chat spectator group, `/mh border`.
