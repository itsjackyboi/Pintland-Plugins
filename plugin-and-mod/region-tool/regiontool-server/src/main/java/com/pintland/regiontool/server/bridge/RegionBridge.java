package com.pintland.regiontool.server.bridge;

import com.pintland.regiontool.common.geom.Col;
import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.common.net.Messages;
import com.pintland.regiontool.server.BorderStore;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector2;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.RegionType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.bukkit.World;

/** Reads WorldGuard regions as {@link Shape}s for the overlay and the overlap check. */
public final class RegionBridge {

    private final BorderStore borders;

    public RegionBridge(BorderStore borders) {
        this.borders = borders;
    }

    public RegionManager manager(World world) {
        return WorldGuard.getInstance().getPlatform().getRegionContainer().get(BukkitAdapter.adapt(world));
    }

    public ProtectedRegion get(World world, String id) {
        RegionManager rm = manager(world);
        return rm == null ? null : rm.getRegion(id);
    }

    /** A region as a shape, or null for the global region (it has no shape). */
    public static Shape shapeOf(ProtectedRegion r) {
        BlockVector3 min = r.getMinimumPoint(), max = r.getMaximumPoint();
        if (r.getType() == RegionType.CUBOID) {
            return Shape.cuboid(min.x(), min.y(), min.z(), max.x(), max.y(), max.z());
        }
        if (r.getType() == RegionType.POLYGON) {
            List<Col> pts = new ArrayList<>();
            for (BlockVector2 v : r.getPoints()) pts.add(new Col(v.x(), v.z()));
            return Shape.polygon(pts, min.y(), max.y());
        }
        return null;
    }

    public Messages.Region describe(World world, ProtectedRegion r) {
        ProtectedRegion parent = r.getParent();
        return new Messages.Region(r.getId(), shapeOf(r), r.getPriority(), parent == null ? null : parent.getId(),
                borders.get(world.getName(), r.getId()));
    }

    /**
     * Regions whose bounding box comes within {@code margin} blocks of the box from (x0, z0) to
     * (x1, z1), nearest first. The global region is left out.
     */
    public List<Messages.Region> near(World world, int x0, int z0, int x1, int z1, int margin) {
        RegionManager rm = manager(world);
        List<Messages.Region> out = new ArrayList<>();
        if (rm == null) return out;
        for (ProtectedRegion r : rm.getRegions().values()) {
            if (r.getType() == RegionType.GLOBAL) continue;
            BlockVector3 min = r.getMinimumPoint(), max = r.getMaximumPoint();
            if (max.x() < x0 - margin || min.x() > x1 + margin || max.z() < z0 - margin || min.z() > z1 + margin) continue;
            Messages.Region m = describe(world, r);
            if (m.shape() != null) out.add(m);
        }
        double cx = (x0 + x1) / 2.0, cz = (z0 + z1) / 2.0;
        out.sort(Comparator.comparingDouble(m -> {
            double dx = (m.shape().minX() + m.shape().maxX()) / 2.0 - cx;
            double dz = (m.shape().minZ() + m.shape().maxZ()) / 2.0 - cz;
            return dx * dx + dz * dz;
        }));
        return out;
    }
}
