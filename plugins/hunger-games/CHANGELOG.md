# Pintland Hunger Games changelog

Each update gets the next version number (1.1.0, 1.2.0, ...), and the jar is named to match:
`build/libs/PintlandHungerGames-<version>.jar`.

## 1.2.2
- In an oddly shaped play area the border closes in on the ground people can stand on, not on the middle of its box.

## 1.2.1
- A picture for the vote screen of the minigames hub 2.3.0. Nothing else changed, and older hubs ignore it.

## 1.2.0
- Works with the **minigames hub** 2 (optional): Hunger Games shows up in the vote and is played in the town players pick. The
  border starts as the largest square that fits in the town, up to `borderSize`, and the shrink sizes scale with it.
  Towns with no room for 60x60 aren't offered.
- In those rounds the minigames hub protects the town and saves the players, and this plugin's own protection keeps quiet.
- `/hg start` and everything else work as before.

## 1.1.0
- NPCs are off limits to roster players from the start of a round until they're sent home: no talking, shops,
  trades, pickpocketing or hitting, arrows and potions pass them by, and an NPC can't hurt a player. Players
  who aren't in the round can use NPCs as always. A conversation that was open when the round starts is closed first.
- Only the commands in `allowedCommands` work during a round, and only the round's chests and workstations open
  (so no shop menus, kits or selling loot for money).
- Scattered chests now get their tier: MIDDLE in the inner part of the square, OUTER beyond it, mixed around the
  edge. `chests.middleRing` is 0.55 by default (about 3 in 10 scattered chests).
- Chests are never placed on an NPC, item frame or painting, and city frames can't pop off during a round.
- City hoppers can't swallow the round's items, and those never stack with items already lying around.
- Fixed: the cleanup could stop halfway through removing dropped items; potions from chests couldn't be drunk;
  players above a slab hung in the air during the countdown; region flags could lock the round's chests;
  supply drop beams were only visible from close by; /fly stayed on during a round.

## 1.0.0
- First build: last-one-standing rounds for players added one at a time (`/hg add`).
- Personal shrinking border (the real world border is never touched), countdown in a frozen ring around
  the start point, spectate on death, own items and position restored after the round.
- Arena scan: walks the city from the start point the way a survival player could, so chests, enchanting
  tables and the ring only go on reachable, open spots.
- Three loot tiers: CENTER (starter chests + supply drops, best gear, no enchants), MIDDLE (good gear, the
  only enchanted loot), OUTER (weak loot near the border). One mid-round refill, supply drops with a light
  beam, 3 enchanting tables. `/hg loot <tier>` lists a pool.
- City protection: no building or breaking, no buckets/fire/explosions/bone meal/tool block edits, the
  city's storage, item frames and armor stands are locked, doors/levers/anvils are put back afterwards,
  spawned blocks and the round's items/arrows/orbs are removed (crash-safe via changes.yml).
- Citizens NPCs are never touched or counted.
