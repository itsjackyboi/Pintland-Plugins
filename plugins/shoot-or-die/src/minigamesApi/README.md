# The minigames hub API (compile-only copy)

These three interfaces are an exact copy of `plugins/minigames-hub/src/main/java/com/pintland/minigameshub/api/`.
They are only compiled against and are **not** packaged in this plugin's jar: on the server the real
classes come from the minigames hub plugin. If the minigames hub is not installed, the hook in
`com.pintland.shootordie.minigame` is never loaded and Shoot or Die works on its own.

When the minigames hub API changes, copy the files again (they must stay identical).
