package com.pintland.regiontool.server;

import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.common.geom.Volume;
import com.sk89q.worldedit.math.BlockVector2;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.protection.regions.ProtectedPolygonalRegion;
import java.util.List;

/**
 * A WorldGuard region with a true 3D shape: several parts, sloping floors and ceilings, and room cut
 * out for other towns. To WorldGuard it is an ordinary polygon region (one id, one set of flags and
 * members, saved in its own file as the plain outline). The only difference is the answer to "is this
 * block inside you?", which every WorldGuard lookup ends with, so protection and every plugin that asks
 * WorldGuard where a player is get the exact shape.
 */
final class TownRegion extends ProtectedPolygonalRegion {

    private volatile Volume volume;
    /** What the shape was worked out from, so {@link Towns} notices when a town it goes round changes. */
    List<Object> madeFrom = List.of();

    TownRegion(String id, Shape outline, Volume volume) {
        super(id, outline.points().stream().map(c -> BlockVector2.at(c.x(), c.z())).toList(), outline.minY(), outline.maxY());
        this.volume = volume;
    }

    Volume shape() {
        return volume;
    }

    /** Swaps in a new shape when a town it makes room for has changed. */
    void reshape(Volume v) {
        volume = v;
    }

    @Override
    public boolean contains(BlockVector3 p) {
        return volume.contains(p.x(), p.y(), p.z());
    }
}
