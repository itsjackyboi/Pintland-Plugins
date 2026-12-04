package com.pintland.shootordie.game;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.util.EnumSet;
import java.util.Set;

/** Safe-location helpers. */
public final class Spots {

    private static final Set<Material> HAZARDS = EnumSet.of(
            Material.COBWEB, Material.FIRE, Material.SOUL_FIRE, Material.SWEET_BERRY_BUSH, Material.POWDER_SNOW,
            Material.WITHER_ROSE, Material.END_PORTAL, Material.NETHER_PORTAL, Material.END_GATEWAY);
    private static final Set<Material> BAD_FLOOR = EnumSet.of(
            Material.MAGMA_BLOCK, Material.CAMPFIRE, Material.SOUL_CAMPFIRE, Material.CACTUS, Material.POINTED_DRIPSTONE,
            Material.BARRIER);

    private Spots() {}

    static boolean clear(Block b) {
        return b.isPassable() && !b.isLiquid() && !HAZARDS.contains(b.getType());
    }

    /** Solid, non-liquid floor at y-1 with two clear blocks (feet, head) at y and y+1. */
    static boolean standable(World w, int x, int y, int z) {
        if (y - 1 < w.getMinHeight() || y + 1 >= w.getMaxHeight()) return false;
        Block below = w.getBlockAt(x, y - 1, z);
        Material bm = below.getType();
        if (!bm.isSolid() || below.isLiquid() || BAD_FLOOR.contains(bm)) return false;
        return clear(w.getBlockAt(x, y, z)) && clear(w.getBlockAt(x, y + 1, z));
    }

    /** Search up/down from refY. Returns the feet Y, or null. Does NOT load chunks. */
    static Integer surface(World w, int x, int z, int refY, int up, int down) {
        if (!w.isChunkLoaded(x >> 4, z >> 4)) return null;
        for (int y = refY + up; y >= refY - down; y--) {
            if (standable(w, x, y, z)) return y;
        }
        return null;
    }

    /** Nearest standable spot to target (searching vertically first). Loads the chunk if needed. */
    public static Location findNear(Location target, int range) {
        World w = target.getWorld();
        int x = target.getBlockX(), z = target.getBlockZ(), by = target.getBlockY();
        w.getChunkAt(x >> 4, z >> 4); // make sure it's loaded for a player teleport
        for (int d = 0; d <= range; d++) {
            if (standable(w, x, by + d, z)) return at(target, by + d);
            if (d > 0 && standable(w, x, by - d, z)) return at(target, by - d);
        }
        int hy = w.getHighestBlockYAt(x, z) + 1;
        if (standable(w, x, hy, z)) return at(target, hy);
        return target.clone();
    }

    private static Location at(Location t, int y) {
        Location l = t.clone();
        l.setY(y);
        return l;
    }
}
