package com.pintland.regiontool.common.geom;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Deliberately awkward town outlines, used by the tests (unit and in-game) to prove odd shapes work
 * with WorldGuard: concave bays, a winding band, two combs whose teeth interlock, a ring town around a
 * core town (a "keyhole" outline, since WorldGuard polygons can't have holes), a 200-corner coastline
 * and a spiky star. All are full height and sit in the area x 280..820, z -110..340.
 *
 * <p>Corners are block coordinates, and WorldGuard counts the blocks an edge runs through as inside.
 * So a straight border sits on the last block that belongs to the town.
 */
public final class SampleCities {
    private SampleCities() {}

    public static final int LO = -64, HI = 319;

    static Shape poly(int... xz) {
        List<Col> pts = new ArrayList<>();
        for (int i = 0; i < xz.length; i += 2) pts.add(new Col(xz[i], xz[i + 1]));
        return Shape.polygon(pts, LO, HI);
    }

    /** A harbour town wrapped round a bay that opens to the east, with angled corners. 12 corners. */
    public static Shape harbour() {
        return poly(300, -60, 360, -60, 380, -40, 380, -20, 330, -20, 320, -10,
                320, 10, 330, 20, 380, 20, 380, 40, 360, 60, 300, 60);
    }

    /**
     * A band that winds up and down three times: columns x 420..427, 444..451 and 468..475 from z -80
     * to 80, joined by a bar along the top (first to second) and the bottom (second to third).
     */
    public static Shape serpentine() {
        return poly(420, -80, 427, -80, 427, 73, 444, 73, 444, -80, 475, -80,
                475, 80, 468, 80, 468, -73, 451, -73, 451, 80, 420, 80);
    }

    /** The blocks the serpentine is meant to cover, as rectangles {x0, z0, x1, z1}, for checking. */
    public static List<int[]> serpentineBlocks() {
        return List.of(new int[] {420, -80, 427, 80}, new int[] {444, -80, 451, 80}, new int[] {468, -80, 475, 80},
                new int[] {420, 73, 451, 80}, new int[] {444, -80, 475, -73});
    }

    /** A comb: spine z -100..-90 across x 600..639, teeth 5 wide pointing north up to z -40. */
    public static Shape combA() {
        List<Col> pts = new ArrayList<>(List.of(new Col(600, -100), new Col(639, -100), new Col(639, -90)));
        for (int k = 3; k >= 0; k--) {
            int x0 = 600 + 10 * k, x1 = x0 + 4;
            pts.add(new Col(x1, -90));
            pts.add(new Col(x1, -40));
            pts.add(new Col(x0, -40));
            if (k > 0) pts.add(new Col(x0, -90));
        }
        return Shape.polygon(pts, LO, HI);
    }

    /** The other comb: spine z -39..-30, teeth pointing south down to z -89, in the gaps of comb A. */
    public static Shape combB() {
        List<Col> pts = new ArrayList<>(List.of(new Col(600, -30), new Col(639, -30)));
        for (int k = 3; k >= 0; k--) {
            int x0 = 605 + 10 * k, x1 = x0 + 4;
            pts.add(new Col(x1, k == 3 ? -30 : -39));
            pts.add(new Col(x1, -89));
            pts.add(new Col(x0, -89));
            pts.add(new Col(x0, -39));
        }
        pts.add(new Col(600, -39));
        // drop the repeated first corner of the last tooth run (x 639 at -30 is already the start of its side)
        List<Col> clean = new ArrayList<>();
        for (Col c : pts) {
            if (clean.isEmpty() || !clean.get(clean.size() - 1).equals(c)) clean.add(c);
        }
        return Shape.polygon(clean, LO, HI);
    }

    /**
     * A ring town round a hole, drawn as one outline with a slit: in along x = 750 from the outer
     * edge, round the hole, and back out. Outer square x 700..800, z -50..50; the hole's border is
     * x 730..770, z -20..20 (the ring owns those border blocks).
     */
    public static Shape ring() {
        return poly(700, -50, 750, -50, 750, -20, 730, -20, 730, 20, 770, 20,
                770, -20, 750, -20, 750, -50, 800, -50, 800, 50, 700, 50);
    }

    /** The core town that fills the ring's hole, one block inside the hole's border. */
    public static Shape core() {
        return poly(731, -19, 769, -19, 769, 19, 731, 19);
    }

    /** A wiggly coastline with 200 corners round (400, 250), each one sorted by angle so edges never cross. */
    public static Shape coast() {
        List<Col> pts = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            double a = i * 2 * Math.PI / 200;
            double r = 80 + 14 * Math.sin(5 * a) + 6 * Math.sin(13 * a + 1) + 3 * Math.sin(29 * a);
            Col c = new Col(400 + (int) Math.round(Math.cos(a) * r), 250 + (int) Math.round(Math.sin(a) * r));
            if (pts.isEmpty() || !pts.get(pts.size() - 1).equals(c)) pts.add(c);
        }
        if (pts.get(0).equals(pts.get(pts.size() - 1))) pts.remove(pts.size() - 1);
        return Shape.polygon(pts, LO, HI);
    }

    /** A nine-pointed star: long thin spikes with edges at many different angles. */
    public static Shape star() {
        List<Col> pts = new ArrayList<>();
        for (int i = 0; i < 18; i++) {
            double a = i * Math.PI / 9 - Math.PI / 2;
            double r = i % 2 == 0 ? 70 : 24;
            pts.add(new Col(650 + (int) Math.round(Math.cos(a) * r), 250 + (int) Math.round(Math.sin(a) * r)));
        }
        return Shape.polygon(pts, LO, HI);
    }

    /** Hilltown: a town drawn straight up from the bottom of the world, as a plain WorldGuard region would be. */
    public static Shape hilltown() {
        return poly(1000, 0, 1080, 0, 1080, 70, 1000, 70);
    }

    /** Underhill's streets, right beside Hilltown, one block clear of it. */
    public static Shape underhillStreets() {
        return Shape.polygon(List.of(new Col(930, 5), new Col(999, 0), new Col(999, 70), new Col(940, 60)), 20, HI);
    }

    /**
     * Underhill's underground: a different outline that runs well under Hilltown, with a floor that
     * drops away and a ceiling that slopes down as it goes east.
     */
    public static Shape underhillUnderground() {
        return Shape.uneven(List.of(new Col(930, 5), new Col(1000, 10), new Col(1050, 15), new Col(1045, 50), new Col(990, 60), new Col(940, 60)),
                List.of(-20, -40, -60, -55, -35, -20), List.of(19, 19, -10, -12, 19, 19));
    }

    /** Every sample town by region id, in the order the in-game test defines them. */
    public static Map<String, Shape> all() {
        Map<String, Shape> m = new LinkedHashMap<>();
        m.put("serpentine", serpentine());
        m.put("comb_a", combA());
        m.put("comb_b", combB());
        m.put("ring_town", ring());
        m.put("core_town", core());
        m.put("coast_town", coast());
        m.put("star_town", star());
        return m;
    }
}
