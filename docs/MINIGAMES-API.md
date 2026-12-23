# Minigames API v2: making a minigame

[The minigames hub](../plugins/minigames-hub) (`PintlandMinigamesHub`) runs every minigame: it votes, prepares the place,
protects the town and the players, starts the game, keeps score and cleans up. A game is a plugin that
registers itself. Add its jar and restart: it's in the vote. Delete the jar and restart: it's gone. The
hub itself never changes.

**You never write protection, saving or cleanup code.** The table below applies to every game automatically.

## Shared rules

The minigames hub puts these on before your `start` is called and takes them off after the match, however it ends.

| Where | Rule | When |
|---|---|---|
| Towns | Players can't place, break or change any block (buckets, fire, bone meal, tilling, trampling, frames, pots...) | Always |
| Towns | Explosions and fire can't change blocks | Always |
| Towns | Storage stays shut, except containers your game placed with `match.placeBlock` | Always |
| Towns | Doors, gates, trapdoors, buttons and levers work, and are put back afterwards | Always |
| Towns | Match players can't talk to, trade with, rob or hit NPCs, and NPCs can't hurt them | Always |
| Towns | Nobody leaves the town: not by the sides, top or bottom, nor by pearl, trident, mount, portal or command | Always |
| Everywhere | Blocks and entities the match made are removed afterwards | Always |
| Everywhere | Bystanders can't hurt, help or be hurt by match players. They can use NPCs and build as normal | Always |
| Everywhere | Inventory, armour, XP, health, hunger, effects, attributes, game mode, flight, team and location are saved to disk first and given back | Always |
| Everywhere | Creative, flight, god mode and vanish are off for match players | Always |
| Everywhere | Only commands on the config's list work, plus `/minigames` and your `commands()` | Always |
| Everywhere | Match items can't leave the match (no ender chests, shops or giving away) | Always |
| Everywhere | PvP between match players always works, also where a region denies it, and WorldGuard doesn't complain. `match.setPvp(false)` turns it off | Always possible |
| Everywhere | After a crash, the world is put back on startup and each player when they next join | Always |
| Everywhere | Hunger and fall damage | On, unless your game calls `tools.noHungerOrFallDamage()` |
| Wild | Building and breaking | Off, unless your `buildInWild()` returns true |
| Wild | An edge players can't cross | On, unless your `AreaRequest` says you run your own border |

A game can be **stricter** than this, never looser. There's no other limit on what a game can be.

## The quick way: copy the template

[`templates/minigame`](../templates/minigame) is a complete game (first to 3 kills wins) that builds and shows up
in the vote as it is. Copy it to `plugins/<your-game>/`, rename it, and change the game class:

```java
public final class FirstToThree extends SimpleGame {
    public FirstToThree(Plugin plugin) {
        super(plugin, "first_to_three", "First to Three", Material.IRON_SWORD, "The first player with 3 kills wins.");
        players(2, 0);                             // fewest, most (0 = no limit)
        places(GamePlace.TOWN, GamePlace.WILD);
        area(60, 24);                              // size wanted, smallest that will do
        respawnAfter(3);                           // leave out: one life each
        timeLimit(10 * 60);                        // then the highest score wins
    }
    @Override protected void onSpawn(Player p) { tools.kit(p, new ItemStack(Material.STONE_SWORD)); }
    @Override protected void onStart() { for (Player p : alive()) addScore(p, 0); }
    @Override protected void onKill(Player killer, Player victim) {
        addScore(killer, 1);
        if (score(killer) >= 3) win(killer);
    }
}
```

and in the plugin's `onEnable`: `new FirstToThree(this).register();`

`SimpleGame` spreads players out, counts down, handles deaths, respawns, spectators, the sidebar, people leaving,
and ends the match when one player (or team) is left.

| Override | Called |
|---|---|
| `onStart()` | The countdown is over. The only one you must write |
| `goal(player)` | Before the countdown, once per player: their goal in one line, shown under the game's name to them alone. Null (the default) = a plain countdown |
| `onSpawn(player)` | A player enters play: at the start and after each respawn |
| `onKill(killer, victim)` / `onDeath(victim, killer)` | After a death. `killer` can be null in `onDeath` |
| `onLeave(id, player)` | Someone still in the game left it. They still stand where they were, but `alive()` no longer has them. `player` is null if they're offline. The last-one-standing check comes after |
| `onSecond()` / `onTimeUp()` | Every second / when the time limit is reached. The time bar is gone by then, so sudden death can show its own |
| `onFinish()` | The match ended in any way: forget your own state |

Useful inside: `alive()`, `isAlive(p)`, `eliminate(p)`, `score(p)`, `addScore(p, n)`, `makeTeams(n)`, `teamOf(p)`,
`win(players...)`, `match`, and `tools`:

| `tools.` | Does |
|---|---|
| `countdown(seconds, go)` | 5, 4, 3... while everyone stands still |
| `countdown(seconds, name, goal, go)` | The same with the game's name and each player's own goal. Nobody sees another's |
| `timer(seconds, onSecond, onEnd)` | Boss bar that runs down |
| `later(ticks, r)`, `every(ticks, r)`, `listen(listener)` | Tasks and listeners that stop with the match |
| `Handle` | What `timer`, `later` and `every` return. `stop()` ends it early, and takes a timer's bar off the screen |
| `noHungerOrFallDamage()` | Both off for the rest of the match. Call it in `onStart` |
| `Toolkit.pointer(viewer, target)` | "↗ 42 m": which way and how far, from where the viewer looks. Send it in the action bar every few ticks |
| `kit(p, items...)`, `heal(p)` | Items (armour goes on by itself), health |
| `teams(n)` | Random, even teams |
| `teamVoice(teams)` | A voice group for each team, with Simple Voice Chat. Nothing happens without it |
| `spectate(p)`, `respawn(p, seconds, then)` | Watching, and coming back without a real death |
| `respawn(p, ticks, where, subtitle, then)` | The same with your own spot, asked when they come back (null = `safeSpot`), and your own line under the seconds |
| `spots(n)`, `spread()`, `safeSpot(p)` | Starting spots inside the play area |
| `sidebar(title)`, `title(...)`, `sound(...)`, `say(...)` | What players see and hear |
| `onKnockout(handler)` | A lethal hit becomes your handler instead of a death screen |

**Secret roles:** `goal` runs before `onStart`, so deal the roles out on its first call and forget them in `onFinish`.

**Messages:** `Texts.load(plugin)` reads the `messages:` part of your own `config.yml` (MiniMessage), with the jar's
defaults for lines the server's file doesn't have. `texts.send(player, "key", Texts.tag("name", value))`, also `get` and
`actionBar`. A blank message isn't sent.

**Gravity, jump strength and other attributes:** add a modifier with a key of your own. The hub takes it off again,
also after a crash.

All of it is optional: you can implement `Minigame` yourself (next section) and still use `new Toolkit(plugin, match)`.

## The full way: `Minigame`

Everything is called on the main thread. Only `id`, `displayName`, `start` and `stop` are required, but a new game
**must** return `2` from `apiVersion()`.

| Method | Default | Meaning |
|---|---|---|
| `id()` | | Permanent and unique: `a-z 0-9 - _`, at most 32. Stats are stored under it |
| `apiVersion()` | | Return `2` |
| `displayName()`, `description()`, `icon()` | | The vote menu |
| `minPlayers()`, `maxPlayers()` | `2`, `0` | `0` = no limit. Not offered to a group that doesn't fit |
| `places()` | | `TOWN`, `WILD` or both. More than one possible place: players vote |
| `area(options)` | 100, at least 30 | See below |
| `area(town, options)` | `area(options)` | The same per town. Null = this town isn't set up for the game, so it isn't offered |
| `area(town, options, players)` | the ones above | The same by how many people play (1 in a solo test). `town` is null in the wild |
| `wild()` | normal | `new WildRequest(minDistance, newLand)` for a spot far out or in land nobody has seen |
| `buildInWild()` | `false` | Players may build and break in the wild. Never applies in a town |
| `mayPlace(match, player, block, item)` | `false` | Allow single blocks in the wild without `buildInWild`. They're cleaned up for you |
| `optionVotes()` | none | See below |
| `commands()` | none | Your own commands that players need during a match |
| `rejoinSeconds()` | `0` | How long someone who logs off can come back. `-1` = your game keeps their place |
| `playerLeft(match, player, reason)` | `true` | Gone for good: take them out, end the match if too few are left. Return true if they were still in (counts one death) |
| `playerBack(match, player)` | | They're back in time |
| `maxMinutes()` | `0` | Your own time limit. `0` = the hub's (120) |
| `unavailableReason()` | `null` | Why the game can't start right now |
| `start(match)` | | Players stand in the play area, survival mode, empty inventory |
| `stop(match)` | | Cancel your tasks and forget the match. Players are restored for you |

### Play area

`AreaRequest.of(size, minSize)` says how much room you want. It's measured off the main thread, and if it fails the match
is called off before anyone is moved. What you get:

| Where | Shape |
|---|---|
| A play area drawn with the Region Tool | All of it, in any shape: corners cut off, holes, slopes, several floors. `size` is ignored. `minSize` only counts if the area is open to every game; an admin who ticks your game by name has decided. If an option needs more room than your game usually does, that still counts |
| A town from the hub's config (only without play areas) | A square inside the region: `size` if it fits, else the largest that does. Towns smaller than `minSize` aren't offered |
| The wild | A square of `size` |

So never work with a square in a town: ask `area.contains(location)`, take places from `spots()`, `pick(...)` and
`center()`, and use `size()` only for distances. The middle of `bounds()` may lie outside. The hub keeps everyone inside
and shows them the edge.

- `AreaRequest.open(size)`: only a centre and a size, for huge wild areas and games with their own border
- `.ownEdgeInWild()`: scanned, but you run the border in the wild. In a town the town's edge always stays

- `.covering(locations)`: in a town, all of these spots have to be inside, or it isn't offered. Leave out the ones where
  `town.contains(location)` is false: a play area can be redrawn later

**Games with spots that admins set per town** return null from `area(town, options)` until a town is set up, and
`AreaRequest.of(size, minSize).covering(spots)` after that. The hub's `MinigameTowns` service lists the towns:
`getServer().getServicesManager().load(MinigameTowns.class)`, then `all()` or `get(id)`.

`match.area()` then has `center()`, `size()`, `bounds()`, `contains(location)`, `spots()` (all standing spots reachable
on foot), `openSpots()` (room for a chest) and `pick(count, spacing)` (random spread-out spots).

### A picture for the vote

Put a `vote-picture.yml` in the game's `src/main/resources`. No code needed. It's 14 x 8 tiles, one letter per tile:

```yaml
tiles:
  "s": "light_blue_concrete"    # a block texture, as named in the client's textures/block
  "w": "water_still #3F76E4"    # with a colour over it
  "1": "face steve"             # steve, alex, ari, efe, kai, makena, noor, sunny or zuri
rows:
  - "ssssssssssssss"            # 8 of these, from the top down
```

Use textures without see-through parts (no items, leaves or glass): holes show the world behind the screen. The server
can't check texture names, so look at the picture in the game: a wrong one is purple and black. If the file has a
mistake, the log says what, and the general picture is shown.

### Option votes

```java
@Override public List<OptionVote> optionVotes() {
    return List.of(
        new OptionVote("mode", "Mode",
            new OptionVote.Choice("solo", "Everyone for themselves", Material.IRON_SWORD),
            new OptionVote.Choice("teams", "Teams", Material.SHIELD, "Two teams").needs(4)),
        new OptionVote("style", "Style", STYLES));   // STYLES: Choice[]. From a longer list, 2 or 3 are drawn
}
```

Read the result with `match.option("mode")`. Two votes share one pop-up; `.inPopup(2)` moves one to the next pop-up.

### During the match: `MinigameMatch`

```java
match.started();                       // play begins. Call it soon after start, or the match counts as stuck
match.placeBlock(block, data);         // the only way to place blocks: works in towns, put back afterwards
match.removeBlock(block);              // put one back early
match.track(entity);                   // every item, display or mob you spawn
match.teleport(player, location);      // the only way to move players: other teleports are refused
match.openMenu(player, inventory);     // your own menus: others stay shut
match.death(victim, killerOrNull);     // every death, also several per player in respawn games
match.voiceGroup(player, "Red team");  // Simple Voice Chat group. Not for secret teams: others see who is in one
match.release(player);                 // send one player home early
match.end(winners);                    // once. Empty = nobody won
match.abort("reason");                 // instead of end: it couldn't start or broke
```

`match.isPlaying(uuid)`, `isTest()` (solo test: don't end because only one player is left), `place()`, `placeName()`,
`players()` and `onlinePlayers()` tell you the rest. Don't save, clear or restore players, and don't send them
anywhere after `end`. The minigames hub does it.

## Build setup

**A new game** needs the minigames hub, so it uses `depend: [PintlandMinigamesHub]` and compiles against the hub's source. The
template's `build.gradle.kts` already does both.

**A plugin that also works on its own** (MoleHunt, Shoot or Die, Hunger Games) uses `softdepend` and a compile-only copy
of the `api` package in `src/minigamesApi/java/com/pintland/minigameshub/api/`. Copy it again when the API changes.

```kotlin
val minigamesApi: SourceSet by sourceSets.creating
dependencies {
    "minigamesApiCompileOnly"("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    compileOnly(minigamesApi.output)
}
```

Keep every hub type in one class (such as `minigame/MoleHuntMinigame`), touched only when the hub is there:

```java
if (getServer().getPluginManager().isPluginEnabled("PintlandMinigamesHub")) MyMinigame.register(this);
// and in that class:
plugin.getServer().getServicesManager().register(Minigame.class, game, plugin, ServicePriority.Normal);
```

If such a plugin has protection or saving of its own, it must keep quiet in matches the minigames hub runs. Two copies acting
on one event break things.

In both cases the jar must not contain `com/pintland/minigameshub/` classes.

## When something goes wrong

- A game is refused, with the reason in the console and in `/minigames games`, if its id is invalid or already taken
  (the first one keeps it), its player counts make no sense, or it needs a newer API.
- If a game throws, never calls `started()`, or never ends, the match is stopped, everyone and the town are restored,
  and the next vote opens. After two failures in a row the game is switched off and admins are told.

## Test checklist

- [ ] `/minigames games` shows the game as **ready**.
- [ ] `/minigames test <game> [town|wild]` runs it alone, with all shared rules on.
- [ ] With 2 players, `/minigames start` goes through vote, match, results and play again.
- [ ] `/minigames skip`, `/minigames leave` and logging off mid-match: everyone gets everything back.
- [ ] Kill the server process mid-match: after the restart the town is the same and players get their things on joining.
- [ ] Nothing your game spawned is left behind.
