package com.pintland.krunker.place;

import com.pintland.krunker.combat.PlayArea;
import com.pintland.minigameshub.api.Spot;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.data.Openable;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Random;

/** Where things go in one match: hand-picked spots if the town has them, otherwise worked out from the play area. */
public final class Places implements PlayArea {

    private static final int SPAWN_TRIES = 48;

    private final com.pintland.minigameshub.api.PlayArea area;
    private final World world;
    private final TownSpots.Saved saved;
    private final WalkMap map;
    private final long[] candidates;
    private final Layout layout;
    private final Random random;

    public Places(com.pintland.minigameshub.api.PlayArea area, TownSpots.Saved saved, Random random) {
        this.area = area;
        this.world = area.world();
        this.saved = saved;
        this.random = random;
        this.map = WalkMap.of(area.spots(), s -> shut(world, s));
        long[] outside = Arrays.stream(map.spots()).filter(this::roomFromEdge).filter(this::outdoors).toArray();
        // Mostly outdoors. Only a place that is nearly all roofed uses its open buildings as well.
        this.candidates = outside.length * 5 >= map.size() ? outside : map.spots();
        Location c = area.center();
        this.layout = new Layout(map, candidates, c.getX(), c.getY(), c.getZ(), random);
    }

    private static boolean shut(World world, long s) {
        return closed(world, Spot.x(s), Spot.y(s), Spot.z(s)) || closed(world, Spot.x(s), Spot.y(s) + 1, Spot.z(s));
    }

    private static boolean closed(World world, int x, int y, int z) {
        return world.getBlockAt(x, y, z).getBlockData() instanceof Openable o && !o.isOpen();
    }

    private boolean outdoors(long s) {
        return world.getHighestBlockYAt(Spot.x(s), Spot.z(s), HeightMap.MOTION_BLOCKING_NO_LEAVES) < Spot.y(s);
    }

    private boolean roomFromEdge(long s) {
        Location l = Spot.location(world, s);
        for (int[] d : new int[][]{{2, 0}, {-2, 0}, {0, 2}, {0, -2}}) if (!area.contains(l.clone().add(d[0], 0, d[1]))) return false;
        return true;
    }

    public boolean usable() {
        return candidates.length >= 40;
    }

    /** Inside the edge, and either under the open sky or somewhere people can walk to. Not in a closed building. */
    @Override
    public boolean allows(Location at) {
        if (!area.contains(at)) return false;
        int x = at.getBlockX(), y = at.getBlockY(), z = at.getBlockZ();
        if (world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES) < y + 1) return true;
        for (int down = 0; down <= 4; down++) {
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) if (map.near(x + dx, y - down, z + dz) >= 0) return true;
        }
        return false;
    }

    // ---- fixed places ----

    /** {red, blue}, or null if there is no fair pair. */
    public Location[] bases(double minApart) {
        if (saved.bases() && area.contains(saved.red()) && area.contains(saved.blue())) {
            return new Location[]{saved.red().clone(), saved.blue().clone()};
        }
        Layout.Bases b = layout.bases(minApart);
        return b == null ? null : new Location[]{at(b.red()), at(b.blue())};
    }

    public List<Location> hills(double radius) {
        List<Location> picked = saved.zones().stream().filter(area::contains).map(Location::clone).toList();
        if (!picked.isEmpty()) return picked;
        return layout.hills(8, radius, area.size() / 5).stream().map(this::at).toList();
    }

    /** The closest place someone can walk to, for a tag or flag that would otherwise be out of reach. */
    public Location reachable(Location from) {
        int i = map.closest(from.getX(), from.getY(), from.getZ());
        return i < 0 ? from.clone() : at(map.spot(i));
    }

    private Location at(long s) {
        Location l = Spot.location(world, s), c = area.center();
        Vector look = new Vector(c.getX() - l.getX(), 0, c.getZ() - l.getZ());
        if (look.lengthSquared() > 0.01) l.setDirection(look);
        return l;
    }

    // ---- spawns ----

    /** Starting spots for one team around its side, or null = anywhere. All different, as far apart as fits. */
    public List<Location> starts(int count, Location around) {
        List<Location> from = pool();
        if (around != null) {
            List<Location> close = from.stream().filter(l -> l.distanceSquared(around) < 12 * 12).toList();
            if (close.size() < count) close = Arrays.stream(map.spots()).mapToObj(this::at)
                    .filter(l -> l.distanceSquared(around) < 12 * 12).toList();
            if (!close.isEmpty()) from = close;
        }
        List<Location> out = new ArrayList<>();
        for (int n = 0; n < count; n++) {
            Location best = null;
            double most = -1;
            for (int i = 0; i < 60; i++) {
                Location l = from.get(random.nextInt(from.size()));
                double least = 10_000;
                for (Location o : out) least = Math.min(least, o.distanceSquared(l));
                if (least > most) {
                    most = least;
                    best = l;
                }
            }
            out.add(best.clone());
        }
        return out;
    }

    private List<Location> pool() {
        List<Location> picked = saved.spawns().stream().filter(area::contains).toList();
        return picked.size() >= 4 ? picked : Arrays.stream(candidates).mapToObj(this::at).toList();
    }

    /**
     * The safest place to come back: out of sight of every enemy if possible, and far from them.
     *
     * @param home    stay on this side of the area (a team's base), or null
     * @param objective never closer than 12 blocks to this, or null
     */
    public Location respawn(Player who, Collection<Player> enemies, Location home, Location objective) {
        List<Location> picked = saved.spawns().stream().filter(area::contains).toList();
        Location best = null;
        double most = Double.NEGATIVE_INFINITY;
        int tries = picked.size() >= 4 ? picked.size() : SPAWN_TRIES;
        for (int i = 0; i < tries; i++) {
            Location l = picked.size() >= 4 ? picked.get(i).clone() : at(candidates[random.nextInt(candidates.length)]);
            double score = random.nextDouble() * 4, nearest = 60;
            boolean seen = false;
            for (Player e : enemies) {
                double d = e.getLocation().distance(l);
                nearest = Math.min(nearest, d);
                if (!seen && d < 80 && sees(e, l)) seen = true;
            }
            score += nearest;
            if (seen) score -= 40;
            if (nearest < 10) score -= 60;
            if (home != null) score -= Math.max(0, home.distance(l) - 15);
            if (objective != null && objective.distance(l) < 12) score -= 50;
            if (score > most) {
                most = score;
                best = l;
            }
        }
        return best;
    }

    private static boolean sees(Player enemy, Location spot) {
        Location eye = enemy.getEyeLocation();
        Vector to = spot.clone().add(0, 1.5, 0).toVector().subtract(eye.toVector());
        double length = to.length();
        return length < 1 || enemy.getWorld().rayTraceBlocks(eye, to.normalize(), length) == null;
    }
}
