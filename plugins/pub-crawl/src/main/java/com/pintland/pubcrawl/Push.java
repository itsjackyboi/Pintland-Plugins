package com.pintland.pubcrawl;

import com.pintland.minigameshub.api.PlayArea;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** Moves players a little, but never into a block, off an edge, out of the town or into anything harmful. */
final class Push {

    /** How far a push carries somebody, as a multiple of its speed: friction on the ground, and next to none in the air. */
    private static final double GROUND = 2.2, AIR = 7;
    private static final double EDGE = 1.5, STEP = 0.25;

    private Push() {}

    /**
     * Adds to how they already move, as much of it as is safe.
     *
     * @param motion how they move now. The server has to send it along, or they'd stop dead
     * @param up     more than 0 = a hop
     * @return false if there was no room, and nothing happened
     */
    static boolean push(Player p, Vector motion, Vector add, double up, PlayArea area) {
        if (!steady(p)) return false;
        for (double part : new double[]{1, 0.6, 0.3}) {
            Vector v = motion.clone().add(add.clone().multiply(part));
            if (!clear(p, v, up, area)) {
                if (add.isZero()) return false;
                continue;
            }
            p.setVelocity(v.setY(up > 0 ? up : p.getVelocity().getY()));
            return true;
        }
        return false;
    }

    /** On their own two feet: not in the air, in water, on a ladder or riding something. */
    @SuppressWarnings("deprecation") // what the client says is good enough: the path is checked anyway
    private static boolean steady(Player p) {
        return p.isOnGround() && !p.isInWater() && !p.isClimbing() && !p.isInsideVehicle();
    }

    private static boolean nearEdge(Location l, PlayArea area) {
        return !area.contains(l.clone().add(EDGE, 0, 0)) || !area.contains(l.clone().add(-EDGE, 0, 0))
                || !area.contains(l.clone().add(0, 0, EDGE)) || !area.contains(l.clone().add(0, 0, -EDGE));
    }

    private static boolean clear(Player p, Vector v, double up, PlayArea area) {
        double speed = Math.hypot(v.getX(), v.getZ()), reach = speed * (up > 0 ? AIR : GROUND) + 0.3;
        double rise = up > 0 ? up * up / 0.16 + 0.1 : 0;
        Vector way = speed < 0.001 ? new Vector() : new Vector(v.getX() / speed, 0, v.getZ() / speed);
        Location from = p.getLocation();
        for (double d = 0; ; d = Math.min(reach, d + STEP)) {
            Location l = from.clone().add(way.clone().multiply(d));
            if (d > 0 && nearEdge(l, area)) return false;
            if (l.getWorld().hasCollisionsIn(Ground.body(l).expand(0, 0, 0, 0, rise, 0))) return false;
            if (!Ground.floorWithin(l, 1.1) || Ground.harmful(l)) return false;
            if (d >= reach || speed < 0.001) return true;
        }
    }
}
