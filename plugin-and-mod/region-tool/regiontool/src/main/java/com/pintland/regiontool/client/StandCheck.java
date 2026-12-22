package com.pintland.regiontool.client;

import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.common.geom.Volume;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Looks for one spot in the play area where a player could stand, a little every tick, so it is never felt.
 * It skips about the area instead of going row by row, so where there is a spot it usually turns up at once.
 */
final class StandCheck {

    /** NONE is only said when the whole area was loaded and looked through. EMPTY: everything is cut out. */
    enum Result { WAITING, FOUND, NONE, EMPTY, UNKNOWN }

    private static final int BLOCKS_PER_TICK = 20_000, COLUMNS_PER_TICK = 2_000;
    private static final long GIVE_UP = 4_000_000;

    private Volume volume;
    private Result result = Result.WAITING;
    private long at, done, total, stride, looked, doneAt;
    private boolean missing, any;

    void restart(List<Shape> parts, List<Shape> cuts) {
        volume = parts.isEmpty() ? null : new Volume(parts, cuts);
        result = Result.WAITING;
        begin();
    }

    private void begin() {
        at = done = looked = 0;
        missing = any = false;
        if (volume == null) return;
        total = (long) (volume.maxX - volume.minX + 1) * (volume.maxZ - volume.minZ + 1);
        stride = Math.max(1, (long) (total * 0.6180339887));
        while (gcd(stride, total) != 1) stride++;
    }

    Result result() {
        return result;
    }

    void tick(ClientLevel level) {
        if (volume == null || level == null) return;
        if (result != Result.WAITING) {
            // parts of it weren't loaded: look again now and then, you may have flown closer
            if (result != Result.UNKNOWN || System.currentTimeMillis() - doneAt < 5000) return;
            begin();
            result = Result.WAITING;
        }
        long stop = looked + BLOCKS_PER_TICK;
        int width = volume.maxX - volume.minX + 1;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int n = 0; n < COLUMNS_PER_TICK && looked < stop && done < total; n++, done++) {
            int x = volume.minX + (int) (at % width), z = volume.minZ + (int) (at / width);
            at = (at + stride) % total;
            int[] s = volume.spans(x, z);
            if (s.length == 0) continue;
            any = true;
            if (!level.hasChunk(x >> 4, z >> 4)) {
                missing = true;
                continue;
            }
            int surface = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
            for (int i = s.length - 2; i >= 0; i -= 2) {
                for (int y = Math.min(surface, s[i + 1] - 1); y >= s[i]; y--) {
                    looked++;
                    if (free(level, pos.set(x, y, z)) && free(level, pos.set(x, y + 1, z)) && solid(level, pos.set(x, y - 1, z))) {
                        finish(Result.FOUND);
                        return;
                    }
                }
            }
        }
        if (done >= total) finish(!any ? Result.EMPTY : missing ? Result.UNKNOWN : Result.NONE);
        else if (looked > GIVE_UP) finish(Result.UNKNOWN);
    }

    private void finish(Result r) {
        result = r;
        doneAt = System.currentTimeMillis();
    }

    private static boolean free(ClientLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        return s.getCollisionShape(level, p).isEmpty() && s.getFluidState().isEmpty();
    }

    private static boolean solid(ClientLevel level, BlockPos p) {
        return !level.getBlockState(p).getCollisionShape(level, p).isEmpty();
    }

    private static long gcd(long a, long b) {
        return b == 0 ? a : gcd(b, a % b);
    }
}
