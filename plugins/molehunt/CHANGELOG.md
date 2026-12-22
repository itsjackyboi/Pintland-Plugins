# Pintland MoleHunt changelog

Each update gets the next version number (1.1.0, 1.2.0, ...), and the jar is named to match:
`build/libs/PintlandMoleHunt-<version>.jar`.

## 1.7.1
- A picture for the vote screen of the minigames hub 2.3.0. Nothing else changed, and older hubs ignore it.

## 1.7.0
- Every real game, from the vote or `/mh start`, now starts at a random spot at least 5 million blocks out, in land
  nobody has visited (`startDistance`). The world border has to be further out than that.
- Everyone is sent back to where they were afterwards.
- An End portal frame is always built at the start point, because there are no strongholds that far out. Everyone is
  told where it is, and it's removed afterwards.
- A dead Ender Dragon comes back for the game. It respawns once a player reaches the End.
- `/mh test` still starts where you stand. From the console, `/mh start` no longer takes coordinates.
- Uses the minigames hub's version 2 API: the minigames hub saves and restores the players.
- From 1.5.1, which never made it into this repo: a game can't start while a player is impersonating someone.
- Players in a game can't use NPCs or start impersonating one.

## 1.6.0
- Works with the new **Game Night** plugin (optional): MoleHunt shows up in Game Night's vote, and when it
  wins Game Night teleports everyone to a random spot and starts MoleHunt there with exactly the queued
  players. The saved `/mh add` roster is left alone. Every elimination (and who got the kill) and the
  winning side are reported to Game Night for its round stats. Without Game Night nothing changes.
- `/mh start`, `/mh test` and everything else work as before.

## 1.5.0
- New `/mh recipe` crafting-table editor for the blaze rod and ender pearl recipes:
  - `/mh recipe` lists both recipes in chat.
  - `/mh recipe blazerod` / `/mh recipe enderpearl` opens a crafting table showing the current recipe.
    Click a grid slot while holding an item to put a copy there (your item stays in your inventory),
    click with an empty hand to clear it, or shift-click an item in your inventory to add it.
    Result slot: left-click +1, right-click -1, shift-click switches shaped/shapeless.
    Closing the screen saves to `config.yml`. If a game is running, the new recipe works right away.
  - `/mh recipe <name> reset` puts the default back.
- Both recipes now use the same config format, with a `shapeless: true/false` line. The 1.3-1.4 ender
  pearl list (`ingredients: [GOLD_INGOT, COAL]`) is still read until you save over it with the editor.

## 1.4.0
- The round always ends when the last mole dies, however they die (drowning, mobs, lava, falling,
  the border, another player...): runners win. The `endWhenAllMolesDead` option is gone and is ignored
  if it's still in `config.yml`.
- Random skin is now a fair random pick from everyone in the game every round, moles included, and is no
  longer tied to the mole pick. The console logs whose skin was used (`Shared skin: <name>'s`).
- Default role messages now tell runners they can also win by killing every mole.

## 1.3.0
- Blaze rod recipe: the golden carrot in the centre is now an **apple**
  (Redstone ×3 / Orange Dye, Apple, Orange Dye / Redstone ×3).
- New shapeless **ender pearl** recipe: 1 Gold Ingot + 1 Coal anywhere in the grid → 1 Ender Pearl.
  Same rules as the blaze rod (living roster players, running game only). Set under `enderPearlRecipe`.
- Eliminated players now drop their game inventory where they died, even if keepInventory or a
  keep-inventory plugin (EssentialsX) is on. Their own items still come back when the round ends.
- The shared skin is never a mole's skin. Random mode picks from the runners; a username/texture skin
  that matches a mole's falls back to a random runner's. (Replaced in 1.4.0.)
- Win screen: everyone on the roster gets a big MOLES WIN / RUNNERS WIN title with a Victory/Defeat
  subtitle naming the moles, plus a sound. The round now ends 8 seconds later (was 5) so it can be read.
- Moles now actually win when the last runner dies (and runners win when the last mole dies if
  `endWhenAllMolesDead: true`). In `/mh test` your death ends the test as a loss.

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
