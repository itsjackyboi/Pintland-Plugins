# Murder Mystery

A minigame for the [minigames hub](../minigames-hub) (Paper 1.21.11, Java 21, vanilla clients). One murderer, one
sheriff, and everyone else. 4 to 12 players, in towns.

- **Murderer** (two from 9 players on, who know each other): the knife kills in one hit, and can be thrown every 8
  seconds. In the last minute an arrow shows roughly where the nearest player is.
- **Sheriff**: the bow kills in one hit, with a new arrow 5 seconds after a shot. If the sheriff dies or leaves, the bow
  lies there with a faint sparkle. Anyone but a murderer can pick it up.
- **Innocents**: 10 gold buys a bow with one arrow. The murderer can pick up gold too, so that it gives nothing away.
- Whoever shoots an innocent dies as well.
- The innocents win when every murderer is gone, or after 5 minutes. The dead win with their side.

Roles are random, but whoever hasn't been murderer or sheriff lately is more likely to be picked.

## Nothing gives a role away

Kills make no sound and aren't announced. The tab list hides the other players, because the dead would be grey in it.
Nothing about roles is logged or shown to admins. The dead can only talk to each other, in chat and, with
Simple Voice Chat, in a voice group of their own. Whoever leaves the match can't reach the living until it's over.
The end screen tells who was what and who killed whom.

All numbers and messages are in `plugins/PintlandMurderMystery/config.yml`. Restart after editing.

## Build and install

```
gradlew.bat build
```

It compiles against the hub's source in `../minigames-hub`, version 2.1.0 or newer. Put
`build/libs/PintlandMurderMystery-<version>.jar` in the server's `plugins/` folder next to the hub's jar and restart.
Try it alone with `/minigames test murdermystery`: every test gives you the next role. To remove it, delete the jar and
restart.
