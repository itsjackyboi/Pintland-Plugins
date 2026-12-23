package com.pintland.minigameshub.voice;

import java.util.UUID;

/** Voice groups for a match. {@link #NONE} is used when Simple Voice Chat isn't installed. */
public interface MatchVoice {

    /** Moves the player to the group with this name now, or as soon as their voice client connects. */
    void put(UUID player, String group);

    /** Out of the match's group. {@code back}: and into the one they were in before, if any. */
    void remove(UUID player, boolean back);

    MatchVoice NONE = new MatchVoice() {
        @Override
        public void put(UUID player, String group) {}

        @Override
        public void remove(UUID player, boolean back) {}
    };
}
