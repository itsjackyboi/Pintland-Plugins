# Zone Wars

A minigame for the [minigames hub](../minigames-hub) (Paper 1.21.11, Java 21, vanilla clients). Same gear, tiny zone,
last one standing. 2 to 12 players, in towns and the wild.

- Every round everyone gets the same random loadout. None comes back until all ten have been used.
- The zone starts 60 blocks wide and shrinks to 8 in 90 seconds, in five steps. Each step waits, shows where it's going
  in green, then slides there. After a 20 second last stand it closes completely, so a round always ends.
- Outside the zone you lose health, more with every step. Bows, pearls and doors still work out there.
- First to 3 rounds, or the most after 7. A tie means one more round between the tied players.
- Out means watching until the next round. If the last players die together, the round is played again.

The whole path is worked out before a round starts. Every zone lies inside the one before and inside the play area, and
its ground hangs together, so the last zone can always be walked to.

All numbers, loadouts and messages are in `plugins/PintlandZoneWars/config.yml`. Restart after editing. A loadout with a
mistake in it is left out, and the log says why.

## Build and install

```
gradlew.bat build
```

It compiles against the hub's source in `../minigames-hub`, version 2.1.0 or newer. Put
`build/libs/PintlandZoneWars-<version>.jar` in the server's `plugins/` folder next to the hub's jar and restart.
Try it alone with `/minigames test zonewars`. To remove it, delete the jar and restart.
