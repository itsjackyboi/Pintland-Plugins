# Pintland Audio plugin 1.3: region sync fix

## 1.3.1: accented and non-Latin filenames (fixes 1.3.0)

**Symptoms on 1.3.0:** an app sits on "starting" with no sound, and `/pa status` says `playing null`, after reaching a song with an accented or non-Latin name. aleforge, rotto and cloister weren't in sync: entering them started a song from the beginning, not where others were.

**Cause:** the host's Java reads filenames as ASCII. That's now proven: the app logged `Llongau t��rou-bi` for `Llongau térou-bi`. 1.3.0 found these files through the scan's index but then opened them with `toFile()`, which rebuilds the name from the garbled text. So:
- the server sent "200 OK" and then no data, and the app waited forever;
- the length reader couldn't open them either, so those 15 songs had no length, and their three regions (aleforge 6, rotto 8, cloister 1) couldn't use the shared timeline.

**Fix:** files are opened through the `Path` from the scan, which keeps the real filename bytes. The server also opens a file *before* answering, so any failure is now a clean error the app skips, never a promised song that doesn't arrive. Verified in a Linux container with the same ASCII locale (see below).

**Verified** in a Linux container (`eclipse-temurin:21-jdk`, default POSIX locale, so `sun.jnu.encoding=ANSI_X3.4-1968` like the host), using six real files (accented, Vietnamese, CJK, and one plain name):

| | 1.3.0 | 1.3.1 |
|---|---|---|
| Length read from the file | 1 of 6 | 6 of 6 |
| Served over HTTP, encoded exactly as the app does it | first request hangs forever | 6 of 6, every byte |

Alternatively, `LC_ALL=C.UTF-8` in the server's start environment fixes it on any version and makes the names display correctly in the app. Doing both is best.

## What was wrong

A region plays in sync only when the server knows the length of **every** track in it. The 1.2 app checks this in `player.js`: `tracks.every(t => t.durationMs > 0)`. One unknown length and every player in that region shuffles on their own.

The 1.2 plugin only learned lengths from players' apps, and three things kept that from ever finishing:

1. **Re-uploading orphaned the learned lengths.** They were filed under file size + modified time. The Oct 31 re-upload changed every modified time, which orphaned 71 learned lengths.
2. **Accented and CJK filenames could never play.** The Linux host most likely runs Java with a non-UTF-8 locale. The old plugin rebuilt each file path from its name, and on that locale the name doesn't survive the round trip. 0 of 15 non-ASCII tracks were ever logged.
3. **Some learned lengths were wrong.** Chromium *estimates* the length of variable-bitrate MP3s that have no length header. `Devil's in the Water` was logged as 275s but is 229s, and `2129885028.mp3` was logged as 229s but is 121s. On a shared timeline that means a long silence after each one.

## What 1.3 does

| Change | File |
|---|---|
| Reads each track's length from the file during the scan (MP3, Ogg/Opus, FLAC, WAV). | `AudioDuration.java` (new) |
| Matches learned lengths on path + **size**, so a re-upload keeps them. Reads the existing `durations.tsv` as-is and never deletes a row. | `DurationStore.java` (new) |
| **A logged length overrides the file's length**, unless the two differ by more than 5 seconds. Then the file's length is used and the console names the track once. New lengths are only logged for tracks the server can't read itself (e.g. `.m4a`), so regions aren't re-sent as players listen. | `PintlandAudioPlugin.chooseDuration` |
| Serves files through the scan's index, so filenames work whatever the host's locale is. Logs a warning at startup if the locale isn't UTF-8. | `MediaLibrary.java` |
| Sends `durationMs`, `shared` and `serverNow` (timestamped when sent), and shuffles shared regions the same way for everyone. | `RegionCommand.java`, `ClientHub.java`, `PintlandAudioPlugin.java` |
| `/pa music` now shows `[in sync]` or `[NOT in sync: N tracks...]` for each region and lists the tracks with no length. | `PintlandAudioPlugin.java` |

Checked against the Nov 3 server snapshot: all 7 regions and all 141 tracks are in sync, and every file can be served. 93 tracks use a logged length, 45 use the file's length, and 3 bad logs are overruled (`Devil's in the Water`, `tavern/2129885028.mp3`, `tavern/2118836781.mp3`). Expect a startup warning for each of those three; it's harmless.

## Reshuffle and open-world music

- **The shuffle changes every pass.** Each time every song in a region has played once, it reshuffles into a new order. It never opens with the song that just finished, and every player gets the same order. A restart also brings a fresh order.
- **Open-world mode:** a song, then 2–5 minutes of silence (random each time), then another song. It's **on automatically for `music/default/`**, which plays anywhere outside a named region; create that folder and drop music in. Any other region can opt in, and the gap range can be changed per region. See the examples in `dist-out/regions.yml`.
- **How it works with the 1.2 app:** the app can only loop one fixed list. So the server sends a list that lasts at least 2 hours (several shuffled passes) and swaps in the next one shortly before the end. The swap makes the app restart the entry it's already on, which is a 1.5s overlap. In regular regions that happens in the last 8 seconds of a song, about every 2 hours (7–11 times a day per region). In open-world regions it happens during a silence, so nobody can hear it.
- **Gaps are generated silent MP3s** (~1 KB per second, cached by the app). While a gap plays, the app's "now playing" line goes blank.
- Regions with a track of unknown length (e.g. an unread `.m4a`) can't use either feature. They fall back to each app shuffling on its own, as before.
- `/pa music` now shows `open-world (120-300s gaps)` next to regions using it.

| File | |
|---|---|
| `RegionProgram.java` (new) | Builds each pass's order and gaps, and the window each app is sent. |
| `Silence.java` (new) | Silent MP3 generator. Tested in Chromium: exact length, all-zero samples, seeking and `ended` work. |
| `RegionOverrides.java` | `open-world`, `gap-min-seconds`, `gap-max-seconds`. |
| `MediaServer.java` | Serves `~silence/<n>s/` (still needs the player's token). |
| `RegionCommand.java`, `PintlandAudioPlugin.java` | Sends windows; a 1-second check sends the next one when it's due. |

Verified: a simulated app that only receives the windows the server actually sends played the correct entry for every second of 24 simulated hours, in all 7 real regions and in a test open-world region.

## The app

**No app update is needed.** Players keep Pintland Audio 1.2; it already understands everything 1.3 sends.

**Installers for new players** are in `dist-out/`. They're the original Aug 14 builds of 1.2.0, copied unchanged from `AUDIO APP 2/dist-out`:

| Player's computer | File | How to install |
|---|---|---|
| Linux (Ubuntu, Debian, Mint, Pop!_OS) | `pintland-audio-desktop-v12_1.2.0_amd64.deb` | `sudo apt install ./pintland-audio-desktop-v12_1.2.0_amd64.deb` |
| Any other Linux | `Pintland Audio 1.2-1.2.0.AppImage` | `chmod +x` it, then run it |
| Windows | `INSTALL-Pintland-Audio-1.2.exe` | run it |
| Mac (M1 or newer) | `Pintland-Audio-1.2-macOS-AppleSilicon.zip` | unzip, drag to Applications |
| Mac (Intel) | `Pintland-Audio-1.2-macOS-Intel.zip` | unzip, drag to Applications |

The 1.2 app's source was missing from every folder, so I restored it into `desktop/` from the Aug 14 Linux package, the newest 1.2 build. That build is slightly newer than the Aug 13 copy installed on the dev PC: it shows "sitting out a track" instead of a red error when one song won't load, and the Mac Dock icon reopens the window. `desktop/electron-builder.yml` still has 1.1's name and settings, and 1.2's real `appId` isn't recorded anywhere. Fix both before you ever rebuild an installer, or the new build may install alongside 1.2 instead of replacing it.

## Deploy

1. Stop the server.
2. In `plugins/`, replace the old PintlandAudio jar with `dist-out/pintland-audio-1.3.1.jar`. Remove the old jar (1.2.0 or 1.3.0); don't leave two.
3. Leave `config.yml`, `tokens.yml` and `durations.tsv` in `plugins/PintlandAudio/` alone; they all carry over. Optionally replace `regions.yml` with `dist-out/regions.yml`. Yours contains only comments, so nothing is lost, and the new one documents the open-world settings.
4. For open-world wilderness music, create `plugins/PintlandAudio/music/default/` and put songs in it.
5. Start the server, then run `/pa music`. Every region should say `[in sync]`.
6. Recommended: if the console shows the `decodes filenames as ...` warning, add `LC_ALL=C.UTF-8` to the server's start environment so accented names also display correctly in the app. With 1.3.1 they play either way.
