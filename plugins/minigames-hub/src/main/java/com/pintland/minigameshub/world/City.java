package com.pintland.minigameshub.world;

import com.pintland.minigameshub.api.MinigameTown;
import com.pintland.minigameshub.area.TownShape;
import com.pintland.minigameshub.config.Settings;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.util.BoundingBox;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;

/** A town from the config whose WorldGuard region exists. */
public final class City implements MinigameTown {

    /** Squares worked out before, per region. Thrown away when the region is redrawn. */
    private record Fits(WeakReference<Object> region, Map<Integer, TownShape.Square> bySize) {}

    private static final Map<String, Fits> CACHE = new HashMap<>();

    private final Settings.CityConfig cfg;
    private final World world;
    private final BoundingBox bounds;
    private final Object region;
    private Location center;

    private City(Settings.CityConfig cfg, World world, BoundingBox bounds, Object region) {
        this.cfg = cfg;
        this.world = world;
        this.bounds = bounds;
        this.region = region;
    }

    /** The town, or null if its world or region is missing. */
    public static City resolve(Settings.CityConfig cfg, WorldGuardRegions regions) {
        World w = Bukkit.getWorld(cfg.world());
        BoundingBox box = regions.bounds(w, cfg.region());
        Object region = regions.region(w, cfg.region());
        return box == null || region == null ? null : new City(cfg, w, box, region);
    }

    /** The largest square of at most {@code wanted} blocks that lies fully inside the region, or null. */
    public TownShape.Square square(int wanted) {
        Fits fits = CACHE.get(world.getName() + "|" + cfg.region());
        if (fits == null || fits.region.get() != region) {
            fits = new Fits(new WeakReference<>(region), new HashMap<>());
            CACHE.put(world.getName() + "|" + cfg.region(), fits);
        }
        return fits.bySize.computeIfAbsent(wanted, size -> {
            try {
                return TownShape.fit(WorldGuardRegions.columns(region, (int) bounds.getMinY()), bounds, size);
            } catch (ReflectiveOperationException | RuntimeException e) {
                Bukkit.getLogger().warning("[PintlandMinigamesHub] Couldn't read the shape of region " + cfg.region() + ": " + e);
                return null;
            }
        });
    }

    /** Set once a play area was found in it. */
    public void center(Location spot) {
        center = spot.clone();
    }

    @Override
    public String id() {
        return cfg.id();
    }

    @Override
    public String displayName() {
        return cfg.name();
    }

    @Override
    public String regionId() {
        return cfg.region();
    }

    @Override
    public World world() {
        return world;
    }

    public Material icon() {
        return cfg.icon();
    }

    @Override
    public BoundingBox bounds() {
        return bounds.clone();
    }

    @Override
    public Location center() {
        return center == null ? null : center.clone();
    }
}
