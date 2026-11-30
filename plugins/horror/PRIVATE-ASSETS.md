# Private assets (not in this repo)

This repo publishes no third-party or unknown-source assets. To build the full resource pack, copy
these files back into place locally from the owner's private copy. The plugin itself builds and its
tests run without them; the resource pack will be missing sounds and scare images.

## Images (source unknown, supplied by the server owner)

| Path | Used for |
|---|---|
| `art/figure-skin.png` | Source skin for the stalking figure |
| `art/scares/*` (2.jpg, 3.webp, 4.jpg, 5.jpg, 6.png) | Source images for jumpscares (`tools/import_images.py`) |
| `resourcepack/assets/tipsyvibes/textures/entity/figure.png` | Figure entity texture |
| `resourcepack/assets/tipsyvibes/textures/font/catch_0.png` … `catch_3.png` | Catch jumpscare font sheets |
| `resourcepack/assets/tipsyvibes/textures/font/ambush_0.png` … `ambush_4.png` | Ambush jumpscare font sheets |

## Sounds: `resourcepack/assets/tipsyvibes/sounds/**/*.ogg`

Cut, filtered and converted by `tools/import_sounds.py` from these free packs on https://opengameart.org:

- **CC-BY 3.0 (attribution required):** Horror Sound Effects Library by Little Robot Sound Factory
  (www.littlerobotsoundfactory.com), https://opengameart.org/content/horror-sound-effects-library:
  killer hit, catch scream, false scream, Stalker breathing.
- **CC0:** Radio Noise 1 (static); Heartbeat (single sound), Independent.nu; Horror Hit Soundpack 1
  (catch scare, ambush stings); Ghost Monster Voice Moaning & Growling, qubodup (whispers);
  Ghost breath, qubodup; Fantozzi's Footsteps (Grass/Sand & Stone); 100 CC0 metal and wood SFX,
  rubberduck (phantom footsteps, thuds, ghost knock); Creaky Door Hinge Spooky (ghost knock creak).

Folders: `ambush/sting`, `catch/scare`, `catch/scream`, `ghost/knock`, `heartbeat`, `illusion/footstep`,
`illusion/scream`, `illusion/thud`, `illusion/whisper`, `killer/hit`, `killer/phantom_step`,
`killer/stalker_breath`, `static/crackle`, `static/harsh`, `static/hiss`.

`sounds.json` (kept) lists every expected file name.
