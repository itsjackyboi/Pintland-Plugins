package com.pintland.krunker.rules;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

public final class Teams {

    private Teams() {}

    /** Random teams whose sizes differ by at most one; which team gets the extra player is random too. */
    public static Map<UUID, Side> split(Collection<UUID> players, Random random) {
        List<UUID> order = new ArrayList<>(players);
        Collections.shuffle(order, random);
        Side.Team team = random.nextBoolean() ? Side.Team.RED : Side.Team.BLUE;
        Map<UUID, Side> sides = new LinkedHashMap<>();
        for (UUID id : order) {
            sides.put(id, team);
            team = team.other();
        }
        return sides;
    }

    /** Respawn time in ticks: a smaller team waits less, in proportion, but never under half the time. */
    public static int respawnTicks(int baseTicks, int ownSize, int otherSize) {
        if (ownSize <= 0 || ownSize >= otherSize) return baseTicks;
        return Math.max(baseTicks / 2, Math.round(baseTicks * (float) ownSize / otherSize));
    }
}
