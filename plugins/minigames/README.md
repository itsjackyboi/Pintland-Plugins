# PintlandMinigames

Mark arbitrary coordinates as trigger points for web mini games. When a player walks within a point's radius, they get one clickable chat message; clicking it opens the game's URL. Paper 1.21.x, Java 21+. No dependencies beyond Paper.

## Install

1. Build: `./gradlew build` (Windows: `gradlew.bat build`). The jar is `build/libs/PintlandMinigames-1.0.0.jar`.
2. Copy the jar into the server's `plugins/` folder and restart the server.
3. `plugins/PintlandMinigames/config.yml` is created on first start. `games.yml` is created the first time you add a game.

## Commands

All commands need `minigame.admin` (ops by default). Every subcommand and game id tab-completes.

| Command | What it does |
|---|---|
| `/minigame create <id> <url> <display name...>` | Creates a trigger point at your current position (world + x/y/z) with the default radius. |
| `/minigame remove <id>` | Deletes a trigger point. |
| `/minigame list` | Lists all trigger points with location, radius, and a clickable `[url]`. |
| `/minigame setradius <id> <blocks>` | Changes one point's radius (1–128). |
| `/minigame reload` | Re-reads `config.yml` and `games.yml`. |

Rules:
- An `id` is 1–32 characters of `a-z 0-9 - _`. It's the permanent key for the game, so pick it once and keep it.
- The URL must start with `https://`.
- The display name can contain spaces.

## Adding a new game

No code changes and no new build are needed. Either:

**In game:** stand where you want the trigger and run

```
/minigame create whack-a-mole https://yourname.github.io/whack-a-mole/ Whack-a-Mole
```

**Or by hand:** add an entry to `plugins/PintlandMinigames/games.yml` and run `/minigame reload`:

```yaml
games:
  whack-a-mole:
    name: Whack-a-Mole
    url: https://yourname.github.io/whack-a-mole/
    world: world
    x: 120.5
    y: 64.0
    z: -38.5
    radius: 8      # optional, defaults to default-radius
    paid: false    # optional, reserved for the future economy hook
```

Entries with a bad id, a bad URL or no world are skipped, with a warning in the console. Keys this version doesn't know about are kept when the plugin saves the file.

## config.yml

| Key | Default | Meaning |
|---|---|---|
| `default-radius` | `8` | Radius in blocks for new points, and for entries with no `radius`. |
| `cooldown-seconds` | `300` | How long before the same player is invited to the same game again. |
| `check-interval-ticks` | `20` | How often proximity is checked (20 ticks = 1 second). |
| `invite-message` | `<gray>[<white><game></white>]</gray> <green>Click here to play!</green>` | The chat invite, in [MiniMessage](https://docs.advntr.dev/minimessage/format.html) format. `<game>` is the display name. The whole line opens the URL on click and shows it on hover. |

How it behaves:
- **Distance:** 3D distance from the saved point.
- **Invites:** a player gets an invite when they *enter* the radius, not every second while they stay inside. Once they leave, re-entering invites them again only after the cooldown has passed.
- **Cooldowns:** each player has a separate cooldown per game. Cooldowns are kept in memory, so they reset on a server restart.

## Upgrading Minecraft

The versions are in `gradle.properties`:

```properties
paperVersion=1.21.11-R0.1-SNAPSHOT
javaRelease=21
```

Change `paperVersion` to the new Paper API version and run `./gradlew build`. Only raise `javaRelease` if the new Minecraft version needs a newer Java. The code uses only long-stable Paper/Bukkit APIs: plugin.yml commands, the scheduler, YAML config and Adventure.

## Hooks for later (not implemented)

- **Paid games:** there is a `paid` flag on each game. The stub `ProximityTask#canAfford` always returns true; a comment there shows where a Vault `Economy` check would go.
- **Scores on signs (Phase 2):** the `ScoreService` interface (`getTopScores`, `submitScore`) is keyed by game id. It is not wired in. New per-game fields, such as a sign location, can be added to `games.yml` without breaking existing files.
