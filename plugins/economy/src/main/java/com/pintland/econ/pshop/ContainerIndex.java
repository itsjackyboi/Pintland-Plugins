package com.pintland.econ.pshop;

import com.pintland.econ.pshop.PlayerShopStore.Container;
import com.pintland.econ.treasury.TreasuryStore.StorageException;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.Inventory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Which container blocks belong to which player shop, kept in memory (main thread). Both halves of a
 * double chest are always registered together, and a double chest's inventory is only counted once.
 */
public final class ContainerIndex {

    /** Containers a shop may use. Shulker boxes are excluded: they can be picked up with their contents. */
    public static final Set<Material> ALLOWED = Set.of(Material.CHEST, Material.TRAPPED_CHEST, Material.BARREL);

    private final PlayerShopStore store;
    private final Logger log;
    private final Map<String, String> byKey = new HashMap<>();
    private final Map<String, List<Container>> byShop = new HashMap<>();

    public ContainerIndex(PlayerShopStore store, Logger log) {
        this.store = store;
        this.log = log;
    }

    public void reload() {
        byKey.clear();
        byShop.clear();
        try {
            for (Container c : store.containers()) {
                byKey.put(c.key(), c.shop());
                byShop.computeIfAbsent(c.shop(), k -> new ArrayList<>()).add(c);
            }
        } catch (StorageException e) {
            log.warning("[PShop] Could not load shop containers: " + e.getMessage());
        }
    }

    public static String key(Location l) {
        return l.getWorld().getName() + ":" + l.getBlockX() + ":" + l.getBlockY() + ":" + l.getBlockZ();
    }

    /** The shop this block's inventory belongs to (either half of a double chest), or null. */
    public String shopAt(Block b) {
        String s = byKey.get(key(b.getLocation()));
        if (s != null || !ALLOWED.contains(b.getType())) {
            return s;
        }
        for (Block half : halves(b)) {
            s = byKey.get(key(half.getLocation()));
            if (s != null) {
                return s;
            }
        }
        return null;
    }

    /** The shop an open inventory belongs to, or null (hoppers, open views...). */
    public String shopOf(Inventory inv) {
        if (inv == null) {
            return null;
        }
        if (inv instanceof DoubleChestInventory d) {
            String s = d.getLeftSide().getLocation() == null ? null : byKey.get(key(d.getLeftSide().getLocation()));
            return s != null ? s : d.getRightSide().getLocation() == null ? null : byKey.get(key(d.getRightSide().getLocation()));
        }
        Location l = inv.getLocation();
        return l == null || l.getWorld() == null ? null : byKey.get(key(l));
    }

    /** True if a registered container is at, or right next to, this block (pistons). */
    public boolean nearShop(Block b) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (byKey.containsKey(b.getWorld().getName() + ":" + (b.getX() + dx) + ":" + (b.getY() + dy) + ":" + (b.getZ() + dz))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** This block and, for a double chest, its other half. */
    public static List<Block> halves(Block b) {
        List<Block> out = new ArrayList<>();
        out.add(b);
        BlockState st = b.getState(false);
        if (st instanceof org.bukkit.block.Container c && c.getInventory() instanceof DoubleChestInventory d) {
            for (Inventory side : List.of(d.getLeftSide(), d.getRightSide())) {
                Location l = side.getLocation();
                if (l != null && !l.getBlock().equals(b)) {
                    out.add(l.getBlock());
                }
            }
        }
        return out;
    }

    /** Registers a block (and its double-chest half) for a shop. False if any part already belongs to a shop. */
    public boolean register(String shop, Block b) throws StorageException {
        List<Block> parts = halves(b);
        for (Block p : parts) {
            if (byKey.containsKey(key(p.getLocation()))) {
                return false;
            }
        }
        for (Block p : parts) {
            store.addContainer(new Container(shop, p.getWorld().getName(), p.getX(), p.getY(), p.getZ()));
        }
        reload();
        return true;
    }

    public void unregister(Block b) throws StorageException {
        for (Block p : halves(b)) {
            store.removeContainer(p.getWorld().getName(), p.getX(), p.getY(), p.getZ());
        }
        reload();
    }

    public int count(String shop) {
        return byShop.getOrDefault(shop, List.of()).size();
    }

    /**
     * The shop's container inventories, each counted once. Containers in unloaded chunks are skipped
     * unless {@code load} is set (only for escrowing a closing shop): a shop never sells from, or
     * loads, a chunk nobody is in.
     */
    public List<Inventory> inventories(String shop, boolean load) {
        Map<String, Inventory> out = new LinkedHashMap<>();
        for (Container c : byShop.getOrDefault(shop, List.of())) {
            World w = Bukkit.getWorld(c.world());
            if (w == null || (!load && !w.isChunkLoaded(c.x() >> 4, c.z() >> 4))) {
                continue;
            }
            Block b = w.getBlockAt(c.x(), c.y(), c.z());
            if (!ALLOWED.contains(b.getType()) || !(b.getState(false) instanceof org.bukkit.block.Container cont)) {
                continue;
            }
            Inventory inv = cont.getInventory();
            String id = inv instanceof DoubleChestInventory d && d.getLeftSide().getLocation() != null
                    ? key(d.getLeftSide().getLocation()) : key(b.getLocation());
            out.putIfAbsent(id, inv);
        }
        return new ArrayList<>(out.values());
    }
}
