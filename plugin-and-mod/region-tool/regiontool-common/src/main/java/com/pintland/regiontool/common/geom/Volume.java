package com.pintland.regiontool.common.geom;

import java.util.Arrays;
import java.util.List;

/**
 * The blocks a whole town owns: every part added together, minus the parts of any town it makes room
 * for. The region in WorldGuard, the overlap check and the mod's warnings all ask this same class.
 */
public final class Volume {
    private static final int[] NONE = {};

    public final Solid[] parts, cuts;
    public final int minX, minZ, maxX, maxZ, minY, maxY;

    public Volume(List<Shape> parts, List<Shape> cuts) {
        this.parts = parts.stream().map(Solid::new).toArray(Solid[]::new);
        this.cuts = cuts.stream().map(Solid::new).toArray(Solid[]::new);
        minX = parts.stream().mapToInt(Shape::minX).min().orElse(0);
        minZ = parts.stream().mapToInt(Shape::minZ).min().orElse(0);
        maxX = parts.stream().mapToInt(Shape::maxX).max().orElse(-1);
        maxZ = parts.stream().mapToInt(Shape::maxZ).max().orElse(-1);
        minY = parts.stream().mapToInt(Shape::minY).min().orElse(0);
        maxY = parts.stream().mapToInt(Shape::maxY).max().orElse(-1);
    }

    public static Volume of(Shape s) {
        return new Volume(List.of(s), List.of());
    }

    public boolean contains(int x, int y, int z) {
        boolean in = false;
        for (int i = 0; i < parts.length && !in; i++) in = parts[i].contains(x, y, z);
        if (!in) return false;
        for (Solid c : cuts) if (c.contains(x, y, z)) return false;
        return true;
    }

    /** The runs of blocks owned in one column, lowest first, as {low, high, low, high, ...}. */
    public int[] spans(int x, int z) {
        int n = 0;
        int[] s = NONE;
        for (Solid p : parts) {
            if (!p.foot.containsColumn(x, z)) continue;
            s = Arrays.copyOf(s, n + 2);
            s[n++] = p.floor(x, z);
            s[n++] = p.ceiling(x, z);
        }
        if (n == 0) return NONE;
        if (n > 2) s = merge(s);
        for (Solid c : cuts) {
            if (s.length > 0 && c.foot.containsColumn(x, z)) s = subtract(s, c.floor(x, z), c.ceiling(x, z));
        }
        return s;
    }

    private static int[] merge(int[] s) {
        int[][] runs = new int[s.length / 2][];
        for (int i = 0; i < runs.length; i++) runs[i] = new int[] {s[2 * i], s[2 * i + 1]};
        Arrays.sort(runs, (a, b) -> Integer.compare(a[0], b[0]));
        int[] out = new int[s.length];
        int n = 0;
        for (int[] r : runs) {
            if (n > 0 && r[0] <= out[n - 1] + 1) {
                out[n - 1] = Math.max(out[n - 1], r[1]);
            } else {
                out[n++] = r[0];
                out[n++] = r[1];
            }
        }
        return Arrays.copyOf(out, n);
    }

    private static int[] subtract(int[] s, int lo, int hi) {
        int[] out = new int[s.length + 2];
        int n = 0;
        for (int i = 0; i < s.length; i += 2) {
            if (s[i] < lo) {
                out[n++] = s[i];
                out[n++] = Math.min(s[i + 1], lo - 1);
            }
            if (s[i + 1] > hi) {
                out[n++] = Math.max(s[i], hi + 1);
                out[n++] = s[i + 1];
            }
        }
        return Arrays.copyOf(out, n);
    }

    /** True when there is not a single block left. */
    public boolean isEmpty() {
        for (int z = minZ; z <= maxZ; z++) {
            for (int x = minX; x <= maxX; x++) if (spans(x, z).length > 0) return false;
        }
        return true;
    }

    /**
     * The plain polygon WorldGuard keeps on file for a town: the outline of its only part, or for
     * several parts a simple outline round all of them. WorldGuard uses it to decide which chunks to ask
     * about, so it must reach every block, with a little over on the far sides (see {@link WgChunkCache}).
     */
    public static Shape outline(List<Shape> parts) {
        int lo = parts.stream().mapToInt(Shape::minY).min().orElse(0), hi = parts.stream().mapToInt(Shape::maxY).max().orElse(0);
        if (parts.size() == 1 && parts.get(0).isPolygon() && WgChunkCache.missed(parts.get(0)).isEmpty()) {
            return Shape.polygon(parts.get(0).points(), lo, hi);
        }
        List<Col> all = parts.stream().flatMap(p -> p.toPolygon().points().stream())
                .flatMap(c -> List.of(c, c.plus(1, 0), c.plus(0, 1), c.plus(1, 1)).stream()).distinct()
                .sorted((a, b) -> a.x() != b.x() ? Integer.compare(a.x(), b.x()) : Integer.compare(a.z(), b.z())).toList();
        Col[] hull = new Col[all.size() * 2];
        int n = 0;
        for (int pass = 0; pass < 2; pass++) {
            int start = n;
            for (int i = 0; i < all.size(); i++) {
                Col c = all.get(pass == 0 ? i : all.size() - 1 - i);
                while (n - start >= 2 && PolygonMath.orient(hull[n - 2], hull[n - 1], c) <= 0) n--;
                hull[n++] = c;
            }
            n--;
        }
        return Shape.polygon(Arrays.asList(hull).subList(0, n), lo, hi);
    }
}
