package com.pintland.horror.session;

import com.pintland.horror.HorrorPlugin;
import com.pintland.horror.effects.StaticCurve;
import java.util.List;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/**
 * Works out the nearest killer to every living survivor. Runs as part of the session (not a
 * module) because static, sanity, illusions and ambush scares all read the result.
 *
 * <p>"Nearest" is the closest killer by eye-to-eye distance; killer.static-range-multiplier then
 * scales that distance for the static tiers (above 1, killers are heard from farther away).
 */
public final class ThreatTracker {

    private final HorrorPlugin plugin;
    private StaticCurve curve;

    public ThreatTracker(HorrorPlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        curve = new StaticCurve(StaticCurve.Tuning.from(
                plugin.getConfig().getConfigurationSection("static"),
                plugin.getConfig().getConfigurationSection("heartbeat")));
    }

    public StaticCurve curve() {
        return curve;
    }

    public void update(HorrorSession session) {
        List<Player> killers = session.activeKillers();
        for (Player survivor : session.livingSurvivors()) {
            session.state(survivor.getUniqueId()).threat(nearest(survivor, killers));
        }
    }

    /** Tier boundaries are multiplied by this: above 1, survivors hear killers from farther away. */
    public double rangeMultiplier() {
        return Math.max(0.01, plugin.getConfig().getDouble("killer.static-range-multiplier", 1.0));
    }

    private Threat nearest(Player survivor, List<Player> killers) {
        Location eye = survivor.getEyeLocation();
        Player best = null;
        double bestScaled = Double.POSITIVE_INFINITY;
        double bestDistance = 0;
        for (Player killer : killers) {
            if (!killer.getWorld().equals(survivor.getWorld())) {
                continue;
            }
            double d = killer.getEyeLocation().distance(eye);
            double scaled = d / rangeMultiplier();
            if (scaled < bestScaled) {
                best = killer;
                bestScaled = scaled;
                bestDistance = d;
            }
        }
        Tier tier = best == null ? Tier.NONE : curve.tierFor(bestScaled);
        if (tier == Tier.NONE) {
            return Threat.NONE;
        }
        return new Threat(tier, bestScaled, bestDistance, isBlocked(best.getEyeLocation(), eye, bestDistance),
                best.getUniqueId());
    }

    /** A block raycast from killer to survivor. Passable blocks (grass, open doors) do not count. */
    private static boolean isBlocked(Location from, Location to, double distance) {
        if (distance < 0.5) {
            return false;
        }
        Vector dir = to.toVector().subtract(from.toVector()).normalize();
        RayTraceResult hit = from.getWorld().rayTraceBlocks(from, dir, distance, FluidCollisionMode.NEVER, true);
        return hit != null && hit.getHitBlock() != null;
    }
}
