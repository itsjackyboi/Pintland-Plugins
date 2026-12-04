# Game Night API (compile-only copy)

These three interfaces are an exact copy of `plugins/game-night/src/main/java/com/pintland/gamenight/api/`.
They are only compiled against and are **not** packaged in this plugin's jar: on the server the real
classes come from the Game Night plugin. If Game Night is not installed, the hook in
`com.pintland.shootordie.gamenight` is never loaded and Shoot or Die works on its own.

When the Game Night API changes, copy the files again (they must stay identical).
