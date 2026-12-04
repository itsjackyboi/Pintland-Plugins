package com.pintland.shootordie.game;

import java.util.UUID;

/** Told what happens in one match. Used by the Game Night hook; normal arenas have none. */
public interface MatchListener {

    /** A player was eliminated (not when they leave). {@code killer} is the trident holder who got them, or null. */
    void eliminated(UUID victim, UUID killer);

    /**
     * The match is over and every player has been restored and released.
     *
     * @param winner    the last player standing, or null
     * @param completed true if it ran to a win (or no-winner) ending, false if it was stopped or emptied out
     */
    void ended(UUID winner, boolean completed);
}
