# Handoff: improving the Pintland title card art

Paste this into a new session as context. The asset pack it describes is `Pintland Titles/handoff/title-assets/` (also zipped as `handoff/title-assets.zip`).

## What this is

Pintland Title Cards show a title card when a player walks into a place on the Pintland Isles, a Paper 1.21.11 Minecraft server. There are two parts:

- **The Paper plugin draws every card.** It turns each card into PNG layers with plain Java.
- **The Fabric client mod only animates them.** It fades, wipes, swings and so on.

The mod is optional. Players without it see nothing from this system. New art, fonts or looks only need a plugin update and `/titles reload`, never a mod reinstall.

There are four kinds of card:
- **Towns.** Each town has its own look file and a lettering style: classic, carved, atlas, wordmark or plaque. On a first visit it shows the name, a tagline, the date and a rumor. On a re-entry it shows a scroll in the top-left corner.
- **Taverns.** They all share one tavern template, so players know at a glance they're walking into a tavern. There are five header styles: heraldic pub sign, lantern sign, tavern front, chalkboard and barrel head. Each tavern has its own emblem (one of 15, or painted 16x16 in the editor), shield colour and tone (natural, gilded or silvered). On a re-entry it always shows the heraldic sign, hung from a wrought-iron bracket on the left edge of the screen. The owner's reference was "The Red Lion" pub sign.
- **Points of interest.** They share one template and show one first-entry line and one re-entry line.
- **The day card.** It shows on join, before any place card, with the date from the PintlandSeasons plugin. The owner picked the Keg dial in IM Fell English SC.

The full card plays on the first entry to a place each login session. Later entries that session show the re-entry card.

## The asset pack

- `renders/`: every card as the plugin draws it today. Each folder (`towns/`, `taverns/`, `pois/`, `day-card/` for every style and season, `tavern-styles/`) has the exact cards as transparent 640x360 PNGs in `cards/` (one image pixel is one card pixel; zoom with nearest-neighbour), and JPEG previews of them on their screenshots. `_*-sheet.jpg` files are overviews.
- `art/textures/`: the original card textures. `art/previews/` has the same textures enlarged on a checkerboard.
- `looks/`: the look files (JSON) that set fonts, colours, decorations, motion and sounds. One per town, plus `tavern.json`, `poi.json`, `day.json`, `scroll.json` and `fonts.json`.
- `places.json`: every place, its region, its look choices and the owner's words.
- `INDEX.md`: what each title uses.
- `backgrounds/`: the owner's in-game screenshots, used only for previews.

## Where the real files live (edit these, not the pack)

In this project folder (`plugin-and-mod/titles/` in the Pintland-Plugins repo):
- **Textures:** `pintland-titles/src/main/resources/assets/pintland_titles/textures/card/*.png`. Every one is drawn by code in `tools/mockup/make_textures.py`, as original CC0 art with fixed seeds. You can change those functions or drop in a replacement PNG with the same name.
  - Emblems are 16x16 with a 1px dark outline, like Minecraft items (see `outlined()`).
  - Re-running the script regenerates every texture, so check that the existing ones come out byte-identical (compare sha1 before and after).
- **Looks:** `shared/looks/*.json`. A decoration (`look.decos` / `look.back`) names a texture by file stem and places it relative to a block: `name.top`, `name.left`, `card.bottom` and so on, with an offset.
- **Fonts:** `pintland-titles/src/main/resources/assets/pintland_titles/font/`. They're all OFL, and their licences are in `licenses/`. Pixel fonts must be drawn at whole multiples of their `step` in `fonts.json`.
- **Drawing code exists twice and must stay in step:**
  - The editor's JavaScript in `tools/editor/title-card-editor.html`. Its sections are "lettering styles", "taverns" and "day card".
  - The plugin's Java in `pintland-titles-server/src/main/java/com/pintland/titles/server/render/`: `CardRenderer`, `Lettering`, `TavernCard`, `DayCard`, `TextDraw`, `Pix` and `PixBuf`.

  A new or replaced texture, or a change to a look file, needs no code. A change to drawing code needs both copies.

## Format and style rules

- The card canvas is 640x360, drawn at GUI scale 3 and scaled up with nearest-neighbour. Think in pixel art: hard edges, few colours, no blur.
- The owner wants it "elevated but also Minecrafty": the cards should feel like they belong in the game and like real places in that world.
- Keep art original. Don't copy Mojang textures, Axiom, or other mods or resource packs. Don't use anything from AIE.
- New textures must be credited in `CREDITS.md`.

## Owner's ground rules

- **The owner writes every tagline, rumor and line.** Never write or suggest words for the cards.
- No em dashes anywhere.
- Ask before deleting or overwriting any file, and don't touch any other plugin's project.
- The owner authors everything in the title card editor (a private Claude artifact; locally, `tools/editor/title-card-editor.html`). Its "Download server file" button gives `places.json`.

## Checking a change

From the `Pintland Titles` folder:

```bash
python tools/mockup/make_textures.py
```
```bash
python tools/editor/build_assets.py
```
```bash
./gradlew :pintland-titles-server:test
```
```bash
python tools/handoff/build_handoff.py
```

- `make_textures.py` regenerates the textures.
- `build_assets.py` repacks the editor's `assets.js`.
- The test run redraws every card into `pintland-titles-server/build/cards/`.
- `build_handoff.py` rebuilds this pack and its sheets so you can compare before and after.

For a live preview, serve `tools/editor` (for example `python -m http.server 8765`) and open `title-card-editor.html`. Saving and publishing only work inside Claude. TESTING.md has the in-game end-to-end test.
