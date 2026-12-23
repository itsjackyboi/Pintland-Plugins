package com.pintland.lastorders.match;

import com.pintland.lastorders.map.Floor;
import com.pintland.minigameshub.api.PlayArea;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** Throws players into the air, but never into a block, off an edge, out of the play area or into anything harmful. */
final class Push {

    /** How far a throw can carry somebody, as a multiple of its speed. Air slows them down by 9% a tick, so never more. */
    private static final double AIR = 11;
    private static final double EDGE = 1.5, STEP = 0.25, DROP = 3;

    private Push() {}

    /** As much of it as is safe. @return false if there was no room at all */
    @SuppressWarnings("deprecation") // what the client says is good enough: the path is checked anyway
    static boolean up(Player p, Vector away, double up, PlayArea area) {
        if (!p.isOnGround() || p.isInWater() || p.isClimbing() || p.isInsideVehicle()) return false;
        for (double part : new double[]{1, 0.6, 0.3, 0}) {
            Vector v = away.clone().multiply(part);
            if (!clear(p.getLocation(), v, up, area)) continue;
            p.setVelocity(v.setY(up));
            return true;
        }
        return false;
    }

    private static boolean nearEdge(Location l, PlayArea area) {
        return !area.contains(l.clone().add(EDGE, 0, 0)) || !area.contains(l.clone().add(-EDGE, 0, 0))
                || !area.contains(l.clone().add(0, 0, EDGE)) || !area.contains(l.clone().add(0, 0, -EDGE));
    }

    private static boolean clear(Location from, Vector v, double up, PlayArea area) {
        double speed = v.length(), reach = speed * AIR, rise = up * up / 0.16 + 0.1;
        Vector way = speed < 0.001 ? new Vector() : v.clone().multiply(1 / speed);
        for (double d = 0; ; d = Math.min(reach, d + STEP)) {
            Location l = from.clone().add(way.clone().multiply(d));
            if (d > 0 && nearEdge(l, area)) return false;
            if (!area.contains(l.clone().add(0, rise, 0))) return false;
            if (l.getWorld().hasCollisionsIn(Floor.body(l).expand(0, 0, 0, 0, rise, 0))) return false;
            if (!Floor.within(l, DROP) || Floor.harmful(l)) return false;
            if (d >= reach) return true;
        }
    }
}
