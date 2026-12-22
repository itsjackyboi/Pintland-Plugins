# Low Gravity Snipers

A minigame for the [minigames hub](../minigames-hub) (Paper 1.21.11, Java 21, vanilla clients). Everyone jumps about
8 blocks high, drifts through the air and snipes from the rooftops. 2 to 12 players, in towns and the wild.

- A full-draw arrow kills. Weaker shots take half your health, and health doesn't come back by itself.
- First to 15 kills, or the most after 5 minutes. A tie goes to sudden death: the next kill wins.
- Back 2 seconds after a death, and safe for 2 more or until you shoot.
- Punches do no damage but throw people back.
- Stay within 8 blocks of one spot for 15 seconds and you glow. After 15 more you're moved to another spot, which also
  gets out anyone who is stuck.

All numbers and messages are in `plugins/PintlandLowGravity/config.yml`. Restart after editing.

## Build and install

```
gradlew.bat build
```

It compiles against the hub's source in `../minigames-hub`, version 2.1.0 or newer. Put
`build/libs/PintlandLowGravity-<version>.jar` in the server's `plugins/` folder next to the hub's jar and restart.
Try it alone with `/minigames test lowgravity`. To remove it, delete the jar and restart.
