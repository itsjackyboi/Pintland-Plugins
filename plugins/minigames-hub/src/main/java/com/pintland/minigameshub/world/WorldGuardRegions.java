package com.pintland.minigameshub.world;

import com.pintland.minigameshub.area.TownShape;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.util.BoundingBox;

import java.lang.reflect.Method;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Reads WorldGuard regions by reflection, so the plugin needs no WorldGuard or WorldEdit classes to build
 * and runs fine without them (cities are then unavailable and the random spot doesn't avoid regions).
 *
 * <p>Same calls as the direct API:
 * <pre>
 *   WorldGuard.getInstance().getPlatform().getRegionContainer().get(BukkitAdapter.adapt(world)).getRegion(id)
 *   WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery()
 *             .getApplicableRegions(BukkitAdapter.adapt(location)).size()
 * </pre>
 */
public final class WorldGuardRegions {

    private final Logger log;
    private boolean initialised;
    private boolean available;

    private Object container;          // RegionContainer
    private Method adaptWorld;         // static BukkitAdapter.adapt(org.bukkit.World)
    private Method adaptLocation;      // static BukkitAdapter.adapt(org.bukkit.Location)
    private Method containerGet;       // RegionContainer#get(weWorld) -> RegionManager
    private Method createQuery;        // RegionContainer#createQuery()

    public WorldGuardRegions(Logger log) {
        this.log = log;
    }

    private synchronized boolean init() {
        if (initialised) return available;
        initialised = true;
        if (!Bukkit.getPluginManager().isPluginEnabled("WorldGuard")) return false;
        try {
            Class<?> wg = Class.forName("com.sk89q.worldguard.WorldGuard");
            Object instance = wg.getMethod("getInstance").invoke(null);
            Object platform = instance.getClass().getMethod("getPlatform").invoke(instance);
            container = platform.getClass().getMethod("getRegionContainer").invoke(platform);
            Class<?> adapter = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter");
            adaptWorld = adapter.getMethod("adapt", World.class);
            adaptLocation = adapter.getMethod("adapt", Location.class);
            Class<?> weWorld = Class.forName("com.sk89q.worldedit.world.World");
            containerGet = findMethod(container.getClass(), "get", weWorld);
            createQuery = container.getClass().getMethod("createQuery");
            available = true;
        } catch (Throwable t) {
            log.log(Level.WARNING, "WorldGuard is installed but its API couldn't be read; cities are unavailable.", t);
        }
        return available;
    }

    public boolean available() {
        return init();
    }

    /** The region's block bounds, or null if WorldGuard, the world or the region is missing. */
    public BoundingBox bounds(World world, String regionId) {
        if (world == null || !init()) return null;
        try {
            Object manager = containerGet.invoke(container, adaptWorld.invoke(null, world));
            if (manager == null) return null;
            Object region = manager.getClass().getMethod("getRegion", String.class).invoke(manager, regionId);
            if (region == null) return null;
            Object min = region.getClass().getMethod("getMinimumPoint").invoke(region);
            Object max = region.getClass().getMethod("getMaximumPoint").invoke(region);
            return new BoundingBox(coord(min, "x"), coord(min, "y"), coord(min, "z"),
                    coord(max, "x") + 1, coord(max, "y") + 1, coord(max, "z") + 1);
        } catch (Throwable t) {
            log.log(Level.FINE, "Couldn't read region " + regionId, t);
            return null;
        }
    }

    /** The region itself, to compare by identity: WorldGuard makes a new object when a region is redrawn. */
    Object region(World world, String regionId) {
        if (world == null || !init()) return null;
        try {
            Object manager = containerGet.invoke(container, adaptWorld.invoke(null, world));
            return manager == null ? null : manager.getClass().getMethod("getRegion", String.class).invoke(manager, regionId);
        } catch (Throwable t) {
            log.log(Level.FINE, "Couldn't read region " + regionId, t);
            return null;
        }
    }

    /** Tells which block columns a region really covers (it may be a polygon). */
    static TownShape.Columns columns(Object region, int y) throws ReflectiveOperationException {
        Method contains = region.getClass().getMethod("contains", int.class, int.class, int.class);
        return (x, z) -> {
            try {
                return (Boolean) contains.invoke(region, x, y, z);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        };
    }

    /** True if the location is inside any WorldGuard region (not counting __global__). False without WorldGuard. */
    public boolean anyRegionAt(Location l) {
        if (!init()) return false;
        try {
            Object query = createQuery.invoke(container);
            Class<?> weLocation = Class.forName("com.sk89q.worldedit.util.Location");
            Method applicable = findMethod(query.getClass(), "getApplicableRegions", weLocation);
            Object set = applicable.invoke(query, adaptLocation.invoke(null, l));
            return ((Number) set.getClass().getMethod("size").invoke(set)).intValue() > 0;
        } catch (Throwable t) {
            log.log(Level.FINE, "Region query failed", t);
            return false;
        }
    }

    /** BlockVector3: x() in WorldEdit 7.3+, getX()/getBlockX() before. */
    private static int coord(Object vector, String axis) throws ReflectiveOperationException {
        String up = axis.toUpperCase();
        for (String name : new String[]{axis, "get" + up, "getBlock" + up}) {
            try {
                return ((Number) vector.getClass().getMethod(name).invoke(vector)).intValue();
            } catch (NoSuchMethodException ignored) {
                // try the next name
            }
        }
        throw new NoSuchMethodException(axis + " on " + vector.getClass());
    }

    private static Method findMethod(Class<?> type, String name, Class<?> param) throws NoSuchMethodException {
        for (Method m : type.getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == 1 && m.getParameterTypes()[0].isAssignableFrom(param)) {
                return m;
            }
        }
        throw new NoSuchMethodException(type.getName() + "#" + name + "(" + param.getName() + ")");
    }
}
