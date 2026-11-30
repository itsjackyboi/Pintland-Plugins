# Pintland Captain's Log

A personal log book for every sailor on the Pintland Isles (Paper 1.21.11 + Fabric 1.21.11).

Press **J** to open your log. The server writes the automatic pages for you: first sight of a place, deaths, notable finds, big Ducket deals, people met, flowers pressed and creatures bested. You fill in the rest: journal pages, sketches, stickers, stamps, quotes saved from chat (**K**), and letters that arrive by EssentialsX mail with a wax seal. Lore events get a 1600s-style chart of the route the crew took.

Two promises shape everything:

1. **Nobody ever loses anything.** Every edit is a new revision, "delete" moves a page to the Trash, changes made offline wait in a queue on the player's computer until the server confirms them, the database is backed up daily, and only an admin can permanently purge a page (with a confirm code, and it is audited).
2. **Updates almost never need a new mod.** The server sends the layout, wording and settings when a player joins, and the mod downloads the art (fonts, textures, sounds) from the server. Change a file, run `/log reload`, done.

---

## What's in this folder

| Folder | What it is |
|---|---|
| `pintland-log/` | The Fabric client mod (`pintland-log-<version>.jar`). Draws the book. |
| `pintland-log-server/` | The Paper plugin (`PintlandLog-<version>.jar`). Owns the data. |
| `pintland-log-common/` | Code shared by both (protocol, offline queue, sketch format). Built into both jars. |
| `docs/DESIGN.md` | How it works inside: database, sync, protocol, scrapbook design. |
| `TESTING.md` | Unit tests, the automatic end-to-end test, and what to check by hand. |
| `CREDITS.md`, `licenses/` | Every font, texture and sound, with its license. |
| `tools/` | Texture preparation, page previews, project checks, the local test server. |

---

## Install

### Server (once)

1. Build, or take the jars from a release:
   ```bash
   ./gradlew build -x test
   ```
   The plugin is `pintland-log-server/build/libs/PintlandLog-0.2.0.jar`. (`-x test` skips the unit tests; one test fails on purpose until the conflict policy in `RevisionPolicy` is written, see "For developers" below.)
2. Drop the plugin jar into `plugins/` and start the server. It creates `plugins/PintlandLog/` with:
   - `config.yml`, `layout.yml`, `templates.yml` (settings, look, wording)
   - `profiles/` (the six Liquor King journals and the Concept/Canon Event pages)
   - `assets/` (the art bundle the mod downloads)
   - `log.db` (everyone's logs), `backups/`, `exports/`
3. Optional plugins it uses when present (nothing breaks without them):
   - **WorldGuard**: regions are the "places" for first-visit entries.
   - **PintlandSeasons**: in-world dates on every page ("Mooringday in the 10th Keg of Veilfrost...").
   - **EssentialsX**: big Ducket transactions, and mail arrives as sealed letters.
   - **Citizens**: "met for the first time" entries for NPCs.
4. SQLite is downloaded by Paper on first start (from Maven Central, listed in `plugin.yml`), so the server needs internet once.

### Players

1. Install **Fabric Loader 0.20.1+** and **Fabric API** for Minecraft 1.21.11.
2. Put `pintland-log-0.2.0.jar` in `.minecraft/mods/`.
3. Join the server. The first time, the mod downloads the art bundle (about 0.8 MB) and asks **"Who are you?"**:
   - one of the six Liquor Kings (their journal is already written up to the first sight of Aleforge, with pages for every Concept, Mini Concept and Canon Event), or
   - **a new sailor** with a blank book.

   This choice is **locked** once made. Only an admin can reset it (`/log identity reset <player>`).

Players without the mod still get a read-only written book with `/log`, so nobody is shut out.

---

## Keys and buttons

Every key below can be changed under Options, Controls, "Captain's Log".

| Key / button | Does |
|---|---|
| **J** | Open the log. While entries wait for review, the inbox opens first |
| **K** | Save a quote: pick one of the last 20 chat lines you saw, saved word for word |
| **N** | Quick note: jot a line (or take a quick photo) into the Scratch Pad without opening the book |
| **I** | Open the review inbox |
| **P** | Camera / viewfinder: Up/Down zoom, Left/Right frame shape, G grid, Enter to shoot, Backspace or Esc to put it away |
| Tabs on the right | Log, Journal, Artifacts, Places, People, Ledger, Field Guide, Ship's Log, Gallery, Scratch Pad, Trash |
| Search box | Searches every tab. Chips under it filter by tab, kind and date; click a result to jump to it |
| **+ New page** | Write a page in any tab you can write in |
| Click a page | Opens the page editor on that spread |
| **Edit page** / **Ribbon** (footer) | The page editor; lay a ribbon on this spread (up to three; their tails hang over the top of the book: click one to jump, right-click to take it out) |
| Right / Left, Page Down / Page Up | Turn the page |
| **<<** / **>>** (footer), Home / End | Jump to the first page (the tab's contents) or the last (the newest entries) |
| Gear | "Make it yours": Journal style, Tabs, What my book records, Flower press, Stamp designer, Camera, pictures, crews, export |
| Drop a picture file on the book | Adds it to your book (PNG or JPEG; it is shrunk and re-saved first) |

In the page editor: ] forward, [ back, Delete bins the box, T a new text box, and Ctrl with B, I, U, S, = and - for bold, italic, underline, strikethrough, bigger and smaller. Copy, paste, select all and undo use the usual Ctrl keys.

---

## What's new in 0.5.2: the book as a living document

- **Inbox:** every new entry starts in the **Scratch Pad**; pick another tab if you like. **Toss** removes an entry for good: it never shows again, not even in the Trash. Admins can still list and bring back tossed entries with `/log restore <player> tossed` and `/log restore <player> <id>`.
- **Pictures go to the Gallery the moment they're taken.** Adding one to a tab puts a copy on that tab's last page, and the book opens there. Nothing is stored twice. Retake sends the first shot to the Trash.
- **Quick snap** (O, then Enter): the photo goes straight to the Gallery with a small "Saved to Gallery" pop-up. You can rebind it in Controls.
- **Night photos** are exposed for the dark, so they come out clear with a cool moonlit tint. **H** turns the flash on or off.
- **Pictures always fit.** Photos and sketches are encoded smaller and shrink to fit the server's limit, so a detailed sketch is never refused. A failed save always shows a pop-up. The default `max-image-kb` for new servers is now 512.
- **The desk tray has a Gallery** of all your photos and sketches. Click or drag one onto any page.
- **The contents grow.** Chapters, with their titles indented beneath, run onto as many pages as they need, and the rest of the tab moves along.
- **Tutorial:** a guided tour the first time the book opens (replay it from Settings), plus a "How to use your book" chapter written into each player's Journal. Its text is in `tutorial.yml`; raise its `version` to hand out new text.

## What's new in 0.5.1: real art for the book itself

The art I had drawn by code is replaced by real assets the server owner picked, and every extra pick is a new choice in Journal style:
- **Tab and entry icons** are Minecraft items drawn from each player's own game (feather, compass, villager egg, emerald, poppy, painting and more). Change them in `layout.yml` under `icon-items`.
- **Covers:** 27 (Minecraft planks, wool, deepslate tiles, prismarine and amethyst, plus real wood, leather, cloth and stone).
- **Corners and clasps:** swirl, bracket and photo corners for every metal, each with its matching clasp.
- **Papers:** 18. **Picture holders:** clear, paper and washi tape, black and gold photo corners, a red pin.
- **Cover frame and tab markers** are new Journal style choices (Cover: the two small buttons under Clasp and Glint).
- **Bookmark ribbons** hang as real ribbon. **Stains** (water, blood, ale rings) vary between several pictures, and tipsy pages sometimes get an ink blot.
- Older servers pick all this up automatically; nothing an admin changed in `layout.yml` is overwritten.

---

## What's new in 0.5.0: the scrapbook desk

**The desk.** Click a page and it opens on a desk: one page, zoomed in, with tools all around it.
- **Tray (left):** 576 real scrapbook pieces (papers, tape, notes, stamps, postmarks, wax seals, labels and tickets, envelopes, frames, pressed flowers, engravings, nautical and curio pieces, flourishes, stains, stamp shapes, and pirate, medieval, sailing and tavern themes). Search by tag ("anchor", "red", "ticket"), right-click to favourite, and Recent remembers what you used. Click a piece, or drag it where you want it.
- **Style (right):** every text box takes any of the 24 hands (handwriting, scripts, print, typewriter, blackletter, and Minecraft's own fonts). Select words to change their hand, size, ink, highlighter or underline colour. Box effects: letter spacing, line height, outline, shadow, handwriting wobble, text on a curve, drop cap, bullet, numbered or tickable lists, and a paper scrap behind the words. Pieces get opacity, tint, flip, shadow and free stretching (pull tape longer). Photos get masks (circle, oval, arch, perforated stamp, torn) and crop.
- **Arrange:** tilt, layers, lock, group (shift-click), duplicate (Ctrl+D), copy and paste style, lift-up flaps readers can open. Edges snap to the page and to each other.
- **Page:** each page can have its own paper and aging (fresh to sea-worn), a doodle pen, theme kits (Pirate, Naturalist, Merchant, Explorer, Tavern, Medieval), your own saved templates, and "send this layout to a friend". A layers list shows every box with hide and lock.
- Ctrl+Z / Ctrl+Y undo and redo every change on the page.
- Writing boxes still push each other aside; scrapbook pieces float and may overlap anything. A page can be pure scrapbook with no writing on it.
- Crew pages: arranging a page in your crew's Ship's Log arranges it for the whole crew.

**Realistic or pixel art.** Journal style, Pictures: "Scrapbook art" switches every piece between the original pictures and a pixel-art version that matches Minecraft. Only you see your choice.

**Achievements.** 61 of them (15 easy, 24 medium, 14 hard, 8 dedicated), each with its toast in the Advancements screen's Captain's Log tab. A starter set of pieces is free; the rest unlock with achievements. See progress in Settings, Achievements, or the tray's Unlocks button. Locked pieces in the tray say which achievement opens them. The dedicated ones unlock art the server owner supplies (groups named `owner-...`). Edit `plugins/PintlandLog/achievements.yml` and `/log reload`; new rows show in the Advancements screen after a restart.

**Covers.** Pick a leather, cloth or board in the tray's Covers tab for your book's cover.

**Collectible stickers** now use real art from the catalog (see `stickers.yml`, `asset:`).

Asset credits: `CREDITS-SCRAPBOOK.md`.

---

## What's new in 0.4.0

**The page editor.** Click any page and every piece of it becomes a box: entries, pictures, notes, stickers.
- Drag a box and the others slide out of its way. When a page fills up, boxes spill onto the facing page.
- Each box has its own hand, size, ink, alignment and tilt, and pictures their own frame.
- Double-click a text box to write in it like a word processor: bold, italic, underline, strikethrough, colour and size on any selection, with undo.
- Add text, chapter heads, titles, subtitles, margin notes, stickers and treasure maps.
- Move a box to another tab, or bin it. **More...** holds tearing out, sending, Discord, bottles, time capsules and the lectern.

**Tabs start with a page of their own:** a short note on what the tab is for, then a table of contents. Chapter heads are listed with their page numbers; click one to turn there.

**The review inbox.** Things the Log would write by itself (places, deaths, field notes, achievements...) wait in an inbox. A small animated hint shows how many. Keep each one, choose its tab and its look (entry, titled page, card, margin note; polaroid, tape or corners for pictures), leave it for later, or toss it (it goes to the Trash). Each event can be set to Review, Auto or Off under "What my book records". GM notes and letters file themselves by default.

**Pictures:**
- Saving or leaving a photo or sketch asks "Select tab for entry". Every picture also goes into the **Gallery** (all pictures, oldest first, kept even if the original is binned).
- The camera picks one subject: the creature, NPC or item nearest the centre and the lens, with corner brackets showing what it found.
- An NPC you photograph: their chat lines over the next 15 minutes become quotes beside the photo until you write your own words.
- An item with lore (held, in an item frame or on the ground) goes to **Artifacts**, with its lore and room for notes. A held item is drawn into the shot as if held up to the lens (the viewfinder shows where).
- **Sketching** is now a set of filters on your view: pencil sketch, pen sketch, watercolour, ink wash, coloured pencil, charcoal, marker and pastel, each with sliders, drawn with hand hatching on deckled paper. No drawing needed; old hand-drawn sketches still show.

**The Field Guide** fills from photos and sketches only: Overworld and Other Realms, each split into Plants and Animals (hostile creatures count as animals), with a counter for each.

**Achievements** come as vanilla advancements (a "Captain's Log" tab) and as Log entries you can keep or toss: completing Field Guide parts, First Exposure, Fifty Frames, Portraitist, A Study in Styles, Ink-Stained, Scrapbooker, Curator, Pressed for Time, Herbarium, Passport Full, Drunk Scribe, Waterlogged, Dead Man's Diary, Seasoned Sailor and Talk of the Town.

**Tab changes:** Quotes is now the **Scratch Pad**, and Photographs is the **Gallery**. Sketches is retired: on the first start, its pictures move to the Gallery, and every move is recorded. **Artifacts** is new. The **Log** is the scrapbook: every entry shows its date and time.

**New things to do with a page:**
- **Message in a bottle:** seal a copy in a bottle and throw it into water. It washes up on a shore 50 to 100 blocks away, glowing, and drifts to another shore in that ring every 30 minutes (`customization.bottle-minutes`) until someone picks it up. The finder gets the page in their inbox; you hear that it was found.
- **Treasure maps:** draw a map of where you stand, then tear it out as an item to hide or trade. Holding it gives warmer and colder hints; at the X, right-click to copy the map into your book.
- **Time capsules:** seal a page for a day, a week, a month or 7 Pintland days. It shows as wax and can't be read until then.
- **Lecterns:** put a page on a lectern you are looking at. Everyone can read it as a written book, and mod users see the styled pages. Take it back any time; your own book is untouched.
- **Collectible stickers:** 16 Pintland stickers drop from loot chests and fishing treasure (odds in `stickers.yml`), or a GM can give one. Right-click to collect it, place it from the editor or Decorate, and "peel off" a collected one to trade it.

**Every tab reads front to back:** the newest entries are always the last pages (a tab can be flipped with `order: newest` in layout.yml).

**Also:** writing sounds (pen scratch, paper rustle, stamp thunk) with a volume slider in Journal style; chapter, title and subtitle styles in Journal style; stains and drops stay on the page.

---

## Making the book your own (0.3.0)

Everything here is saved on the server as part of the player's book, so it follows them to any computer. Every change is a new revision, never an overwrite.

**Journal style** (gear, then Journal style). A live preview shows each change as you make it.
- **Presets:** Captain's Log, Outlaw's Journal, Naturalist's Kit, Traveler's Scrapbook and Ship's Ledger. Players can also save their own looks by name. Undo steps back through the visit.
- **Cover:**
  - materials: dyed leather or sailcloth (any of 21 inks and dyes, like leather armour), or oak, spruce, birch, dark oak, cherry, crimson or warped boards, deepslate, prismarine or amethyst
  - corners: iron, gold, copper or netherite. Copper turns green over real weeks unless you wax it with a honeycomb.
  - a clasp, an enchanted glint, a cover title and a bookmark colour
- **Paper:** parchment, cream, kraft, aged, ledger green, chart blue or slate. Ruling: blank, lined, squared, dotted, ledger columns or lined with a margin, in any colour. Each tab can have its own paper and ruling.
- **Writing:** each part of a page (page titles, chapter heads, titles, subtitles, dates, entries, quotes, GM notes, captions, margin notes, small labels) gets its own hand, ink, size, slant and alignment. Line spacing is adjustable too.
- **Pages:** a template for each tab: running entries, pictures left with words right, specimen plates, two columns, wide margin, scrapbook cards, ledger or photo album. Five divider styles.
- **Pictures:** how photos are held (tape, photo corners, pin, paperclip or nothing).
- **Dates and details:** the date as Pintland, real, both or none. Entry icons and times on or off.
- **Effects:** smudges, stains, blood, ale rings, aging and stamps, each on or off.

**Tabs:**
- Reorder, rename, recolour, give any icon (or the item in your hand), hide, or add your own (up to 12 by default).
- Any tab except the Trash can be deleted. You choose where its pages go, another tab or the Trash; nothing is thrown away. Events that used to land there follow your choice.
- Deleted tabs wait under "removed" and come back with one click.
- Any page can be moved to another tab from its menu.

**What my book records:**
- Every automatic event can be switched on or off, and sent to any tab.
- Duckets can have a threshold ("over 50").
- An optional pop-up note when an entry is written.
- **My words:** up to 12 lines in the player's own voice, with {placeholders}, picked at random. The server cleans these and has the final say.

**Arranged pages** (the page editor, above):
- The page stays exactly as arranged, and later entries flow around it. "Back to the template" puts the arrangement in the Trash, where it can be restored.

**Camera and pictures:**
- The viewfinder captures your real view, without the HUD.
- **Photo looks:** instant photo (develops on the page), tintype, black and white, postcard, block print (dye colours, chunky pixels) or plain. Sliders for warmth, fade, contrast, grain, vignette and pixel size.
- **Field notes:** animals, trees and plants in the frame get a field note in the Pintland voice beside the picture. A Citizens NPC in the frame gets a blank description box and a photo on their People card. The server checks the creature or NPC was really there. Notes can be edited, moved or binned like any page.
- **Pictures from your computer:** drop a file on the book or Settings, or choose one. Each is shrunk and re-saved as a fresh PNG, which strips hidden data such as location. Kings share their pictures freely; a new sailor's picture waits for `/log review` before anyone else sees it.

**Sketching:** see "What's new in 0.4.0". Sketches are filters on your view, saved as pictures.

**Stamps and the flower press:**
- **Stamp designer:** 16x16 or 32x32. Build a stamp from a shape (round, oval, rectangle, postage, diamond, shield), an edge (single, double, rope, dotted), block-letter words, a date line, and the silhouette of the item in your hand. Every stamp you put on a page is a little worn and patchy, with a wooden thunk.
- **Places:** admins can give a place its own passport stamp (`place-stamps` in layout.yml).
- **Flower press:** flowers, saplings, leaves, ferns, feathers, petals and more. After `press-minutes` the specimen is flattened from its real texture onto a field guide plate, with a label in your hand.

**Admins:**
- the `customization:` block in config.yml (locks, caps, uploads, press time, bottle drift minutes)
- `field-guide.yml` (the four Field Guide lists) and `stickers.yml` (sticker names, tiers and drop odds)
- each tab's `intro:` in layout.yml (the note on its first page)
- the `styles`, `page-templates`, `presets`, `sketch-looks` and `place-stamps` sections in layout.yml (add your own papers, covers, presets...)
- `subject-notes`, `npc-box-hint` and `custom-events` in templates.yml

A plugin update adds new sections to existing layout.yml and templates.yml in memory, without rewriting your files.

### The Defaults Editor
Every default line the Log writes is in a private editor page (claude.ai artifact "Captain's Log Defaults"). That covers event entries, place arrivals, death causes, photo notes, Concept and canon summaries, the King journals, and events you add yourself with real triggers (advancement, biome, first kill, first craft, catch, region, or `/log trigger`).

Edits save as you go. To put them on the server:
1. Ask Claude to "apply the editor". It dumps the rows and runs `python tools/editor/apply_defaults.py <dump> <out>`.
2. Review the diff.
3. Copy the files in and run `/log reload`.

King journals already handed out belong to their players, who can edit every seeded page in game; earlier versions are kept.

---

## Commands

Everyone (`pintland.log.use`, on by default):

| Command | Does |
|---|---|
| `/log` | Open your log (written book for players without the mod) |
| `/log quote` | List recent chat lines; click one to save it |
| `/log press` | Press the flower or sapling in your hand into the Field Guide |
| `/log draw` | Sketch the creature you are looking at into the Field Guide |
| `/log crew create <name>` | Found a crew; its shared Ship's Log appears for every member |
| `/log crew invite <crewId> <player>` / `join <crewId>` / `leave <crewId>` / `list` | Manage crews |
| `/log waypoints <event id> [xaero]` | The stops of a lore event you can retrace. With Xaero's Minimap you get an **[Add]** prompt per stop; `xaero` forces that if your Captain's Log mod isn't installed |
| `/log export` | Zip your whole log (Obsidian-ready markdown + images). Mod users also get it in `.minecraft/pintland-log/exports/` |

Game masters (`pintland.log.gm`, ops by default):

| Command | Does |
|---|---|
| `/log write <player\|all> <text>` | Write a GM entry into players' logs |
| `/log write radius <blocks> <text>` | ...into everyone near you |
| `/log event start <id> [title words] [players a,b,c] [radius <n>]` | Start recording a lore event route |
| `/log event route add <id> <label>` | Mark a named stop where you stand |
| `/log event stop <id>` | Stop, survey the land and draw a chart into each participant's journal |
| `/log event render <id>` | Redraw an event's charts |
| `/log waypoints <id> <player\|all> [xaero]` | Offer an event's stops to a player, or to every participant online |
| `/log trigger <event> <player> [text]` | Fire a custom event from the Defaults Editor (GMs, command blocks, other plugins). Needs pintland.log.gm |
| `/log review [approve\|deny <id>]` | Pictures new sailors uploaded and want to share. Denying only stops the sharing; the picture stays in their book (admin) |
| `/log press` | Press the flower (or leaf, fern, feather...) in your hand |
| `/log reward <player\|event:<id>> <designId>` | Give a stamp or cosmetic as a reward (one player, or everyone in a lore event) |
| `/log sticker give <player> <sticker id>` | Give a collectible sticker (ids in `stickers.yml`), for example for a Concept |

Admins (`pintland.log.admin`, ops by default; includes GM):

| Command | Does |
|---|---|
| `/log reload` | Re-read config, layout, templates and the art bundle, and push them to everyone online |
| `/log status` | Database, bundle, modded players, queue health |
| `/log stats <player>` | Counts per tab for a player |
| `/log identity list` / `set <player> <king\|new>` / `reset <player>` | Who claimed which King |
| `/log backup` | Back up the database now |
| `/log restore <player> <itemId>` | Bring a page back from the Trash |
| `/log purge <player> <itemId>` then `/log purge confirm <code>` | Permanently delete one page (the only real delete; audited) |
| `/log cosmetics pending` / `approve <id>` / `deny <id>` | Review stamp designs from new sailors |
| `/log export <player\|all>` | Export logs to `plugins/PintlandLog/exports/` |

**Stamp and cosmetic sharing:** the six Liquor Kings can share and gift their designs freely. A new sailor's design is private until an admin approves it.

---

## Retracing a voyage with Xaero's Minimap

Players with [Xaero's Minimap](https://modrinth.com/mod/xaeros-minimap) (or its Better PVP build) can put a lore event's route on their own map:

- Open a voyage chart in the book and click **"Add these stops to Xaero's map"**, or type `/log waypoints <event id>`.
- Each stop arrives in chat as Xaero's own "Server shared a waypoint ... [Add]" prompt. **[Add]** opens Xaero's New Waypoint screen already filled in; press Confirm.
- You get the GM's named stops numbered in order (gold, marker 1, 2, 3...), where your own track set out (green, S) and ended (red, E), and where you fell (grey, X). At most 20 at once.
- Heights are left as `~` (routes are recorded in x and z only), so Xaero shows the distance without a height.

How it works: the Captain's Log mod tells the server when Xaero's Minimap is installed, and the server sends one `xaero-waypoint:` line per stop, the same format Xaero uses when players share waypoints. Xaero turns each line into the prompt. Players without Xaero get a plain list of coordinates instead. Nothing is written into Xaero's files without the player pressing Confirm.

---

## Configuration

All files live in `plugins/PintlandLog/`. Edit, then `/log reload`. No restart, no mod update.

| File | Controls |
|---|---|
| `config.yml` | Which events are logged and in which game modes, notable-item rules, the Ducket threshold, limits (page length, sketch size, which tabs players may write), quote memory, lore-event sampling, Discord webhook (off by default), backups |
| `layout.yml` | The book: page geometry, colours, handwriting fonts, tabs and their order, which entry type goes in which tab, page effects, stickers |
| `templates.yml` | The wording of every automatic entry, several variants each, in the Captain's voice. Placeholders like `{place}`, `{cause}`, `{item}` |
| `profiles/kings/*.yml` | Each Liquor King's starting journal |
| `profiles/events.yml` | The Concept, Mini Concept and Canon Event pages seeded into King journals |
| `assets/` | The art bundle: a normal resource-pack folder (fonts, textures, sounds) |

Key settings in `config.yml`:

- `tracking.game-modes: [SURVIVAL]`: travel only counts in these modes. Creative flights never fill a log, and a place flown over in creative is still "new" the first time you are there in survival.
- `events.<type>.enabled` and `events.<type>.game-modes`: turn each automatic entry on or off.
- `events.notable-item.match`: rules for "notable" items (`material`, `name-contains`, `custom-model-data`, `has-lore`).
- `events.duckets.threshold`: smallest Ducket change worth a Ledger entry.
- `limits.journal-page-chars`, `limits.sketch-kb`: generous caps. Anything over a limit is **kept** in the player's queue with a message, never cut.
- `lore-events.sample-seconds`, `lore-events.max-span`: how often a lore route is sampled and the largest chart area.
- `discord.enabled`, `discord.webhook-url`: the "Post to Discord" button. Nothing is posted unless a player clicks it.
- `backups.keep`: how many daily backups to keep (default 14).

The plugin only adds missing files to `assets/` and `profiles/` when it updates; it never overwrites files you edited. To take a new default version of a file you changed, delete your copy and restart.

---

## What needs a mod update, and what doesn't

| Change | Needs |
|---|---|
| Wording of entries, new template variants | `templates.yml` + `/log reload` |
| Tabs, order, colours, which entries go where, fonts offered, page effects, stickers, limits | `layout.yml` / `config.yml` + `/log reload` |
| New or changed art: textures, fonts, sounds, sticker images | Edit `assets/` + `/log reload` (players re-download only what changed, once) |
| New automatic event types, new commands, lore events, cosmetics rules | **Plugin update only** (new jar, restart). Older mods show new entry types with a generic icon |
| New kinds of screens or drawing tools, protocol changes | **Mod update.** Players with an old mod still open and read their log, and see "an update to the Captain's Log is available" |

The mod and plugin agree on a protocol version and a list of capabilities on join, so a newer plugin with an older mod (or the other way around) keeps working with what both understand.

---

## Auto-updating the mod (packwiz)

So players get mod updates without reinstalling anything, use [packwiz](https://packwiz.infra.link/) with its bootstrap installer:

1. Install packwiz and make a pack:
   ```bash
   packwiz init --name "Pintland Isles" --mc-version 1.21.11 --modloader fabric --fabric-version 0.20.1
   ```
2. Add Fabric API and the log mod:
   ```bash
   packwiz modrinth add fabric-api
   ```
   ```bash
   packwiz url add "Pintland Captain's Log" https://<your-host>/pintland-log-0.2.0.jar
   ```
3. Host the pack folder anywhere static (GitHub Pages works), then refresh the index:
   ```bash
   packwiz refresh
   ```
4. Each player adds the packwiz-installer-bootstrap to their launcher profile once (in Prism Launcher: Edit instance, Settings, Custom commands, pre-launch command `"$INST_JAVA" -jar packwiz-installer-bootstrap.jar https://<your-host>/pack.toml`). From then on every launch checks for updates.
5. To release a mod update: upload the new jar, update the URL with `packwiz url add` again (or edit the `.pw.toml`), `packwiz refresh`, push.

Art and wording changes never need this: they come from the server.

---

## Backups and restore

- **Daily:** a consistent copy of `log.db` (SQLite `VACUUM INTO`, safe while players are online) goes to `plugins/PintlandLog/backups/`. The newest 14 are kept (`backups.keep`).
- **Now:** `/log backup`.
- **One page from the Trash:** `/log restore <player> <itemId>` (the id is shown in `/log stats` and in the Trash tab). Players can also restore their own pages from the Trash tab.
- **Whole database from a backup:**
  1. Stop the server.
  2. Move `log.db`, `log.db-wal` and `log.db-shm` somewhere safe (do not delete them).
  3. Copy the backup you want to `plugins/PintlandLog/log.db`.
  4. Start the server.

  Players' offline queues replay on their next join, and anything the server already has is skipped (every change carries a unique id), so changes made after the backup are not lost if the player still has them queued.
- **Off-site:** copy `plugins/PintlandLog/backups/` with your normal server backups.
- **Export:** `/log export all` writes a readable zip per player (markdown + PNGs) to `plugins/PintlandLog/exports/`. That is a human-readable archive, not a restore source.

---

## Troubleshooting

| Symptom | Check |
|---|---|
| J does nothing | Is the mod in `mods/` with Fabric API? Is J bound to something else (Controls)? |
| The book shows plain pages | The art bundle didn't arrive. `/log status` shows the bundle hash; the client caches bundles in `.minecraft/pintland-log/assets/` |
| No first-visit entries | WorldGuard installed? Is the region in `events.first-visit.ignore-regions`? Is the player in a mode listed in `tracking.game-modes`? |
| No letters / Ducket entries | EssentialsX installed? The startup log says "Letters: on" and "Ducket entries: on" |
| A page "didn't save" | It is in the player's queue (`.minecraft/pintland-log/<server>/<player>/queue.jsonl`) and will sync on the next join. Over-limit pages say so on screen |
| Wrong King claimed | `/log identity reset <player>`, then they pick again on next open. Their pages are kept |

---

## For developers

- Java 21, Gradle 9.8 (wrapper), Fabric Loom 1.19.4 with Mojang mappings, Paper API 1.21.11.
- `./gradlew build` builds all three modules and runs the unit tests. See [TESTING.md](TESTING.md) for the automatic end-to-end test against a local server.
- **Open item:** `pintland-log-server/src/main/java/com/pintland/log/server/db/RevisionPolicy.java` has a `TODO(human)`: the rule that decides when an offline edit counts as a conflict. Until it is written, `LogRepositoryTest.staleEditIsStoredAndFlaggedNeverDropped` fails. Either way no edit is ever dropped; the policy only decides which ones get flagged for the player to review.
- Run `python tools/checks/check_project.py` before a release (no em dashes, every asset credited).
