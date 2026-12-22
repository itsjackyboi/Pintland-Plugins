package com.pintland.krunker.rules;

import java.util.UUID;

/** Whoever scores together: one player in a solo mode, or a whole team. */
public sealed interface Side {

    record Solo(UUID player) implements Side {}

    enum Team implements Side {
        RED, BLUE;

        public Team other() {
            return this == RED ? BLUE : RED;
        }
    }
}
