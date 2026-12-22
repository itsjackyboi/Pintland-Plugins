package com.pintland.pubcrawl;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.util.BoundingBox;

/** What's under and around a pair of feet. */
final class Ground {

    private Ground() {}

    /** A player's box here, from just above the floor, so carpets and the like don't count. */
    static BoundingBox body(Location l) {
        return new BoundingBox(l.getX() - 0.3, l.getY() + 0.15, l.getZ() - 0.3, l.getX() + 0.3, l.getY() + 1.8, l.getZ() + 0.3);
    }

    /** Is there something to stand on right under the feet? */
    static boolean standing(Location l) {
        return floorWithin(l, 0.3);
    }

    /** Is there something to land on at most this far down? */
    static boolean floorWithin(Location l, double drop) {
        return l.getWorld().hasCollisionsIn(new BoundingBox(l.getX() - 0.3, l.getY() - drop, l.getZ() - 0.3,
                l.getX() + 0.3, l.getY() + 0.1, l.getZ() + 0.3));
    }

    /** Would feet here, or a step lower, touch something that hurts, burns, traps or carries them off? */
    static boolean harmful(Location l) {
        World w = l.getWorld();
        for (double dx = -0.3; dx <= 0.3; dx += 0.6) {
            for (double dz = -0.3; dz <= 0.3; dz += 0.6) {
                int x = (int) Math.floor(l.getX() + dx), z = (int) Math.floor(l.getZ() + dz), y = (int) Math.floor(l.getY() + 0.1);
                for (int d = -2; d <= 1; d++) if (bad(w.getType(x, y + d, z))) return true;
            }
        }
        return false;
    }

    private static boolean bad(Material m) {
        if (Tag.FIRE.isTagged(m) || Tag.CAMPFIRES.isTagged(m)) return true;
        return switch (m) {
            case LAVA, MAGMA_BLOCK, CACTUS, SWEET_BERRY_BUSH, WITHER_ROSE, POWDER_SNOW, POINTED_DRIPSTONE, COBWEB,
                 NETHER_PORTAL, END_PORTAL, END_GATEWAY, WATER, BUBBLE_COLUMN -> true;
            default -> false;
        };
    }
}
