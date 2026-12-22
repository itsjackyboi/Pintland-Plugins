# Testing Pintland Region Tool

## 1. Unit tests (no Minecraft, about a minute)

```bash
./gradlew test
```

- **`regiontool-common`** (the maths and the wire format, shared by the mod and the plugin):
  - Every message survives the trip, big region lists are compressed, unknown fields are ignored and
    garbage is rejected. A 512-corner polygon still fits in one client message.
  - WorldGuard's edge rules: corners and edge blocks count as inside; boxes are inclusive.
  - Overlap: sharing an edge line is an overlap, one block apart is clean, different heights never
    overlap, and diagonal neighbours on adjacent block lines share nothing and leave no gap.
  - Snapping: corners on, inside or near a neighbour land one block clear of it, never in it (checked
    on 300 random neighbours); box faces stop one block short.
  - The neighbour rule: same priority counts, the overlay toggle overrides it, and changing the
    priority clears a clash.
  - Block counts by Pick's theorem match a block-by-block count on 200 random polygons.
  - Ray hits, handle picking, face drags, moving, clamping to the world height, corner edits, undo.
- **`regiontool-server`** also checks the strange towns block by block against WorldGuard (the
  serpentine covers exactly its band, the combs and the ring with its core each tile their area with
  every block owned by exactly one town, block counts match), and checks the chunk-line prediction
  against WorldGuard's own chunk-list code on every sample town and 400 random shapes.
- **`regiontool-server`** checks our copy of WorldGuard's inside test against the **real WorldGuard
  classes**, block by block, on 2,000 random polygons (crossing outlines included) and 300 boxes. It
  also checks that a town drawn with snapped corners shares no block with its neighbour by
  WorldGuard's own test.

- **Play areas** (`ArenaRulesTest`, `ArenaBookTest`):
  - What an arena answers is the drawn shape block by block, with parts, slopes and cut-outs, asked from six threads
    at once.
  - Ids stay when renamed and are never used again. A game list, no list and an empty list are three different things.
  - Wrong names, shapes, ids and games are refused and leave the file as it was. A broken file is never written over.

## 2. End to end, automatic (about 8 minutes)

Uses jars already in your Downloads folder: Paper 1.21.11, WorldEdit 7.4.2 and
WorldGuard 7.0.16-beta-01.

```bash
./gradlew build
```
```bash
python tools/testserver/run_e2e.py
```

This sets up `run/testserver` (offline mode, port **25568**, RCON **25588**, password
`pintlandtest`, superflat), starts it, runs the autopilot client, then reads the region back from
WorldGuard. The server is for your PC only; never open those ports.

Other ways to run it:

```bash
python tools/testserver/run_e2e.py --parts arenas --keep
```
Only the play areas part, in the towns the last run made.

```bash
python tools/testserver/run_e2e.py --parts regions --plugin C:/old/PintlandRegionTool-0.2.1.jar
```
The new mod with an older plugin.

```bash
python tools/testserver/run_e2e.py --parts regions --client C:/old/region-tool-source
```
An older mod (from its source folder) with the new plugin.

The test world has two regions: `west_town` (polygon, priority 0, east edge at x = -10) and
`tavern` (box, priority 10, sitting where the test town goes).

The autopilot client (a 1280x720 window) joins as `RegionTester`, opens the editor and drives it
like a person: it puts the free cursor over blocks and handles away from the middle of the screen,
presses through the editor's own mouse handling, and uses the panel buttons and fields (tool
buttons, Send, Undo, Redo, the Region id and priority, Define, Redefine, the neighbour tags in the
Regions nearby list):

1. **Box:** drags a box from block to block, drags its east face out and its top face up, sends it,
   and asks the server (`/regiontool selection`) whether WorldEdit holds exactly that box. Undo, redo.
2. **Polygon:** clicks four corners, two of them on and inside `west_town`'s edge. They must snap
   to x = -9, one block clear. Closes it by clicking the first corner, drags a corner, checks there
   is no overlap (the tavern has another priority), sends it, and checks WorldEdit again.
3. **Define:** defines `rt_town` through the prompt's code path. WorldGuard must accept it.
4. **Overlap:** drags a corner deep into `west_town`. The overlap must show while editing, and the
   server must refuse a redefine at the same priority, naming `west_town`. Then a redefine with
   priority 5 must be accepted (nesting).
5. **WorldEdit to the tool:** runs `//sel cuboid`, `//pos1`, `//pos2` and checks the box appears.
6. **Overlay:** points at `west_town`'s corner (the explainer panel shows), flips its neighbour
   setting to "always" and back to "auto", then clicks it to load it for editing.
7. **Highlight all:** every region nearby in its own, clearly different colour.
8. **Strange towns** (`SampleCities`): a harbour round a bay, clicked corner by corner; then a
   winding serpentine, two interlocking combs, a ring town round a core town (keyhole outline), a
   200-corner coastline and a star, all at priority 0, all accepted. A box cutting into the serpentine
   is refused. The editor flags the serpentine's 40 blocks on a chunk line and Fix clears them. The
   coast and ring read back from WorldGuard exactly. `/regiontool verify world load` then checks every
   block column of every region through WorldGuard's own lookup with all their chunks loaded: every
   difference must be a chunk-line block the tool predicted, and no block may be shared between
   neighbours.

Finally the runner checks with `/regiontool region rt_town` that WorldGuard holds the polygon with
priority 5.

Screenshots land in `regiontool/run-test/screenshots/`, the check list in
`regiontool/run-test/autopilot-result.txt`.

9. **Box to polygon:** types a box's top, clicks its border line, and checks it became a polygon with a corner
   there.
10. **Underhill under Hilltown:** defines Hilltown straight up and down, then builds Underhill from two parts
    with the mouse and panels: a second outline drawn under Hilltown, every corner's floor and ceiling set by
    typing, dragging a handle and scrolling. The define must be refused until it is settled who keeps the shared
    blocks. Then WorldGuard itself is asked who owns blocks above, inside and below the underground.
11. **Changing Hilltown later:** pushes its wall with the wheel and redefines it. It must still make room.

After the client quits, the runner reloads WorldGuard's regions and restarts the whole server, and checks the
shapes came back both times. The test world is as tall as Minecraft allows (top at y 2031), since the live
server is very tall too. The setup script makes that from the server's own files, so start
`run/testserver/run.bat` once on a brand-new setup before running it.

### Play areas

The second part runs a fresh client in the towns the first part made. `ArenaProbe`, a throwaway plugin
(`regiontool-probe`, for the test server only), uses the play areas the way a minigame plugin would and registers two
pretend games. The autopilot:

1. Makes a WorldEdit selection and leaves a region half drawn, switches to Play areas and back, and finds it still
   half drawn.
2. Copies Underhill (two parts, sloping underground) and Hilltown (with Underhill cut out of it) as whole towns.
3. Draws two smaller ones in Hilltown that overlap, one of them for one game only.
4. Renames, copies, switches off, deletes (it asks first), restores, draws again and undoes.
5. Checks the warnings, then sends the server ten wrong messages. All must be refused.
6. Loses the permission: the switch goes away, and saving, copying and deleting are refused by the server.
7. Checks that the half-drawn region and the WorldEdit selection are what they were.

Then the runner checks that WorldGuard's `regions.yml`, `towns.json` and `borders.yml` are the same byte for byte
as before, also after a restart; that `ArenaProbe` sees the same arenas before and after the restart and got every
change event on the main thread; that both copied towns match WorldGuard on every block, asked from four threads;
that shrinking and deleting the original regions changes no play area; that an arena handed out earlier doesn't
change when the file does; and that a broken file is left alone.

### Verified on 2026-12-22 (0.3.0)

- **Unit tests:** 82, all passing.
- **End to end:** `END TO END: PASSED`: 65 in-game checks for regions, 62 for play areas, and all the runner's own.
  Both copied towns matched WorldGuard on every one of 6.3 million blocks looked at.
- **Old and new together:** the 0.2.1 mod with the 0.3.0 plugin, and the 0.3.0 mod with the 0.2.1 plugin, both pass the
  whole regions part. With the older plugin the Play areas switch isn't shown.

### Verified on 2026-12-16 (0.2.0)

- **Unit tests:** 70, all passing. With Underhill under Hilltown, every block in Hilltown's footprint belongs to
  exactly one of the two.
- **End to end:** `END TO END: PASSED`, all 64 autopilot checks, in a world reaching y 2031. Underhill and Hilltown
  were right after defining, after `/rg load`, after a server restart, and after `towns.json` was lost and restored.

### Verified on 2026-11-19

- **Unit tests:** 40 in `regiontool-common`, 6 in `regiontool-server`, all passing. Our inside test
  matched real WorldGuard 7.0.16 on every block checked.
- **End to end:** `END TO END: PASSED`, all 21 autopilot checks. WorldEdit held exactly the box and
  polygon drawn. Corners clicked on and two blocks inside `west_town`'s edge both landed at x = -9.
  The redefine into `west_town` was refused at priority 0 ("312 columns") and accepted at priority 5.
  `/regiontool region rt_town` then read back
  `polygon y-64..319 [-25,-20, -9,20, 45,25, 40,-20] priority 5`.
- **Seen in the screenshots:** see-through faces and outline, the hovered face in yellow, corner
  pillars and "+" handles, region labels over the right spots, and the priority explainer.

To drive it by hand instead: start the server with `run/testserver/run.bat`, then
`./gradlew :regiontool:runClient` and join `localhost:25568`.

## Checks worth doing by hand

- **No plugin:** join any other server with the mod. Press `=`: a short note says the server doesn't
  have the plugin. Nothing is ever sent (the mod only says hello when the server announces the
  `pintland:regiontool` channel).
- **No mod:** join the test server with a plain client. The plugin says nothing.
- **No permission:** `/deop RegionTester`, rejoin, press `=`: "You don't have permission".
- **Big town:** trace a town of several hundred blocks across. Dragging stays smooth; the overlap
  check runs in the background.
