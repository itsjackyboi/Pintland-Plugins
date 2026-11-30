package com.pintland.regiontool.server.bridge;

import com.pintland.regiontool.common.geom.Col;
import com.pintland.regiontool.common.geom.Shape;
import com.sk89q.worldedit.IncompleteRegionException;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.bukkit.BukkitPlayer;
import com.sk89q.worldedit.math.BlockVector2;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.regions.Polygonal2DRegion;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.regions.RegionSelector;
import com.sk89q.worldedit.regions.selector.CuboidRegionSelector;
import com.sk89q.worldedit.regions.selector.Polygonal2DRegionSelector;
import com.sk89q.worldedit.world.World;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.entity.Player;

/**
 * Reads and writes a player's WorldEdit selection. WorldGuard's {@code /rg define} builds the region
 * from exactly this selection, which is why the plugin exists at all.
 */
public final class WorldEditBridge {

    /** What the player has selected, and a note when it is something the tool can't show. */
    public record Current(Shape shape, String note) {
        public static final Current NONE = new Current(null, null);
    }

    /**
     * The player's selection in the world they are standing in. Never changes the session: WorldEdit's
     * own getter clears a selection made in another world, so that case is checked first.
     */
    public Current read(Player player) {
        LocalSession session = WorldEdit.getInstance().getSessionManager().getIfPresent(BukkitAdapter.adapt(player));
        if (session == null) return Current.NONE;
        World world = BukkitAdapter.adapt(player.getWorld());
        World selWorld = session.getSelectionWorld();
        if (selWorld == null || !selWorld.equals(world)) return Current.NONE;
        RegionSelector selector = session.getRegionSelector(selWorld);
        if (!selector.isDefined()) return Current.NONE;
        try {
            Region region = selector.getRegion();
            if (region instanceof CuboidRegion c) {
                BlockVector3 a = c.getMinimumPoint(), b = c.getMaximumPoint();
                return new Current(Shape.cuboid(a.x(), a.y(), a.z(), b.x(), b.y(), b.z()), null);
            }
            if (region instanceof Polygonal2DRegion p) {
                List<Col> pts = new ArrayList<>();
                for (BlockVector2 v : p.getPoints()) pts.add(new Col(v.x(), v.z()));
                if (pts.size() < 3) return Current.NONE;
                return new Current(Shape.polygon(pts, p.getMinimumY(), p.getMaximumY()), null);
            }
            return new Current(null, "Your WorldEdit selection is a " + selector.getTypeName()
                    + ". WorldGuard regions can only be boxes or polygons.");
        } catch (IncompleteRegionException e) {
            return Current.NONE;
        }
    }

    /** Makes {@code shape} the player's WorldEdit selection in the world they are in. */
    public void write(Player player, Shape shape) {
        BukkitPlayer actor = BukkitAdapter.adapt(player);
        LocalSession session = WorldEdit.getInstance().getSessionManager().get(actor);
        World world = BukkitAdapter.adapt(player.getWorld());
        RegionSelector selector;
        if (shape.isCuboid()) {
            Col a = shape.points().get(0), b = shape.points().get(1);
            selector = new CuboidRegionSelector(world, BlockVector3.at(a.x(), shape.minY(), a.z()), BlockVector3.at(b.x(), shape.maxY(), b.z()));
        } else {
            List<BlockVector2> pts = new ArrayList<>();
            for (Col c : shape.points()) pts.add(BlockVector2.at(c.x(), c.z()));
            selector = new Polygonal2DRegionSelector(world, pts, shape.minY(), shape.maxY());
        }
        session.setRegionSelector(world, selector);
        session.dispatchCUISelection(actor); // players with WorldEdit CUI see it too
    }
}
