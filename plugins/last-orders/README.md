# Last Orders

Bomb mode in a town, for the [minigames hub](../minigames-hub). Attackers carry a poisoned keg and plant it at site **A or
B**. Defenders stop them, or defuse it. One life per round, first to 5 rounds. Paper 1.21.11, Java 21, vanilla clients,
4 to 6 players: made for 2 against 2, 3 against 3 and 2 against 3.

## A match

- Two random teams, as even as possible. They swap sides after round 4. At 4-4 one last round decides, with drawn sides.
- 12 seconds at the start to pick a class and talk (20 in round 1, to pick a gadget too), then 90 seconds of play.
- **Plant:** hold the keg and right-click for 3 seconds inside a site's circle. **Defuse:** the same for 6 seconds at the
  keg, with the antidote. Moving, getting hit or letting go starts it over. The keg goes off after 35 seconds.
- The keg is on its carrier's back. Drop it with Q to pass it on. It falls where the carrier dies or quits, or at the nearest
  spot people can walk to. Only attackers can pick it up.
- Everyone is told when somebody plants or defuses. Only a finished plant says which site.
- Health doesn't come back during a round, no hit kills from full health, and teammates can't hurt each other.
- The team with fewer players gets 2 extra hearts each and one more use of their gadgets. That's checked every round.
- The dead see what a living teammate sees, sneak for the next one. If all attackers are dead after a plant, they watch the keg.
- Chat: the living don't see the other team's messages, and the dead only talk to the dead. With Simple Voice Chat, each
  team has its own voice group, and so do the dead.
- Doors stay the way the town left them: only open buildings are part of a map.

### Who wins a round

If several things happen in the same moment (a twentieth of a second), the first in this list counts:

1. The keg was defused: defenders
2. The keg went off: attackers
3. A plant was finished: the round goes on, and the clock no longer matters
4. Every attacker is dead, with no plant: defenders
5. Every defender is dead: attackers
6. The time is up, with no plant: defenders

## Classes and gadgets

Two teammates never have the same class or gadget. Classes can change every round, gadgets are kept for the match.

| Class | Weapons |
|---|---|
| Assault | Sword (4 hits), bow (3 shots, 10 arrows) |
| Marksman | Strong bow (2 full shots, 8 arrows), weak sword |
| Scattershot | Triple crossbow (2 shots up close, weak far away, 6 arrows), weak sword |
| Tank | Axe (3 hits) and shield, 26 health, a bit slower |
| Harpooner | Trident: 2 throws or 3 hits, back after 4 seconds |
| Lancer | Spear (3 hits), long reach, every stab is a short dash |

| Gadget | One use per round |
|---|---|
| Smoke | A cloud nobody sees through, for 8 seconds. Made of blocks that aren't really there, so particle settings don't matter |
| Flash | Blinds everyone looking at it, teammates too |
| Scout Arrow | Marks enemies near where it lands for 3 seconds, only for your team |
| Tripwire | Rings and marks the first enemy who crosses it |
| Shield Bubble | Stops arrows and tridents, not people, for 6 seconds |
| Launch Orb | Throws everyone nearby into the air, you too. Never into a wall or out of the play area |
| Decoy | Sounds like steps and fighting |
| Brewer's Kit | Always on: plant and defuse 40% faster (55% on the short team) |

## Setting up a town

Needs `PintlandMinigamesHub` 2.4.0 or newer. Put both jars in `plugins/` and restart. A town is only offered once it has a map.

1. Draw a play area with the [Region Tool](../../plugin-and-mod/region-tool) round the part of town you want, and tick Last
   Orders. The hub always uses the whole area, so a small one keeps matches tight.
2. `/lastorders setup <town>`, and stand where it asks: attackers' start, defenders' start, site A, site B.
3. Read what it says about running times. Good for small teams: 5 to 9 seconds between the sites, 9 to 15 seconds from the
   attackers to each site, and defenders there at least 3 seconds earlier.

| Command (`lastorders.admin`) | What |
|---|---|
| `/lastorders setup <town> [map name]` | Make a map, or replace the one with that name |
| `/lastorders check <town> [map]` | Running times, and whether they're fair |
| `/lastorders list [town]` | All maps, and why one isn't used |
| `/lastorders remove <town> <map>` | Remove a map |

A town can have several maps; each match picks one at random. Try one alone with `/minigames test lastorders <town>`.

## Files on the server

- `config.yml`: every number and every message
- `classes.yml`: the classes. One with a mistake is left out, and the console says why. Damage is exact: armour is only for show
- `layouts.yml`: the maps, written by the commands

## Code

| Package | What it does |
|---|---|
| `rules` | Who wins a round, the score and the sides, when to alert, the best player. No Minecraft code |
| `map` | Maps, walking distances, fairness, the setup command |
| `kit` | Classes, gadgets and the items |
| `match` | The match itself: rounds, keg, damage, gadgets, watching, chat |
| `voice` | Simple Voice Chat groups, only loaded if it's installed |

No shop yet. One would fit in `Game.outfit`, which hands out every kit, and `Kits.give`.

Build and test: `gradlew.bat build`
