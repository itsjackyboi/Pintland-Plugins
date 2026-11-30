# Testing Pintland Titles

How it fits together: the **plugin draws** every card into PNG layers (a Java port of the title card
editor's renderer), and the **mod only animates** them. So the editor, the plugin and the mockup
tools all produce the same picture, and a new place, font or look never needs a mod update.

## 1. Unit tests (no Minecraft, about 15 seconds)

```bash
./gradlew test
```

- **`pintland-titles-common`** covers the wire format: a hello and a big card survive the trip, unknown fields are ignored, garbage is rejected, and a chunked image reassembles with its checksum.
- **`pintland-titles-server`** draws every place in `places.json`, both cards. It checks the layers are on the canvas, the look library loads with no problems, and the same card always gives the same images (otherwise clients would download them again every time).

To compare the plugin's drawing with the editor by eye:

```bash
python tools/mockup/sheet_from_cards.py
```

This puts each card the test drew onto its screenshot in `mockups/plugin-render/`.

## 2. End to end, automatic (about 3 minutes)

This uses jars already in your Downloads folder: Paper 1.21.11, WorldGuard 7.0.15 and WorldEdit 7.4.2. It also adds PintlandSeasons from the Seasons project, for the live date line.

```bash
./gradlew build
```
```bash
python tools/testserver/setup_testserver.py
```

Start the server (or double-click `run/testserver/run.bat`):

```bash
cd run/testserver && java -Xmx2G -jar paper.jar --nogui
```

Then, in another terminal:

```bash
./gradlew :pintland-titles:runTestClient
```

The test client:
1. Joins `localhost:25567` as `TitleTester` (made op by the setup script) and says hello.
2. Gets the welcome and starts downloading every card image in the background.
3. Gets the day card on join, with today's date from PintlandSeasons. The plain Seasons title is not sent to a player with the mod.
4. Resets its visits, steps out of Aleforge, previews the day card, and walks back into Aleforge while it plays. The Aleforge card must wait until the day card ends.
5. Teleports into `rotto` for Roto Kaiishi.
6. Previews Providence, Owe Block, Shanty Town, Fenwick, The Cloister and the Aleforge return scroll.
7. Takes screenshots of each card mid-fade and complete, then quits.

Screenshots land in `pintland-titles/run-test/screenshots/`.

The test server is **offline mode** on port 25567, with RCON on 25587 (password `pintlandtest`). It is for your PC only; never open those ports.

```bash
cd tools/testserver && python rcon.py "titles check" "titles status"
```

### Verified on 2026-11-13

- **Handshake:** `TitleTester has the Pintland Titles mod 0.2.0 (protocol 1)`. Every image downloaded once and was cached by hash.
- **Day card on join:** the Veilfrost season banner unrolled, with "Brewsday, in the 10th Keg of Veilfrost, Year 466, Cycle 94" live from PintlandSeasons 1.1.1. No plain Seasons title appeared.
- **No overlap:** walking into Aleforge during the day card held its card until the day card finished.
- **Real arrivals:** walking into Aleforge and teleporting into Roto Kaiishi both showed first-visit cards.
- **Effects:** ink wipe, brush wipe, stamp, spray dissolve, ember glow, rise and unfurl all played. The return scroll unrolled.
- **Clean quit:** no errors on disconnect.

### Checks worth doing by hand

- **Vanilla client:** join with a plain 1.21.11 client and walk into every region. Expect no card, no sound, no resource pack prompt, and no `pintland:titles` traffic in the server log. Expect the plain PintlandSeasons day title on join, as before.
- **Reload while connected:** edit a tagline in `run/testserver/plugins/PintlandTitles/places.json`, run `/titles reload`, then `/titles preview <place>`. The new words show with no relog.
- **Broken file:** delete a closing brace in `places.json` and run `/titles reload`. Expect a red error and the old cards still working.
- **Return visit:** `/titles reset`, walk out of Aleforge and back in for the full card, then out and in again after `cooldown-seconds` for the scroll.
