package com.pintland.econ.exchange;

import com.pintland.econ.toll.WorldGuardBridge;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Which booth a player is "at": standing in a booth's WorldGuard region, or having clicked its
 * NPC in the last few minutes and still standing near where they clicked.
 */
public final class BoothLocator {

    private static final long NPC_MEMORY_MS = 5 * 60_000L;

    private record Visit(String booth, Location where, long at) {
    }

    private final BoothRegistry booths;
    private final Supplier<WorldGuardBridge> worldGuard;
    private final Supplier<Integer> radius;
    private final Map<UUID, Visit> visits = new HashMap<>();

    public BoothLocator(BoothRegistry booths, Supplier<WorldGuardBridge> worldGuard, Supplier<Integer> radius) {
        this.booths = booths;
        this.worldGuard = worldGuard;
        this.radius = radius;
    }

    /** Called when a player clicks a booth NPC. */
    public void visited(Player player, Booth booth) {
        visits.put(player.getUniqueId(), new Visit(booth.name(), player.getLocation(), System.currentTimeMillis()));
    }

    public void forget(UUID player) {
        visits.remove(player);
    }

    /** The booth the player is at, or null. */
    public Booth at(Player player) {
        WorldGuardBridge wg = worldGuard.get();
        if (wg != null) {
            Booth b = booths.byRegion(player.getWorld().getName(), wg.regionIdsAt(player.getLocation()));
            if (b != null) {
                return b;
            }
        }
        Visit v = visits.get(player.getUniqueId());
        if (v == null || System.currentTimeMillis() - v.at() > NPC_MEMORY_MS) {
            return null;
        }
        Location here = player.getLocation();
        if (v.where().getWorld() != here.getWorld() || v.where().distanceSquared(here) > (double) radius.get() * radius.get()) {
            return null;
        }
        return booths.get(v.booth());
    }

    /** Is the player at this specific booth? */
    public boolean isAt(Player player, Booth booth) {
        Booth at = at(player);
        return at != null && at.name().equals(booth.name());
    }
}
