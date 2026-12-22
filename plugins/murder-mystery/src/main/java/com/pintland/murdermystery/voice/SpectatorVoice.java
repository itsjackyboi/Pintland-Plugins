package com.pintland.murdermystery.voice;

import java.util.UUID;

/**
 * Puts eliminated players in one hidden voice group so living players can't hear them.
 * {@link #NONE} is used when Simple Voice Chat isn't installed.
 */
public interface SpectatorVoice {

    /** Moves the player into the spectator group now, or as soon as their voice client connects. */
    void add(UUID player);

    /** Takes one player out: they went home before the end. */
    void remove(UUID player);

    /** Takes everyone out of the group and forgets it. */
    void clear();

    SpectatorVoice NONE = new SpectatorVoice() {
        @Override
        public void add(UUID player) {}

        @Override
        public void remove(UUID player) {}

        @Override
        public void clear() {}
    };
}
