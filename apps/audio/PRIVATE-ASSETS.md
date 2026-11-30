# Private files (not in this repo)

| Path | Why it's private |
|---|---|
| `signing/pintland-update-private.pem` | **App-update signing key.** Anyone holding it could push a fake update to every player's app. Never commit it; only `pintland-update-public.pem` is here. |
| `desktop/renderer/art/*.webp` (10 images) | In-game screenshots of the server's builds, used as region artwork |
| `desktop/build/` (`icon.icns`, `icon.ico`, `icon.png`, `tray.png`) | App and tray icons: artwork of unknown origin that uses Minecraft's Creeper face |
| `music/` | The server's music library (third-party tracks) |
| `tokens.yml`, `.env` | Live player pairing tokens and settings |
| `PICKUP-TOMORROW.md` | Private working notes |

Docs use `203.0.113.10` (a documentation-only address) in place of the live server address.

Without `desktop/build/`, electron-builder falls back to its default icon. Without `art/`, the app shows
regions with no artwork.
