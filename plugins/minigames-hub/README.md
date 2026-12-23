# The minigames hub

The one plugin that runs every minigame. A player types `/minigames start`; the rest is clicks. It votes, finds the
place, protects towns and players, keeps score, and crowns a champion every 10 games. Paper 1.21.11, Java 21.
Towns need the Pintland Region Tool 0.3.0 (best) or WorldGuard.

Games are separate plugins that register themselves: **MoleHunt**, **Shoot or Die**, **Hunger Games**, and any new one.

- **Add a game:** put its jar in `plugins/` and restart.
- **Remove a game:** delete its jar and restart. Past stats stay.
- **Pause a game:** click it in `/minigames games`. No restart needed.

## Build and install

```
gradlew.bat build
```

1. Put `build/libs/PintlandMinigamesHub-2.5.0.jar` and the game jars in `plugins/`. Remove the older versions. Restart.
2. Draw where games are played (below).
3. `/minigames towns` shows every play area and its games, and `/minigames games` whether every game is ready.
4. Optional: stand where players should go after each match and run `/minigames sethub`.

### Where games are played

Draw **play areas** with the Pintland Region Tool: a whole town, or a part of one for smaller games. Tick the games each
is for. They have nothing to do with WorldGuard regions, so changing a region never changes a game. No reload needed, and
a match that's running keeps the shape it started with.

- The drawn outline is the wall, whatever its shape, also the holes, the top and the bottom. Players see it as red dots.
- A game always gets the whole play area. Ticked by name, it's played there even if it usually wants more room; in an area
  for every game it has to be big enough.
- As soon as one play area exists, the towns in `config.yml` aren't used any more.

### Without play areas: a town in the config

The town needs a WorldGuard region, of any shape. Its top and bottom count too: players can't go above or below it.

```yaml
cities:
  example-town:            # any id you like
    name: "Example Town"   # what players see
    region: example_town   # the WorldGuard region
    world: world
    icon: BRICKS           # optional
```

Hunger Games needs room for at least 60x60.

## How a session runs

1. **Join** (15 s): everyone online gets a clickable **[Join]**. It takes 2 players.
2. **Vote on a game** (15 s) between 2 random games that can be played right now.
3. **Vote on its options**, if it has any, and **on a place**, if there's a choice.
4. **Play.**
5. **Results**, then **[Play again]** or **[Leave]** (15 s). Two or more keep going; otherwise the session ends. Others
   can click [Join] in the meantime.

Votes can be changed until time runs out, end early once everyone has voted, and ties are random. With only one
possibility the vote is skipped. Games and places are shown as pictures. `/minigames leave` during a match sends you home at once and counts as one death.

**Champion:** after 10 games, whoever has the most wins. Ties go to most kills, then fewest deaths. Every kill and death
counts, also in games where you respawn. Rounds carry on across sessions and restarts.

## What it protects

Every game gets these rules automatically and can't turn them off. The full table is in
[docs/MINIGAMES-API.md](../../docs/MINIGAMES-API.md#shared-rules). In short: a town is exactly the same after a match,
match players can't leave it, NPCs and bystanders are left alone, and everyone gets their own things, game mode and
location back, even after a crash.

The server saves the world every few minutes. If it crashes soon after a match, the copy on disk can still show that
match, so finished matches are checked again for 15 minutes.

## Commands

`/minigames`. Players need `minigames.play` (everyone by default), admins `minigames.admin` (ops).

| Command | Who | What it does |
|---|---|---|
| `/minigames start` | players | Start a session |
| `/minigames join` / `leave` | players | Join, or leave (also mid-match) |
| `/minigames vote` | players | Reopen the vote |
| `/minigames stats [all]` / `history` / `status` | players | Standings, past champions, what's happening |
| `/minigames stop` | admin | End the session and any match |
| `/minigames skip` | admin | Skip this vote or match. Nothing is recorded |
| `/minigames games` | admin | Every installed game. Click to switch on or off |
| `/minigames test <game> [town\|wild]` | admin | Play a game alone. `/minigames leave` ends it |
| `/minigames next <game\|clear>` | admin | The next game skips the vote |
| `/minigames towns` | admin | Play areas and their games, or without any, the towns from the config |
| `/minigames sethub` / `clearhub` | admin | Where players go after each match |
| `/minigames round [end\|reset]` | admin | Crown the champion now, or wipe this round |
| `/minigames reload` | admin | Reload `config.yml` |

## Files on the server

- `config.yml`: every timer, choice count, town, allowed command and message, each explained there
- `games.yml`: games that are switched off
- `stats.yml`: rounds and scores
- `players/` and `changes.log`: what a running match has to give back. Never delete them during a match

These hold player names and UUIDs: never commit them.

## Making a game

[docs/MINIGAMES-API.md](../../docs/MINIGAMES-API.md) explains it, [templates/minigame](../../templates/minigame) is a
working example to copy, and [docs/NEW-MINIGAME-PROMPT.md](../../docs/NEW-MINIGAME-PROMPT.md) is a prompt to paste into Claude.
