# Shoot or Die

Last-player-standing "shoot or die" minigame for **Paper 1.21.11** (Java 21).
One trident spawns at the arena center. Whoever grabs it has a few seconds to kill someone, or they die. Spectators drop support items into the arena each round, and the border shrinks between rounds until one player is left.

## Install

1. Build it (`gradlew.bat build` in this folder; the jar lands in `build/libs/`) or use the jar you were sent: `ShootOrDie-1.2.1.jar`.
2. Drop it into your server's `plugins/` folder and start the server once. This creates `plugins/ShootOrDie/config.yml`.
3. Set up an arena (below).

## Arena setup (permission `shootordie.admin`, ops by default)

Stand in the spot for each step:

| Command | What it does |
|---|---|
| `/sod create <arena>` | Create the arena in your current world |
| `/sod setlobby <arena>` | Waiting lobby (players also return here after a match) |
| `/sod setcenter <arena>` | Where the trident spawns |
| `/sod addspawn <arena>` | Add a spawn point around the edge. Repeat (8+ recommended) |
| `/sod setborder <arena> <size>` | Personal border of `size` blocks, centered on the arena center |
| `/sod setborder <arena> <size> here` | Same, centered on your position |
| `/sod info <arena>` | Show what's set and what's missing |
| `/sod clearspawns <arena>` / `/sod delete <arena>` | Clean up |
| `/sod start <arena>` / `/sod stop <arena>` | Force start (2+ players) / stop and restore everyone |
| `/sod reload` | Reload config.yml (and arenas.yml if no match is running) |

Player commands (`shootordie.play`, everyone by default): `/sod join <arena>`, `/sod leave`, `/sod list`, `/sod vote <item>`.

Tips:
- Spawn points must be inside the border. Any that end up outside after a shrink are moved to the nearest safe spot inside.
- If there are more players than spawn points, the extra players are placed on a ring automatically.
- The border is square (Minecraft borders always are). `size` is the side length.
- Several arenas can run at the same time.

## The minigames hub

With the [minigames hub](../minigames-hub) plugin installed, Shoot or Die is one of the games players vote on.
No arena setup is needed for it: the minigames hub teleports the players to a random spot, and Shoot or Die builds
a temporary arena there (the trident spawns on the spot, players stand on a ring around it, and the border
is `minigames.border-size`, or `border.default-size` when that's 0). The temporary arena is never saved and
is removed when the match ends. The minigames hub saves and restores the players in these matches. Eliminations, kills and the winner go into the minigames hub's round stats.

## How a match runs

`WAITING → COUNTDOWN → ROUND_ACTIVE → INTERMISSION → (repeat) → ENDED`

1. When `min-players` (default 3) are in the lobby, a lobby countdown starts (`lobby-countdown`, default 10s). Admins can `/sod start` early.
2. Everyone is teleported to the spawn points and gets their personal border. They're frozen during a 5s title countdown.
3. After 3–8s the trident appears at the center with a cyan particle beam. The first player to pick it up becomes the holder, with a 20s kill timer (boss bar for everyone, ticking sound that speeds up).
4. **Kill**: the victim is eliminated and the round ends. **Timer runs out**: lightning (visual only) and the holder is eliminated. Nobody picks it up within 15s: "The trident chose <name>".
5. 3s intermission: the trident and support items are removed, the border shrinks smoothly, survivors go back to spawn points, and spectators vote.
6. The last player standing wins (title, fireworks, server broadcast). After 10s everyone is restored and sent to the lobby.

Eliminated players become spectators locked inside the border. Every spectator picks one support item per round (clickable chat menu or `/sod vote <item>`), and each pick becomes its own drop ("Steve dropped: Ender Pearl"). Round 1 drops one random item.

## Design decisions

- **Eliminations are "fake deaths"**: lethal damage is cancelled and the player switches straight to spectator. No death screen, nothing ever drops.
- **Holder dies to something else** (border, void, /kill): counts as the holder failing and the round ends.
- **Holder disconnects or `/sod leave`s**: eliminated, the trident respawns at center immediately, and the round continues.
- **No glowing anywhere**: the trident also has its enchantment shimmer turned off.
- **Player state is saved to disk** (`plugins/ShootOrDie/snapshots/<uuid>.yml`) before anything is touched. The file is only deleted after a successful restore, so after a crash it's restored the next time that player joins.
- **Placed blocks** (cobweb/wool) are saved to `placed-blocks.yml` the moment they're placed. They're restored on their timer, at round end, at match end, and on the next startup after a crash.
- **Returning to the lobby** always snaps to the nearest safe block, so a lobby set in mid-air can't kill anyone after their items are restored.
- **Freeze** during the countdown and intermission uses temporary movement/jump modifiers (no rubber-banding, never saved to disk).

## Config highlights (`config.yml`)

Every timer, the border, shrink, voting, drop ring, per-item toggles and durations, sounds, and every message (MiniMessage) are configurable. Some useful ones:

- `weapon.one-hit-kill: true`: set it to false for vanilla trident damage × `weapon.damage-multiplier`
- `weapon.melee: true`: allow kills by hitting with the trident in hand
- `game.fall-damage`, `game.environment-damage`: off by default; the void always eliminates
- `game.return-to: lobby | original`: where players go when the match ends
- `shrink.mode: blocks | percent`, `shrink.per-round`, `shrink.percent`, `shrink.min-size`

## Quick in-game test checklist (local Windows Paper server)

You can test with alt accounts or friends. For solo testing, set `online-mode=false` in server.properties temporarily (turn it back on afterwards).

Setup
- [ ] `/sod create test`, then `setlobby`, `setcenter`, 4× `addspawn`, `/sod setborder test 30`. `/sod info test` says **ready to play**
- [ ] Put a few items/XP on each player before joining

Lobby and start
- [ ] `/sod join test` on 3 players: inventory empties, adventure mode, teleported to the lobby
- [ ] The countdown starts at 3 players; leaving drops the count and cancels it
- [ ] At start: teleported to spawns, border visible, frozen during 5…1 titles

Rounds
- [ ] The trident appears at center with a beam, and the boss bar shows "<name> has the trident — Xs"
- [ ] Holder can't drop it (Q), move it out of the hotbar, swap it to the offhand, or put it in an item frame/chest
- [ ] A thrown hit kills instantly. Loyalty brings it back, and if it goes into the void or past the border it comes back within 4s
- [ ] Melee with the trident kills. Punching or hitting with anything else does nothing
- [ ] Let the timer run out: lightning, holder eliminated, no fire or block damage
- [ ] Don't pick it up for 15s: "The trident chose …"
- [ ] Intermission: the border shrinks smoothly and survivors are teleported back

Spectators and drops
- [ ] Eliminated: spectator, can't leave the border, can't spectate-teleport to players outside
- [ ] The clickable vote menu appears; picks can be changed until voting closes ~5s into the round
- [ ] Drops appear 4s after the trident, one every 1–3s, each with a coloured beam and "<name> dropped: <item>"
- [ ] Ender pearl: no fall damage. Snowball/wind charge/fishing rod knock back without damage. A shield blocks one hit and breaks
- [ ] Cobweb/wool can be placed and disappear after 10s/15s. Nothing else can be placed or broken

Edge cases
- [ ] The holder disconnects: the trident is back at center at once and the round continues
- [ ] Two players grab it at the same moment: only one becomes holder
- [ ] Walk out of the border: pushed back, damaged, eliminated after 3s
- [ ] Win: title, fireworks, broadcast; after 10s everyone is back in the lobby with their **original items, XP, gamemode, health and hunger**
- [ ] `/sod stop test` mid-round: everyone is restored immediately
- [ ] Stop the server mid-match: everyone is restored, no leftover border after rejoining
- [ ] (Optional) Kill the server process mid-match, restart, rejoin: items come back and placed blocks are gone

## Files

- `config.yml`: settings and messages
- `arenas.yml`: arena setup (written by the commands)
- `snapshots/`: saved player states while in a match (empty when nobody is playing)
- `placed-blocks.yml`: blocks to restore (empty when idle)
