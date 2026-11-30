package com.pintland.regiontool.server;

import static org.junit.jupiter.api.Assertions.*;

import com.pintland.regiontool.common.geom.Col;
import com.pintland.regiontool.common.geom.SampleCities;
import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.common.geom.WgChunkCache;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * WorldGuard 7 lists a region for a loaded chunk only if it "intersects" the chunk's box. This
 * replays exactly what WorldGuard's chunk table does (the same box, the same intersection call) and
 * checks the tool's prediction of missed blocks matches it, block for block.
 */
class WgChunkCacheMatchesWorldGuardTest {

    /** The blocks WorldGuard's chunk lists would miss, worked out with WorldGuard's own classes. */
    static Set<Col> worldGuardMisses(Shape s) {
        ProtectedRegion region = WgRulesMatchWorldGuardTest.real("r", s);
        Set<Col> out = new HashSet<>();
        for (int cz = s.minZ() >> 4; cz <= s.maxZ() >> 4; cz++) {
            for (int cx = s.minX() >> 4; cx <= s.maxX() >> 4; cx++) {
                // what ChunkHashTable builds for a chunk, and the call PriorityRTreeIndex makes
                ProtectedCuboidRegion chunk = new ProtectedCuboidRegion("_",
                        BlockVector3.at(cx * 16, Integer.MIN_VALUE, cz * 16), BlockVector3.at(cx * 16 + 16, Integer.MAX_VALUE, cz * 16 + 16));
                if (!chunk.getIntersectingRegions(List.of(region)).isEmpty()) continue;
                for (int z = cz * 16; z < cz * 16 + 16; z++) {
                    for (int x = cx * 16; x < cx * 16 + 16; x++) {
                        if (region.contains(BlockVector3.at(x, s.minY(), z))) out.add(new Col(x, z));
                    }
                }
            }
        }
        return out;
    }

    @Test
    void serpentineTopRowIsMissedExactlyAsWorldGuardDoes() {
        Set<Col> wg = worldGuardMisses(SampleCities.serpentine());
        assertEquals(40, wg.size(), "the 40 blocks along z = 80 (a chunk line), as seen in game");
        assertTrue(wg.stream().allMatch(c -> c.z() == 80));
        assertEquals(wg, new HashSet<>(WgChunkCache.missed(SampleCities.serpentine())));
    }

    @Test
    void predictionMatchesWorldGuardForEverySampleTown() {
        for (Map.Entry<String, Shape> e : SampleCities.all().entrySet()) {
            assertEquals(worldGuardMisses(e.getValue()), new HashSet<>(WgChunkCache.missed(e.getValue())), e.getKey());
        }
        assertEquals(worldGuardMisses(SampleCities.harbour()), new HashSet<>(WgChunkCache.missed(SampleCities.harbour())));
    }

    @Test
    void predictionMatchesWorldGuardOnRandomShapesNearChunkLines() {
        Random rnd = new Random(11);
        int withMisses = 0;
        for (int round = 0; round < 400; round++) {
            List<Col> pts = new ArrayList<>();
            int n = 3 + rnd.nextInt(8);
            for (int i = 0; i < n; i++) {
                // corners often right on chunk lines, where the trouble is
                int x = rnd.nextBoolean() ? 16 * rnd.nextInt(5) : rnd.nextInt(80);
                int z = rnd.nextBoolean() ? 16 * rnd.nextInt(5) : rnd.nextInt(80);
                pts.add(new Col(x, z));
            }
            Shape s = Shape.polygon(pts, 0, 10);
            if (s.minX() == s.maxX() || s.minZ() == s.maxZ()) continue;
            Set<Col> wg = worldGuardMisses(s);
            if (!wg.isEmpty()) withMisses++;
            assertEquals(wg, new HashSet<>(WgChunkCache.missed(s)), "for " + s);
        }
        assertTrue(withMisses > 20, "the random shapes should hit the quirk often (" + withMisses + ")");
    }

    @Test
    void boxesAndOrdinaryEdgesAreFine() {
        assertTrue(WgChunkCache.missed(Shape.cuboid(0, 0, 0, 32, 10, 32)).isEmpty());
        assertTrue(worldGuardMisses(Shape.polygon(List.of(new Col(1, 1), new Col(31, 1), new Col(31, 31), new Col(1, 31)), 0, 10)).isEmpty());
        assertTrue(WgChunkCache.missed(SampleCities.harbour()).isEmpty());
    }

    @Test
    void fixPullsTheEdgeBackAndWorldGuardThenSeesEveryBlock() {
        Shape fixed = WgChunkCache.fix(SampleCities.serpentine());
        assertNotNull(fixed);
        assertTrue(worldGuardMisses(fixed).isEmpty());
        assertEquals(79, fixed.maxZ(), "the top edge moved from the chunk line at 80 to 79");
        assertEquals(SampleCities.serpentine().points().size(), fixed.points().size(), "same corners, just moved");
        Shape healthy = SampleCities.harbour();
        assertSame(healthy, WgChunkCache.fix(healthy), "a healthy shape is left alone");
    }
}
