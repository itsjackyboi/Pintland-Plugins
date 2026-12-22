# Pintland Plugins repo: rules for Claude sessions

Source for the Pintland Minecraft server's plugins, mods and apps. **This repo is public.**

## Layout

- `plugins/<name>/`: server-only Paper plugins
- `plugin-and-mod/<name>/`: Paper plugin plus Fabric client mod (multi-project Gradle builds)
- `apps/<name>/`: other software (the audio desktop app, etc.)
- `templates/paper-plugin/`: starting point for a new Paper plugin
- `docs/`: [ADDING-A-PROJECT.md](docs/ADDING-A-PROJECT.md), [PRIVACY.md](docs/PRIVACY.md), [GAME-NIGHT-API.md](docs/GAME-NIGHT-API.md) (making a minigame votable in Game Night)
- `scripts/privacy-scan.ps1`: the privacy gate

Every project is self-contained with its own Gradle wrapper. **There is no root Gradle build**; never add
one, and never nest a project under another project's auto-include. Build from inside the project folder:
`gradlew.bat build` (multi-project roots: `plugin-and-mod/*`).

## Privacy rules (non-negotiable)

1. Never commit real names, player handles, UUIDs, chat, screenshots, skins, or anything linking a character to a person.
2. Never commit server IPs, host/panel details, passwords, tokens, webhooks or private keys. Use `203.0.113.10` in docs.
3. Never commit third-party assets of any licence (fonts, sounds, textures, photos, borrowed code). List what's missing in the project's `PRIVATE-ASSETS.md`.
4. Never commit jars (except the Gradle wrapper), zips, build output, logs or server data.
5. Never copy a project's `.git` history into this repo.

## Every minigame must register with Game Night

Game Night (`plugins/game-night`) is the hub for all minigames. It only knows a plugin is a game if that
plugin registers itself. It never guesses from names.

**Whenever you create or change a minigame here, make sure it does this.** If it doesn't, add it:

1. `plugin.yml`: `softdepend: [PintlandGameNight]` (or `depend`, if the game can't run without the hub).
2. In `onEnable()`, only when `PintlandGameNight` is enabled, register the game:

   ```java
   getServer().getServicesManager().register(GameNightGame.class, game, this, ServicePriority.Normal);
   ```

3. Give it a permanent `id()` that no other game uses.

With `softdepend`, keep all Game Night types in a separate class, as in [docs/GAME-NIGHT-API.md](docs/GAME-NIGHT-API.md),
so the plugin still loads without the hub.

| Game | Registered |
|---|---|
| MoleHunt | Yes |
| Shoot or Die | Yes |
| Hunger Games | **Not yet** |

Add a row for each new game. Plugins that aren't minigames must not register. That includes
`plugins/minigames` (links to web games) and `plugins/horror` (an add-on, not a match).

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
