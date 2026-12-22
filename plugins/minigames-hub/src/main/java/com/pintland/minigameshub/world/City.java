package com.pintland.minigameshub.world;

import com.pintland.minigameshub.api.AreaRequest;
import com.pintland.minigameshub.api.MinigameTown;
import com.pintland.minigameshub.area.Shape;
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
import java.util.Set;
import java.util.WeakHashMap;

/** Somewhere games can be played: a play area drawn with the Region Tool, or a town from the config whose region exists. */
public final class City implements MinigameTown {

    /** Squares worked out before, per region. Thrown away when the region is redrawn. */
    private record Fits(WeakReference<Object> region, Map<Wanted, TownShape.Square> found) {}

    private record Wanted(int size, TownShape.Rect spots) {}

    private static final int LARGEST = 3000; // as in AreaRequest
    private static final Map<String, Fits> CACHE = new HashMap<>();
    private static final Map<Shape, Long> COLUMNS = new WeakHashMap<>();

    private final Settings.CityConfig cfg;
    private final World world;
    private final BoundingBox bounds;
    private final Object region;
    private Location center;

    /** Only for a drawn play area. */
    private final Shape shape;
    private final String town;
    private final boolean fullTown, enabled;
    private final Set<String> ticked; // null = every game

    /** A drawn play area. {@code world} is null while it isn't loaded. */
    City(String id, String name, String town, boolean fullTown, World world, Shape shape, boolean enabled, Set<String> ticked) {
        this.cfg = new Settings.CityConfig(id, name, "", world == null ? "" : world.getName(), fullTown ? Material.BELL : Material.IRON_SWORD);
        this.world = world;
        this.bounds = shape.bounds();
        this.region = null;
        this.shape = shape;
        this.town = town;
        this.fullTown = fullTown;
        this.enabled = enabled;
        this.ticked = ticked;
    }

    private City(Settings.CityConfig cfg, World world, BoundingBox bounds, Object region) {
        this.cfg = cfg;
        this.world = world;
        this.bounds = bounds;
        this.region = region;
        this.shape = null;
        this.town = null;
        this.fullTown = false;
        this.enabled = true;
        this.ticked = null;
    }

    /** The town, or null if its world or region is missing. */
    public static City resolve(Settings.CityConfig cfg, WorldGuardRegions regions) {
        World w = Bukkit.getWorld(cfg.world());
        BoundingBox box = regions.bounds(w, cfg.region());
        Object region = regions.region(w, cfg.region());
        return box == null || region == null ? null : new City(cfg, w, box, region);
    }

    /** The drawn outline, or null for a town from the config: there it's a square inside the region. */
    public Shape shape() {
        return shape;
    }

    /** Switched on, and its world is loaded. */
    public boolean usable() {
        return enabled && world != null;
    }

    public boolean enabled() {
        return enabled;
    }

    /** The town a drawn play area belongs to, or null. */
    public String town() {
        return town;
    }

    public boolean fullTown() {
        return fullTown;
    }

    /** The ticked games, or null for all of them. */
    public Set<String> ticked() {
        return ticked;
    }

    public boolean allows(String game) {
        return ticked == null || ticked.contains(game);
    }

    /** Changes when it's redrawn. */
    public Object version() {
        return shape != null ? shape : region;
    }

    /** Null if this game fits here, else why not. */
    public String whyNot(AreaRequest want) {
        if (shape == null) {
            return square(want) != null ? null : want.mustContain().isEmpty() ? "it's too small"
                    : "the spots set up for it don't fit inside";
        }
        if (Math.max(bounds.getWidthX(), bounds.getWidthZ()) > LARGEST) return "it's more than " + LARGEST + " blocks wide";
        for (Location l : want.mustContain()) if (!contains(l)) return "a spot set up for it is outside";
        // Somebody who ticks a game for a tavern wants it played in the tavern. "Every game" was never a choice per game.
        if (ticked == null && columns() < (double) want.minSize() * want.minSize()) return "it's too small";
        return null;
    }

    /** How many block columns a drawn play area has. A good guess for a large one. */
    public long columns() {
        return COLUMNS.computeIfAbsent(shape, s -> {
            int w = (int) bounds.getWidthX(), d = (int) bounds.getWidthZ(), step = Math.max(1, Math.max(w, d) / 256);
            long n = 0;
            for (int x = step / 2; x < w; x += step) {
                for (int z = step / 2; z < d; z += step) {
                    if (s.column((int) bounds.getMinX() + x, (int) bounds.getMinZ() + z).length > 0) n++;
                }
            }
            return n * step * step;
        });
    }

    @Override
    public boolean contains(Location l) {
        if (shape == null) return MinigameTown.super.contains(l);
        return l.getWorld() != null && l.getWorld().equals(world) && shape.feet(l.getX(), l.getY(), l.getZ());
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
