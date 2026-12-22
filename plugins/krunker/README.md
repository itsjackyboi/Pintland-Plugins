# Krunker

Fast class-based PvP for [Game Night](../game-night): short matches, quick respawns, double jumps.
Paper 1.21.11, Java 21, vanilla clients.

**In progress.** The classes, movement, combat and the rules of all 9 modes are done and tested. Votes, places,
spawns, flags, respawning, sidebar and commands need version 2 of the Game Night API and come next. Until then
the plugin loads but can't start a match.

## Code

| Package | What it does |
|---|---|
| `rules` | Match clock, scores, sudden death, quitters. No Minecraft code, so it is tested without a server |
| `rules.modes` | One class per mode. A new mode = one new class plus a line in `ModeCatalog` |
| `classes` | Reads `classes.yml`, refuses anything that explodes or makes fire, builds the kits |
| `movement` | Double jump. Reads the jump key, so players never get permission to fly |
| `combat` | `Fight`: damage, healing, ammo, spawn protection, and lethal hits without real deaths |

`src/arena` is a test-only plugin (`gradlew.bat arenaJar`) for bot tests on a throwaway server. It wipes
inventories, so never put it on a real server.

## Files on the server

- `config.yml`: the Normal and Enhanced styles, movement, and each mode's numbers
- `classes.yml`: the classes. A class with a mistake is left out, and the console says why

Build and test: `gradlew.bat build`
