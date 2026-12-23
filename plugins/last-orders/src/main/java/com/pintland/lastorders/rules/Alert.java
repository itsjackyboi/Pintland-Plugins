package com.pintland.lastorders.rules;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * When everybody is told that somebody is planting or defusing. Starting again and again doesn't repeat it: within the
 * quiet time after somebody's last alert, their next one waits. It still comes if they keep going, so nobody can hide a
 * real plant behind a fake one. No server code.
 */
public final class Alert {

    private final int quiet;
    private final Map<UUID, Integer> last = new HashMap<>();
    private UUID shown;

    /** @param quiet ticks */
    public Alert(int quiet) {
        this.quiet = quiet;
    }

    /** Called every tick for somebody who is at it. @return true if everybody has to be told now */
    public boolean busy(UUID who, int now) {
        if (who.equals(shown)) return false;
        if (shown != null) return false; // somebody else is at it already, and that's on the screen
        Integer before = last.get(who);
        if (before != null && now - before < quiet) return false;
        last.put(who, now);
        shown = who;
        return true;
    }

    /** They stopped. @return true if the alert has to go */
    public boolean stopped(UUID who) {
        if (!who.equals(shown)) return false;
        shown = null;
        return true;
    }

    public void reset() {
        shown = null;
        last.clear();
    }
}
