# Game Night API: making a minigame votable

[Game Night](../plugins/game-night) (`PintlandGameNight`) runs the vote → play → results loop. A minigame
joins the vote by registering one object. Game Night needs no change when a game is added.

This page is the contract. MoleHunt (`plugins/molehunt`, package `gamenight`) and Shoot or Die
(`plugins/shoot-or-die`, package `gamenight`) are working examples.

## What Game Night does, and what your game does

| Game Night | Your game |
|---|---|
| Keeps the queue, runs the votes, picks the players | Says who can play (`minPlayers`/`maxPlayers`) and when it can't start (`unavailableReason`) |
| City games: runs the city vote and passes the city (WorldGuard region bounds + centre) | Decides where in the city everyone spawns, and teleports them there |
| Random-spot games: finds one safe spot and teleports everyone there first | Starts from `match.location()` |
| Hands you exactly the players to use | Snapshots, wipes, plays, restores those players. Nobody else |
| Counts wins, kills and deaths | Reports every elimination (`death`), then the result (`end`) |
| After `end`: sends players to the hub and opens the next vote | Must have restored and released every player **before** calling `end` |

## 1. Build setup (compile-only copy of the API)

Copy the three interfaces from `plugins/game-night/src/main/java/com/pintland/gamenight/api/` into
`src/gameNightApi/java/com/pintland/gamenight/api/` of your project, unchanged. They are compiled against
but never packaged: on the server the real classes come from Game Night's jar.

`build.gradle.kts`:

```kotlin
// Game Night API (src/gameNightApi): compiled against but never packaged.
val gameNightApi: SourceSet by sourceSets.creating

dependencies {
    "gameNightApiCompileOnly"("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    compileOnly(gameNightApi.output)
    compileOnly("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
}
```

Keep the `gameNightApi` lines above the main `dependencies` block. Check that your jar has no
`com/pintland/gamenight/` entries: `unzip -l build/libs/<jar> | grep gamenight/api` must print nothing.

`plugin.yml`, so Game Night loads first when it's installed (and your plugin still loads without it):

```yaml
softdepend: [PintlandGameNight]
```

## 2. Register only when Game Night is installed

Put every reference to `com.pintland.gamenight.*` in one class (e.g. `gamenight/HungerGamesGameNight`)
and touch it only behind this check, so your plugin runs fine without Game Night:

```java
// in onEnable(), after your game manager exists
if (getServer().getPluginManager().isPluginEnabled("PintlandGameNight")) {
    com.pintland.hungergames.gamenight.HungerGamesGameNight.register(this, games);
}
```

```java
public static void register(HungerGamesPlugin plugin, GameManager games) {
    plugin.getServer().getServicesManager().register(GameNightGame.class,
            new HungerGamesGameNight(games), plugin, ServicePriority.Normal);
}
```

Bukkit removes the registration when your plugin disables. Don't store Game Night types in fields of
classes that always load.

## 3. Implement `GameNightGame`

Every method is called on the main thread.

| Method | Hunger Games value |
|---|---|
| `id()` | `"hungergames"`: permanent, `a-z 0-9 - _`. Stats are stored under it |
| `displayName()` | `"Hunger Games"` |
| `description()` | 2-3 short plain lines for the vote menu tooltip |
| `icon()` | e.g. `Material.BOW` |
| `minPlayers()` / `maxPlayers()` | e.g. `2` / your spawn-point limit (`0` = no limit) |
| `needsRandomLocation()` | `false` |
| `needsCity()` | **`true`**: players also vote on a city |
| `unavailableReason()` | `null` when you can start now, else e.g. `"a Hunger Games match is already running"` |
| `start(match)` | Start with `match.onlinePlayers()` in `match.city()` (below) |
| `stop(match)` | Stop now and restore everyone (admin `/gn skip`/`/gn stop`, or the 120-minute limit) |

### The city

`match.city()` (a `GameNightCity`) gives you:

- `id()`, `displayName()`, `regionId()`: the config key, the name players saw, the WorldGuard region id
- `world()`
- `bounds()`: the region's block box (`BoundingBox`, max corner exclusive). Use it for chest placement,
  spawn points, and your border (e.g. centre on `bounds().getCenter()`, size = the larger of
  `getWidthX()`/`getWidthZ()`)
- `center()`: a safe standing spot on the highest block at the region's horizontal centre (its chunk is
  already loaded). `match.location()` is the same spot

Game Night does **not** teleport players for city games: put them where your game wants them.

## 4. Report what happens

`GameNightMatch` methods can be called from any thread.

```java
match.death(victimUuid, killerUuidOrNull);   // every elimination, as it happens
match.end(winnerUuids);                      // once, after everyone is restored and released
match.abort("reason");                       // instead of end, if the match couldn't start or broke
```

- **death**: one per elimination. Pass the killer's UUID when a player got the kill (`player.getKiller()`),
  else `null` (fall, mobs, border, lava...). Only UUIDs in `match.players()` count.
- **end**: call it once, **after** you have restored inventories/game modes/locations and released every
  player. Game Night teleports players to the hub as soon as it hears `end`, so anything after that would
  fight it. `winners` = everyone who won (solo game: one UUID; team game: the whole team; nobody: empty).
- **abort**: the start failed (not enough players left, a snapshot couldn't be saved...) or the match
  can't finish. Nothing is recorded and Game Night moves on.
- A player quitting mid-match: handle it as your game normally does. If it counts as an elimination for
  you, report a `death` with `killer = null`.
- After `stop(match)` or once `match.isActive()` is false, reports are ignored. You don't need to guard them.

## 5. Test checklist

- [ ] With Game Night installed, `/gn games` lists your game as **ready**; without it your plugin still loads.
- [ ] The jar contains no `com/pintland/gamenight/api` classes.
- [ ] `/gn next hungergames`, then `/gn start` with 2 players: the city vote shows 3 of the cities in
      `/gn cities`, and the match starts in the winning city.
- [ ] Kill one player: `/gn stats` after the game shows the kill and the death.
- [ ] The match ends: results in chat, players restored by your game and then moved to the hub, next vote opens.
- [ ] `/gn skip` mid-match: your `stop` restores everyone, nothing is recorded.
- [ ] Stop the server mid-match: players are restored on rejoin (your own crash safety).
