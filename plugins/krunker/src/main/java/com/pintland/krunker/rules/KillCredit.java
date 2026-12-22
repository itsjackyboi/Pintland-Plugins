package com.pintland.krunker.rules;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Remembers who hit whom last, so a knock into water or lava still counts as a kill. */
public final class KillCredit {

    public record Hit(UUID attacker, String weapon, long tick) {}

    private final long windowTicks;
    private final Map<UUID, Hit> last = new HashMap<>();

    public KillCredit(long windowTicks) {
        this.windowTicks = windowTicks;
    }

    public void hit(UUID victim, UUID attacker, String weapon, long tick) {
        if (!victim.equals(attacker)) last.put(victim, new Hit(attacker, weapon, tick));
    }

    /** The recent hit that gets the credit, or null. Forgets it either way: each death starts fresh. */
    public Hit take(UUID victim, long tick) {
        Hit hit = last.remove(victim);
        return hit != null && tick - hit.tick() <= windowTicks ? hit : null;
    }

    /** Call when a player leaves: they can't be credited any more. */
    public void forget(UUID player) {
        last.remove(player);
        last.values().removeIf(h -> h.attacker().equals(player));
    }
}
