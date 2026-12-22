package com.pintland.hungergames.arena;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.LongPredicate;

/**
 * Chooses where spawned blocks go, from the spots the arena scan proved reachable. Every pick is checked
 * against the live world again right before use, so a spot that changed since the scan is skipped.
 */
public final class SpotPicker {

    private final BlockRules rules;
    private final List<Long> taken = new ArrayList<>();

    public SpotPicker(BlockRules rules) {
        this.rules = rules;
    }

    /** Remembers a spot so later picks keep their distance from it. */
    public void take(long pos) {
        taken.add(pos);
    }

    /**
     * Picks up to {@code count} spots that match {@code filter}, at least {@code spacing} blocks from each
     * other and from everything already taken. If that leaves some unpicked, the spacing is halved and
     * it tries again (never below 2, so spawned chests never touch and merge).
     */
    public List<Long> pick(World world, long[] spots, LongPredicate filter, int count, double spacing, Random rnd) {
        List<Long> candidates = new ArrayList<>();
        for (long s : spots) {
            if (filter.test(s)) candidates.add(s);
        }
        List<Long> picked = new ArrayList<>();
        double gap = spacing;
        while (picked.size() < count && !candidates.isEmpty()) {
            int tries = Math.max(200, (count - picked.size()) * 200);
            for (int t = 0; t < tries && picked.size() < count; t++) {
                long s = candidates.get(rnd.nextInt(candidates.size()));
                if (!farEnough(s, gap) || !stillFree(world, s)) continue;
                picked.add(s);
                taken.add(s);
            }
            if (gap <= 2) break;
            gap = Math.max(2, gap / 2);
        }
        return picked;
    }

    private boolean farEnough(long s, double gap) {
        double gapSq = gap * gap;
        for (long o : taken) {
            double dx = Pos.x(s) - Pos.x(o), dy = Pos.y(s) - Pos.y(o), dz = Pos.z(s) - Pos.z(o);
            if (dx * dx + dy * dy + dz * dz < gapSq) return false;
        }
        return true;
    }

    /** The scan's chest rules, checked on the real world: air here and above, a full block below, no storage beside, nobody there. */
    public boolean stillFree(World w, long s) {
        Block b = w.getBlockAt(Pos.x(s), Pos.y(s), Pos.z(s));
        if (!b.getType().isAir() || !b.getRelative(BlockFace.UP).getType().isAir()) return false;
        if (!rules.full(b.getRelative(BlockFace.DOWN).getType())) return false;
        for (BlockFace f : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
            Material side = b.getRelative(f).getType();
            if (rules.nearStorage(side)) return false;
        }
        // Never on top of an NPC, an item frame, a painting or anything else that already has the spot.
        return w.getNearbyEntities(BoundingBox.of(b).expand(0.3), e -> !(e instanceof Player) || e.hasMetadata("NPC")).isEmpty();
    }
}
