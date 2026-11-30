# Pintland Audio — desktop app

Electron client. Connects to the Minecraft server's control socket, plays the
music for whatever region the player is standing in, and crossfades between
regions.

## Why a desktop app and not a browser tab

Both of the reasons are load-bearing:

- **Autoplay policy.** Browsers gate audio behind a user gesture. The app sets
  `--autoplay-policy=no-user-gesture-required`, which deletes the tap-to-enter
  overlay the browser version needed.
- **Background throttling.** Chrome suspends background tabs, so region changes
  only applied when the player alt-tabbed. The browser version carried two
  keepalive hacks to fight this — an inaudible AudioContext tone and a 40 Hz WAV
  element. An Electron window is never tab-throttled, so both are gone.

## Layout

```
src/main.js          window, tray, config, app:// protocol, clipboard pairing, IPC
src/autostart.js     run-on-login, per platform
src/pairing-code.js  decoder for the clipboard code
src/media-cache.js   downloads each track once; serves it with Range support
src/updater.js       verifies and applies signed renderer updates
src/migrate.js       moves pairing and cache in from older installs
src/preload.js       the renderer's entire API surface (only ever add to it)
renderer/            everything a signed update can replace:
  app.js             view state, websocket, message routing, diagnostics
  player.js          one audio layer: two crossfading decks + a schedule
  sounds.js          one-shot sounds and voice lines
  pairing.js         pairing screen
  regions.js         each place's display name and artwork
  art/               square region images (512px WebP)
  sources/           TrackSource seam; self-hosted.js is the implementation
scripts/make-update.mjs            build and sign a self-update
scripts/build-mac.mjs              package macOS bundles
scripts/docker-build-linux-mac.sh  Linux and signed macOS builds, in a container
scripts/check-library.mjs          offline audit of a music folder
scripts/dev-server.mjs             fake plugin (prefer the real one: ./gradlew devServer)
```

**Keep the main process small.** Self-updates replace `renderer/` only, so anything in `src/`
is effectively permanent. New renderer needs get a new IPC call and an entry in
`updater.MAIN_CAPABILITIES`; a bundle declares what it `requires`, and an install without it
skips the update rather than breaking.

## The audio graph

```
AudioContext (ONE, created at boot)
  music layer:   deck A, deck B -> gainA/gainB -> layer gain ┐
  ambient layer: deck A, deck B -> gainA/gainB -> layer gain ┤
  sfx:           one <audio> per sound -> gain ──────────────┼-> master -> destination
  voice:         one <audio> per line  -> gain ──────────────┘
```

Voice lines duck the layer gains, so ducking never fights a crossfade on the decks.

Three things here are easy to break and expensive to debug:

**`createMediaElementSource(el)` may be called once per element, ever.** A second call
throws. Decks are built once and never rebuilt; changing track means assigning `el.src`.

**A misrouted graph is silent while `currentTime` advances normally.** The gain values in
`describe()` are the only thing that separates that from healthy playback, which is why they
are in the copied diagnostics.

**Crossfades are equal-power, and that is not cosmetic.** Two uncorrelated sources sum by
*power*. Exponential-in, linear-out measured an audible −11.5 dB hole at the midpoint of every
region change; sin/cos quarter-waves keep `sin² + cos² = 1`, so the level stays flat.

`crossOrigin = 'anonymous'` is required for the streaming fallback: without it a cross-origin
element is tainted and the graph outputs silence rather than an error.

## Volume

Two independent controls, deliberately:

- **Region volume** (`regions.yml`, 0–100) is the server's mix balance *between*
  areas.
- **The slider** is the player's own machine volume, on the master gain.

Both are squared before use, because perceived loudness tracks roughly the square
of amplitude and a linear slider crams the useful range into the bottom third.
The slider lives on master rather than folded into the deck target: folding it in
would re-ramp a deck whenever the slider moved, which mid-crossfade cancels the
in-flight curve and truncates the fade.

## Media cache

Every track is **downloaded once, then played from disk**, from `<userData>/media`, keyed by the
ETag the server sends (size + mtime). Downloads stream straight to a `.part` file, resume with a
Range request after a dropped connection, and rename into place when complete. An LRU sweep
enforces the size limit (`app.cache-limit-mb` on the server).

If the cache itself fails (disk full, permissions), the player falls back to streaming rather
than going silent. A 401/403/404 from the server is a real answer and is not retried.

Cached files are served over the **same `app://` origin** as the renderer, and the handler
**must honour Range requests** (with `stream: true` on the scheme). A late joiner has to seek into
the middle of a song; in 1.2 this route ignored Range, so that seek hung or snapped back to 0:00.
The cache key keeps the file extension, or the media element gets no usable content type.

This is only possible because the music is self-hosted: YouTube and Jamendo forbid caching, and
Spotify never exposes the bytes.

## Pairing

The plugin puts `pintland1:<ws url>:<token>:<checksum>` on the clipboard via
`ClickEvent.copyToClipboard`. The app watches for it.

The clipboard is read **in the main process only**; the renderer receives a
decoded result and can never read it itself. Watching is scoped hard: only while
the pairing screen is visible, stopped on success and when the window hides,
strict prefix match, contents never logged, clipboard never cleared — and the
screen says so in plain words. Clipboard managers log every reader and recent
macOS surfaces paste notifications, so an app that quietly polls is a trust
problem even when it is well behaved.

The paste box is **not** a hidden fallback. Under Wayland clipboard reads are
commonly restricted to the focused window, and Bedrock players via Geyser get no
clickable chat at all, so for some players it is the whole flow. `/pa code`
prints the code as selectable text for them.

## Cross-platform notes

`app.setLoginItemSettings` is Windows/macOS only and **no-ops silently on Linux**, so
`src/autostart.js` writes `~/.config/autostart/pintland-audio.desktop` there instead. It checks
that the entry launches *this* install, not merely that it exists: 1.2 used the same file name.

Some Linux desktops need `libappindicator` for a tray icon; without one, closing the window
minimises it instead of hiding it. Wayland restricts clipboard reads to the focused window, which
makes the paste box the primary pairing path there.

PulseAudio can hold the playhead still for about a second while the device opens, so the player
re-aligns with a tight tolerance for the first 10 seconds after any start.

## Building

```bash
npm install
node node_modules/electron/install.js   # if the Electron binary did not download
npm run dist:win                        # dist/INSTALL-Pintland-Audio-<version>.exe
```

Linux and macOS are built in a container, because electron-builder cannot make `.deb` files on
Windows and macOS bundles need symlinks. Copy this folder without `node_modules` and `dist`, then:

```bash
docker run --rm -v "<copy>:/project" -w /project electronuserland/builder:20 bash scripts/docker-build-linux-mac.sh
```

macOS bundles get an ad-hoc signature (Apple Silicon refuses unsigned apps). Do **not** enable the
hardened runtime without JIT entitlements: Electron crashes at launch.

Builds have no paid certificates, so Windows SmartScreen warns and macOS needs right-click → Open.

`appId` stays `gg.pintland.audio12` and the `.deb` declares `Replaces: pintland-audio-desktop-v12`,
so installers upgrade 1.2 in place. The product name has no version in it, because later versions
arrive as self-updates.

## Development

```bash
npm test             # unit tests: seeking, downloads, self-update checks, migration
npm run start:dev    # isolated Electron profile
```

For end-to-end work, run the real server code without Minecraft:

```bash
cd ../plugin
./gradlew devServer -PdevArgs="<dataDir> 18064 18101 18200"
```

Then point a profile at it with a `config.json` holding a token from `<dataDir>/dev-tokens.json`.

Use a `--user-data-dir`, not a plain `npm start`, while another copy is running: the single-instance
lock is keyed on that directory, so a second copy exits with no window and no error. Dev runs and
`--user-data-dir` profiles never touch run-on-startup entries.

`PINTLAND_DEV_PROBE=1` logs the audio graph every 250 ms:

```
music: ctx=running | gainA=0.000 gainB=1.000 layer=1.000 | B: playing 25.1/144.0s | shared 1/56 | tavern/Hush now Love.mp3
```

