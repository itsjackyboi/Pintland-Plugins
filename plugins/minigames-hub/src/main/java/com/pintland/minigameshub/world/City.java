package com.pintland.minigameshub.world;

import com.pintland.minigameshub.api.AreaRequest;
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
    private record Fits(WeakReference<Object> region, Map<Wanted, TownShape.Square> found) {}

    private record Wanted(int size, TownShape.Rect spots) {}

    private static final int LARGEST = 3000; // as in AreaRequest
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
        return square(new Wanted(wanted, null));
    }

    /** The square for a game: null if it would be too small, or can't contain the spots it has to. */
    public TownShape.Square square(AreaRequest want) {
        TownShape.Rect rect = null;
        for (Location l : want.mustContain()) {
            if (!world.equals(l.getWorld()) || l.getY() < bounds.getMinY() || l.getY() > bounds.getMaxY()) return null;
            int x = l.getBlockX(), z = l.getBlockZ();
            rect = rect == null ? new TownShape.Rect(x, z, x, z) : new TownShape.Rect(Math.min(rect.minX(), x),
                    Math.min(rect.minZ(), z), Math.max(rect.maxX(), x), Math.max(rect.maxZ(), z));
        }
        if (rect != null && Math.max(rect.maxX() - rect.minX(), rect.maxZ() - rect.minZ()) >= LARGEST) return null;
        TownShape.Square square = square(new Wanted(want.size(), rect));
        return square == null || square.size() < want.minSize() ? null : square;
    }

    private TownShape.Square square(Wanted wanted) {
        Fits fits = CACHE.get(world.getName() + "|" + cfg.region());
        if (fits == null || fits.region.get() != region) {
            fits = new Fits(new WeakReference<>(region), new HashMap<>());
            CACHE.put(world.getName() + "|" + cfg.region(), fits);
        }
        return fits.found.computeIfAbsent(wanted, k -> {
            try {
                return TownShape.fit(WorldGuardRegions.columns(region, (int) bounds.getMinY()), bounds, k.size, k.spots);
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
