package com.pintland.lastorders.voice;

import java.util.UUID;

/** Hidden voice groups. {@link #NONE} is used when Simple Voice Chat isn't installed. */
public interface TeamVoice {

    /** Moves the player to this group now, or as soon as their voice client connects. */
    void put(UUID player, String group);

    /** Takes one player out: they went home before the end. */
    void remove(UUID player);

    /** Takes everyone out and forgets the groups. */
    void clear();

    TeamVoice NONE = new TeamVoice() {
        @Override
        public void put(UUID player, String group) {}

        @Override
        public void remove(UUID player) {}

        @Override
        public void clear() {}
    };
}
