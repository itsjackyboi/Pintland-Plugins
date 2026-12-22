package com.pintland.regiontool.client.render;

import com.pintland.regiontool.common.geom.Col;
import com.pintland.regiontool.common.geom.Shape;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.levelgen.Heightmap;

/** Where the ground is, for outlines that lie on the terrain and labels that sit on it. */
public final class Ground {
    private Ground() {}

    /** The top of the ground at a column (the y just above the highest block), or NaN if that chunk isn't loaded. */
    public static double y(int x, int z) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !level.hasChunk(x >> 4, z >> 4)) return Double.NaN;
        return level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
    }

    private static final Map<Shape, Col> anchors = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Shape, Col> e) {
            return size() > 256;
        }
    };

    /**
     * A column inside the shape, as near the middle of its bounding box as possible: where its label
     * goes. (The middle itself may be outside: the bay of a harbour, the hole of a ring town.)
     */
    static Col anchor(Shape s) {
        Col cached = anchors.get(s);
        if (cached != null) return cached;
        int cx = (s.minX() + s.maxX()) / 2, cz = (s.minZ() + s.maxZ()) / 2;
        Col best = s.points().get(0);
        if (s.containsColumn(cx, cz)) {
            best = new Col(cx, cz);
        } else {
            int step = Math.max(1, Math.max(s.width(), s.depth()) / 48);
            long bestD = Long.MAX_VALUE;
            for (int z = s.minZ(); z <= s.maxZ(); z += step) {
                for (int x = s.minX(); x <= s.maxX(); x += step) {
                    if (!s.containsColumn(x, z)) continue;
                    long d = (long) (x - cx) * (x - cx) + (long) (z - cz) * (z - cz);
                    if (d < bestD) {
                        bestD = d;
                        best = new Col(x, z);
                    }
                }
            }
        }
        anchors.put(s, best);
        return best;
    }
}
