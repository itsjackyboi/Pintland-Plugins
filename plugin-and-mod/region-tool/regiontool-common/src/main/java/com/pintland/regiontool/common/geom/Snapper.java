package com.pintland.regiontool.common.geom;

import java.util.List;

/**
 * Pulls a corner you are placing or dragging onto the nearest block that sits right next to a
 * neighbour region without belonging to it.
 *
 * <p>WorldGuard counts a region's edge blocks as inside, so a corner placed <i>on</i> a neighbour's
 * edge would share those blocks. The snapper never does that: it picks a column that no neighbour
 * owns, but that touches (side or corner) a column a neighbour does own.
 */
public final class Snapper {
    private Snapper() {}

    /** How far, in blocks, a corner is pulled towards a neighbour. */
    public static final int DEFAULT_RADIUS = 3;

    /**
     * @param wanted     the column under the cursor
     * @param neighbours regions to keep clear of (the caller has already dropped any whose Y range
     *                   misses ours)
     * @return the snapped column, or {@code wanted} unchanged when no neighbour is within the radius
     */
    public static Col snap(Col wanted, List<Footprint> neighbours, int radius) {
        if (neighbours.isEmpty() || radius <= 0) return wanted;
        int x0 = wanted.x() - radius, x1 = wanted.x() + radius;
        int z0 = wanted.z() - radius, z1 = wanted.z() + radius;
        boolean any = false;
        for (Footprint n : neighbours) {
            if (n.minX <= x1 + 1 && n.maxX >= x0 - 1 && n.minZ <= z1 + 1 && n.maxZ >= z0 - 1) {
                any = true;
                break;
            }
        }
        if (!any) return wanted;

        Col best = null;
        long bestD = Long.MAX_VALUE;
        for (int z = z0; z <= z1; z++) {
            for (int x = x0; x <= x1; x++) {
                if (owned(neighbours, x, z) || !touchesOwned(neighbours, x, z)) continue;
                Col c = new Col(x, z);
                long d = c.dist2(wanted);
                if (d < bestD || (d == bestD && prefer(c, best, neighbours))) {
                    best = c;
                    bestD = d;
                }
            }
        }
        return best == null ? wanted : best;
    }

    /**
     * When two clean, touching columns are exactly as close to the cursor, which one wins?
     * Both are always safe (neither belongs to a neighbour), so this only changes how a border looks,
     * mostly near a neighbour's corner. Must be consistent: never prefer a over b and b over a.
     *
     * @return true if {@code a} should be chosen over {@code b}
     */
    static boolean prefer(Col a, Col b, List<Footprint> neighbours) {
        // TODO(human): choose the tie-break rule. The placeholder below just picks the lower x, then z.
        return a.x() < b.x() || (a.x() == b.x() && a.z() < b.z());
    }

    /**
     * Snaps a side face of a box being dragged so it stops one block short of a neighbour: the face's
     * own row of blocks is clear, and the row just beyond it belongs to the neighbour. Only that one
     * row is checked, so it stays quick for huge boxes. Top and bottom faces are not snapped.
     *
     * @param edge the block boundary the drag wants (see {@link Edits#setFace})
     * @return the box with the face at the snapped edge, or at {@code edge} when nothing is in reach
     */
    public static Shape snapBoxFace(Shape start, Face face, int edge, List<Footprint> neighbours, int radius, int worldMinY, int worldMaxY) {
        Shape wanted = Edits.setFace(start, face, edge, worldMinY, worldMaxY);
        if (face.axis == 1 || !start.isCuboid() || neighbours.isEmpty() || radius <= 0) return wanted;
        int lo = face.axis == 0 ? start.minZ() : start.minX();
        int hi = face.axis == 0 ? start.maxZ() : start.maxX();
        int out = face.max ? 1 : -1;
        for (int d = 0; d <= radius; d++) {
            for (int sign : d == 0 ? new int[] {1} : new int[] {-1, 1}) {
                int e = edge + sign * d;
                // the face's own row is the last block inside: e - 1 for a high face, e for a low one
                int row = face.max ? e - 1 : e;
                Shape s = Edits.setFace(start, face, e, worldMinY, worldMaxY);
                int realRow = face.max ? (face.axis == 0 ? s.maxX() : s.maxZ()) : (face.axis == 0 ? s.minX() : s.minZ());
                if (realRow != row) continue; // the face hit the opposite side
                if (!rowOwned(neighbours, face.axis, row, lo, hi) && rowOwned(neighbours, face.axis, row + out, lo, hi)) {
                    return s;
                }
            }
        }
        return wanted;
    }

    /**
     * Like {@link #snapBoxFace}, for a wall of a polygon: the push (in blocks) nearest the wanted one
     * where the wall's own blocks are clear and a step further would touch a neighbour.
     */
    public static int snapWall(Shape start, int wall, int blocks, List<Footprint> neighbours, int radius) {
        if (neighbours.isEmpty()) return blocks;
        for (int d = 0; d <= radius; d++) {
            for (int b : d == 0 ? new int[] {blocks} : new int[] {blocks - d, blocks + d}) {
                if (!wallOwned(Edits.pushWall(start, wall, b), wall, neighbours)
                        && wallOwned(Edits.pushWall(start, wall, b + 1), wall, neighbours)) return b;
            }
        }
        return blocks;
    }

    private static boolean wallOwned(Shape s, int wall, List<Footprint> neighbours) {
        Col a = s.points().get(wall), b = s.points().get((wall + 1) % s.points().size());
        int steps = Math.max(1, Math.max(Math.abs(b.x() - a.x()), Math.abs(b.z() - a.z())));
        for (int i = 0; i <= steps; i++) {
            int x = (int) Math.round(a.x() + (b.x() - a.x()) * (double) i / steps), z = (int) Math.round(a.z() + (b.z() - a.z()) * (double) i / steps);
            if (owned(neighbours, x, z)) return true;
        }
        return false;
    }

    /** Whether any column in the row (x = row for the x axis, z = row for z) from lo to hi is owned. */
    static boolean rowOwned(List<Footprint> neighbours, int axis, int row, int lo, int hi) {
        for (int i = lo; i <= hi; i++) {
            if (axis == 0 ? owned(neighbours, row, i) : owned(neighbours, i, row)) return true;
        }
        return false;
    }

    static boolean owned(List<Footprint> neighbours, int x, int z) {
        for (Footprint n : neighbours) {
            if (n.containsColumn(x, z)) return true;
        }
        return false;
    }

    static boolean touchesOwned(List<Footprint> neighbours, int x, int z) {
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                if ((dx != 0 || dz != 0) && owned(neighbours, x + dx, z + dz)) return true;
            }
        }
        return false;
    }
}
