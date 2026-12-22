# Play areas: the interface for other plugins

Pintland Region Tool 0.3.0 and newer keeps **play areas** (arenas): the exact shapes our minigames are played
in, drawn in the game. This page is for plugins that want to use them, such as the minigames hub.

- A play area has nothing to do with WorldGuard. It is not a region, and changing or deleting a region never
  changes a play area, not even one that was copied from that region.
- The interface is three small types in the package `com.pintland.regiontool.api`. They use only Java's and
  Bukkit's own types.
- Things may be added later. Nothing is ever taken away or changed. `ArenaService.apiVersion()` goes up when
  something is added; this page describes **1**.

## Getting it

In your `plugin.yml`, so the region tool starts first when it is there:

```yaml
softdepend: [PintlandRegionTool]
```

(The region tool deliberately has no softdepend on the hub: both ways round would be a loop.)

Compile against the plugin's jar, or against a copy of the three files in
`regiontool-server/src/main/java/com/pintland/regiontool/api/`. **Don't put those classes in your own jar.** The
server has to use the region tool's own, or Bukkit won't recognise them as the same.

```java
private ArenaService arenas; // null without the region tool

@Override
public void onEnable() {
    if (getServer().getPluginManager().isPluginEnabled("PintlandRegionTool")) {
        arenas = getServer().getServicesManager().load(ArenaService.class);
        getServer().getPluginManager().registerEvents(new ArenaListener(), this);
    }
}
```

Keep everything that mentions these types in classes that are only used when the plugin is there (like
`ArenaListener` above), so your plugin still loads without it. An older region tool (0.2.x) has no such classes
either: check `isPluginEnabled` and catch `NoClassDefFoundError`, or look at the version.

## `ArenaService`

| Method | What it gives |
| --- | --- |
| `int apiVersion()` | 1 |
| `List<Arena> all()` | Every play area in every world, **also the ones switched off**. Sorted by town, the full town first, then by name; those without a town last. |
| `Arena get(String id)` | The one with this id as it is now, or null |

Safe to call from any thread.

## `Arena`

| Method | What it gives |
| --- | --- |
| `String id()` | Permanent and unique on the whole server. Only `a-z 0-9 _ -`, at most 40 characters. Renaming never changes it, and the id of a deleted one is never given to another. Safe to save your own data under. |
| `String name()` | The name for players, plain text, at most 40 characters |
| `String town()` | The town it is grouped under, or null |
| `boolean fullTown()` | True for the one arena that is the whole of that town |
| `String worldName()` | The name of its world. It can hold spaces, quotes and brackets. |
| `World world()` | The world, or null while it isn't loaded. Main thread. |
| `boolean enabled()` | Switched on |
| `boolean allGames()` | Every game may use it, also games installed later |
| `Set<String> games()` | The game ids that are ticked. Empty when `allGames()`, and also empty when nothing is ticked, so use `allows`. |
| `boolean allows(String gameId)` | Whether this game may use it. Doesn't look at `enabled()`. |
| `BoundingBox bounds()` | The box round it: lowest corner inclusive, highest corner exclusive, like `BoundingBox.of(block, block)` |
| `boolean contains(int x, int y, int z)` | Whether this block is inside, exactly: all parts, sloping floors and ceilings, and what is cut out |
| `boolean contains(Location l)` | The same, and it has to be in the arena's world. Main thread. |
| `int[] column(int x, int z)` | The floors and ceilings of one column, lowest first: `{low, high, low, high, ...}`, both inclusive. Empty outside the shape. |

**An arena you hold never changes.** After an edit the service hands out a new object; the one you already have
keeps its old shape, name and games. So take one at the start of a match and use it until the end.

**Threads and speed.** Everything except `world()` and `contains(Location)` may be called from any thread. The
first question in a 16 by 16 tile works out that tile; after that every question is a lookup, however many
corners the shape has. The arena doesn't look at blocks in the world.

**Finding a place to stand.** The main world is about 4000 blocks tall, so don't walk through every height.
Ask for the column and only look inside its stretches:

```java
int[] c = arena.column(x, z);
for (int i = 0; i < c.length; i += 2) {
    int lowest = c[i], highest = c[i + 1];
    // look for solid ground with air above between these two
}
```

An arena can have several stretches in one column (streets above, a cellar below), and it can be much taller than
the town: one copied from a region usually runs from the bottom of the world to the top. Don't work out its
"middle" from `bounds()`; look for real ground.

Whether an arena is big enough or suits a game is up to the hub and the game. The tool only warns the person
drawing it.

## `ArenasChangedEvent`

Fired on the main thread after play areas were added, changed, switched on or off, deleted, restored or reloaded.
The service already has the new ones by then. `ids()` says which; for a deleted one, `get(id)` is null.

```java
@EventHandler
public void onChange(ArenasChangedEvent e) {
    // refresh the list for the next vote; running matches keep the arena they hold
}
```

It is not fired when the server starts.

## The games in the tick list

Each time somebody opens the Play areas panel, the region tool asks Bukkit's services manager for everything
registered under the class named `com.pintland.minigameshub.api.Minigame`, and calls `id()` and `displayName()` on
each. Both must give a `String`; an id may hold `a-z 0-9 _ -`. Nothing else of the hub is used. A ticked game that
isn't installed right now stays ticked.

## The file

`plugins/PintlandRegionTool/arenas.json`. Read it for debugging if you like, but use the interface in code: the
file's layout may change.

```json
{
  "format": 1,
  "worlds": {
    "world": [
      {
        "id": "example_town",
        "name": "Example Town",
        "town": "Example Town",
        "full": true,
        "parts": [ { "kind": "polygon", "...": "one outline with its heights" } ],
        "cuts": [ { "kind": "polygon", "...": "a shape cut out of it" } ],
        "games": ["some_game"],
        "enabled": true
      }
    ]
  },
  "deleted": [],
  "usedIds": ["example_town"]
}
```

- No `games` means every game. An empty list means none.
- `cuts` are copies of shapes, never region names.
- `usedIds` holds every id ever given out, so none is used twice. Don't remove any.
- It is written to a temporary file first and then swapped in, and the version before is kept as `arenas.json.bak`.
  A file with a mistake in it is never written over: the plugin says so in the log and refuses changes until it
  is repaired and `/regiontool reload` is run.
