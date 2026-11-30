package com.pintland.econ.toll;

import com.sk89q.worldedit.IncompleteRegionException;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.RegionContainer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * The only class that touches WorldGuard/WorldEdit. Constructed only after both
 * are confirmed enabled (FastAsyncWorldEdit provides the same WorldEdit API).
 */
public final class WorldGuardBridge {

    private RegionContainer container() {
        return WorldGuard.getInstance().getPlatform().getRegionContainer();
    }

    /** Lowercase ids of every WG region containing this location (uses WG's query cache). */
    public Set<String> regionIdsAt(Location loc) {
        ApplicableRegionSet set = container().createQuery().getApplicableRegions(BukkitAdapter.adapt(loc));
        Set<String> ids = new HashSet<>();
        for (ProtectedRegion r : set) {
            ids.add(r.getId().toLowerCase(Locale.ROOT));
        }
        return ids;
    }

    public boolean regionExists(String worldName, String regionId) {
        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            return false;
        }
        RegionManager rm = container().get(BukkitAdapter.adapt(world));
        return rm != null && rm.hasRegion(regionId);
    }

    /**
     * Creates a cuboid WG region from the player's current WorldEdit selection. With
     * {@code fullHeight} the region spans the whole world height, so it can't be flown
     * over or tunnelled under. Returns the world name; throws with a player-readable message.
     */
    public String createFromSelection(Player player, String regionId, boolean fullHeight) throws BridgeException {
        com.sk89q.worldedit.entity.Player wePlayer = BukkitAdapter.adapt(player);
        LocalSession session = WorldEdit.getInstance().getSessionManager().get(wePlayer);
        com.sk89q.worldedit.world.World weWorld = session.getSelectionWorld();
        if (weWorld == null) {
            throw new BridgeException("You have no WorldEdit selection. Use //wand or //pos1 + //pos2 first.");
        }
        Region selection;
        try {
            selection = session.getSelection(weWorld);
        } catch (IncompleteRegionException e) {
            throw new BridgeException("Your WorldEdit selection is incomplete. Set both //pos1 and //pos2.");
        }
        if (!(selection instanceof CuboidRegion)) {
            throw new BridgeException("Only cuboid selections are supported. Run //sel cuboid and select again.");
        }
        RegionManager rm = container().get(weWorld);
        if (rm == null) {
            throw new BridgeException("WorldGuard regions are disabled in world " + weWorld.getName() + ".");
        }
        if (rm.hasRegion(regionId)) {
            throw new BridgeException("A WorldGuard region named " + regionId + " already exists.");
        }
        BlockVector3 min = selection.getMinimumPoint();
        BlockVector3 max = selection.getMaximumPoint();
        World bukkitWorld = BukkitAdapter.adapt(weWorld);
        if (fullHeight && bukkitWorld != null) {
            min = BlockVector3.at(min.getBlockX(), bukkitWorld.getMinHeight(), min.getBlockZ());
            max = BlockVector3.at(max.getBlockX(), bukkitWorld.getMaxHeight() - 1, max.getBlockZ());
        }
        rm.addRegion(new ProtectedCuboidRegion(regionId, min, max));
        save(rm);
        return weWorld.getName();
    }

    /**
     * Makes a shop lot work inside a protected town. WorldGuard requires a player to be a member of
     * EVERY region at the highest priority to build, so a lot at the same priority as the town region
     * around it would lock its own owner out. With {@code adjust} (a region PintEcon created) the lot is
     * raised above every overlapping region and gets use: allow, so customers can open its doors and
     * press its buttons (chests stay owner-only). Without it (a linked staff region) nothing is changed
     * and a warning is returned instead. Returns null when all is well.
     */
    public String prepareLot(String worldName, String regionId, boolean adjust) throws BridgeException {
        World world = Bukkit.getWorld(worldName);
        RegionManager rm = world == null ? null : container().get(BukkitAdapter.adapt(world));
        ProtectedRegion r = rm == null ? null : rm.getRegion(regionId);
        if (r == null) {
            throw new BridgeException("WorldGuard region " + regionId + " not found in " + worldName + ".");
        }
        int highest = Integer.MIN_VALUE;
        for (ProtectedRegion other : rm.getApplicableRegions(r)) {
            if (!other.getId().equalsIgnoreCase(r.getId())) {
                highest = Math.max(highest, other.getPriority());
            }
        }
        if (!adjust) {
            return highest != Integer.MIN_VALUE && r.getPriority() <= highest
                    ? "Region " + regionId + " has priority " + r.getPriority() + " but overlaps a region with priority "
                    + highest + ": the owner won't be able to build. Run /rg setpriority " + regionId + " " + (highest + 1)
                    + " and consider /rg flag " + regionId + " use allow."
                    : null;
        }
        if (highest != Integer.MIN_VALUE && r.getPriority() <= highest) {
            r.setPriority(highest + 1);
        }
        r.setFlag(com.sk89q.worldguard.protection.flags.Flags.USE,
                com.sk89q.worldguard.protection.flags.StateFlag.State.ALLOW);
        save(rm);
        return null;
    }

    /** Adds (or removes) a player as a member of a region, so they can build in their shop lot. */
    public void setMember(String worldName, String regionId, java.util.UUID player, boolean member) throws BridgeException {
        World world = Bukkit.getWorld(worldName);
        RegionManager rm = world == null ? null : container().get(BukkitAdapter.adapt(world));
        ProtectedRegion r = rm == null ? null : rm.getRegion(regionId);
        if (r == null) {
            throw new BridgeException("WorldGuard region " + regionId + " not found in " + worldName + ".");
        }
        if (member) {
            r.getMembers().addPlayer(player);
        } else {
            r.getMembers().removePlayer(player);
        }
        save(rm);
    }

    /** Deletes a region PintEcon created. Missing regions are ignored. */
    public void removeRegion(String worldName, String regionId) throws BridgeException {
        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            return;
        }
        RegionManager rm = container().get(BukkitAdapter.adapt(world));
        if (rm != null && rm.hasRegion(regionId)) {
            rm.removeRegion(regionId);
            save(rm);
        }
    }

    private static void save(RegionManager rm) throws BridgeException {
        try {
            rm.saveChanges();
        } catch (Exception e) {
            throw new BridgeException("WorldGuard could not save regions: " + e.getMessage());
        }
    }

    public static final class BridgeException extends Exception {
        public BridgeException(String message) {
            super(message);
        }
    }
}
