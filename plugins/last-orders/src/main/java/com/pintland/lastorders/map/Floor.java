package com.pintland.lastorders.map;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Openable;
import org.bukkit.util.BoundingBox;

/** What's under and around a pair of feet. */
public final class Floor {

    private Floor() {}

    /** Can somebody stand with their feet in this block, without going through a closed door? */
    public static boolean stand(World w, int x, int y, int z) {
        Block feet = w.getBlockAt(x, y, z), below = w.getBlockAt(x, y - 1, z);
        if (!open(feet) || !open(w.getBlockAt(x, y + 1, z)) || bad(feet.getType()) || bad(below.getType())) return false;
        Material m = below.getType();
        return m.isSolid() && !open(below) && !Tag.FENCES.isTagged(m) && !Tag.WALLS.isTagged(m) && !Tag.FENCE_GATES.isTagged(m);
    }

    /** Can a body be in this block? A door only counts if it stands open now. */
    public static boolean open(Block b) {
        Material m = b.getType();
        if (b.getBlockData() instanceof Openable o && (Tag.DOORS.isTagged(m) || Tag.FENCE_GATES.isTagged(m) || Tag.TRAPDOORS.isTagged(m))) {
            return o.isOpen();
        }
        return b.isPassable() || Tag.WOOL_CARPETS.isTagged(m) || m == Material.MOSS_CARPET || m == Material.PALE_MOSS_CARPET || m == Material.SNOW;
    }

    /** A player's box here, from just above the floor, so carpets and the like don't count. */
    public static BoundingBox body(Location l) {
        return new BoundingBox(l.getX() - 0.3, l.getY() + 0.15, l.getZ() - 0.3, l.getX() + 0.3, l.getY() + 1.8, l.getZ() + 0.3);
    }

    /** Is there something to land on at most this far down? */
    public static boolean within(Location l, double drop) {
        return l.getWorld().hasCollisionsIn(new BoundingBox(l.getX() - 0.3, l.getY() - drop, l.getZ() - 0.3,
                l.getX() + 0.3, l.getY() + 0.1, l.getZ() + 0.3));
    }

    /** Would feet here touch something that hurts, burns, traps or carries them off? */
    public static boolean harmful(Location l) {
        World w = l.getWorld();
        int x = l.getBlockX(), y = (int) Math.floor(l.getY() + 0.1), z = l.getBlockZ();
        for (int d = -2; d <= 1; d++) if (bad(w.getType(x, y + d, z))) return true;
        return false;
    }

    /** Null if a map can use this spot, else what's wrong with it. */
    public static String problem(Location l) {
        if (l.getWorld().hasCollisionsIn(body(l))) return "there's a block in the way";
        if (!within(l, 0.3)) return "there's no floor right under your feet";
        return harmful(l) ? "it isn't safe to stand there" : null;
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
