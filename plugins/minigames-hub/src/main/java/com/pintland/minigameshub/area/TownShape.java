package com.pintland.minigameshub.area;

import org.bukkit.util.BoundingBox;

import java.util.function.IntPredicate;

/**
 * Finds the squares that fit completely inside a region of any shape. A region drawn as a polygon is wider in some
 * places than others, so its outer box can't be used as a border.
 */
public final class TownShape {

    /** Is this block column inside the region? */
    public interface Columns {
        boolean contains(int x, int z);
    }

    /** A square of block columns: its north-west corner and side length. */
    public record Square(int minX, int minZ, int size) {}

    /** Block columns that have to be in the square, both ends included. */
    public record Rect(int minX, int minZ, int maxX, int maxZ) {}

    private static final int COVER_CELLS = 768;
    private static final int CELLS = 384; // large regions are looked at every few blocks

    private TownShape() {}

    /**
     * The square of at most {@code wanted} blocks that fits, as close to the region's middle as possible. If none
     * that big fits, the largest one that does. Null if the region is empty.
     */
    public static Square fit(Columns region, BoundingBox bounds, int wanted) {
        int x0 = (int) bounds.getMinX(), z0 = (int) bounds.getMinZ();
        int w = (int) bounds.getWidthX(), d = (int) bounds.getWidthZ();
        if (w <= 0 || d <= 0) return null;
        int step = Math.max(1, (Math.max(w, d) + CELLS - 1) / CELLS);
        int cols = (w + step - 1) / step, rows = (d + step - 1) / step;

        // side[r][c] = largest square of cells whose south-east cell is (c, r), the classic dynamic programme.
        int[][] side = new int[rows][cols];
        int largest = 0;
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                if (!region.contains(x0 + c * step, z0 + r * step)) continue;
                side[r][c] = r == 0 || c == 0 ? 1
                        : 1 + Math.min(side[r - 1][c - 1], Math.min(side[r - 1][c], side[r][c - 1]));
                largest = Math.max(largest, side[r][c]);
            }
        }
        if (largest == 0) return null;
        int want = Math.max(1, Math.min(largest, (Math.min(wanted, 1 << 20) + step - 1) / step + (step > 1 ? 1 : 0)));
        double midX = x0 + w / 2.0, midZ = z0 + d / 2.0;
        Square best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                if (side[r][c] < want) continue;
                // Cells are sampled at their north-west corner, so only the blocks between samples are certain.
                int size = Math.min(wanted, (want - 1) * step + 1);
                int spare = ((want - 1) * step + 1 - size) / 2;
                int minX = x0 + (c - want + 1) * step + spare, minZ = z0 + (r - want + 1) * step + spare;
                double dx = minX + size / 2.0 - midX, dz = minZ + size / 2.0 - midZ;
                double distance = dx * dx + dz * dz;
                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = new Square(minX, minZ, size);
                }
            }
        }
        // Block by block along the edge: a region is one closed outline, so if the edge is inside, so is the rest.
        while (best != null && step > 1 && !edgeInside(region, best)) {
            best = best.size <= 2 ? null : new Square(best.minX + 1, best.minZ + 1, best.size - 2);
        }
        return best;
    }

    /**
     * Like {@link #fit(Columns, BoundingBox, int)}, but the square has to contain all of {@code must}, and may be larger
     * than {@code wanted} if that needs it. Null if there is no such square inside the region.
     */
    public static Square fit(Columns region, BoundingBox bounds, int wanted, Rect must) {
        if (must == null) return fit(region, bounds, wanted);
        int need = Math.max(must.maxX - must.minX, must.maxZ - must.minZ) + 1;
        int want = Math.max(wanted, need);
        // Every square that could do lies within this window.
        int x0 = Math.max((int) bounds.getMinX(), must.maxX - want + 1), z0 = Math.max((int) bounds.getMinZ(), must.maxZ - want + 1);
        int x1 = Math.min((int) bounds.getMaxX(), must.minX + want), z1 = Math.min((int) bounds.getMaxZ(), must.minZ + want);
        int w = x1 - x0, d = z1 - z0;
        if (must.minX < x0 || must.minZ < z0 || must.maxX >= x1 || must.maxZ >= z1) return null;
        int step = Math.max(1, (Math.max(w, d) + COVER_CELLS - 1) / COVER_CELLS);
        int cols = (w - 1) / step + 1, rows = (d - 1) / step + 1;
        double midX = bounds.getCenterX(), midZ = bounds.getCenterZ();

        int cellsWanted = (want - 1 + step - 1) / step + 1;
        int[][] side = new int[rows][cols];
        Square best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                int x = x0 + c * step, z = z0 + r * step;
                if (!region.contains(x, z)) continue;
                side[r][c] = r == 0 || c == 0 ? 1
                        : 1 + Math.min(side[r - 1][c - 1], Math.min(side[r - 1][c], side[r][c - 1]));
                // The largest one with its south-east corner here, trimmed to the wanted size.
                int whole = (Math.min(side[r][c], cellsWanted) - 1) * step + 1, size = Math.min(want, whole);
                int minX = x - whole + 1, minZ = z - whole + 1;
                if (x < must.maxX || z < must.maxZ || minX > must.minX || minZ > must.minZ) continue;
                minX = place(minX, x - size + 1, must.minX, must.maxX, size, midX);
                minZ = place(minZ, z - size + 1, must.minZ, must.maxZ, size, midZ);
                double dx = minX + size / 2.0 - midX, dz = minZ + size / 2.0 - midZ;
                double distance = dx * dx + dz * dz;
                if (best == null || size > best.size || size == best.size && distance < bestDistance) {
                    bestDistance = distance;
                    best = new Square(minX, minZ, size);
                }
            }
        }
        if (step == 1) return best;
        // Only every few blocks were looked at. Shrink around the spots until the edge really is inside.
        while (best != null && !edgeInside(region, best)) {
            int size = best.size - 1;
            if (size < need) {
                best = null;
            } else {
                boolean west = must.minX - best.minX > best.minX + best.size - 1 - must.maxX;
                boolean north = must.minZ - best.minZ > best.minZ + best.size - 1 - must.maxZ;
                best = new Square(best.minX + (west ? 1 : 0), best.minZ + (north ? 1 : 0), size);
            }
        }
        if (best != null) return best;
        // The spots are close to the region's edge: slide the smallest square that holds them along its free side.
        for (int minX = must.maxX - need + 1; minX <= must.minX; minX++) {
            for (int minZ = must.maxZ - need + 1; minZ <= must.minZ; minZ++) {
                Square s = new Square(minX, minZ, need);
                if (edgeInside(region, s)) return s;
            }
        }
        return null;
    }

    /** Where to start along one axis, from {@code low} to {@code high}: around the spots, as close to the middle as can be. */
    private static int place(int low, int high, int mustMin, int mustMax, int size, double middle) {
        int from = Math.max(low, mustMax - size + 1), to = Math.min(high, mustMin);
        return Math.max(from, Math.min(to, (int) Math.round(middle - size / 2.0)));
    }

    private static boolean edgeInside(Columns region, Square s) {
        int maxX = s.minX + s.size - 1, maxZ = s.minZ + s.size - 1;
        IntPredicate all = i -> region.contains(s.minX + i, s.minZ) && region.contains(s.minX + i, maxZ)
                && region.contains(s.minX, s.minZ + i) && region.contains(maxX, s.minZ + i);
        for (int i = 0; i < s.size; i++) if (!all.test(i)) return false;
        return true;
    }
}
