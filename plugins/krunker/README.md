# Krunker

Fast class-based PvP for the [minigames hub](../minigames-hub): 9 modes, 8 classes, short matches, quick respawns
and double jumps. Paper 1.21.11, Java 21, vanilla clients, 2 to 12 players.

The hub's vote has one entry, Krunker. If it wins, one pop-up asks for the mode (three that suit the number of
players) and the style, Normal or Enhanced. Then comes the vote on the place.

| Mode | Players | Won by |
|---|---|---|
| Free For All | 2+ | 20 kills |
| Gun Game | 2+ | a kill with each of 8 weapons |
| King of the Hill | 2+ | 90 seconds alone in a zone that moves every minute. Teams from 4 players |
| One in the Chamber | 2+ | outliving everyone with one arrow and 3 lives |
| Bounty | 3+ | 20 points, 3 for your secret target and 1 for anyone else |
| Team Deathmatch | 4+ | 30 team kills |
| Kill Confirmed | 4+ | 25 tags picked up from kills |
| Capture the Flag | 4+ | 3 captures |
| Last Team Standing | 4+ | 3 rounds without respawns |

## Install

Needs `PintlandMinigamesHub` 2.5.0 or newer. Put both jars in `plugins/` and restart. Removing the Krunker jar
removes it from the vote.

## Commands

| Command | Who | What |
|---|---|---|
| `/krunker class` | everyone in a match | Pick another class for the next respawn |
| `/krunker test <mode> <normal\|enhanced> [place]` | `krunker.admin` | Try a mode alone. Nothing is recorded |
| `/krunker setup <town>` | `krunker.admin` | Hand-pick spawns, flag bases and zones. Whatever isn't set is found automatically |
| `/krunker reload` | `krunker.admin` | Read the files again. A running match keeps its settings |

Closed doors stay closed: only open buildings are part of the map.

## Code

| Package | What it does |
|---|---|
| `rules` | Match clock, scores, sudden death, quitters. No Minecraft code, so it is tested without a server |
| `rules.modes` | One class per mode. A new mode = one new class plus a line in `ModeCatalog` |
| `classes` | Reads `classes.yml`, refuses anything that explodes or makes fire, builds the kits |
| `movement` | Double jump. Reads the jump key, so players never get permission to fly |
| `combat` | `Fight`: damage, healing, ammo, spawn protection, and lethal hits without real deaths |
| `place` | Which spots can be walked to, and fair spawns, flag bases and hills. Hand-picked spots per town |
| `game` | The match on the hub: flow, flags, tags, hills, class menu, sidebar, item and door locks |

`src/arena` is a test-only plugin (`gradlew.bat arenaJar`) for bot tests on a throwaway server. It wipes
inventories, so never put it on a real server.

## Files on the server

- `config.yml`: the Normal and Enhanced styles, movement, area sizes, each mode's numbers and every message
- `classes.yml`: the classes. A class with a mistake is left out, and the console says why
- `spots.yml`: what `/krunker setup` saved

Build and test: `gradlew.bat build`
