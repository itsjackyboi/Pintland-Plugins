package com.pintland.krunker.rules;

import java.util.Set;
import java.util.UUID;

/** How a match ended. A draw has no side and no winners. */
public record Outcome(Side side, Set<UUID> winners) {

    public static final Outcome DRAW = new Outcome(null, Set.of());

    public boolean draw() {
        return side == null;
    }
}
