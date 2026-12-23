# Changelog

## 2.5.0
- **Voice groups for teams**, with Simple Voice Chat: teammates hear each other at any distance, and nobody else hears them.
  Nobody has to click anything. After the match everyone is back in the group they were in before. `team-voice: false` in
  the config turns it off.
- For games: `match.voiceGroup(player, name)`, and `Toolkit.teamVoice(teams)` for teams made with `teams(n)`.

## 2.4.0
- **Play areas drawn with the Pintland Region Tool** (0.3.0 or newer): whole towns, parts of towns, any shape, with the
  games ticked for each. As soon as one exists, the towns in the config aren't used any more. They have nothing to do with
  WorldGuard regions.
- The drawn outline is the wall, with holes, slopes, top and bottom. Players near it see it as red dots.
- A match keeps the shape it started with, even if the area is changed or deleted meanwhile.
- `/minigames towns` lists the play areas, their size and their games. `/minigames test <game> <area>` works too.
- For games: `MinigameTown.contains(location)`. `PlayArea` can now be any shape in a town, so its box is only the outside.

## 2.3.0
- **Pictures on the vote screen**: every game and place is shown as a framed scene over its name. Click the picture or the
  button. Your own pick gets a green frame. No resource pack needed: the scenes are made of Minecraft's own textures.
- A game brings its picture as `vote-picture.yml` in its jar. Without one it gets a general picture.
- Your own pictures: `pictures/game-ID.yml`, `pictures/town-ID.yml` and `pictures/wild.yml` in the plugin's folder.
- `vote.pictures: false` in the config goes back to the plain menu. Votes on a game's own options still use it.

## 2.2.0
- **A region's "no PvP" never counts in a match**: WorldGuard is told to let the fight through, so nobody sees "you can't
  PvP here" any more, and arrows and potions work the same as hits. Bystanders keep the region's protection.
- The play area can depend on how many people play (`area(town, options, players)`).
- `respawn` with a spot and a line of the game's own.

## 2.1.0
More for games to use. All of it is optional, and games made for 2.0.0 work as before.
- A countdown with the game's name and each player's own goal, which nobody else sees.
- `noHungerOrFallDamage()` for games that don't want them. Both stay on in every other game.
- `Texts`: messages from a game's own config, the same way the hub reads its own.
- **Attributes are put back**: a changed base value or added modifier (gravity, jump strength, size...) never follows a
  player home, also after leaving, a skip, a disconnect or a crash. Before, only max health was.
- `onLeave`: ready-made games hear about players leaving.
- Timers and tasks can be stopped early, which also takes the timer's bar away. The time bar goes when time is up.
- `pointer`: an arrow and a distance to a place.
- A game can say per town whether and where it can be played (`area(town, options)`, `covering`), and look the towns up
  (`MinigameTowns`). `/minigames games` says so if no town is set up for it.
- A town where no play area was found gets another chance once the game asks for something else there.

## 2.0.0
- **Renamed**: Game Night is now the minigames hub (`PintlandMinigamesHub`), and `/minigames` is its only command. On the
  first start it copies the settings and stats from the old `PintlandGameNight` folder. Remove the old jar. Its
  permissions are now `minigames.play` and `minigames.admin`.
- Any player can type `/minigames start`; everything after that is clicks: join, vote on a
  game, its options and a place, play, then **Play again** or **Leave**.
- **Shared rules for every game**: towns can't be changed or left, NPCs and bystanders are left alone, and everyone's
  things are saved to disk first and given back. After a crash the world and the players are put right.
- Any town shape works. The play area always fits inside the town's WorldGuard region.
- `/minigames games`: a pop-up of every installed game, ready or not and why. Click to switch one on or off.
- `/minigames test <game>`: try a game alone, with all the rules on.
- A game that throws, hangs or never ends no longer stops the night. After two failures in a row it's switched off.
- Game API version 2, a starting class and toolkit for new games, and the template `templates/minigame`. Because
  of the rename, games made for version 1 must be updated.
- `config.yml` is updated once. The old file is kept as `config-1.0-backup.yml`. Towns, hub, wild range, round length
  and champion commands carry over; vote times and messages start from the new defaults.

## 1.0.0 (as Game Night)
- First version: opt-in queue (`/gn join`), admin-run sessions (`/gn start` / `/gn stop`), chest-menu game
  vote with live counts, boss bar timer and early finish, city vote for city games (WorldGuard regions),
  built-in random spot for rtp games, results after every game, 10-game rounds with champion, most kills
  and most deaths, `stats.yml` that survives restarts, `/gn stats`, `/gn history`, hub, admin skip/next/
  round controls.
- Game API (`com.pintland.gamenight.api`, version 1): games register a `GameNightGame` service and report
  deaths, the result or an abort through `GameNightMatch`.
