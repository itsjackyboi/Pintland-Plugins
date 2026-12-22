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

    private static boolean edgeInside(Columns region, Square s) {
        int maxX = s.minX + s.size - 1, maxZ = s.minZ + s.size - 1;
        IntPredicate all = i -> region.contains(s.minX + i, s.minZ) && region.contains(s.minX + i, maxZ)
                && region.contains(s.minX, s.minZ + i) && region.contains(maxX, s.minZ + i);
        for (int i = 0; i < s.size; i++) if (!all.test(i)) return false;
        return true;
    }
}
