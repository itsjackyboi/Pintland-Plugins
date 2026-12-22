# Pintland Region Tool

Draw WorldGuard regions in the world instead of typing `//pos1` and `//pos2`. Click blocks to trace a
town's outline as a polygon (or drag a box), drag corners and faces to adjust, and define the region
from a small prompt. Corners and box faces snap one block clear of neighbouring regions, so towns that
border each other never share a block.

It also draws **play areas**: the places our minigames are played in. They have their own switch, their own
file, and nothing to do with the real regions. See "Play areas for minigames" below.

Two parts:

- **The mod** (`pintland-regiontool-0.3.0.jar`), a Fabric client mod. Only staff who make regions
  need it. It never changes blocks; it only selects. On a server without the plugin it does nothing.
- **The plugin** (`PintlandRegionTool-0.3.0.jar`), for Paper 1.21.11. It turns the mod's shape into
  your WorldEdit selection, so `/rg define` and `/rg redefine` work exactly as before. Players without
  the mod never notice it.

## Install

**Server:** put `PintlandRegionTool-0.3.0.jar` in the server's `plugins` folder and restart. It needs
WorldEdit and WorldGuard (tested with WorldEdit 7.4.2 and WorldGuard 7.0.16-beta-01).

**Each staff member:** put `pintland-regiontool-0.3.0.jar` in the `mods` folder of a Fabric
1.21.11 client, next to Fabric API. (Fabric Loader 0.20.1 or newer.)

An older mod works with a newer plugin and the other way round. Play areas need 0.3.0 on both sides; until then
the switch simply isn't there.

The jars are built into `regiontool-server/build/libs/` and `regiontool/build/libs/` by `./gradlew build`.

## Permissions

| Permission | Default | What it allows |
| --- | --- | --- |
| `pintland.regiontool.use` | op | Use the tool: set your WorldEdit selection from it, see regions, define from it |
| `pintland.regiontool.border` | op | Change a region's neighbour setting on the overlay |
| `pintland.regiontool.arenas` | op | Draw and change play areas (needs `pintland.regiontool.use` too). Without it the switch is not shown |
| `pintland.regiontool.admin` | op | The `/regiontool` command |

Defining still needs WorldGuard's own permissions (`worldguard.region.define`, `worldguard.region.redefine.*`,
`worldguard.region.setpriority.*`), because the plugin runs `/rg define` as you.

## The editor

Press `=` to open the editor. The mouse is free, so you point at the world with the cursor, not the
crosshair:

- **Menu bar** (top): Selection, Region, View and Help menus.
- **Left panel:** the **Tools** (Polygon, Box, Height, Move, Pick a region) and quick buttons (undo, redo,
  send to WorldEdit, load from WorldEdit, define, show regions, remove corner, clear, crosshair mode,
  close, highlight all regions). Hover any button for what it does. **Tool Options** below explain the current tool.
- **Right panel:** **Selection** (size, blocks, overlap and WorldEdit status, Send/Load/Clear),
  **Heights** (type a top and bottom), **Parts** (towns made of several shapes),
  **Region** (type an id and priority, then Define or Redefine), **Regions nearby** (hover one for
  the priority explainer, click it to load it, click its auto/always/never tag to change its
  neighbour setting) and **History**.
- **Status bar** (bottom): mouse hints, tool messages and the block under the cursor.

Panels scroll with the mouse wheel, sections fold by clicking their blue headers, `H` hides both
panels, and View, Bigger/Smaller interface changes the editor's size without touching your GUI
scale. While the editor is open the hotbar and crosshair are hidden and recent chat shows in the
corner of the world view. `Esc` or `=` closes the editor. View, Crosshair mode keeps the tool on but
hides the editor, so you aim with the crosshair; `=` brings the editor back.

## Controls

Every key can be changed in Options, Controls, Key Binds, under "Pintland Region Tool".

| Key | What it does |
| --- | --- |
| `=` | Open the editor (and in the editor: close it) |
| Left click | Use the tool. Polygon: place a corner (click the first corner to close). Box: click a block and drag to another. On a handle: drag it |
| Right click | Close the polygon you are drawing |
| Hold right button | Drag to look around (in the editor) |
| W A S D, Space, Shift | Fly about, as usual, with the editor open |
| F1 | Show all the controls (in the editor) |
| Left Alt + drag | Move the whole shape (grab the top or bottom to move it up and down). The Move tool does the same without Alt |
| Scroll | Over a face, or a polygon's top or bottom: push it out or pull it in one block |
| Arrow keys | Nudge one block: the face or corner you point at, or the whole shape |
| Page Up / Page Down | Nudge one block up or down |
| Ctrl + Z / Ctrl + Y | Undo / redo |
| Tab | Switch between polygon and box (turns the current shape into the other kind) |
| Delete | Remove the corner you point at (or the last one while drawing) |
| Enter | Send the shape to WorldEdit (it becomes your selection) |
| B | Open the Define prompt |
| O | Show existing regions near you |
| N | While pointing at a region: change its neighbour setting (auto, always, never) |
| G | Highlight every region nearby at once, each in its own colour |
| \ | Switch between Regions and Play areas |

In Play areas, Enter and B save the play area, O shows the real regions as a guide, and G highlights the play areas.

Tab is also Minecraft's player list key. Both still work; rebind one if that bothers you.

### Handles

You don't have to hit a corner or a line exactly: the one that looks closest to the pointer is picked,
and knobs grow with distance.

- **Corners:** white knobs on a thin line up the whole corner. Drag one to move it. On a box, dragging
  a corner moves the two sides that meet there.
- **Border lines:** click anywhere on a border line to add a corner there (it is picked up straight away,
  so you can keep dragging). On a box this turns it into a polygon. The small green diamond halfway
  along each edge does the same.
- **Faces and walls:** a box's faces and a polygon's walls light up when you point at them. Drag one, or
  scroll over it, to push it out or pull it in. Hold Ctrl while scrolling for 10 blocks at a time.

The pointer reaches 384 blocks, so you can click far-off blocks. A faint copy of the shape shows
through blocks (View, X-ray lines), so a big selection never gets lost behind a hill.

## Heights

A new polygon runs from the bottom of the world to the top unless you say otherwise. Three ways to
change that, all of which work in very tall worlds:

- **Type it.** In the **Heights** panel, type a top and a bottom and press Enter. **To me** uses your own
  height: the block under your feet for the bottom, two blocks over your head for the top. With nothing
  drawn yet, the numbers are for the next polygon.
- **Drag it.** Pick the **Height** tool. Every corner gets a blue handle (top) and an orange one (bottom).
  When the real top or bottom is far out of sight, its handle waits at the edge of your view: drag it to
  where you want the floor or ceiling to be.
- **Scroll on it.** Point at a handle and scroll, one block at a time, or 10 with Ctrl.

**Sloping floors and ceilings.** Choose **One corner** in the Heights panel (or click a corner with the
Height tool) and set that corner on its own. The floor and ceiling run evenly from corner to corner, and
are drawn so you can see the slope. **Make level** flattens it again.

## Towns with strange shapes

One town can be **several parts** in one region. For Underhill: draw its streets, press **Add a part**,
then draw the underground with its own outline and its own heights. Parts may overlap each other. Click a
part in the list, or one of its corners in the world, to edit it.

**When two towns want the same blocks.** If Underhill's underground runs under Hilltown, the Region panel
says so and asks **who keeps the shared blocks**. Pick Underhill and Hilltown is carved exactly around it,
slopes and all: Hilltown keeps everything above and below, and no block belongs to both. Pick Hilltown and
it is Underhill that is carved. Nothing happens to the other town until you press Define or Redefine,
and you need permission to redefine the town that gives blocks up. Change either town later and the other
follows. **Swap** in the Region panel changes your mind.

Switch off **Snap to neighbours** in Tool Options while you draw under or over a neighbour, or corners near
its edge will be pulled clear of it.

**How it is stored.** A WorldGuard region on its own can only be an outline with one flat bottom and one flat
top. So for these towns WorldGuard keeps a plain outline, and this plugin gives the region its true shape in
`plugins/PintlandRegionTool/towns.json`. It is still one ordinary region with one id, one set of flags and one
set of members, so every plugin that asks WorldGuard where a player is gets the right answer. What to know:

- **Keep the plugin installed.** Without it, WorldGuard falls back to the plain outline, which claims too much.
  Copy `towns.json` along with WorldGuard's files when you move a world or make a backup.
- The true shapes are put back by themselves after a restart or `/rg load`, usually within a second.
- `/rg redefine` by hand replaces the town's shape with a plain one. Use the tool instead.
- `/rg select` selects the plain outline, not the true shape.

Plain boxes and level, one-part polygons need none of this: WorldGuard holds them by itself, as before.

## Finding regions: highlight all

The **Highlight all regions** button (bottom right of the Tools grid, or `G`, or the View menu) shows
every region within 512 blocks at once, each in its own colour: see-through walls that glow around
your height, a bold outline, and its name in the same colour. The **Regions nearby** list on the right
becomes the colour key, with a swatch beside each name; neighbours show an orange priority. Click a
region in the world or in the list to load it.

Colours are spread round the colour wheel so regions next to each other in the list never look alike,
and they stay the same while you walk about; they only shift when a region comes into or goes out of
range.

## Play areas for minigames

Press **Play areas** at the top of the editor (or `\`). Everything turns violet, there is a violet frame round
the world, and in crosshair mode it says PLAY AREAS at the top of the screen, so you always know where you are.
All the drawing tools work as they do for regions.

**Nothing you do here touches the real regions.** No region is made, changed or saved, no `/rg` command is run,
and your WorldEdit selection stays as it is. Regions and Play areas each keep their own drawing, so you can
switch back and forth in the middle of an outline.

**A whole town:** tick **Show real regions** and click a region's name (or pick it under **Copy a real region**),
then press **Use as play area**. It copies the exact shape: all parts, sloping floors and ceilings, and the room
cut out for other towns. It is saved straight away, switched on, for every game. It is a copy, not a link: if you
redraw the region tomorrow, the play area stays as it was. To bring it up to date, load the play area, click the
region and press **Give its shape to** it.

**A smaller place in a town:** press **New**, draw it, give it a name and press **Save**. The town it lies in is
filled in for you. Play areas may overlap each other and the full town in any way.

In the panel:

- **Name** is what players see in the vote. You can change it at any time.
- **Town** only groups the list. **This is the whole town** marks the one that covers all of it.
- **Switched on:** games only use play areas that are on. The on/off tag in the list does the same.
- **Games that may use it:** all games, also ones you add later, or tick them one by one. A ticked game that isn't
  installed right now stays ticked.
- **Size and warnings:** it says so when the outline crosses itself, when it is very small, or when there is
  nowhere to stand in it. You can save it all the same.
- **Draw again** replaces the outline and keeps the rest. **Copy** makes a second one. **Delete** asks first, and
  puts it under **Recently deleted**, where **Restore** brings it back. The last 50 are kept.

Play areas are kept in `plugins/PintlandRegionTool/arenas.json`, with the version before the last change in
`arenas.json.bak`. If the file can't be read, the plugin says so in the log and leaves it alone.

Other plugins read them through a small interface: see [docs/ARENAS-API.md](docs/ARENAS-API.md).

## WorldGuard compatibility

The tool makes **ordinary WorldGuard regions**. The plugin sets your WorldEdit selection and runs
`/rg define`, `/rg redefine` and `/rg setpriority` as you, so WorldGuard stores them in its normal
files with its normal permissions. Remove the tool and every region stays exactly as it is. Tested
with WorldGuard 7.0.16-beta-01 and WorldEdit 7.4.2.

What WorldGuard regions can be, and how the tool handles it:

- **Shapes:** a box, or a polygon outline of any number of corners with a flat bottom and top (for
  anything else see "Towns with strange shapes" above). A
  200-corner coastline works; WorldEdit's `max-polygonal-points` limit only applies to clicking
  corners with `//pos2`, not to the tool.
- **No holes:** a polygon is one outline, so a town that surrounds another uses a **keyhole**: the
  outline runs in along a slit, round the hole and back out the same slit. WorldGuard counts the hole
  as outside, so the inner town fits in it exactly (tested block by block: every block belongs to
  exactly one of the two). The slit's blocks belong to the outer town.
- **Edges that cross** (a figure-of-eight outline) confuse WorldGuard; the Selection panel warns. A
  keyhole slit only touches itself, which is fine, and is not warned about.
- **Chunk lines (a WorldGuard 7 quirk):** WorldGuard keeps a list of regions for each loaded chunk,
  and leaves a polygon off a chunk's list if the polygon only *touches* that chunk along a line. That
  happens when a polygon's edge lies exactly on x or z = a multiple of 16 with the town on the lower
  side: the blocks along that edge are then not protected while their chunk is loaded. The tool
  predicts these blocks exactly (checked against WorldGuard's own code), shows them in **orange**,
  warns in the Selection panel and after defining, and **Fix** pulls the edge back one block. Boxes
  are not affected.

To check a world's regions against WorldGuard's own block lookup, run `/regiontool verify [world]`
(add `load` to load each region's chunks first, so the per-chunk lists are tested too; that loads a
lot of chunks on a big world).

## Towns next to towns: neighbours and priority

WorldGuard counts a region's edge blocks as inside it. If two towns' borders sat on the same line,
both would own those blocks. So the tool keeps neighbours exactly one block apart:

- A corner you place or drag near a neighbour **snaps to the nearest block that touches the neighbour
  without belonging to it**. A box face dragged near one stops one block short.
- Any blocks your shape would still share with a neighbour are painted **red**, and the HUD names the
  region and how many columns.
- The plugin checks again before defining and **refuses** a define that would share blocks, naming
  the regions. Nothing is saved with an overlap.

**Which regions are neighbours?** Regions with the **same priority** as the one you are making.
A region with a different priority is meant to sit inside or around yours, like a tavern inside a
town, so it doesn't count. The only way past a refusal is to pick a different priority in the Define
prompt, which nests the region instead.

On the overlay (`O`), neighbours are orange and other regions are blue-grey. Point at a region's
corner pillar or its label to see a panel explaining its priority and whether it counts. Press `N`
to change its setting: **auto** (by priority), **always** a neighbour, or **never**. The server
remembers this in `plugins/PintlandRegionTool/borders.yml`.

## Defining a region

1. Draw the shape. Check the Selection panel says "No overlap with neighbours".
2. In the Region panel (or press `B`), type the region id and, if you want, a priority.
3. **Define** makes a new region; **Redefine** changes the shape of an existing one. The panel shows
   live whether the shape would overlap any neighbour at that priority.

The plugin sets your WorldEdit selection, runs `/rg define <id>` or `/rg redefine <id>` as you, then
`/rg setpriority` if needed. WorldGuard's own messages appear in chat as usual.

To change an existing region: click it in **Regions nearby** (or use the Pick tool and click its
corner or name in the world), edit it, then **Redefine**.

The editor's icons are our own, drawn by `tools/icons/make_icons.py`. The docked layout is inspired
by Axiom, but no Axiom art or code is used (Axiom is All Rights Reserved).

## WorldEdit selections

The tool and WorldEdit stay in step both ways. Press Enter and the shape becomes your WorldEdit
selection. Make a selection with `//pos1`, `//pos2`, `//wand` or `//poly` and it shows up in the tool.
(Spheres and other shapes WorldGuard can't use are not shown.)

## Server commands

- `/regiontool status`: who is online with the mod.
- `/regiontool selection <player>`: a player's WorldEdit selection, as the tool sees it.
- `/regiontool region <id> [world]`: a region's shape, priority and neighbour setting.
- `/regiontool at <x> <y> <z> [world]`: which regions WorldGuard says own one block.
- `/regiontool verify [world] [load]`: check every region against WorldGuard's own block lookup.
- `/regiontool arenas [world]`: the play areas in a world.
- `/regiontool arena <id> [x y z]`: one play area's shape, or whether a block is in it.
- `/regiontool reload`: reload `config.yml`, `borders.yml`, `towns.json` and `arenas.json`.

## Building and testing

See [TESTING.md](TESTING.md). In short: `./gradlew build` builds both jars (and `ArenaProbe`, a plugin for the test server only) and runs the unit tests,
and `python tools/testserver/run_e2e.py` runs the full in-game check.

Third-party credits are in [CREDITS.md](CREDITS.md).
