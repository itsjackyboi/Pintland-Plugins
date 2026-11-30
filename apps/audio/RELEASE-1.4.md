# Pintland Audio 1.4 (app + server plugin)

Everything to ship is in **`dist-out/1.4 release/`**.

| File | Who it's for |
|---|---|
| `pintland-audio-1.4.0.jar` | Your server (replaces 1.3.x / 1.2.x) |
| `INSTALL-Pintland-Audio-1.4.0.exe` | Windows players |
| `pintland-audio-1.4.0-amd64.deb` | Linux players (Ubuntu, Debian, Mint, Pop!_OS) |
| `Pintland-Audio-1.4.0.AppImage` | Linux players on any other distro |
| `Pintland-Audio-1.4.0-macOS-AppleSilicon.zip` | Mac players with an M1 chip or newer |
| `Pintland-Audio-1.4.0-macOS-Intel.zip` | Mac players with an older Intel Mac |
| `PINTLAND AUDIO APP SETUP GUIDE *.md` | Step-by-step guides to give players |
| `regions.yml` | Optional: replaces yours (comments only) with docs for the new folders |

## What was actually wrong

| Symptom | Root cause | Fixed in |
|---|---|---|
| **Linux players not hearing music unless first into a region** | Joining late means jumping into the middle of a song. Once a song was cached, the app served it through a handler that ignored "jump to byte N" requests, so the jump never finished or snapped back to 0:00. Separately, the server shared **4 threads** among all players and each transfer held one for the song's length; the next player queued in silence. On Linux, the audio device also stalls about 1s at start, leaving late joiners behind. | app (cache serves ranges; tight alignment for 10s after a start), plugin (virtual threads) |
| **Music cuts out mid-song, then the song starts over** | On a network error the app reloaded the track and played from 0:00. Its drift correction could also jump within a cached file that couldn't jump, restarting it. | app: plays only from the local copy; any error or stall resumes at the right position |
| **Spotty connection** | (1) When an app reconnected, the old connection's close **unregistered the new one** on the server, so the server stopped sending it anything while the app looked connected. That's the "`/pa status` says playing null" report. (2) The app never noticed a silently dead connection, and a connection attempt could hang for minutes. (3) Every server restart cut the music for its whole duration. | plugin (unregister only its own client); app (45s liveness check, 10s connect timeout, jittered reconnect, plays on through restarts for `orphan-grace-seconds`) |
| **Music not changing after `/warp`, `/home` or respawn** | The plugin only watched walking. A teleported player who stood still kept the old region's music. | plugin (teleport and respawn switch at once; the heartbeat catches portals and region edits) |
| Accented/CJK names shown as `Nanfoul??` | Host Java reads filenames as ASCII. | plugin recovers real names with `find` (no `LC_ALL` needed) |
| Every song downloaded twice | 1.2 streamed and separately downloaded each new song. | app downloads once, resumably |
| 141 false "still being written" warnings at each restart | A file must be seen twice before it counts as finished, and startup only looked once. | plugin scans twice at startup |
| Wrong app icon in the first 1.4 build | The project still had the 1.1 icon, not the LiquorCraft mug 1.2 used. | restored from 1.2 |
| Song titles ending in "Spotdown.Org" | The download site's name was in the filenames. | app strips it |

## New in 1.4: region artwork

Each place now has its own picture and proper name in the app, fading between them as you move:

| Region | Shown as | Region ID the app recognises |
|---|---|---|
| Anywhere else | Open World | `default` |
| New Haven | New Haven | `concepthall`, anything containing `newhaven` |
| Cloister, Rotto, Fenwick, Tavern, Aleforge | their names | anything containing that name (`rotto_docks` shows Rotto) |
| Providence | Providence | anything containing `providence` |
| Hoegaarden Hall | Hoegaarden Hall | anything containing `hoegaarden` |
| Shanty Town | Shanty Town | anything containing `shanty` |

**Regions with no soundtrack still show as themselves.** In Providence you see Providence while the Open World music keeps playing; add a `music/providence/` folder later and it gets its own music with no other change. This needs both app 1.4 and plugin 1.4. With an older plugin the app still shows art, but only for regions that have music.

To add a place later: put a square image in `desktop/renderer/art/`, add a line to `desktop/renderer/regions.js`, and publish a signed update. Players don't reinstall.

## Verified before release

**Automated:** 31 app tests and 108 plugin tests, including every self-update rejection path and the reconnect bug.

**On real Paper 1.21.11 with WorldGuard**, with no `LC_ALL`, like your host, and real Minecraft clients (test bots) as players, one linked to app 1.4 and one to your real 1.2 app:

| Scenario | Result |
|---|---|
| Plugin loads, commands, status endpoint | Works |
| Accented and Chinese filenames | Real names reach the app, and the files download in full |
| Leave a region for 25s and return | Rejoins 109s into the song, within 0.19s of the other player |
| Open-world mode | Song, random 8-11s silence, song; order changes every pass |
| List swaps (sped up from every 2 hours) | App 1.4 stays on the song with no restart; in sync with 1.2 to 13 ms median |
| Ambient loop in a region | Plays under the music |
| Voice line to a region | Music drops to 30%; 1.2 apps correctly skipped |
| Event music on 1.2 and 1.4 | Both switch and return together |
| Server frozen for 70s | Music plays straight through, and the app reconnects 1.3s after it returns |
| Player logs out | Music stops |
| Moving between regions, with and without music | Right name and picture every time; walking switches at the boundary, teleporting at once |

**Upgrades:**

- **Windows:** the installer replaced a real, running 1.2 in 19s. The link, volume and 147 songs carried over, the startup entry was repaired, and it connected to your live server (so **app 1.4 also works with plugin 1.3.1**).
- **Linux:** on Ubuntu 24.04, `apt` removed the real 1.2 package and kept the link and cache. The late joiner stayed within 12 ms median, 110 ms worst.
- **Mac:** bundle ID, helper names, ad-hoc signature and symlinks match 1.2. **Not launched on a real Mac.**

## Rollout

1. **Server first.** Stop the server, replace the plugin jar with `pintland-audio-1.4.0.jar` (remove the old one), start it. 1.2 apps keep working, and they get the reconnect fix, teleport fix and new threads immediately. Keep `config.yml`, `tokens.yml` and `durations.tsv`.
2. **Hand out the installers and guides.**
   - **Windows:** run the installer. It replaces 1.2 and the player stays linked. SmartScreen may warn: *More info → Run anyway*.
   - **Linux (.deb):** `sudo apt install ./pintland-audio-1.4.0-amd64.deb`. This removes 1.2 automatically, and the player stays linked.
   - **Linux (AppImage):** `chmod +x`, then run it. The player stays linked.
   - **Mac:** unzip, drag *Pintland Audio* to Applications, drag the old *Pintland Audio 1.2* to the Bin. The first time, **right-click → Open**. macOS 12 or newer.
3. **Later, optionally:** set `client.min-version: "1.4.0"` and `/pa reload`. Remaining 1.2 apps then show "Update needed" instead of playing.

After step 1, `/pa status` shows each player's app version, so you can see who has upgraded.

## New for the server owner

Folders (created automatically next to `music/`):

- `ambient/<region>/`: loops under the music in that region (rain, chatter). Volume: `"ambient:<region>":` in `regions.yml`.
- `events/<name>/`: `/pa event <player|@all|@region:id> <name>` replaces their music until `/pa event … stop`. Works on 1.2 apps too.
- `sounds/`: `/pa sound <target> <file> [volume]` and `/pa voice <target> <file> [Speaker: line]`. Voice lines lower the music and show a subtitle.
- `app-update/`: signed app updates (below).

Other plugins (quests, Citizens NPCs) can call `gg.pintland.audio.PintlandAudioApi`: `playSound`, `playVoice`, `startEvent`, `stopEvent`, `isAppConnected`. Add `softdepend: [PintlandAudio]` and call it from the main thread.

`config.yml` has a new optional `app:` section (prefetch, drift tolerance, cache size, voice duck level) that 1.4 apps read live.

## Publishing an app update (no reinstall for players)

```bash
cd "audio app 3/desktop"
node scripts/make-update.mjs --version 1.4.1
```

1. Copy both files from `dist-out/app-update/` into `plugins/PintlandAudio/app-update/`, then `/pa reload`.
2. Apps download it on their next connect, check the signature, and switch the next time nothing has played for 5 minutes, or at their next launch.
3. Versions only go up. To undo an update, publish a higher version with the old code.
4. If a new version fails to start, the app falls back to the one it was installed with and never retries that version.

**`signing/pintland-update-private.pem` is the key to every player's app.** Keep a backup somewhere safe. Never upload it to the server, a chat, or git (it's in `.gitignore`). If it's lost, you can't publish updates. If it leaks, someone with access to your server could push code to players.

Updates can change the player engine, interface and protocol (`renderer/`). Changes to the installer itself, the Electron version, the cache or the update checker still need a new install.

## Known limits

- The installers are about 100 MB, almost all of it Electron 44 itself. The app's own code is 216 KB. Memory in use is about 140-165 MB.
- No code-signing certificates, so expect the Windows SmartScreen and Mac "right-click → Open" steps, as with 1.2.
- The Mac builds were checked structurally but not launched on a Mac.
- The app's display name is just "Pintland Audio", with the version in the window title and tray tooltip. On a Windows machine upgraded from 1.2 the files stay in a folder called `Pintland Audio 1.2`; this is cosmetic.
