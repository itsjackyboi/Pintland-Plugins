# QuietUpdates

A small Paper plugin (Java 21, Paper 1.21.x) that stops MagmaGuy's plugins from spamming ops with update chat on join. The messages stay available on demand with `/updatestatus`.

Silenced, for **FreeMinecraftModels**, **BetterStructures** and **ResourcePackManager**:

| Message | Comes from (MagmaCore, shaded into each plugin) |
|---|---|
| `[X] Your version of X is outdated. You can download the latest version from …` | `util/VersionChecker$VersionCheckerEvents.onPlayerJoinEvent` |
| `[X] New update notes are waiting. [VIEW CHANGELOG]` | `nightbreak/NightbreakChangelogManager.onJoin` |

Left alone on purpose: the first-time setup messages ("Initial setup message", "First boot message") and all console logging.

## Install

Drop `QuietUpdates-1.0.0.jar` in `plugins/` and restart. There's no config file.

## Command

| Command | Permission | Default |
|---|---|---|
| `/updatestatus` | `quietupdates.status` | op |

This replays the hidden join listeners for you only. It builds a `PlayerJoinEvent` for you and passes it straight to each saved listener. Other plugins never see it.

- The "outdated" line arrives about **3 seconds** later and the changelog notice about **2 seconds** later. MagmaCore schedules both itself.
- If nothing is outdated, it replies `All MagmaGuy plugins up to date, or no listeners found`.
- A missing plugin, or a MagmaCore layout this plugin no longer recognises, gets a red line saying so instead of an error.
- It only works in game, because it replays join messages to the player who runs it.

## How it works

- Soft-depends on the three plugins. There's no compile-time dependency on them; it uses only the Paper API plus reflection.
- It walks `PlayerJoinEvent.getHandlerList()` and removes registrations that belong to one of the three plugins and whose listener class name **ends with** `.VersionChecker$VersionCheckerEvents` or `.NightbreakChangelogManager`. Matching on the end matters because MagmaCore is relocated per plugin, for example `com.magmaguy.betterstructures.magmacore.util.VersionChecker$VersionCheckerEvents`.
- Only the **join** registration is removed. `NightbreakChangelogManager` also has an `onQuit` handler, which stays registered.
- It keeps each removed `RegisteredListener`, keyed by plugin name, for `/updatestatus`.
- **When it sweeps:** on `ServerLoadEvent`, then **once a second** for the life of the server, at `LOWEST` on every `PlayerJoinEvent`, and when one of the three plugins is enabled (to catch hot-swaps and reloads). Every sweep is idempotent and silent.
  - Why once a second: MagmaCore registers most of these listeners *late*, after its async web checks finish. On the test server, 5 of the 6 weren't registered yet at `ServerLoadEvent`. Bukkit also dispatches each event from a snapshot of its handler list, so removing a listener during a `PlayerJoinEvent` doesn't stop it firing for that same join. With only the join sweep, the first op to join after startup still got the messages.
- At startup it logs one console line saying which listeners were silenced per plugin and which weren't found. It logs as soon as all are found, or after 60 seconds.
- **Fail-safe:** every reflective step is wrapped. An error is logged once at WARNING and never stops other plugins or player joins.

## Checked against

- **MagmaCore** `master` at commit `73fa4c8278c9d4ef881a80fe203d1053c00b4b34` (2026-11-02, `projectVersion` 2.2.0-SNAPSHOT), `core/src/main/java/com/magmaguy/magmacore/`.
- Shaded copies confirmed inside FreeMinecraftModels 2.12.6, BetterStructures 2.7.7 and ResourcePackManager 2.4.6 (Modrinth builds from 2026-10-02) under `com/magmaguy/<plugin>/magmacore/…`.

## Test report

**Setup:** a local Paper 1.21.11 (build 132) server running FreeMinecraftModels 2.12.6, BetterStructures 2.7.7, ResourcePackManager 2.4.6 (older Modrinth builds), WorldEdit 7.4.6 and AxiomPaper 6.0.1. A mineflayer bot (`tools/joinbot.js`) joined and recorded every chat line it received.

| Test | Result |
|---|---|
| Startup console line | ✅ About 4 s after start it logged every listener as silenced, for all three plugins |
| Op joins, first join after a fresh start | ✅ No update or changelog lines. Only the setup/first-boot messages, which are deliberately left alone |
| Op joins again | ✅ Same: silent |
| Non-op runs `/updatestatus` | ✅ Refused. Paper answers "Unknown or incomplete command" because the command is hidden from players without the permission |
| Console runs `/updatestatus` | ✅ Replies that it has to be run in game |
| Earlier build (join-time sweep only) | ❌ The first op join leaked 3 × "New update notes are waiting", which led to the once-a-second sweep |
| **`/updatestatus` replaying the messages** | ⚠️ **Not tested.** Skipped at the owner's request. The replay code compiles, but nobody has watched it print the messages on a live server |
| "Outdated" message on join with no plugin | ⚠️ Never seen on this server, even before silencing. Most likely MagmaCore's version check hadn't finished yet. The silencing still covers it because the listener is removed either way |

**To finish testing by hand:** join as op, run `/updatestatus`, and expect the reply line straight away, the changelog notices about 2 s later and any "outdated" lines about 3 s later.

## Build

```bash
./gradlew build
```

Output: `build/libs/QuietUpdates-1.0.0.jar`.
