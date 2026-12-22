package com.pintland.regiontool.common.arena;

import static org.junit.jupiter.api.Assertions.*;

import com.pintland.regiontool.common.geom.Col;
import com.pintland.regiontool.common.geom.Columns;
import com.pintland.regiontool.common.geom.SampleCities;
import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.common.geom.Volume;
import com.pintland.regiontool.common.net.Envelope;
import com.pintland.regiontool.common.net.Messages;
import com.pintland.regiontool.common.net.Protocol;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ArenaRulesTest {

    @Test
    void namesAndIds() {
        assertEquals("The Harbour", ArenaRules.cleanName("  The \n\t Harbour "));
        assertEquals("Red Town", ArenaRules.cleanName("\u00a7cRed <b>Town".replace("<b>", "<>")));
        assertEquals("bold", ArenaRules.cleanName("<>\\bold"));
        assertNull(ArenaRules.cleanName(" \u00a7a \n"));
        assertEquals(ArenaRules.MAX_NAME, ArenaRules.cleanName("x".repeat(200)).length());
        assertEquals("sailors_rest_2", ArenaRules.slug("Sailor's Rest #2"));
        assertEquals("cafe_noir", ArenaRules.slug("Caf\u00e9 Noir"));
        assertEquals("arena", ArenaRules.slug("\u6e2f\u753a"));
        assertTrue(ArenaRules.isId(ArenaRules.slug("A".repeat(40)) + "_9999"));
        for (String bad : new String[] {null, "", "../x", "Big", "a b", "x".repeat(41)}) assertFalse(ArenaRules.isId(bad));
        assertEquals("Harbour Town", ArenaRules.nameFromRegion("harbour_town"));
        assertEquals("Sailor's Rest 2", ArenaRules.nameFromRegion("sailor's-rest/2"));
    }

    @Test
    void shapesThatCannotBeKept() {
        Shape ok = Shape.cuboid(0, 0, 0, 20, 9, 20);
        assertNull(ArenaRules.problem(List.of(ok), null));
        assertNotNull(ArenaRules.problem(null, null));
        assertNotNull(ArenaRules.problem(List.of(), List.of()));
        List<Shape> hole = new ArrayList<>();
        hole.add(null);
        assertNotNull(ArenaRules.problem(hole, null));
        assertNotNull(ArenaRules.problem(List.of(ok), hole));
        assertNotNull(ArenaRules.problem(List.of(Shape.cuboid(0, 0, 0, 20_000, 9, 20)), null));
        assertNotNull(ArenaRules.problem(List.of(ok, Shape.cuboid(20_000, 0, 0, 20_010, 9, 20)), null));
        assertNotNull(ArenaRules.problem(List.of(Shape.cuboid(40_000_000, 0, 0, 40_000_010, 9, 20)), null));
        assertNotNull(ArenaRules.problem(java.util.Collections.nCopies(65, ok), null));
    }

    @Test
    void warnings() {
        assertTrue(ArenaRules.crosses(List.of(Shape.polygon(List.of(new Col(0, 0), new Col(20, 20), new Col(20, 0), new Col(0, 20)), 0, 9))));
        assertFalse(ArenaRules.crosses(List.of(SampleCities.star())));
        assertTrue(ArenaRules.tiny(List.of(Shape.cuboid(0, 0, 0, 3, 9, 30))));
        assertTrue(ArenaRules.tiny(List.of(Shape.cuboid(0, 0, 0, 30, 1, 30))));
        assertFalse(ArenaRules.tiny(List.of(Shape.cuboid(0, 0, 0, 30, 9, 30))));
        assertTrue(ArenaRules.inside(List.of(Shape.cuboid(1010, 0, 10, 1040, 5, 40)), List.of(SampleCities.hilltown())));
        assertFalse(ArenaRules.inside(List.of(Shape.cuboid(990, 0, 10, 1040, 5, 40)), List.of(SampleCities.hilltown())));
    }

    /** What an arena answers must be exactly the drawn shape: parts, slopes and cut-outs, also when many threads ask at once. */
    @Test
    void columnsAreTheShapeBlockByBlockFromManyThreads() throws Exception {
        List<Shape> hill = List.of(SampleCities.underhillStreets(), SampleCities.underhillUnderground());
        for (Volume v : List.of(new Volume(hill, List.of()), new Volume(List.of(SampleCities.hilltown()), hill), new Volume(List.of(SampleCities.star()), List.of()),
                new Volume(List.of(Shape.cuboid(-40, -5, -40, -3, 12, -9)), List.of(Shape.cuboid(-20, 0, -30, -10, 3, -20))))) {
            Volume plain = new Volume(java.util.Arrays.stream(v.parts).map(p -> p.shape).toList(), java.util.Arrays.stream(v.cuts).map(p -> p.shape).toList());
            Columns c = new Columns(v);
            AtomicInteger inside = new AtomicInteger();
            Callable<String> job = () -> {
                int n = 0;
                for (int z = v.minZ - 3; z <= v.maxZ + 3; z++) {
                    for (int x = v.minX - 3; x <= v.maxX + 3; x++) {
                        for (int y = Math.max(-70, v.minY - 2); y <= Math.min(60, v.maxY + 2); y++) {
                            boolean in = c.contains(x, y, z);
                            if (in != plain.contains(x, y, z)) return "wrong at " + x + "," + y + "," + z;
                            if (in) n++;
                        }
                    }
                }
                inside.set(n);
                return null;
            };
            ExecutorService pool = Executors.newFixedThreadPool(6);
            try {
                for (Future<String> f : pool.invokeAll(java.util.Collections.nCopies(6, job))) assertNull(f.get());
            } finally {
                pool.shutdown();
            }
            assertTrue(inside.get() > 1000);
            int[] mine = c.spans(v.minX + 5, v.minZ + 12);
            if (mine.length > 0) mine[0] = 12345; // what is handed out is the caller's own
            assertArrayEquals(plain.spans(v.minX + 5, v.minZ + 12).length == 0 ? new int[0] : plain.spans(v.minX + 5, v.minZ + 12), c.spans(v.minX + 5, v.minZ + 12));
        }
    }

    @Test
    void messagesSurviveTheTripAndOldOnesStillRead() throws Exception {
        Messages.Arena a = new Messages.Arena(null, "Caf\u00e9", "Hilltown", false, List.of(SampleCities.underhillUnderground()), null, List.of("probe_race"), true);
        Messages.ArenaSave s = Envelope.decode(Envelope.json(Protocol.ARENA_SAVE, new Messages.ArenaSave("w", a, 7)).encode()).read(Messages.ArenaSave.class);
        assertEquals(a, s.arena());
        assertEquals(7, s.ref());
        // an older plugin's welcome has no word about play areas: then there are none
        Messages.Welcome old = com.pintland.regiontool.common.net.Json.GSON.fromJson(
                "{\"proto\":1,\"minProto\":1,\"allowed\":true,\"world\":\"w\",\"worldMinY\":-64,\"worldMaxY\":319,\"towns\":true}", Messages.Welcome.class);
        assertTrue(old.towns());
        assertFalse(old.arenas());
    }
}
