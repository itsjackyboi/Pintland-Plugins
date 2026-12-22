# First to Three (minigame starter)

A tiny complete minigame for the Pintland minigames hub (Paper 1.21.11, Java 21): the first player with 3 kills wins.
Copy this folder to `plugins/<your-game>/` to start a new one. It builds and shows up in the vote as it is.

All of the game is in [FirstToThree.java](src/main/java/com/pintland/firsttothree/FirstToThree.java). There is no
protection code in it, because the minigames hub's shared rules cover every game. How it all works:
[docs/MINIGAMES-API.md](../../docs/MINIGAMES-API.md).

## Make it yours

1. Copy the folder to `plugins/<your-game>/`.
2. Rename `firsttothree`, `FirstToThree` and `first-to-three` everywhere (folders, classes, `plugin.yml`,
   `settings.gradle.kts`, the jar name in `build.gradle.kts`).
3. Change the id in the constructor. It's permanent: stats are kept under it.
4. Write your game.

Or fill in [docs/NEW-MINIGAME-PROMPT.md](../../docs/NEW-MINIGAME-PROMPT.md) and let Claude do it.

## Build and install

```
gradlew.bat build
```

Put `build/libs/PintlandFirstToThree-<version>.jar` in the server's `plugins/` folder next to
`PintlandMinigamesHub-<version>.jar` and restart. Try it on your own with `/minigames test first_to_three`.
To remove it, delete the jar and restart.
