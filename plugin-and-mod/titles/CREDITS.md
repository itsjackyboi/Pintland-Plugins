# Credits

> **Public repo note:** the third-party assets credited here are not in this repo. See [PRIVATE-ASSETS.md](PRIVATE-ASSETS.md).

Every third-party asset used by Pintland Title Cards, with where it came from and its license.
Licenses were checked on 2026-11-12 (the five newer fonts on 2026-11-13) against the font's `OFL.txt` and the `license: "OFL"` field in its Google Fonts `METADATA.pb`.
Full license texts are in [`licenses/`](licenses/).

## Fonts (SIL Open Font License 1.1)

All fonts are shipped unmodified inside the server plugin jar (`fonts/`, with these licences in `licenses/`). The plugin draws the cards; the client mod contains no fonts. Their source copies live in `pintland-titles/src/main/resources/assets/pintland_titles/font/`.

| File | Font | Used for | Copyright | Source |
|---|---|---|---|---|
| `cinzel.ttf` | Cinzel | Aleforge name and its smaller lines | (c) 2020 The Cinzel Project Authors (https://github.com/NDISCOVER/Cinzel) | https://github.com/google/fonts/tree/main/ofl/cinzel |
| `cormorant.ttf` | Cormorant SC | Providence name and its smaller lines | (c) 2015 the Cormorant Project Authors (github.com/CatharsisFonts/Cormorant) | https://github.com/google/fonts/tree/main/ofl/cormorantsc |
| `sedgwick.ttf` | Sedgwick Ave Display | Owe Block name and its smaller lines | (c) 2017 The Sedgwick Ave Project Authors (https://github.com/googlefonts/sedgwickave) | https://github.com/google/fonts/tree/main/ofl/sedgwickavedisplay |
| `medieval.ttf` | MedievalSharp | Shanty Town name and its smaller lines | (c) 2011 wmk69. Reserved Font Name "MedievalSharp" | https://github.com/google/fonts/tree/main/ofl/medievalsharp |
| `metamorph.ttf` | Metamorphous | Fenwick name and its smaller lines | (c) 2011-2012 Sorkin Type Co. Reserved Font Name "Metamorphous" | https://github.com/google/fonts/tree/main/ofl/metamorphous |
| `jacquard24.ttf` | Jacquard 24 | Roto Kaiishi name, chapter subtitles | (c) 2023 The Soft Type Project Authors (https://github.com/scfried/soft-type-jacquard) | https://github.com/google/fonts/tree/main/ofl/jacquard24 |
| `jersey10.ttf` | Jersey 10 | Taglines and small lines under pixel-font names | (c) 2023 The Soft Type Project Authors (https://github.com/scfried/soft-type-jersey) | https://github.com/google/fonts/tree/main/ofl/jersey10 |
| `fellsc.ttf` | IM Fell English SC | Name town, point-of-interest cards, chapter titles | (c) 2010 Igino Marini | https://github.com/google/fonts/tree/main/ofl/imfellenglishsc |
| `silkscreen.ttf` | Silkscreen | Compact card names, return-visit corner tag | (c) 2001 The Silkscreen Project Authors (https://github.com/googlefonts/silkscreen) | https://github.com/google/fonts/tree/main/ofl/silkscreen |
| `pirata.ttf` | Pirata One | In the look library, not used by a town right now | (c) 2012 Rodrigo Fuenzalida, Nicolas Massi. Reserved Font Name "Pirata" | https://github.com/google/fonts/tree/main/ofl/pirataone |
| `kaushan.ttf` | Kaushan Script | In the look library, not used by a town right now | (c) 2011 Pablo Impallari | https://github.com/google/fonts/tree/main/ofl/kaushanscript |
| `pixelify.ttf` | Pixelify Sans | In the look library (Owe Block's font list) | (c) 2021 The Pixelify Sans Project Authors (https://github.com/eifetx/Pixelify-Sans) | https://github.com/google/fonts/tree/main/ofl/pixelifysans |

Pirata One, MedievalSharp and Metamorphous have Reserved Font Names. We ship the original files unchanged, which the OFL allows. If any of them is ever edited (subset, hinted, converted), the edited copy must be renamed.

## Textures (original work, CC0)

`hop_vine`, `driftwood`, `splatter_a`, `splatter_b`, `brush_swipe`, `seal`, `mist`, `bell`, `anchor`, `scroll_paper`, `scroll_roller` and the four season sigils (`sigil_stormtide`, `sigil_goldsun`, `sigil_veilfrost`, `sigil_holiday`) in
`pintland-titles/src/main/resources/assets/pintland_titles/textures/card/` are original pixel art for this project,
drawn by code in [`tools/mockup/make_textures.py`](tools/mockup/make_textures.py) with fixed seeds.
They are released under CC0 1.0 (public domain dedication).

## Sounds

No sound files are bundled. Every card sound is a vanilla Minecraft sound event played by its identifier at runtime
(for example `minecraft:block.bell.use`), so no Mojang audio is redistributed. The full list is in each style's `sounds` block.

## Mockup backgrounds (not shipped)

The screenshots in `mockups/backgrounds/` are the server owner's own in-game screenshots of the Pintland Isles,
used only to preview cards. They are not part of the mod or plugin jars.
