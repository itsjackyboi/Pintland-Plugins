package com.pintland.molehunt.game;

import java.util.Set;
import java.util.UUID;

/**
 * Told what happens in a game started by another plugin (Game Night) through
 * {@link GameManager#startExternal}. Called on the main thread.
 */
public interface ExternalListener {

    /** A roster player was eliminated. {@code killer} is the roster player who killed them, or null. */
    void death(UUID victim, UUID killer);

    /** The game was won and every player has been restored. {@code winners} = the whole winning side. */
    void finished(Set<UUID> winners);

    /** The game was stopped or its start was cancelled before anyone won. Everyone has been restored. */
    void aborted(String reason);
}
