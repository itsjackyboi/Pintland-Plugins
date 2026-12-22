package com.pintland.regiontool.common.geom;

import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A {@link Volume} that remembers the floors and ceilings of every column it was asked about, in tiles of
 * 16 x 16. The first question in a tile works them out; every later one is a single lookup, however many
 * corners the shape has. Never changes, and safe to ask from any number of threads at once.
 */
public final class Columns {
    private static final int[] NONE = {};

    public final Volume volume;
    private final ConcurrentHashMap<Long, int[][]> tiles = new ConcurrentHashMap<>();

    public Columns(Volume volume) {
        this.volume = volume;
    }

    public boolean contains(int x, int y, int z) {
        if (y < volume.minY || y > volume.maxY) return false;
        int[] s = at(x, z);
        for (int i = 0; i < s.length; i += 2) {
            if (y < s[i]) return false;
            if (y <= s[i + 1]) return true;
        }
        return false;
    }

    /** {floor, ceiling, floor, ceiling, ...} of one column, lowest first; empty outside the shape. The caller may keep it. */
    public int[] spans(int x, int z) {
        return at(x, z).clone();
    }

    private int[] at(int x, int z) {
        if (x < volume.minX || x > volume.maxX || z < volume.minZ || z > volume.maxZ) return NONE;
        int tx = x >> 4, tz = z >> 4;
        long key = (long) tx << 32 | tz & 0xFFFFFFFFL;
        int[][] tile = tiles.get(key);
        if (tile == null) tile = tiles.computeIfAbsent(key, k -> work(tx, tz));
        return tile[(z & 15) << 4 | x & 15];
    }

    private int[][] work(int tx, int tz) {
        int[][] out = new int[256][];
        int[] last = NONE;
        for (int i = 0; i < 256; i++) {
            int[] s = volume.spans(tx * 16 + (i & 15), tz * 16 + (i >> 4));
            if (s.length == 0) s = NONE;
            else if (Arrays.equals(s, last)) s = last; // most columns are like the one before: keep one copy
            else last = s;
            out[i] = s;
        }
        return out;
    }
}
