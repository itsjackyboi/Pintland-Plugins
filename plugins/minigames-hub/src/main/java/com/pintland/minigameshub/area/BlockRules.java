package com.pintland.minigameshub.area;

import org.bukkit.Material;
import org.bukkit.Tag;

/**
 * What each block type means to someone walking around in survival, worked out once on the main thread
 * so the scan thread only reads plain arrays.
 */
public final class BlockRules {

    private static final byte PASSABLE = 1;    // a player's body can be in it
    private static final byte SUPPORT = 2;     // a player can stand on top of it
    private static final byte CLIMBABLE = 4;   // ladders, vines, scaffolding
    private static final byte WATER = 8;
    private static final byte FULL = 16;       // a full solid cube (a chest can sit on it)
    private static final byte NEAR_STORAGE = 32; // a spawned chest must not touch it (hoppers, chests, redstone readers)

    private final byte[] flags;

    public BlockRules() {
        Material[] all = Material.values();
        flags = new byte[all.length];
        for (Material m : all) {
            if (m.isLegacy() || !m.isBlock()) continue;
            flags[m.ordinal()] = classify(m);
        }
    }

    private static byte classify(Material m) {
        byte f = 0;
        // Doors, trapdoors and gates a hand can open (wood and copper, not iron).
        boolean openable = (Tag.DOORS.isTagged(m) && m != Material.IRON_DOOR)
                || (Tag.TRAPDOORS.isTagged(m) && m != Material.IRON_TRAPDOOR) || Tag.FENCE_GATES.isTagged(m);
        boolean thin = Tag.WOOL_CARPETS.isTagged(m) || m == Material.MOSS_CARPET || m == Material.PALE_MOSS_CARPET
                || m == Material.SNOW || Tag.PRESSURE_PLATES.isTagged(m);
        boolean tall = Tag.FENCES.isTagged(m) || Tag.WALLS.isTagged(m) || Tag.FENCE_GATES.isTagged(m);
        if (!dangerous(m) && (!m.isSolid() || openable || thin)) f |= PASSABLE;
        if (m.isSolid() && !tall && !openable && !thin && !dangerous(m)) f |= SUPPORT;
        if (Tag.CLIMBABLE.isTagged(m)) f |= CLIMBABLE;
        if (m == Material.WATER || m == Material.BUBBLE_COLUMN) f |= WATER;
        if (m.isOccluding() && !storage(m)) f |= FULL;
        if (storage(m) || m == Material.COMPARATOR) f |= NEAR_STORAGE;
        return f;
    }

    private static boolean dangerous(Material m) {
        return switch (m) {
            case LAVA, FIRE, SOUL_FIRE, MAGMA_BLOCK, CAMPFIRE, SOUL_CAMPFIRE, CACTUS, SWEET_BERRY_BUSH,
                 POWDER_SNOW, WITHER_ROSE, POINTED_DRIPSTONE, NETHER_PORTAL, END_PORTAL, END_GATEWAY -> true;
            default -> false;
        };
    }

    /** Anything that holds items. Players can never open these unless the round spawned them. */
    public static boolean storage(Material m) {
        if (Tag.SHULKER_BOXES.isTagged(m)) return true;
        return switch (m) {
            case CHEST, TRAPPED_CHEST, BARREL, HOPPER, DROPPER, DISPENSER, FURNACE, BLAST_FURNACE, SMOKER,
                 BREWING_STAND, CRAFTER, CHISELED_BOOKSHELF, DECORATED_POT, LECTERN, JUKEBOX, ENDER_CHEST,
                 BEACON, CAMPFIRE, SOUL_CAMPFIRE, FLOWER_POT, COMPOSTER -> true;
            default -> false;
        };
    }

    public boolean passable(Material m) {
        return (flags[m.ordinal()] & PASSABLE) != 0;
    }

    public boolean support(Material m) {
        return (flags[m.ordinal()] & SUPPORT) != 0;
    }

    public boolean climbable(Material m) {
        return (flags[m.ordinal()] & CLIMBABLE) != 0;
    }

    public boolean water(Material m) {
        return (flags[m.ordinal()] & WATER) != 0;
    }

    public boolean full(Material m) {
        return (flags[m.ordinal()] & FULL) != 0;
    }

    public boolean nearStorage(Material m) {
        return (flags[m.ordinal()] & NEAR_STORAGE) != 0;
    }
}
