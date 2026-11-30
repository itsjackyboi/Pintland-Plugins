# Credits

> **Public repo note:** the third-party assets credited here are not in this repo. See [PRIVATE-ASSETS.md](PRIVATE-ASSETS.md).

Every third-party asset used by the Pintland Captain's Log, with where it came from and its license.
Licenses were checked on 2026-11-12. Fonts were checked against each font's `OFL.txt` and the `license: "OFL"` field in its google/fonts `METADATA.pb`. OpenGameArt items were checked on their asset pages and against any license file inside the download.
Full license texts are in [`licenses/`](licenses/). Unmodified source files are kept in `assets-src/` (not shipped).

Everything below ships inside the **asset bundle** (`pintland-log-server/src/main/resources/bundle/`), which the plugin streams to the mod. None of it is inside the mod jar.

## Fonts (SIL Open Font License 1.1)

Shipped unmodified in `bundle/assets/pintland_log/font/`.

| File | Font | Used for | Copyright | Source |
|---|---|---|---|---|
| `imfell.ttf` | IM Fell English (Roman) | Default handwriting "Ship's Clerk", headings, cover title | (c) 2010 Igino Marini | https://github.com/google/fonts/tree/main/ofl/imfellenglish |
| `kalam.ttf` | Kalam Regular | Handwriting "Quick Hand", map labels | (c) 2014 Indian Type Foundry | https://github.com/google/fonts/tree/main/ofl/kalam |
| `patrickhand.ttf` | Patrick Hand | Handwriting "Bosun's Print" | (c) 2010-2012 Patrick Wagesreiter | https://github.com/google/fonts/tree/main/ofl/patrickhand |
| `caveat.ttf` | Caveat (variable, default weight) | Handwriting "Scrawl", sketch notes | (c) 2014 The Caveat Project Authors | https://github.com/google/fonts/tree/main/ofl/caveat |
| `cedarville.ttf` | Cedarville Cursive | Handwriting "Old Copperplate" | (c) 2010 Kimberly Geswein | https://github.com/google/fonts/tree/main/ofl/cedarvillecursive |
| `pixelify.ttf` | Pixelify Sans | Tabs, buttons, small labels | (c) 2021 The Pixelify Sans Project Authors | https://github.com/google/fonts/tree/main/ofl/pixelifysans |
| `monocraft.ttf` | Monocraft (OFL 1.1) | Minecraft group "Monocraft" | (c) 2022 Idrees Hassan | https://github.com/IdreesInc/Monocraft |
| `homemade.ttf` | Homemade Apple (Apache 2.0) | Handwriting "Homemade Apple" | (c) 2010 Font Diner | https://github.com/google/fonts/tree/main/apache/homemadeapple |
| `reenie.ttf` | Reenie Beanie (OFL 1.1) | Handwriting "Scrawl" | (c) 2010 James Grieshaber | https://github.com/google/fonts/tree/main/ofl/reeniebeanie |
| `nothingyou.ttf` | Nothing You Could Do (OFL 1.1) | Handwriting "Schoolroom" | (c) 2010 Kimberly Geswein | https://github.com/google/fonts/tree/main/ofl/nothingyoucoulddo |
| `rocksalt.ttf` | Rock Salt (Apache 2.0) | Handwriting "Rock Salt" | (c) 2010 Font Diner | https://github.com/google/fonts/tree/main/apache/rocksalt |
| `amatic.ttf` | Amatic SC (OFL 1.1) | Handwriting "Tall Hand" | (c) 2015 The Amatic SC Project Authors | https://github.com/google/fonts/tree/main/ofl/amaticsc |
| `labelle.ttf` | La Belle Aurore (OFL 1.1) | Handwriting "Love Letter" | (c) 2010 Kimberly Geswein | https://github.com/google/fonts/tree/main/ofl/labelleaurore |
| `sacramento.ttf` | Sacramento (OFL 1.1) | Script "Sacramento" | (c) 2012 Brian J. Bonislawsky (Astigmatic) | https://github.com/google/fonts/tree/main/ofl/sacramento |
| `delafield.ttf` | Mrs Saint Delafield (OFL 1.1) | Script "Copperplate" | (c) 2011 Alejandro Paul | https://github.com/google/fonts/tree/main/ofl/mrssaintdelafield |
| `courgette.ttf` | Courgette (OFL 1.1) | Script "Courgette" | (c) 2012 Sorkin Type Co | https://github.com/google/fonts/tree/main/ofl/courgette |
| `cinzel.ttf` | Cinzel (OFL 1.1) | Print "Inscription" | (c) 2020 The Cinzel Project Authors | https://github.com/google/fonts/tree/main/ofl/cinzel |
| `courier.ttf` | Courier Prime (OFL 1.1) | Print "Courier" | (c) 2015 The Courier Prime Project Authors | https://github.com/google/fonts/tree/main/ofl/courierprime |
| `specialelite.ttf` | Special Elite (Apache 2.0) | Print "Typewriter" | (c) 2010 Astigmatic | https://github.com/google/fonts/tree/main/apache/specialelite |
| `unifraktur.ttf` | UnifrakturMaguntia (OFL 1.1) | Print "Blackletter" | (c) 2010 j. 'mach' wust (Reserved Font Name UnifrakturMaguntia) | https://github.com/google/fonts/tree/main/ofl/unifrakturmaguntia |
| `pirata.ttf` | Pirata One (OFL 1.1) | Print "Pirate Black" | (c) 2012 Rodrigo Fuenzalida, Nicolas Massi | https://github.com/google/fonts/tree/main/ofl/pirataone |

Only UnifrakturMaguntia declares a Reserved Font Name; like every font here it ships unmodified (the file is only renamed). The Apache 2.0 fonts carry their licence in `licenses/Apache-*.txt`, the OFL fonts in `licenses/OFL-*.txt`.

The Minecraft fonts in the font list ("Minecraft", "Enchanting Table", "Illager Runes") are the game's own `minecraft:default`, `minecraft:alt` and `minecraft:illageralt`; nothing is shipped for them.

## Textures

| Bundle file(s) | Made from | Author | License | Source |
|---|---|---|---|---|
| `textures/gui/spread.png` (page parchment) | `parchment_1.png`, "Old Parchment Paper" | cron | CC0 1.0 | https://opengameart.org/node/12850 |
| `textures/gui/cover.png`, `spread.png` (leather), `tab.png` | `synth-leather_01-128x128.png`, Synthetic Texture Pack | Screaming Brain Studios | CC0 1.0 | https://opengameart.org/content/synthetic-texture-pack-synth-leather01-128x128png |

These are derivative works made by [`tools/assets/prepare_textures.py`](tools/assets/prepare_textures.py): downsampled to Minecraft GUI pixel density, palette-reduced, shaded, and combined with the original pieces below. CC0 requires no attribution, but we credit the authors anyway.

### Original work (CC0)

Drawn by code in `tools/assets/prepare_textures.py` with fixed seeds, and released under CC0 1.0 (public domain dedication):
- Brass corners, stitching, clasp and strap on `cover.png`.
- The gutter and page-edge shading on `spread.png`.
- The tab shape, `ribbon.png`, `field.png` and `slot.png`.
- Icons (9x9): `icon_log.png`, `icon_journal.png`, `icon_sketch.png`, `icon_place.png`, `icon_people.png`, `icon_quote.png`, `icon_ledger.png`, `icon_trash.png`, `icon_search.png`, `icon_skull.png`, `icon_star.png`, `icon_letter.png`, `icon_leaf.png`, `icon_ship.png`.
- Tool icons (9x9): `tool_charcoal.png`, `tool_eraser.png`, `tool_undo.png`, `tool_redo.png`, `tool_clear.png`, `tool_camera.png`, `tool_layer.png`, `tool_discord.png`, `tool_settings.png`.
- Effect overlays: `effect/water.png`, `effect/blood.png`, `effect/smudge.png`, `effect/ale.png`.

### Journal style art (CC0, drawn by `tools/assets/make_style_textures.py`)

Drawn by code with fixed seeds in a Minecraft-like pixel style (a 16-texel grid, small palettes, light from the top left). Nothing is copied from Minecraft. Released under CC0 1.0. The one exception is `paper_parchment.png`, made from cron's CC0 "Old Parchment Paper" (above).
- Cover materials (32x32 tiles): `cover_leather.png`, `cover_canvas.png`, `cover_oak.png`, `cover_spruce.png`, `cover_birch.png`, `cover_dark_oak.png`, `cover_cherry.png`, `cover_crimson.png`, `cover_warped.png`, `cover_deepslate.png`, `cover_prismarine.png`, `cover_amethyst.png`.
- Corners and clasps: `corner_iron.png`, `corner_gold.png`, `corner_copper.png`, `corner_copper_exposed.png`, `corner_copper_weathered.png`, `corner_copper_oxidized.png`, `corner_netherite.png`, `clasp_iron.png`, `clasp_gold.png`, `clasp_copper.png`, `clasp_copper_exposed.png`, `clasp_copper_weathered.png`, `clasp_copper_oxidized.png`, `clasp_netherite.png`.
- Papers: `paper_parchment.png`, `paper_cream.png`, `paper_kraft.png`, `paper_aged.png`, `paper_slate.png`, `paper_ledger.png`, `paper_sky.png`.
- Book and pictures: `book_frame.png`, `page_edges.png`, `bookmark.png`, `tape.png`, `photo_corner.png`, `pin.png`, `paperclip.png`.

### Collectible stickers (CC0, drawn by `tools/assets/make_stickers.py`)

Sixteen 20x20 pixel-art stickers with a white die-cut edge, drawn from text grids in the script. Original work, released under CC0 1.0.
- `gui/stickers/anchor.png`, `rum-bottle.png`, `tankard.png`, `compass-rose.png`, `ship.png`, `parrot.png`, `treasure-map.png`, `skull.png`, `cannon.png`, `lighthouse.png`, `barrel.png`, `kraken.png`, `crown.png`, `aleforge.png`, `hoegaarden.png`, `golden-ducket.png`.

Pressed flowers, stamp silhouettes and tab icons made from items are drawn at run time from the player's own copy of Minecraft. They are never shipped.

## Sounds

| Bundle file | Made from | Author | License | Source |
|---|---|---|---|---|
| `sounds/pen_scratch.ogg` | `pencil_write.ogg`, "Pencil Sounds" pack (unchanged) | AntumDeluge, from a recording by NachtmahrTV (https://freesound.org/s/571800/) | CC0 1.0 | https://opengameart.org/node/132692 |
| `sounds/pen_erase.ogg` | `pencil_erase.ogg`, same pack (unchanged) | AntumDeluge, from a recording by damsur (https://freesound.org/s/443241/) | CC0 1.0 | https://opengameart.org/node/132692 |

Writing sounds (paper rustle, stamp thunk, camera click) are also vanilla sound events played by identifier; the pen scratch is `pen_scratch.ogg` above.

Book open and page-turn sounds are **vanilla Minecraft sound events played by identifier** (`minecraft:item.book.put`, `minecraft:item.book.page_turn`), so no Mojang audio is redistributed.

## Evaluated, not used

- **Kenney UI Pack: Adventure** (CC0, https://opengameart.org/content/ui-pack-adventure). Its clean, rounded style looked too much like a mobile app next to Minecraft. It is kept in `assets-src/textures/` for reference only.

## Mockup backgrounds (not shipped)

`mockups/backgrounds/` holds the server owner's own in-game screenshots of the Pintland Isles. They are used only behind the preview renders and for the "sketch from life" demo, and are not part of any jar or the bundle.

## GUI art made from real assets (0.5.1)

Chosen by the server owner on the GUI art review page. Covers and icons marked as Minecraft textures or items are drawn from each player's own game and are not shipped. Recoloured cut-outs keep the original object's shading.

| Bundle file | What it is | Source and licence |
|---|---|---|
| `textures/gui/style/cover_leather_b.png` | Photo texture Leather037 | ambientCG, CC0 |
| `textures/gui/style/cover_leather_c.png` | Photo texture (catalog CV-06) | ambientCG, CC0 |
| `textures/gui/style/cover_canvas_b.png` | Photo texture Fabric086 | ambientCG, CC0 |
| `textures/gui/style/cover_oak_b.png` | Photo texture WoodFloor040 | ambientCG, CC0 |
| `textures/gui/style/cover_spruce_b.png` | Photo texture Wood060 | ambientCG, CC0 |
| `textures/gui/style/cover_birch_b.png` | Photo texture PaintedWood009C | ambientCG, CC0 |
| `textures/gui/style/cover_dark_oak_b.png` | Photo texture Wood051 | ambientCG, CC0 |
| `textures/gui/style/cover_cherry_b.png` | Photo texture Wood067 | ambientCG, CC0 |
| `textures/gui/style/cover_crimson_b.png` | Photo texture Wood027 | ambientCG, CC0 |
| `textures/gui/style/cover_warped_b.png` | Photo texture PaintedWood005 | ambientCG, CC0 |
| `textures/gui/style/cover_deepslate_b.png` | Photo texture RoofingTiles003 | ambientCG, CC0 |
| `textures/gui/style/cover_prismarine_b.png` | Photo texture Onyx006 | ambientCG, CC0 |
| `textures/gui/style/cover_amethyst_b.png` | Photo texture Onyx015 | ambientCG, CC0 |
| `textures/gui/style/corner_iron_a.png` | Swirl corner (catalog FR-08), iron | catalog, PNGWing upload, personal non-commercial use |
| `textures/gui/style/corner_iron_b.png` | Bracket corner, iron | PNGWing upload, personal non-commercial use |
| `textures/gui/style/corner_iron_c.png` | Photo corner (catalog FR-07), iron | catalog, PNGWing upload, personal non-commercial use |
| `textures/gui/style/clasp_iron_a.png` | Hinged hasp, iron | PNGWing upload, personal non-commercial use |
| `textures/gui/style/clasp_iron_b.png` | Buckle, iron | PNGWing upload, personal non-commercial use |
| `textures/gui/style/clasp_iron_c.png` | Latch plate, iron | PNGWing upload, personal non-commercial use |
| `textures/gui/style/corner_gold_a.png` | Swirl corner (catalog FR-08), gold | catalog, PNGWing upload, personal non-commercial use |
| `textures/gui/style/corner_gold_b.png` | Bracket corner, gold | PNGWing upload, personal non-commercial use |
| `textures/gui/style/corner_gold_c.png` | Photo corner (catalog FR-07), gold | catalog, PNGWing upload, personal non-commercial use |
| `textures/gui/style/clasp_gold_a.png` | Hinged hasp, gold | PNGWing upload, personal non-commercial use |
| `textures/gui/style/clasp_gold_b.png` | Buckle, gold | PNGWing upload, personal non-commercial use |
| `textures/gui/style/clasp_gold_c.png` | Latch plate, gold | PNGWing upload, personal non-commercial use |
| `textures/gui/style/corner_copper_a.png` | Swirl corner (catalog FR-08), copper | catalog, PNGWing upload, personal non-commercial use |
| `textures/gui/style/corner_copper_b.png` | Bracket corner, copper | PNGWing upload, personal non-commercial use |
| `textures/gui/style/corner_copper_c.png` | Photo corner (catalog FR-07), copper | catalog, PNGWing upload, personal non-commercial use |
| `textures/gui/style/clasp_copper_a.png` | Hinged hasp, copper | PNGWing upload, personal non-commercial use |
| `textures/gui/style/clasp_copper_b.png` | Buckle, copper | PNGWing upload, personal non-commercial use |
| `textures/gui/style/clasp_copper_c.png` | Latch plate, copper | PNGWing upload, personal non-commercial use |
| `textures/gui/style/corner_copper_exposed_a.png` | Swirl corner (catalog FR-08), copper exposed | catalog, PNGWing upload, personal non-commercial use |
| `textures/gui/style/corner_copper_exposed_b.png` | Bracket corner, copper exposed | PNGWing upload, personal non-commercial use |
| `textures/gui/style/corner_copper_exposed_c.png` | Photo corner (catalog FR-07), copper exposed | catalog, PNGWing upload, personal non-commercial use |
| `textures/gui/style/clasp_copper_exposed_a.png` | Hinged hasp, copper exposed | PNGWing upload, personal non-commercial use |
| `textures/gui/style/clasp_copper_exposed_b.png` | Buckle, copper exposed | PNGWing upload, personal non-commercial use |
| `textures/gui/style/clasp_copper_exposed_c.png` | Latch plate, copper exposed | PNGWing upload, personal non-commercial use |
| `textures/gui/style/corner_copper_weathered_a.png` | Swirl corner (catalog FR-08), copper weathered | catalog, PNGWing upload, personal non-commercial use |
| `textures/gui/style/corner_copper_weathered_b.png` | Bracket corner, copper weathered | PNGWing upload, personal non-commercial use |
| `textures/gui/style/corner_copper_weathered_c.png` | Photo corner (catalog FR-07), copper weathered | catalog, PNGWing upload, personal non-commercial use |
| `textures/gui/style/clasp_copper_weathered_a.png` | Hinged hasp, copper weathered | PNGWing upload, personal non-commercial use |
| `textures/gui/style/clasp_copper_weathered_b.png` | Buckle, copper weathered | PNGWing upload, personal non-commercial use |
| `textures/gui/style/clasp_copper_weathered_c.png` | Latch plate, copper weathered | PNGWing upload, personal non-commercial use |
| `textures/gui/style/corner_copper_oxidized_a.png` | Swirl corner (catalog FR-08), copper oxidized | catalog, PNGWing upload, personal non-commercial use |
| `textures/gui/style/corner_copper_oxidized_b.png` | Bracket corner, copper oxidized | PNGWing upload, personal non-commercial use |
| `textures/gui/style/corner_copper_oxidized_c.png` | Photo corner (catalog FR-07), copper oxidized | catalog, PNGWing upload, personal non-commercial use |
| `textures/gui/style/clasp_copper_oxidized_a.png` | Hinged hasp, copper oxidized | PNGWing upload, personal non-commercial use |
| `textures/gui/style/clasp_copper_oxidized_b.png` | Buckle, copper oxidized | PNGWing upload, personal non-commercial use |
| `textures/gui/style/clasp_copper_oxidized_c.png` | Latch plate, copper oxidized | PNGWing upload, personal non-commercial use |
| `textures/gui/style/corner_netherite_a.png` | Swirl corner (catalog FR-08), netherite | catalog, PNGWing upload, personal non-commercial use |
| `textures/gui/style/corner_netherite_b.png` | Bracket corner, netherite | PNGWing upload, personal non-commercial use |
| `textures/gui/style/corner_netherite_c.png` | Photo corner (catalog FR-07), netherite | catalog, PNGWing upload, personal non-commercial use |
| `textures/gui/style/clasp_netherite_a.png` | Hinged hasp, netherite | PNGWing upload, personal non-commercial use |
| `textures/gui/style/clasp_netherite_b.png` | Buckle, netherite | PNGWing upload, personal non-commercial use |
| `textures/gui/style/clasp_netherite_c.png` | Latch plate, netherite | PNGWing upload, personal non-commercial use |
| `textures/gui/style/paper_parchment_a.png` | Paper PA-02 | catalog PA-02, PNGWing upload, personal non-commercial use |
| `textures/gui/style/paper_parchment_b.png` | Paper PA-03 | catalog PA-03, PNGWing upload, personal non-commercial use |
| `textures/gui/style/paper_cream_a.png` | Paper PA-26 | ambientCG, CC0 |
| `textures/gui/style/paper_cream_b.png` | Paper PA-27 | ambientCG, CC0 |
| `textures/gui/style/paper_kraft_a.png` | Paper PA-18 | catalog PA-18, PNGWing upload, personal non-commercial use |
| `textures/gui/style/paper_kraft_b.png` | Paper PA-23 | ambientCG, CC0 |
| `textures/gui/style/paper_aged_a.png` | Paper PA-05 | catalog PA-05, PNGWing upload, personal non-commercial use |
| `textures/gui/style/paper_aged_b.png` | Paper PA-01 | catalog PA-01, PNGWing upload, personal non-commercial use |
| `textures/gui/style/paper_ledger_a.png` | Paper PA-25 | ambientCG, CC0 |
| `textures/gui/style/paper_ledger_b.png` | Paper PA-26 | ambientCG, CC0 |
| `textures/gui/style/paper_sky_a.png` | Paper PA-25 | ambientCG, CC0 |
| `textures/gui/style/paper_slate_a.png` | Photo texture Gravel040 | ambientCG, CC0 |
| `textures/gui/style/tape_a.png` | Clear tape (catalog TP-01) | pngimg.com, CC BY-NC 4.0 |
| `textures/gui/style/tape_b.png` | Paper tape (catalog TP-03) | pngimg.com, CC BY-NC 4.0 |
| `textures/gui/style/tape_c.png` | Washi (catalog TP-07) | PNGWing upload, personal non-commercial use |
| `textures/gui/style/photo_corner_a.png` | Black photo corner (catalog FR-07) | catalog FR-07, PNGWing upload, personal non-commercial use |
| `textures/gui/style/photo_corner_b.png` | Gold photo corner (catalog FR-07) | catalog FR-07, PNGWing upload, personal non-commercial use |
| `textures/gui/style/pin_a.png` | Red ball pin | pngimg.com, CC BY-NC 4.0 |
| `textures/gui/ribbon_a.png` | Thin red ribbon | pngimg.com, CC BY-NC 4.0 |
| `textures/gui/style/bookmark_a.png` | Thin red ribbon | pngimg.com, CC BY-NC 4.0 |
| `textures/gui/tab_a.png` | Washi tape (catalog TP-07) | PNGWing upload, personal non-commercial use |
| `textures/gui/tab_c.png` | Kraft label (catalog TK-11) | PNGWing upload, personal non-commercial use |
| `textures/gui/field_a.png` | Kraft label (catalog TK-11) | PNGWing upload, personal non-commercial use |
| `textures/gui/slot_a.png` | Polaroid (catalog FR-03) | PNGWing upload, personal non-commercial use |
| `textures/gui/slot_b.png` | Paper scrap (catalog TN-06) | PNGWing upload, personal non-commercial use |
| `textures/gui/style/book_frame_a.png` | No frame (the cover material alone) | nothing shipped |
| `textures/gui/style/book_frame_b.png` | Leather band (ambientCG Leather037) | ambientCG, CC0 |
| `textures/gui/cover_a.png` | Leather with gold bracket corners | ambientCG, CC0 + PNGWing upload, personal non-commercial use |
| `textures/gui/cover_b.png` | Dark wood with iron filigree corners | ambientCG, CC0 + PNGWing upload, personal non-commercial use |
| `textures/gui/spread_b.png` | Leather boards with paper pages | ambientCG, CC0 |
| `textures/effect/water_a.png` | Water drops | pngimg.com, CC BY-NC 4.0 |
| `textures/effect/water_b.png` | Water drops | pngimg.com, CC BY-NC 4.0 |
| `textures/effect/blood_a.png` | Small spatter | pngimg.com, CC BY-NC 4.0 |
| `textures/effect/blood_b.png` | Splat | pngimg.com, CC BY-NC 4.0 |
| `textures/effect/blood_c.png` | Drips | pngimg.com, CC BY-NC 4.0 |
| `textures/effect/smudge_a.png` | Ink spatter (catalog ST-07) | catalog ST-07, PNGWing upload, personal non-commercial use |
| `textures/effect/smudge_b.png` | Ink smear (catalog ST-08) | catalog ST-08, PNGWing upload, personal non-commercial use |
| `textures/effect/ale_a.png` | Ring, tinted ale (catalog ST-01) | catalog ST-01, PNGWing upload, personal non-commercial use |
| `textures/effect/ale_b.png` | Ring, tinted ale (catalog ST-04) | catalog ST-04, PNGWing upload, personal non-commercial use |
| `textures/effect/ale_c.png` | Coffee ring (catalog ST-05) | catalog ST-05, PNGWing upload, personal non-commercial use |

## Scrapbook pieces

Every scrapbook piece (`textures/scrap/*.png`, listed in `scrap/catalog.json`) is credited by id, with its source and licence, in `CREDITS-SCRAPBOOK.md`.
