# Testing PintlandHorror

Three tiers, cheapest first. Bots cover what the server sends; only a person can judge how it looks and sounds.

> **Status:** all of tiers 1 and 2 pass against Paper 1.21.11 build 132 with Simple Voice Chat 2.6.27 installed: 20 unit tests and 154 bot checks (phases 2 to 8, plus `/horrortest` and the self-hosted pack). Tier 3 has not been done yet.

## Tier 1: unit tests (no server, ~20 s)

```bash
./gradlew test
```

Covers the parts that would fail quietly in game:

- the static tiers and layers, with no gaps and no dips
- the wall softening and heartbeat tempo
- the sanity bands and the one-way group drain
- the static never lying at Imminent
- illusion odds, plus the per-player gap
- the ambush budget: grace, gap, cap and no repeats

## Tier 2: bot tests (local server, ~6 min total)

Real Minecraft clients (mineflayer) join a throwaway local server and record every chat line, actionbar, title, sound, item and entity they receive.

**One-time setup** (from the project root):

1. Put a Paper 1.21.11 jar at `testserver/paper.jar` and accept the EULA (`testserver/eula.txt`: `eula=true`).
2. `testserver/server.properties` needs:
   ```
   online-mode=false
   server-port=25575
   enable-rcon=true
   rcon.port=25585
   rcon.password=pintlandtest
   level-type=minecraft\:flat
   difficulty=easy
   enable-command-block=true
   ```
   After the first start, run `gamerule spawn_mobs false`. Slimes spawn on superflat worlds and kill the bots.
3. Install the bot library:
   ```bash
   cd testserver/bot && npm init -y && npm install mineflayer
   ```
4. Optional: put `voicechat-bukkit` in `testserver/plugins/` to exercise the voice bridge.

**Run:**

```bash
./gradlew build
tools/restart_test_server.sh
node tools/bots/phase2_roster.js
```

Each phase has a script; run them in any order:

| Script | Checks |
|---|---|
| `phase2_roster.js` | Tagging is silent (no chat, title, actionbar, item), `/horror` hidden from survivors and killers, killers told privately at `on` |
| `phase3_static.js` | All four tiers' layers, rising volume, faster heartbeat, wall softening, killers hear nothing, killer footstep thuds, static-range-multiplier |
| `phase4_catch.js` | Killer walk speed 0.7 (restored at off and on rejoin) and food 6, regen toggle (including mid-run), a third of max health per hit, caught at zero health, freeze, spectator, catch announcement, loss title to all, win title from a real command block, auto-off |
| `phase5_sanity.js` | Fast drain alone, slower in a pair and never back up, catch cost, false bursts when broken, dropouts at Close capped at 3 s, none at Imminent, none at normal sanity |
| `phase6_illusions.js` | Figure 15-30 blocks down the corridor and visible to one player only, vanishes when stared at or approached; footsteps (from behind), thud, whisper and scream heard by one player only; none at Imminent or normal sanity |
| `phase7_scares.js` | Pack offered on join with the right URL, hash; decline stays connected and admins are told, `/horror on` names who lacks it, `required: true` kicks; catch shows animated scare glyphs to the victim only; `addtrap`; trap fires; budget cap of 3; no repeats; grace period; none at Imminent |
| `test_mode.js` | Self-hosted pack (link, download, matching hash, nothing else served), `/horrortest` hidden from non-admins, every `/horrortest` subcommand plays to the sender only |
| `hallways.js` | Figures in real 3x3 hallways: carpet and redstone-dust floors, looking off-axis, facing a wall, a too-short dead end, never through a wall, boxed in (ambush falls back to a flash) |
| `phase8_modules.js` | Catch scream from the spot, ghost knock and cooldown, proximity chat (range, the dead isolated, untagged see all), loss effects off, stamina drain/exhaust/recover/off, hidden identities team, tab unlist and team restore, voice rules with SVC |

`phase7_scares.js` tests an external pack URL, so it also needs the pack served locally:

```bash
python tools/build_pack.py
python -m http.server 8089 --bind 127.0.0.1 --directory build
```

The tests edit `testserver/plugins/PintlandHorror/config.yml` for sped-up rates and restore it at the end.

**Bot quirks the tests work around:**

- mineflayer physics is off by default. With it on, a bot sometimes walks its server position back after a `/tp`.
- mineflayer sends pre-1.21.6 sprint action IDs, so `phase8` sends the 1.21.11 ones itself.
- Bot tab completion asks the server, which doesn't filter subcommands. A real client completes from the filtered tree it was sent, so the tests check that admin subcommands are *refused* instead.

## Tier 3: in game (needs people)

Join the local test server at `localhost:25575` (it is offline mode, so any username works) and accept the pack prompt. Op yourself from the project folder with `python tools/rcon.py "op <your name>"`.

**Solo first:** `/horrortest` plays each scare on you alone. Run `/horrortest static sweep`, then work through the list in the README. Use `/horrortest image catch1` at each GUI scale for the fit check below.

**Then with people:** use two or three accounts and default config unless noted.

**Phase 2: roster**
- [ ] Tag a second account as a killer: nothing at all happens. At `/horror on` it gets a private "You are the killer." actionbar.
- [ ] As a non-op, `/horror` shows nothing in tab completion and gives "Unknown or incomplete command".

**Phase 3: static**
- [ ] Walk toward a killer from 40+ blocks: hiss → hiss + crackle → crackle + harsh → harsh + fast heartbeat, with no silence at the tier edges. Listen for pops at each 1-second retrigger.
- [ ] The killer hears none of it. A wall between you softens it a little.
- [ ] A killer walking toward you thuds from 35 blocks.

**Phase 4: catches and titles**
- [ ] A killer hit takes a third of your hearts with knockback and no scare; so does the second; the third (health at zero) is a catch.
- [ ] The catch sound is loud for the victim and quieter for a survivor nearby; the victim is frozen and blind, then becomes a spectator.
- [ ] The last catch shows the loss title to everyone tagged; a command block running `horror win` shows the win title. Effects stop afterwards.

**Phase 5: sanity** (raise `sanity.group-drain-per-second` to speed it up)
- [ ] Alone for a while, static bursts arrive with no killer near. At very low sanity the static cuts out briefly near a killer, but never once they are within 5 blocks.

**Phase 6: illusions**
- [ ] A still figure appears down a corridor; a second player standing nearby cannot see it. It vanishes when you look straight at it or walk up to it.
- [ ] Footsteps behind you, a distant thud, whispers.

**Phase 7: pack and scares**
- [ ] Joining shows the pack prompt; declining keeps you connected and tells admins (unless `resource-pack.required` or `require-resource-pack` is true, which disconnect you).
- [ ] **Catch scare fill:** check the full-screen image at GUI scales 1, 2, 3 and 4, in windowed (1280x720) and full screen (1920x1080). It should cover the screen, crop only at the sides, and sit centred. Adjust `ascent`/`height` in `resourcepack/assets/tipsyvibes/font/scare.json` if not.
- [ ] Ambush flash: under half a second, no freeze. The split-second figure appears in front of you.

**Phase 8: optional modules** (turn each on in turn)
- [ ] Stamina: the XP bar empties while sprinting, sprint stops at zero and returns after resting.
- [ ] Hidden identities: no name tags over anyone tagged, and the tab list shows only you.
- [ ] Proximity chat: chat reaches only people within 30 blocks; the caught chat only with each other.
- [ ] Voice rules (Simple Voice Chat installed): after being caught you can talk to other caught players only, and the living cannot hear you.
