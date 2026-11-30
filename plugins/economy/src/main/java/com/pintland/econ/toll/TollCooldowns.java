package com.pintland.econ.toll;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Per-player, per-toll cooldowns, kept in memory (they reset on restart; documented
 * in the README). Pure Java so it can be unit-tested without a server.
 */
public final class TollCooldowns {

    /**
     * Even with a 0-minute cooldown, two entries this close together are one crossing:
     * a rider fires both PlayerMoveEvent and VehicleMoveEvent, and a teleport can land
     * on the same tick as a move.
     */
    static final long SAME_CROSSING_MS = 2_000;

    /** player -> (toll name -> epoch millis the cooldown started) */
    private final Map<UUID, Map<String, Long>> started = new HashMap<>();

    /**
     * Called each time a player enters toll {@code tollName}. Returns true if this
     * entry should be charged. It is called BEFORE the charge is attempted, and
     * also for players who then turn out to be unable to pay.
     */
    public boolean shouldCharge(UUID player, String tollName, long now, long cooldownMillis) {
        Map<String, Long> mine = started.computeIfAbsent(player, k -> new HashMap<>());
        Long since = mine.get(tollName);
        if (since != null && now - since < Math.max(cooldownMillis, SAME_CROSSING_MS)) {
            return false;
        }
        // Start the cooldown on every charged entry, paid or not: a broke player pacing the
        // border logs one UNPAID per cooldown, and a rider firing two move events in one tick
        // is only charged once.
        mine.put(tollName, now);
        return true;
    }

    /** Drops cooldowns for a removed toll so a re-created toll with the same name starts fresh. */
    public void forgetToll(String tollName) {
        for (Map<String, Long> mine : started.values()) {
            mine.remove(tollName);
        }
    }

    /** Housekeeping: drop entries older than {@code maxCooldownMillis}. Called periodically. */
    public void prune(long now, long maxCooldownMillis) {
        started.values().forEach(m -> m.values().removeIf(t -> now - t >= maxCooldownMillis));
        started.values().removeIf(Map::isEmpty);
    }
}
