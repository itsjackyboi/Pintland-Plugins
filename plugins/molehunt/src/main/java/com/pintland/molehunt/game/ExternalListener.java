package com.pintland.molehunt.game;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.Set;
import java.util.UUID;

/**
 * Another plugin (the minigames hub) that runs a game through {@link GameManager#startExternal}. It saves and restores the
 * players, so MoleHunt takes no snapshots of its own. Called on the main thread.
 */
public interface ExternalListener {

    boolean teleport(Player player, Location to);

    /** Everyone has their role: the game is on. */
    void started();

    /** Couldn't be brought into the game: send them home. */
    void release(UUID player);

    /** A roster player was eliminated. {@code killer} is the roster player who killed them, or null. */
    void death(UUID victim, UUID killer);

    /** The game was won. {@code winners} = the whole winning side. */
    void finished(Set<UUID> winners);

    /** The game was stopped or its start was cancelled before anyone won. */
    void aborted(String reason);
}
