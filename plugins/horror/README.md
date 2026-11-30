# PintlandHorror

A Paper 1.21.11 plugin that layers scare effects onto an existing backrooms-style game. It is a one-time add-on, not a game: it never runs a match, moves players, manages a map or resets anything. Tagged **players** (survivors) get the fear effects; tagged **killers** hunt them (walk speed 0.7, no sprint, each hit takes a third of a survivor's health). Everyone else sees nothing.

- Paper 1.21.11, Java 21. Built with Gradle (wrapper included).
- Simple Voice Chat is optional. The plugin runs without it; with it, the voice rules module works.
- Every number is in `config.yml` and every message in `messages.yml`. `/horror reload` applies changes.

## Setup

1. Build the jar (or use `build/libs/PintlandHorror-1.1.0.jar`):
   ```bash
   ./gradlew build
   ```
2. Drop it in the server's `plugins/` folder and restart. It writes `plugins/PintlandHorror/config.yml` and `messages.yml`.
3. The resource pack is bundled in the jar and the plugin hosts it itself on port 8164, so nothing else is needed for local or LAN play. For players joining over the internet, open or forward that port (or host the pack elsewhere; see [Resource pack](#resource-pack)).
4. Check the server settings in [Arena preparation](#arena-preparation).
5. Try every scare on yourself with `/horrortest` (see [Trying scares](#trying-scares)).

## Running it

| Command | Who | What |
|---|---|---|
| `/horror add <username> <player\|killer>` | admin | Tags a player silently (nothing is sent to them). Works for offline players. |
| `/horror remove <username>` | admin | Removes the tag |
| `/horror roster` | admin | Everyone tagged, with role, online status, and hidden sanity while effects are on |
| `/horror on` / `/horror off` | admin | Starts or stops all effects. At `on`, offline tagged players are listed to you only, and each killer gets one private "You are the killer." actionbar |
| `/horror on regen <on\|off>` | admin | Sets natural regen, then starts effects |
| `/horror regen [on\|off]` | admin | Shows or sets natural regen for tagged players. Works mid-run and is saved to `config.yml` |
| `/horror win` | admin, command blocks | Survivors escaped: win title for every tagged player, then effects switch off |
| `/horror addtrap` | admin, in game | Marks the block you are standing on as an ambush trap spot |
| `/horror clear` | admin | Wipes all tags, traps and state |
| `/horror reload` | admin | Reloads `config.yml` and `messages.yml` |
| `/horror knock` | caught players | The ghost knock (45 s cooldown) |
| `/horrortest ...` | admin, in game | Plays one scare on yourself (see below) |

`horror.admin` (default: op) controls the admin commands. Anyone else who types `/horror` gets vanilla's "Unknown or incomplete command" and no tab completion. Killers get no `/horror` at all; caught players see only `/horror knock`.

**Order of play:** tag everyone with `/horror add` (silent, so do it whenever you like) → `/horror on` at the moment the run should start → the run ends on its own when the last survivor is caught (loss title), or when `/horror win` runs (win title). Both titles show for about 8 seconds, then effects switch off. `/horror clear` afterwards wipes everything.

## Trying scares

`/horrortest` plays any single scare on you, with effects on or off and without tagging anyone. It uses the same code and config as the real thing, so edit `config.yml`, `/horror reload`, and run it again to compare.

| Command | Plays |
|---|---|
| `/horrortest static <far\|mid\|close\|imminent> [walled\|seconds]` | Static as if a killer stood in that tier (6 s by default); `walled` adds the line-of-sight softening |
| `/horrortest static sweep [seconds]` | A killer walking in from beyond Far to point-blank (20 s by default): every tier in order |
| `/horrortest lie <burst\|dropout\|heartbeat>` | Low-sanity lies: a false burst, Close static that cuts out, the erratic heartbeat |
| `/horrortest footsteps` | Six killer footstep thuds walking in from 30 blocks |
| `/horrortest catch` | The full catch scare (sound, animated image, freeze), without becoming a spectator |
| `/horrortest hit` | How a killer hit feels (hurt flash, knockback, sound) with no damage |
| `/horrortest illusion <figure\|behind\|whisper\|scream>` | One illusion. The figure needs a clear view of floor at least 6 blocks away |
| `/horrortest figure [seconds]` | The figure about 4 blocks in front of you, holding still (15 s by default) so you can check its skin |
| `/horrortest ambush <sting\|flash\|figure>` | One ambush scare |
| `/horrortest scream` / `knock` | The catch scream from 15 blocks away / the ghost knock behind you |
| `/horrortest title <loss\|win>` | An end title |
| `/horrortest image <catch1..\|ambush1..> [seconds]` | Holds one full-screen image (5 s by default), for checking fit at each GUI scale |
| `/horrortest pack` | Resends the resource pack (after you change it) |
| `/horrortest stop` | Stops a running static demo and clears the screen |

## Arena preparation

- **PvP must be on** (`pvp=true` in `server.properties`, and no region/game rule cancelling player damage). Killer hits reach the plugin through normal player damage. If another plugin cancels the hit first, it is ignored.
- **Command blocks**: set `enable-command-block=true` to call `/horror win` from an exit door, button or pressure plate. Put `horror win` in an impulse command block wired to it.
- **Trap spots**: stand on each spot and run `/horror addtrap`. Each run, a random half of them are live (`ambush.traps.live-fraction`), and each fires at most once.
- **After-catch action**: caught survivors become spectators by default. Set `catch.after-catch: none` if your game handles eliminations. The plugin never switches them back; your game's reset owns that.
- **Natural regen** is *not* disabled by default (that module is off, as specified). Use `/horror regen off` (or `/horror on regen off`) if you want killer hit damage to persist instead of healing back; with regen on, a survivor who heals needs more hits.
- **Hiding the plugin**: `/plugins` lists installed plugins to anyone with `bukkit.command.plugins`. Deny that permission to non-staff if the plugin name itself would give the game away.
- **Resource pack**: sent to everyone on join, never when effects start. Nobody is kicked by default: admins are told who declined or failed, and `/horror on` lists tagged players without it. `resource-pack.required: true` kicks them instead. It stacks with a pack set in `server.properties`, but `require-resource-pack=true` there makes Minecraft itself disconnect anyone who declines any pack, including this one. With the built-in host, the port must be reachable from wherever players join.

## Modules

Each has a switch under `modules:` in `config.yml`. All of these default to on: proximity static, killer footsteps, killer rules, catch, end titles, sanity, illusions, ambush scares, resource pack and loss effects. These default to off because they change how your game plays: stamina, hidden identities, proximity chat, voice rules and no natural regen.

- **Hidden identities** puts tagged players on a scoreboard team with name tags hidden. A player can be on only one team per scoreboard, so this takes them off your game's team while effects are on (their old team is restored at `off`). Leave it off if your game relies on teams.
- **Voice rules** moves caught survivors into a hidden, isolated Simple Voice Chat group: they hear each other, and nobody else hears them. Killers use normal proximity voice. Nothing is ever recorded or stored.
- **Illusions** need the sanity module. At normal sanity nothing happens.

## Resource pack

The pack lives in `resourcepack/` (resource pack format 75, read from the 1.21.11 server jar). It holds:

- `assets/tipsyvibes/sounds/` + `sounds.json`: every sound the plugin plays, several variants each (Minecraft picks one at random). They are cut from free packs on OpenGameArt by `tools/import_sounds.py`; the sound files are not in the public repo; sources and licences are in `PRIVATE-ASSETS.md` (one pack is CC-BY 3.0, so keep that credit). To swap one, drop a **mono** `.ogg` into the matching folder and add it to `sounds.json`. Keep static layers about 1 second long (`static.clip-ticks`).
- `assets/tipsyvibes/font/scare.json` + `textures/font/*.png`: full-screen images. `catch_0..3.png` are the catch scare's lunge frames, `ambush_0..4.png` the ambush flashes. Make them from your own pictures with `python tools/import_images.py --catch <picture> --ambush <up to 5 pictures>` (any shape; they are letterboxed to 16:9). The originals live in `art/scares/`.
- `assets/tipsyvibes/textures/entity/figure.png`: the illusion figure's skin (a normal 64x64 Minecraft skin; `illusions.figure.skin-model` says classic or slim). Original in `art/figure-skin.png`.

**How the pack is delivered.** By default (`resource-pack.url` empty) the plugin hosts it: `./gradlew build` zips `resourcepack/` into the jar, and the plugin serves it over HTTP on `resource-pack.self-host.port` (8164). Each player is sent a link built from the address they typed to join (`localhost`, a LAN IP or your domain), and the SHA-1 is worked out automatically.

To try new sounds or images without rebuilding the jar, zip the pack (`python tools/build_pack.py` writes `build/TipsyVibes-pack.zip`), copy it to `plugins/PintlandHorror/pack.zip`, run `/horror reload`, then `/horrortest pack` (or rejoin).

**Hosting it elsewhere instead** (a CDN, or if you cannot open a port): `python tools/build_pack.py` prints the SHA-1. Upload the zip somewhere with a direct-download link, set `resource-pack.url` and `resource-pack.sha1`, and run `/horror reload`. Change the hash whenever the zip changes, or clients keep their cached copy.

**Image fit:** the glyphs use `height: 256` and `ascent: 125` so the title centres on screen. Check them at GUI scales 1 to 4 (see `TESTING.md`). If an image sits too high or low, adjust `ascent` in `scare.json`; to make it bigger, raise `height` and `ascent` together.

## Decisions and flags

- End titles are split into title + subtitle ("The Six have been lost" / "to the Travellers Inn") so they fit at large GUI scales. Edit them in `messages.yml`.
- Killers walk at 0.7 of normal speed (`killer.walk-speed`, on the same scale as Essentials' `/speed walk`) and cannot sprint. The plugin sets the walk speed itself, exactly as Essentials does, and puts it back when the run ends (or on the killer's next join if they left mid-run).
- Each killer hit takes a third of **max** health (`killer.hit-damage-fraction-of-max: 0.334`), and a survivor is caught when a hit takes their health to zero, so three hits from full. There is no hit counter: health regained in between means more hits are needed, health lost elsewhere means fewer. Hits within 600 ms of each other are ignored (like vanilla invulnerability frames), so a double click cannot count twice.
- Sanity only ever goes down. It drains by group size (survivors within 15 blocks of each other): fastest alone, slowest with all five together, which still reaches 50 in about 9 minutes. A killer at Close or Imminent drains extra, and seeing a catch within 30 blocks costs 15.
- The loss counts **online** survivors only: a disconnect never stalls the ending.
- The heartbeat plays across the whole static range (slow and faint far away, fast at Imminent), so its tempo changes continuously. Set `heartbeat.max-distance: 5` for Imminent only.
- Hidden sanity is shown to admins in `/horror roster` for tuning. Players never see it.
- A `/horror reload` while effects are on restarts the modules, which clears figures on screen and pending sounds.
- **Dropped:** the voice-degrade stretch goal (shorter voice range near a killer). Simple Voice Chat has no clean way to change one player's range; it would mean intercepting and re-sending every microphone packet.

## Development

- `./gradlew build` builds and runs the unit tests (static curve, sanity, illusion picking, ambush budget).
- `TESTING.md` covers the bot tests against a local Paper server and the in-game checklist.
- `/horrortest` is admin-only and hidden like `/horror`; it is fine to leave in, or deny `horror.admin` to everyone but you.
