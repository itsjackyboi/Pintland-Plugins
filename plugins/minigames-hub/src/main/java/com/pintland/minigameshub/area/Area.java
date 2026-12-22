package com.pintland.minigameshub.area;

import com.pintland.minigameshub.api.PlayArea;
import com.pintland.minigameshub.api.Spot;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

/** The play area handed to a game. */
public final class Area implements PlayArea {

    private final World world;
    private final BoundingBox box;
    private final Location center;
    private final long[] spots, openSpots;
    private final BlockRules rules;
    /** The drawn outline, or null for a plain square. */
    private final Shape shape;

    public Area(World world, BoundingBox box, Location center, long[] spots, long[] openSpots, BlockRules rules, Shape shape) {
        this.world = world;
        this.box = box;
        this.center = center;
        this.spots = spots;
        this.openSpots = openSpots;
        this.rules = rules;
        this.shape = shape;
    }

    /** The scanned spot closest to the middle, preferring open air. */
    static Location middle(World world, BoundingBox box, long[] spots, long[] openSpots, Shape shape) {
        long[] from = openSpots.length > 0 ? openSpots : spots;
        double cx = box.getCenterX(), cz = box.getCenterZ(), best = Double.MAX_VALUE;
        if (shape != null) { // the middle of the box can be far from most of the ground
            cx = Arrays.stream(from).mapToDouble(s -> Spot.x(s) + 0.5).average().orElse(cx);
            cz = Arrays.stream(from).mapToDouble(s -> Spot.z(s) + 0.5).average().orElse(cz);
        }
        long pick = from[0];
        for (long s : from) {
            double dx = Spot.x(s) + 0.5 - cx, dz = Spot.z(s) + 0.5 - cz;
            double score = dx * dx + dz * dz;
            if (score < best) {
                best = score;
                pick = s;
            }
        }
        return Spot.location(world, pick);
    }

    @Override
    public World world() {
        return world;
    }

    @Override
    public Location center() {
        return center.clone();
    }

    @Override
    public double size() {
        return Math.max(box.getWidthX(), box.getWidthZ());
    }

    @Override
    public BoundingBox bounds() {
        return box.clone();
    }

    @Override
    public boolean contains(Location l) {
        if (shape != null) return world.equals(l.getWorld()) && shape.feet(l.getX(), l.getY(), l.getZ());
        return world.equals(l.getWorld()) && l.getX() >= box.getMinX() && l.getX() <= box.getMaxX()
                && l.getZ() >= box.getMinZ() && l.getZ() <= box.getMaxZ()
                && l.getY() >= box.getMinY() && l.getY() <= box.getMaxY();
    }

    /** The drawn outline, or null for a plain square. */
    public Shape shape() {
        return shape;
    }

    /** The same spot, at least a body's width away from the sides. */
    public Location awayFromEdge(Location l) {
        Location in = l.clone();
        double x = l.getBlockX(), z = l.getBlockZ(), room = 0.6;
        if (!contains(l.clone().add(-1, 0, 0))) in.setX(Math.max(in.getX(), x + room));
        else if (!contains(l.clone().add(1, 0, 0))) in.setX(Math.min(in.getX(), x + 1 - room));
        if (!contains(l.clone().add(0, 0, -1))) in.setZ(Math.max(in.getZ(), z + room));
        else if (!contains(l.clone().add(0, 0, 1))) in.setZ(Math.min(in.getZ(), z + 1 - room));
        return in;
    }

    /** Inside the box around it, whatever the height. */
    public boolean containsColumn(Location l, double margin) {
        return world.equals(l.getWorld()) && l.getX() >= box.getMinX() - margin && l.getX() <= box.getMaxX() + margin
                && l.getZ() >= box.getMinZ() - margin && l.getZ() <= box.getMaxZ() + margin;
    }

    @Override
    public long[] spots() {
        return spots.clone();
    }

    @Override
    public long[] openSpots() {
        return openSpots.clone();
    }

    @Override
    public List<Location> pick(int count, double spacing) {
        return pick(count, spacing, l -> true);
    }

    @Override
    public List<Location> pick(int count, double spacing, Predicate<Location> test) {
        List<Location> out = new ArrayList<>();
        if (spots.length == 0) return out;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double gap = Math.max(0, spacing);
        while (out.size() < count) {
            for (int tries = 0; tries < 300 && out.size() < count; tries++) {
                Location l = Spot.location(world, spots[r.nextInt(spots.length)]);
                double g = gap;
                if (out.stream().anyMatch(o -> o.distanceSquared(l) < g * g) || !test.test(l) || !safe(l)) continue;
                out.add(faceMiddle(l));
            }
            if (gap < 1) break;
            gap = gap / 2;
        }
        return out;
    }

    /** Looks towards the middle of the area. */
    public Location faceMiddle(Location l) {
        Vector look = new Vector(center.getX() - l.getX(), 0, center.getZ() - l.getZ());
        if (look.lengthSquared() > 0.01) l.setDirection(look);
        return l;
    }

    private boolean safe(Location l) {
        Block feet = l.getBlock();
        Material below = feet.getRelative(BlockFace.DOWN).getType();
        return rules.passable(feet.getType()) && !rules.water(feet.getType())
                && rules.passable(feet.getRelative(BlockFace.UP).getType()) && rules.support(below);
    }
}
