# Pintland Plugins repo: rules for Claude sessions

Source for the Pintland Minecraft server's plugins, mods and apps. **This repo is public.**

## Layout

- `plugins/<name>/`: server-only Paper plugins
- `plugin-and-mod/<name>/`: Paper plugin plus Fabric client mod (multi-project Gradle builds)
- `apps/<name>/`: other software (the audio desktop app, etc.)
- `templates/paper-plugin/`: starting point for a new Paper plugin
- `templates/minigame/`: starting point for a new minigame (a complete tiny game)
- `docs/`: [ADDING-A-PROJECT.md](docs/ADDING-A-PROJECT.md), [PRIVACY.md](docs/PRIVACY.md), [MINIGAMES-API.md](docs/MINIGAMES-API.md) (making a minigame), [NEW-MINIGAME-PROMPT.md](docs/NEW-MINIGAME-PROMPT.md)
- `scripts/privacy-scan.ps1`: the privacy gate

Every project is self-contained with its own Gradle wrapper. **There is no root Gradle build**; never add
one, and never nest a project under another project's auto-include. Build from inside the project folder:
`gradlew.bat build` (multi-project roots: `plugin-and-mod/*`).

## Minigames

**Any new minigame must use the minigames hub API. Shared town and player rules live in the minigames hub. Never re-implement or bypass them in a game.**

`plugins/minigames-hub` is the hub for all minigames. It only knows a plugin is a game if that plugin
registers itself: it never guesses, and it contains no game names. Whenever you create or change a minigame, make
sure it does this:

1. Start from `templates/minigame` and follow [docs/MINIGAMES-API.md](docs/MINIGAMES-API.md).
2. `plugin.yml`: `depend: [PintlandMinigamesHub]`, or `softdepend` if it also runs without the hub. With `softdepend`, keep
   all hub types in a separate class, and switch the plugin's own protection off in matches the hub runs.
3. Give it a permanent `id()` that no other game uses.
4. If you change the API in `plugins/minigames-hub`, new methods need defaults, and the copies in the `src/minigamesApi`
   folders must be refreshed.

| Game | Id | API | Also works without the hub |
|---|---|---|---|
| MoleHunt | `molehunt` | 2 | Yes, `/mh start` |
| Shoot or Die | `shootordie` | 2 | Yes, `/sod start` |
| Hunger Games | `hungergames` | 2 | Yes, `/hg start` |
| Low Gravity Snipers | `lowgravity` | 2 | No |
| Zone Wars | `zonewars` | 2 | No |
| Murder Mystery | `murdermystery` | 2 | No |
| Pub Crawl | `pubcrawl` | 2 | No |
| Krunker | `krunker` | 2 | No |
| Last Orders | `lastorders` | 2 | No |
| First to Three (template) | `first_to_three` | 2 | No |

Add a row for each new game. Plugins that aren't minigames must not register. That includes `plugins/minigames` (links
to web games) and `plugins/horror` (an add-on, not a match).

## Privacy rules (non-negotiable)

1. Never commit real names, player handles, UUIDs, chat, screenshots, skins, or anything linking a character to a person.
2. Never commit server IPs, host/panel details, passwords, tokens, webhooks or private keys. Use `203.0.113.10` in docs.
3. Never commit third-party assets of any licence (fonts, sounds, textures, photos, borrowed code). List what's missing in the project's `PRIVATE-ASSETS.md`.
4. Never commit jars (except the Gradle wrapper), zips, build output, logs or server data.
5. Never copy a project's `.git` history into this repo.

## Before every commit

```powershell
powershell -ExecutionPolicy Bypass -File scripts/privacy-scan.ps1
```

It needs the local, gitignored `.privacy-denylist.txt` at the repo root (ask the owner for it; never
commit it). Fix every FAIL, review every REVIEW line, and look at any new image by eye.

## Conventions

- One commit per project change, e.g. `Add plugins/seasons 1.1.1` or `molehunt 1.3.0: ...`.
- Bump the project's version and update its `CHANGELOG.md` with each change.
- Keep the root `README.md` table in sync with project versions.
- Commit identity for this repo is the `Pintland` noreply identity, set in the repo's local git config.
