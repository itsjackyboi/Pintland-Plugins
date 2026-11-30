package gg.pintland.audio;

import java.lang.reflect.Method;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Location;

/**
 * Talks to WorldGuard entirely by reflection, so the plugin needs no WorldGuard
 * (or WorldEdit) classes at compile time and does not shade them — WorldGuard is
 * provided by the server at runtime, exactly as intended.
 *
 * <p>Mirrors the direct API call chain:
 * <pre>
 *   WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery()
 *             .getApplicableRegions(BukkitAdapter.adapt(location))
 * </pre>
 * Handles are resolved lazily on first use (so WorldGuard is fully loaded) and
 * cached. If WorldGuard is missing or its API is incompatible, region resolution
 * degrades to {@code "default"} (silence) and logs once instead of throwing.
 */
final class WorldGuardBridge {

    private final Logger logger;

    private volatile boolean initialised;
    private boolean available;
    private boolean warned;

    private Method mGetInstance;      // static WorldGuard.getInstance()
    private Method mGetPlatform;      // WorldGuard#getPlatform()
    private Method mGetRegionContainer; // WorldGuardPlatform#getRegionContainer()
    private Method mCreateQuery;      // RegionContainer#createQuery()
    private Method mAdapt;            // static BukkitAdapter.adapt(org.bukkit.Location)
    private Method mGetApplicableRegions; // RegionQuery#getApplicableRegions(weLocation)
    private Method mGetId;            // ProtectedRegion#getId()
    private Method mGetPriority;      // ProtectedRegion#getPriority()
    private Method mGetLoaded;        // RegionContainer#getLoaded()
    private Object regionContainer;

    WorldGuardBridge(Logger logger) {
        this.logger = logger;
    }

    private synchronized void init() {
        if (initialised) return;
        initialised = true;
        try {
            Class<?> worldGuard = Class.forName("com.sk89q.worldguard.WorldGuard");
            mGetInstance = worldGuard.getMethod("getInstance");
            Object instance = mGetInstance.invoke(null);

            mGetPlatform = instance.getClass().getMethod("getPlatform");
            Object platform = mGetPlatform.invoke(instance);

            mGetRegionContainer = platform.getClass().getMethod("getRegionContainer");
            Object container = mGetRegionContainer.invoke(platform);

            mCreateQuery = container.getClass().getMethod("createQuery");
            Object query = mCreateQuery.invoke(container);

            // Kept so region ids can be enumerated for the "that folder matches
            // no region" check. getLoaded() avoids needing a World reference,
            // and so avoids a Bukkit stub for it.
            regionContainer = container;
            try {
                mGetLoaded = container.getClass().getMethod("getLoaded");
            } catch (NoSuchMethodException ignored) {
                mGetLoaded = null; // older WorldGuard: the check simply stays quiet
            }

            Class<?> bukkitAdapter = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter");
            mAdapt = bukkitAdapter.getMethod("adapt", Location.class);

            Class<?> weLocation = Class.forName("com.sk89q.worldedit.util.Location");
            mGetApplicableRegions = query.getClass().getMethod("getApplicableRegions", weLocation);

            available = true;
        } catch (Throwable t) {
            available = false;
            warnOnce("WorldGuard API not available — regions will resolve to default (silence).", t);
        }
    }

    /**
     * Every region id WorldGuard currently has loaded, lowercased.
     *
     * <p>Used to tell an operator that {@code music/barbaston/} matches no
     * region -- almost always a typo, and silence is a miserable way to discover
     * it. Returns null when the answer is unknown (WorldGuard missing, or an API
     * shape we don't recognise) so callers can stay quiet rather than warn
     * wrongly.
     */
    java.util.Set<String> knownRegionIds() {
        if (!initialised) init();
        if (!available || mGetLoaded == null || regionContainer == null) return null;
        try {
            Object loaded = mGetLoaded.invoke(regionContainer);
            if (!(loaded instanceof Iterable<?> managers)) return null;
            java.util.Set<String> ids = new java.util.HashSet<>();
            for (Object manager : managers) {
                Object regions = manager.getClass().getMethod("getRegions").invoke(manager);
                if (regions instanceof java.util.Map<?, ?> map) {
                    for (Object key : map.keySet()) {
                        ids.add(String.valueOf(key).toLowerCase(java.util.Locale.ROOT));
                    }
                }
            }
            return ids;
        } catch (Throwable t) {
            warnOnce("could not enumerate WorldGuard regions", t);
            return null;
        }
    }

    /**
     * Resolve the id of the highest-priority applicable region for which
     * {@code hasMapping} is true, or {@code "default"} if none.
     */
    String resolveRegion(Location location, Predicate<String> hasMapping) {
        for (String id : applicableRegions(location)) {
            if (hasMapping.test(id)) return id;
        }
        return "default";
    }

    /**
     * Every region at {@code location}, highest priority first, music or not.
     * The app uses this to show the right place even where there is no soundtrack
     * yet. Empty when WorldGuard is unavailable or the player is in no region.
     */
    java.util.List<String> applicableRegions(Location location) {
        if (!initialised) init();
        if (!available) return java.util.List.of();
        try {
            Object instance = mGetInstance.invoke(null);
            Object platform = mGetPlatform.invoke(instance);
            Object container = mGetRegionContainer.invoke(platform);
            Object query = mCreateQuery.invoke(container);
            Object weLocation = mAdapt.invoke(null, location);
            Object applicable = mGetApplicableRegions.invoke(query, weLocation);

            java.util.List<Object[]> found = new java.util.ArrayList<>();
            for (Object region : (Iterable<?>) applicable) {
                if (mGetId == null) {
                    mGetId = region.getClass().getMethod("getId");
                    mGetPriority = region.getClass().getMethod("getPriority");
                }
                found.add(new Object[] {mGetId.invoke(region), mGetPriority.invoke(region)});
            }
            // Stable, so equal priorities keep WorldGuard's order, as before.
            found.sort((a, b) -> Integer.compare((Integer) b[1], (Integer) a[1]));
            java.util.List<String> ids = new java.util.ArrayList<>(found.size());
            for (Object[] f : found) ids.add((String) f[0]);
            return ids;
        } catch (Throwable t) {
            warnOnce("WorldGuard region query failed — resolving to default.", t);
            return java.util.List.of();
        }
    }

    private void warnOnce(String message, Throwable t) {
        if (warned) return;
        warned = true;
        logger.log(Level.WARNING, "[PintlandAudio] " + message + " (" + t + ")");
    }
}
