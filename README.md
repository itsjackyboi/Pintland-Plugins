# Pintland Plugins

Source code for the plugins, mods and apps that run the **Pintland Isles**, a private Minecraft server.
Every project is self-contained: open its folder and build it there.

| Project | Type | Version | MC version | Status | Jar | Folder |
|---|---|---|---|---|---|---|
| Shoot or Die | Paper plugin | 1.2.1 | 1.21.11 | Built | `ShootOrDie-1.2.1.jar` | [plugins/shoot-or-die](plugins/shoot-or-die) |
| Seasons | Paper plugin | 1.1.1 | 1.21.4+ | Built | `PintlandSeasons-1.1.1.jar` | [plugins/seasons](plugins/seasons) |
| NPC Name Hider | Paper plugin | 1.3.0 | 1.21.11 | Built | `NPCNameHider-1.3.0.jar` | [plugins/npc-name-hider](plugins/npc-name-hider) |
| MoleHunt | Paper plugin | 1.7.1 | 1.21.11 | Built | `PintlandMoleHunt-1.7.1.jar` | [plugins/molehunt](plugins/molehunt) |
| Hunger Games | Paper plugin | 1.2.2 | 1.21.11 | Built (1.1.0 on test server) | `PintlandHungerGames-1.2.2.jar` | [plugins/hunger-games](plugins/hunger-games) |
| Quiet Updates | Paper plugin | 1.0.0 | 1.21.11 | Built | `QuietUpdates-1.0.0.jar` | [plugins/quiet-updates](plugins/quiet-updates) |
| Minigames | Paper plugin | 1.0.0 | 1.21.11 | Built | `PintlandMinigames-1.0.0.jar` | [plugins/minigames](plugins/minigames) |
| Minigames hub | Paper plugin | 2.4.0 | 1.21.11 | Built | `PintlandMinigamesHub-2.4.0.jar` | [plugins/minigames-hub](plugins/minigames-hub) |
| Krunker | Paper plugin (minigame) | 1.0.2 | 1.21.11 | Built | `PintlandKrunker-1.0.2.jar` | [plugins/krunker](plugins/krunker) |
| Last Orders | Paper plugin (minigame) | 1.0.0 | 1.21.11 | Bot-tested, needs minigames hub 2.4.0 | `PintlandLastOrders-1.0.0.jar` | [plugins/last-orders](plugins/last-orders) |
| Horror | Paper plugin + resource pack | 1.1.0 | 1.21.11 | Built (pack needs private assets) | `PintlandHorror-1.1.0.jar` | [plugins/horror](plugins/horror) |
| Economy (PintEcon) | Paper plugin + web dashboard | 1.0.0 | 1.21.11 | Built | `PintEcon-1.0.0.jar` | [plugins/economy](plugins/economy) |
| Captain's Log | Paper plugin + Fabric mod | 0.5.2 | 1.21.11 | On test server (needs private assets) | `pintland-log-server` + `pintland-log` jars | [plugin-and-mod/captains-log](plugin-and-mod/captains-log) |
| Title Cards | Paper plugin + Fabric mod | 0.2.0 | 1.21.11 | Built (fonts are private) | `pintland-titles-server` + `pintland-titles` jars | [plugin-and-mod/titles](plugin-and-mod/titles) |
| Region Tool | Paper plugin + Fabric mod | 0.3.0 | 1.21.11 | E2E passed (needs private WgRules.java to build) | `regiontool-server` + `regiontool` jars | [plugin-and-mod/region-tool](plugin-and-mod/region-tool) |
| Pintland Audio | Paper plugin + Electron desktop app | 1.4.0 | 1.21.x | Built and tested, not live | `pintland-audio-1.4.0.jar` + installers | [apps/audio](apps/audio) |
| Low Gravity Snipers | Paper plugin (minigame) | 1.0.1 | 1.21.11 | Bot-tested, needs minigames hub 2.1.0 | `PintlandLowGravity-1.0.1.jar` | [plugins/low-gravity-snipers](plugins/low-gravity-snipers) |
| Zone Wars | Paper plugin (minigame) | 1.0.2 | 1.21.11 | Bot-tested, needs minigames hub 2.1.0 | `PintlandZoneWars-1.0.2.jar` | [plugins/zone-wars](plugins/zone-wars) |
| Murder Mystery | Paper plugin (minigame) | 1.0.1 | 1.21.11 | Bot-tested, needs minigames hub 2.1.0 | `PintlandMurderMystery-1.0.1.jar` | [plugins/murder-mystery](plugins/murder-mystery) |
| Pub Crawl | Paper plugin (minigame) | 1.0.2 | 1.21.11 | Bot-tested, needs minigames hub 2.4.0 | `PintlandPubCrawl-1.0.2.jar` | [plugins/pub-crawl](plugins/pub-crawl) |
| First to Three | Paper plugin (minigame template) | 1.0.0 | 1.21.11 | Built | `PintlandFirstToThree-1.0.0.jar` | [templates/minigame](templates/minigame) |
<!-- project rows end -->

## Building

Each project has its own Gradle wrapper (Java 21+). From inside the project folder:

```powershell
.\gradlew.bat build
```

Jars land in that project's `build/libs/` (multi-project builds: each subproject's `build/libs/`).
Projects in `plugin-and-mod/` build both the Paper plugin and the Fabric client mod.

## Layout

```
plugins/          server-only Paper plugins
plugin-and-mod/   Paper plugin + Fabric client mod
apps/             desktop app and other tools
templates/        starting points for a new Paper plugin and a new minigame
docs/             adding a project, privacy rules, making a minigame
scripts/          privacy scan (run before every commit)
```

## Private assets

Some projects need fonts, sounds or art that can't be published here (third-party licences or
player privacy). Those files are listed in each project's `PRIVATE-ASSETS.md` and must be supplied
locally to build the full version. See [docs/PRIVACY.md](docs/PRIVACY.md).

## Adding a project

See [docs/ADDING-A-PROJECT.md](docs/ADDING-A-PROJECT.md).
