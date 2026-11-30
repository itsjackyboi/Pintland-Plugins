# NPCNameHider

Paper 1.21.11 plugin that hides, shows, or hover-hides the nameplates of **every** Citizens NPC with one command.

## Requirements
- Paper 1.21.11, Java 21
- Citizens 2.0.41 or newer (any 1.21.11-compatible build)

## Install
1. Drop `NPCNameHider-1.2.0.jar` into `plugins/` next to `Citizens.jar`.
2. Restart the server (don't use `/reload`).
3. Run `/hidenpcnames`.

If Citizens is missing, Paper refuses to load the plugin (`depend: [Citizens]`). If Citizens is present but failed to enable, NPCNameHider logs an error and disables itself.

## Command
| Command | Effect |
|---|---|
| `/hidenpcnames` or `/hidenpcnames toggle` | Hide names if shown, show them if hidden |
| `/hidenpcnames on` | Hide all NPC names |
| `/hidenpcnames hover` | Hide all NPC names, but show an NPC's name to a player while they look straight at it (within `hover-distance` blocks, default 3) |
| `/hidenpcnames off` | Restore every NPC's original nameplate setting |

From hidden or hover mode, `toggle` goes back to shown. You can switch directly between `on` and `hover`.

Permission: `npcnamehider.use` (default: op). Tab completion suggests `on`, `off`, `toggle`, `hover`.

## How it works
- Hiding sets Citizens' `nameplate-visible` metadata (`NPC.Metadata.NAMEPLATE_VISIBLE`) to `false` on every NPC in the main Citizens registry. No respawn is needed: Citizens re-applies it every tick for mob NPCs, and the plugin forces a packet update so player NPCs (which use a scoreboard team rule) update right away.
- Before hiding, it saves each NPC's original value by UUID (`true`, `false`, `"hover"`, or unset) in `plugins/NPCNameHider/data.yml`. Showing restores that exact value. An unset value is restored as `true`, which is Citizens' default.
- Mob NPCs: Citizens always gives the entity a custom name, and Minecraft shows it when your crosshair is on the mob up close. So while names are hidden, the plugin also clears the mob entity's custom name. Citizens puts it back by itself when the name becomes visible again.
- Hover mode hides names the same way. Every 4 ticks it checks what each online player is looking at (the ray stops at blocks, so you can't see names through walls) and shows that player alone a floating name label above the NPC. Labels are temporary entities that are never saved to the world. NPCs whose name was already hidden before you ran the command never get a label. The check only runs in hover mode.
- NPCs created, copied (`/npc copy`) or spawned while names are hidden are hidden too, and their originals are saved.
- The mode (shown/hidden/hover) and the saved originals survive restarts.
- Hologram lines and NPCs in other plugins' temporary registries are left alone.

## Config
`plugins/NPCNameHider/config.yml` is created on first start:
```yaml
hover-distance: 3.0   # blocks; how far away a player can be while looking at an NPC in hover mode
```
Changes take effect after a restart. Invalid values (0, negative, not a number) fall back to 3.

**Uninstalling:** run `/hidenpcnames off` before removing the plugin. While names are hidden or in hover mode, the `false` value is stored in Citizens' own saves, so the names stay hidden without the plugin.

## Build
```
./gradlew build
```
Output: `build/libs/NPCNameHider-1.2.0.jar`. Needs network access to `repo.papermc.io` and `maven.citizensnpcs.co`.
Dependencies (compileOnly): `io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT` and `net.citizensnpcs:citizensapi:2.0.44-SNAPSHOT` (transitive dependencies excluded).
