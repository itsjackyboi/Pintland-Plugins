# Testing the Captain's Log

Three levels, cheapest first.

## 1. Unit tests (no Minecraft, about 30 seconds)

```bash
./gradlew test
```

- **`pintland-log-common`** covers the wire format and the offline queue. Ops survive a restart, only an ack removes one, rejected ops stay queued, and a half-written line from a crash loses nothing. It also checks that chunked transfers verify their checksum.
- **`pintland-log-server`** covers the database. Saving, edit history, replayed ops applied once, stale edits kept and flagged, the Trash and restore, and ownership checks. It also checks that purge is permanent and audited, and that no other code path can delete (a source scan), plus the templates, first-visit tracking and the PintlandSeasons date bridge. Phases 3 and 4 add the Liquor King claim rules (one account per King, locked choice, admin reset) and seeding, notable-item rules, search, crews, invites and cosmetics (Kings share freely, new sailors wait for approval), and a render test for the chart and export.

Then run the project checks (no em dashes, every asset credited):

```bash
python tools/checks/check_project.py
```

## 2. End to end, automatic (about 3 minutes)

This builds a local test server from jars already in your Downloads folder: Paper 1.21.11, WorldGuard 7.0.15, WorldEdit 7.4.2, EssentialsX (optional), plus PintlandSeasons and this plugin. Then it runs a dev client on "autopilot".

```bash
./gradlew build -x test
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
./gradlew :pintland-log:runTestClient
```

The test client (it must be op the first time: `python tools/testserver/rcon.py "op LogTester"`):
1. Joins `localhost:25566` as `LogTester`, says hello, gets the layout and downloads the asset bundle.
2. Claims a Liquor King if it has not yet (`example_captain`, change with `-Dpintland.log.autopilot.claim=...`).
3. Asks for recent quotes (the dev client cannot chat, see section 3).
4. Switches to survival, takes a poppy and runs `/log press`.
5. Records a lore event (`/log event start voyage-test ...`), teleports three times about 7 seconds apart, then `/log event stop` draws the chart.
6. Offers itself the voyage's waypoints (`/log waypoints voyage-test`), presses Xaero's **[Add]** on the first and clicks Confirm on Xaero's New Waypoint screen, if Xaero's Minimap is in `pintland-log/run-test/mods/`. Later it presses the chart page's waypoints button too.
7. Sends itself EssentialsX mail, which arrives as a sealed letter.
8. Writes a journal page, saves a sketch, switches handwriting, founds a crew, designs a stamp and puts a sticker on a page.
9. Moves its page to the Trash and restores it, then exports the whole log.
10. Opens the book and takes screenshots: journal start, journal end (chart and letter), sketches, field guide, quotes, ship's log, and a search for "barrel". Then it quits.

Screenshots land in `pintland-log/run-test/screenshots/`.

While it runs, teleport the player into the second region to see a first-visit entry arrive live:

```bash
cd tools/testserver && PINTLAND_RCON_PORT=25586 python rcon.py "tp LogTester 1000 -60 1000"
```

Then check that creative travel is ignored. Fly into Shanty Town in creative and expect no entry. Switch to survival on the spot and expect the entry:

```bash
cd tools/testserver && PINTLAND_RCON_PORT=25586 python rcon.py "gamemode creative LogTester" "tp LogTester -1000 -60 -1000"
```
```bash
cd tools/testserver && PINTLAND_RCON_PORT=25586 python rcon.py "gamemode survival LogTester"
```

The test server is **offline mode** on port 25566 with RCON on 25586 (password `pintlandtest`). It is for your PC only; never open those ports.

### Verified on 2026-11-12

- **Join and handshake:** the server logged `LogTester has the Captain's Log mod 0.2.0 (protocol 1)` and the client received `welcome`.
- **Asset bundle:** 765 KB in 2 chunks, checksum verified, cached and loaded as a resource pack (parchment, leather tabs, Caveat font).
- **First visit on join:** "First sight of Aleforge. Smells of tar and opportunity, in that order." with the live date from PintlandSeasons.
- **First visit live:** after the teleport, "Rum Ridge, at last..." was pushed to the client as `entry_added`.
- **Journal note:** queued to disk, sent, acked, and the queue was empty at the end.
- **`/log reload`:** a new `journal-page` icon in `layout.yml` showed up with no mod change.
- **Survival only:** teleporting into Shanty Town in creative wrote nothing. `/gamemode survival` on the spot then wrote "Arrived at Shanty Town. Nobody tried to rob me, which I take as a warm welcome."

Screenshots: [`mockups/phase2/`](mockups/phase2/).

### Verified on 2026-11-16 (Phases 3 and 4)

- **Letters:** `/mail send` arrived in the journal as a sealed envelope "from LogTester" with a red wax seal. (This needed `Essentials` in the plugin's `softdepend`; before that, the plugin enabled first and missed it.)
- **Lore event chart:** "Surveying 177x137 for the The Test Voyage chart..." then a 1600s chart with a compass rose, title cartouche, dashed red route and date caption, drawn into the journal. Recording again under the same id adds to the route.
- **Field guide:** `/log press` wrote "Poppy, *Poppyus insolens*, Pressed at Aleforge." with the item drawn on a taped plate.
- **Sketch:** uploaded in chunks and rendered on the Sketches tab with its title.
- **Handwriting setting, crew, stamp design:** each saved and came back from the server (`crews=1`, `cosmetics=1` after the first run).
- **Sticker:** a star placed on the first journal page shows up on the page.
- **Trash and restore:** the page was hidden then restored; both acked, the page ended visible with one revision, the queue ended empty.
- **Search:** "barrel" found the autopilot page and the Concept V summary.
- **Export:** `LogTester-captains-log-<date>.zip` saved on the server and downloaded into `.minecraft/pintland-log/exports/`.
- **Bundle updates without a reinstall:** after a plugin update the server log said "Added 3 new default file(s) to the asset bundle" and the new Field Guide and Ship's Log tab icons appeared without touching the client.
- **Unit tests:** 49 tests, 48 pass. The one failure is `staleEditIsStoredAndFlaggedNeverDropped`, waiting for the conflict policy in `RevisionPolicy` (`TODO(human)`).

- **Xaero's waypoints:** with Xaero's Minimap 26.6.2 in the dev client, the server's lines showed as "Server shared a waypoint called "The Test Voyage, The Old Pier" from overworld! [Add]". [Add] opened Xaero's New Waypoint screen filled in (gold, 187 / ~ / 123, marker 1), and Confirm wrote `waypoint:The Test Voyage, The Old Pier:1:187:~:123:6:...` to Xaero's `xaero/minimap/Multiplayer_localhost/dim%0/` file. The chart page button offered the same stops.

To include Xaero in the automatic run, copy your own Xaero's Minimap jar for 1.21.11 into `pintland-log/run-test/mods/` (Fabric remaps it for the dev client). It is not part of this project and is never shipped.

Screenshots: [`mockups/phase4/`](mockups/phase4/).

### Customization steps (0.3.0, autopilot ticks 1400 to 2900)
After the earlier steps, the autopilot goes on to:
- apply the Naturalist's Kit preset with copper corners fitted 45 days ago (so oxidized) and the glint, then the Traveler's Scrapbook preset
- make a "Treasure" tab with a gold ingot icon, route notable items into it with the player's own wording, and switch deaths off
- pick up a Nether Star (it should land in Treasure, in the player's words), then die (no death entry should appear)
- grow a birch, summon a still fox, raise the camera, shoot, and pin an instant photo (field notes for the fox and the birch appear beside it)
- sketch from life through the viewfinder, then switch the look from pencil to watercolour
- press two poppies (`press-minutes: 0` on the test server, set in run/testserver/plugins/PintlandLog/config.yml)
- delete the Quotes tab into Treasure
- open `tools/testserver/fixtures/upload-test.png` as an upload and cycle the photo looks
- arrange the photos spread by hand (moved, turned, resized, a margin note) and save it
- screenshot Journal Style, What my book records, Tabs, the stamp builder (postage) and the flower press

### 0.4.0 steps (autopilot ticks 2900 to 5700)
The earlier steps now pick a tab when saving pictures ("Select tab for entry"), sketch with the pen-and-ink and watercolour filters, and save the page editor with Done. Then the autopilot goes on to:
- open the review inbox, toss one entry, keep one, then keep the rest where suggested
- screenshot the Log opener, the Log with times and achievements, the Field Guide contents with its counters, and the Gallery
- hold a nautilus shell named Tidecaller with lore, photograph it into Artifacts, and keep the artifact page from the inbox
- open the page editor on the journal: drop one box on another (it moves aside), bold and colour part of a text, add a chapter, save, and check the chapter in the contents
- type a quick note into the Scratch Pad
- lay a ribbon, close the book, reopen it where it was left, then jump back by the ribbon
- search "barrel" filtered to pages and click the result (the book turns to it and lights it up)
- get a kraken sticker with `/log sticker give`, right-click to collect it, and place it from the editor
- draw a treasure map, tear it out, hold it far away and at the X (action bar hints), and right-click at the X
- seal a page as a time capsule for 20 seconds, and check it again after the server's next minute tick (opened)
- put a page on a lectern (`data get block` shows the written book) and right-click it (read-only pages for mod users)
- throw a message in a bottle into water, log both positions (`data get ... Pos` in the client log: 50 to 100 blocks apart), walk to it, and find the letter in the inbox
- screenshot What my book records (Review / Auto / Off) and Journal style, Writing (sound volume)

### Check by hand (0.4.0)
- A Citizens NPC: photograph one, then let them talk in chat; their lines appear as quotes in the box beside the photo.
- A bottle left alone drifts after `bottle-minutes`; another player finding it sees the sender's seal.
- Advancement toasts and the "Captain's Log" tab in the Advancements screen.
- Rebinding the keys under Controls, "Captain's Log", and the viewfinder hint showing the new keys.

### Check by hand (0.3.0)
- A Citizens NPC in a photo gets a named blank box and a People card (Citizens isn't on the test server).
- A new sailor sharing an uploaded picture goes to `/log review` (the test player is a King).
- Copper waxing with a real honeycomb; dropping a file on the book window; the system file chooser.
- `/log trigger <id> <player>` after adding a custom event in the Defaults Editor and applying it.

## 3. By hand, for a real screenshot

```bash
./gradlew :pintland-log:runClient
```

This opens a normal dev client as `LogTester`. Use Multiplayer, Direct Connect, `localhost:25566`, then press **J** (rebindable under Controls, "Captain's Log"). `/lognote some text` writes a journal page through the queue without opening the editor (a dev shortcut).

**Offline queue.** This is covered by `OfflineQueueTest` and `LogRepositoryTest.replayedOpIsAppliedOnlyOnce`. To watch it by hand:
1. Freeze the server so it stops answering. In the server console window, click into the text so Windows pauses its output, or suspend the Java process in Task Manager.
2. Run `/lognote` on the client.
3. Close the client.

The note stays in `pintland-log/run/pintland-log/<server>/<player>/queue.jsonl`. When you unfreeze the server and join again, it syncs, and the file empties after the ack.

### Check by hand (the autopilot can't)

The dev client has no Mojang profile keys, so the game refuses to send chat ("Chat disabled in client options"). With a real account on a real server:

1. **Quotes:** have a second player say something, press **K**, pick the line. It appears in the Quotes tab word for word, credited to the speaker. `/log quote` does the same for players without the mod.
2. **Ducket entries:** `/eco give <player> 1500` should write a Ledger entry (threshold 1000 in `config.yml`).
3. **NPC met:** with Citizens, right-click an NPC once. One People entry, never repeated.
4. **New sailor stamp approval:** as a "new sailor", design a stamp and press "Share with everyone". It stays private and shows in `/log cosmetics pending` until `/log cosmetics approve <id>`. A Liquor King's design shares at once.
5. **Discord:** set `discord.enabled: true` and a webhook URL, `/log reload`, then "Post to Discord" on a page (two clicks).
6. **Sketch from life:** in the sketch screen, the camera button traces a screenshot into a pencil layer.
