package com.pintland.molehunt.world;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.TileState;
import org.bukkit.block.data.type.EndPortalFrame;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/**
 * Builds an empty End portal frame (12 frames around a 3x3 hole) and remembers the 21 blocks it replaced
 * in portal.yml, so they can be put back on stop/reset, or on the next startup after a crash.
 */
public final class PortalBuilder {

    private final File file;
    private final Logger log;

    public PortalBuilder(File dataFolder, Logger log) {
        this.file = new File(dataFolder, "portal.yml");
        this.log = log;
    }

    /** Returns null on success, otherwise why the portal wasn't built. */
    public String build(Block center) {
        if (file.isFile()) return "a previous portal hasn't been restored yet";
        List<Block> area = area(center);
        for (Block b : area) {
            // Containers etc. would lose their contents, so refuse rather than risk it.
            if (b.getState(false) instanceof TileState) {
                return "there is a block with stored data (chest, sign...) at "
                        + b.getX() + " " + b.getY() + " " + b.getZ();
            }
        }
        YamlConfiguration y = new YamlConfiguration();
        y.set("world", center.getWorld().getName());
        y.set("x", center.getX());
        y.set("y", center.getY());
        y.set("z", center.getZ());
        y.set("blocks", area.stream().map(b -> b.getBlockData().getAsString()).toList());
        try {
            y.save(file);
        } catch (IOException e) {
            return "couldn't save portal.yml: " + e.getMessage();
        }
        for (Block b : area) {
            int dx = b.getX() - center.getX();
            int dz = b.getZ() - center.getZ();
            BlockFace facing = frameFacing(dx, dz);
            if (facing == null) {
                b.setType(Material.AIR, false);
            } else {
                EndPortalFrame frame = (EndPortalFrame) Material.END_PORTAL_FRAME.createBlockData();
                frame.setFacing(facing);
                frame.setEye(false);
                b.setBlockData(frame, false);
            }
        }
        return null;
    }

    /** Puts the original blocks back. Safe to call when nothing was built. */
    public void restore() {
        if (!file.isFile()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        World world = Bukkit.getWorld(y.getString("world", ""));
        if (world == null) {
            log.warning("Portal world '" + y.getString("world") + "' isn't loaded; portal.yml kept for later.");
            return;
        }
        Block center = world.getBlockAt(y.getInt("x"), y.getInt("y"), y.getInt("z"));
        List<Block> area = area(center);
        List<String> saved = y.getStringList("blocks");
        for (int i = 0; i < area.size() && i < saved.size(); i++) {
            area.get(i).setBlockData(Bukkit.createBlockData(saved.get(i)), false);
        }
        file.delete();
    }

    /** The 5x5 square minus its corners: 12 frame spots plus the 3x3 middle, always in the same order. */
    private static List<Block> area(Block center) {
        List<Block> blocks = new ArrayList<>();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (Math.abs(dx) == 2 && Math.abs(dz) == 2) continue;
                blocks.add(center.getRelative(dx, 0, dz));
            }
        }
        return blocks;
    }

    /** Frames face into the hole. Null = a middle block. */
    private static BlockFace frameFacing(int dx, int dz) {
        if (dz == -2) return BlockFace.SOUTH;
        if (dz == 2) return BlockFace.NORTH;
        if (dx == -2) return BlockFace.EAST;
        if (dx == 2) return BlockFace.WEST;
        return null;
    }
}
