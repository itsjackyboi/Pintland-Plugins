# Pintland Audio v1.4
> **Current release: app 1.4 + plugin 1.4.** Start with [RELEASE-1.4.md](RELEASE-1.4.md): what changed, rollout, and
> publishing updates. The sections below were written for v1.1; the design notes still apply, but the
> build and deploy specifics are superseded where they differ.

Region music for a Minecraft server. When a player walks into a WorldGuard
region, music for that area fades in on their machine; it fades out when they
leave. Streamed from your own server, not bundled with the client. After a
one-time link, players do nothing.

```
Minecraft server (one JVM)                       Player's machine
  RegionTracker ──► ClientHub ──WS──────────────►  ControlLink ──► Player
  (main thread)     (concurrent)   /ctl               (app.js)    (Web Audio)
                        │                                             │
                   MediaServer ──HTTP range, token-gated──────────► disk cache
                   StatusServer (127.0.0.1) ── /status            <audio> ×2
```

Two pieces: a Paper plugin and an Electron desktop app. No third service, no
hosting bill, no third-party audio platform.

---

## What changed from v1.0, and why

v1.0 worked, but three decisions generated most of its failures.

**A Node relay on free hosting.** It existed only because a Minecraft server
cannot reach a player behind NAT — but the Minecraft server is already public
and always running. Free hosting spun the relay down when idle, dropping the
plugin's socket, which was the direct cause of players stuck on "No region" with
no way to tell why. It also meant two shared secrets that had to match across
two machines, and mismatches were only ever diagnosable by fingerprinting a
token.

v1.1 hosts the control socket inside the plugin. There is no second service, so
there is no secret to agree on: the plugin mints a random token per player and
remembers it.

**SoundCloud's embed widget.** SoundCloud closed its API to new registrations, so
v1.0 used the embed widget, and that one choice caused: 55% of the library being
DRM-only and unplayable; tracks that reported PLAY then stalled at position 0
emitting no error; `getSounds()` returning ~5 usable URLs per playlist; and a
two-hidden-iframe volume crossfade because raw audio was inaccessible. Around
450 of the renderer's 912 lines existed to work around it.

Spotify, YouTube and SoundCloud were all evaluated as replacements and all three
prohibit this use case — background playback synced to a game is
*synchronization*, which needs a licence none of their APIs grant. So the audio
is self-hosted: you supply files whose licence permits it, and the plugin serves
them. Nothing can revoke that, and it makes client-side caching legal, which the
streaming platforms all forbid.

**`pintland://` deep links.** They need OS protocol registration the installer
never performed, so the app had to be run once before any link worked — which
broke a real player. Minecraft also cannot open custom schemes, so it needed an
http bounce page purely to launch the handler. v1.1 pairs from a code copied to
the clipboard.

---

## Repository layout

```
plugin/     Paper plugin (Java 21, Gradle + Shadow). The server.
desktop/    Electron app. The player.
DEPLOY.md   Step-by-step install and cutover guide.
```

There is no `relay/`. It was deleted, along with `render.yaml`.

---

## The music library

**The folder name is the region id.** No registration step, no config edit, no
restart.

```
plugins/PintlandAudio/music/
  default/          ← anywhere with no mapped region
  barbastion/       ← WorldGuard region "barbastion"
    berserkir.mp3
    mt-gelmir.mp3
    CREDITS.md      ← optional; shown in the app while this region plays
  deepmine/         ← empty folder = that region is silent
```

Drop files in and they appear within a few seconds. Subfolders are flattened, so
organise by artist if you like.

Folder names must be valid WorldGuard region ids — **no spaces**, and matched
case-insensitively. `music/Bar Bastion/` can never match a region and will be
silent. Run the audit before copying anything to the server:

```bash
node desktop/scripts/check-library.mjs "path/to/your/music"
```

It reports unusable folder names, files whose contents don't match their
extension, empty and half-copied files, and regions missing a `CREDITS.md`.

`plugin/src/main/resources/regions.yml` is **optional overrides only** — volume,
fade length, shuffle, loop. A region needs no entry there to have music.

---

## Protocol

One WebSocket protocol, JSON text frames, on `/ctl?token=<token>`.

**Server → app**

| type | meaning |
|---|---|
| `hello` | protocol version, server name, `minClientVersion`, `mediaBase`, orphan grace |
| `play_region` | `seq`, region, volume, fadeMs, shuffle, loop, `source.tracks[]`, credits |
| `library_update` | a region's files changed; `applyAt: next-track \| now` |
| `stop` | with `reason`: `player_quit`, `server_stopping`, `kicked` |
| `awaiting_player` | connected, but the server has nothing for this player yet |
| `pong` | |

**App → server**

| type | meaning |
|---|---|
| `client_hello` | protocol version, client version, platform |
| `ack` | `seq` of the command being acknowledged |
| `client_state` | what is actually playing: path, position, gain, context state |
| `ping` | |

**Close codes**

| code | meaning | app behaviour |
|---|---|---|
| 4001 | replaced by another client for this player | go quiet, **no** auto-reconnect |
| 4002 | protocol version mismatch | show "out of date" |
| 4003 | invalid or revoked token | show "unlinked" |
| other | | exponential backoff, 1s → ×2 → cap 10s |

4001 never auto-reconnects on purpose: two clients that both reconnect kick each
other forever and neither plays reliably.

Media is separate, over plain HTTP with range support:
`GET /media/<path>?token=<token>`. It is token-gated because many royalty-free
licences permit use but forbid redistributing files as standalone downloads.

---

## Ports

| Purpose | Bind | Default |
|---|---|---|
| WebSocket control | public | 8064 |
| HTTP media | public | 8101 |
| `GET /status` | **127.0.0.1** | 8102 |

`/status` names players and the regions they are standing in, so it is bound to
localhost. Reach it from the server box or over SSH.

If your host only allocates one port, put a reverse proxy in front and route
`/ctl` and `/media` by path. That also gets you `wss://` and HTTPS media, which
removes the one security regression in this design — the pairing code carries a
full URL precisely so that is a config change and not a code change.

---

## Threading

| Thread | Owns | Rule |
|---|---|---|
| main (tick) | WorldGuard, `Player`, `RegionTracker`, building `StatusSnapshot` | — |
| WS selector + 2 decoders | socket callbacks | **never touch Bukkit**; hop via `runTask()` |
| media pool (4) | `/media/*` | blocking I/O, sized separately so a slow client can't starve `/status` |
| status pool (2) | `/status` | serialises a volatile snapshot; never calls `getOnlinePlayers()` |
| async timer, 1 Hz | ack retry | socket writes only |
| main timer | region re-assert + snapshot rebuild | deliberately synchronous |

`/status` reads a snapshot rather than live server state, so it still answers
when the server is lagging — which is exactly when someone is trying to read it.
Staleness is bounded by the heartbeat and reported as `snapshotAgeMs`.

---

## Commands

| Command | Who | What |
|---|---|---|
| `/pa code [--new]` | any player | print your pairing code as selectable text |
| `/pa unlink [player]` | self, or admin | revoke a pairing |
| `/pa status` | admin | ports, clients, and per player: standing in / last sent / now playing |
| `/pa music [reload]` | admin | library contents, rejected files, unmatched folders |
| `/pa resync [player]` | admin | force-push the current region |
| `/pa reload` | admin | re-read config.yml |

---

## Building

```bash
cd plugin && ./gradlew shadowJar      # -> build/libs/pintland-audio-1.1.0.jar
cd desktop && npm install && npm run dist:win:here
```

`dist:win:here` exists because cloud-sync folders lock `app.asar` mid-sync and the
toolchain cannot unpack `winCodeSign` without symlink privilege on this machine.
It writes to `%LOCALAPPDATA%\pintland-build`.

Linux builds need Docker; they cannot be produced natively on Windows:

```bash
# Stage the source somewhere Docker will actually share. %LOCALAPPDATA% is NOT
# shared on this machine -- the container sees an empty mount and npm fails with
# a misleading "no package-lock.json". Under the user profile root works.
cp -r desktop/{package.json,package-lock.json,electron-builder.yml,src,renderer,build,scripts,test} ~/pintland-linux/

docker run --rm -v "%USERPROFILE%\pintland-linux:/project" -w /project \
  electronuserland/builder:latest \
  /bin/bash -lc "npm ci && npx electron-builder --linux"
```

Do not copy `node_modules` into the staging directory — the Windows tree has the
wrong native binaries and electron-builder will package them.

Both AppImage and `.deb` are produced. v1.0 could only use the `.deb`, because
AppImage cannot register a custom URL scheme; with `pintland://` gone that
constraint went with it.

## Tests

```bash
cd plugin && ./gradlew test    # 72 tests
cd desktop && npm test         # 6 tests
```

The plugin suite includes `MediaServerIT`, which drives the real media server
over a real socket: range requests, the token gate, path traversal through five
encodings, and an assertion that serving a 32 MB file does not grow the heap by
more than 16 MB. `PairingCodeTest` and `desktop/test/pairing.test.mjs` assert the
same literal pairing code, so the two implementations cannot drift apart without
failing a build.

## Development

```bash
cd desktop
npm run dev:server     # fake plugin: generates tones, serves them, speaks the protocol
npm run start:dev      # app with an isolated profile
```

`start:dev` is not optional if a v1.0 app is installed and running: Electron's
single-instance lock is keyed on the user-data directory, so a plain `npm start`
exits 0 with no window and no error.

`PINTLAND_DEV_PROBE=1` makes the renderer log the audio graph several times a
second. Both deck gains and the master gain are printed because they are the only
observable difference between real playback and a silently misrouted graph — a
misrouted graph plays with `currentTime` advancing perfectly normally and emits
no sound at all.
