# Pub Crawl

A minigame for the [minigames hub](../minigames-hub) (Paper 1.21.11, Java 21, vanilla clients). A race along real pubs in
a town, where every drink makes the next stretch harder. 2 to 12 players.

Everyone starts at the same pub and gets the same 3 to 5 random pubs in the same order, but only sees their own next
stop: a sign at the pub, a compass, and an arrow with the distance. Hold right-click for 2 seconds to drink. The last
drink is back at the first pub. The first to finish it wins, and the others get 60 more seconds.

| Drinks | Effect, on top of the ones before |
|---|---|
| 1 | Small pushes sideways |
| 2 | Hiccups: sudden little hops |
| 3 | A wobbly view, in short waves |
| 4 | Stumbles: slow for a moment, then a lurch forward |
| 5 | Everything stronger, and silly lines in chat |

- Left-click a player to shove them, every 5 seconds. Not while they're drinking. Nobody can get hurt.
- Everyone has one glass of water, which clears the effects for 8 seconds.
- `/pubcrawl comfort` swaps the wobbly view for some more stumbles. It's remembered.
- Pushes never send anyone into a block, off an edge, into water or anything harmful, or out of the town. If there's no
  room, nothing happens.

## Setting up a town

The town is a play area drawn with the Region Tool, or a town in the hub's config. Then, with the permission `pubcrawl.admin` (operators have it):

| Command | Does |
|---|---|
| `/pubcrawl add <town> <name>` | Saves the spot where you stand as a pub. With an existing name, moves that pub |
| `/pubcrawl list [town]` | All pubs, and which are skipped and why |
| `/pubcrawl remove <town> <name>` | Removes one |
| `/pubcrawl tp <town> <name>` | Takes you there |

A town is offered once 3 of its pubs can be used. In a drawn play area every pub inside it can be used. In a
town from the config the play area is a square, so in a long, narrow one only the pubs that fit in it together are used. A pub that's blocked, gone or can't be walked to is skipped, and
admins are told. Doors that open by hand are fine, iron doors aren't.

The pubs are in `plugins/PintlandPubCrawl/pubs.yml`, all numbers and messages in `config.yml`. Restart after editing.

With 5 pubs or fewer, the fifth drink is the last one, so its effects are for those who have finished. Set
`opening-drink: true` to also have a drink at the first pub before setting off.

## Build and install

```
gradlew.bat build
```

It compiles against the hub's source in `../minigames-hub`, version 2.1.0 or newer. Put
`build/libs/PintlandPubCrawl-<version>.jar` in the server's `plugins/` folder next to the hub's jar and restart. Try it
alone with `/minigames test pubcrawl`. To remove it, delete the jar and restart.
