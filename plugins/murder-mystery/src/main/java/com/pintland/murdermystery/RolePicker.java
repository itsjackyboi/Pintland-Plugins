package com.pintland.murdermystery;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.random.RandomGenerator;

/** Draws the roles. The longer ago someone was murderer or sheriff, the more likely they are to be it again. */
final class RolePicker {

    private final double fairness;
    private final RandomGenerator random;
    /** Matches played since they last had the role. */
    private final Map<Role, Map<UUID, Integer>> since = Map.of(Role.MURDERER, new HashMap<>(), Role.SHERIFF, new HashMap<>());

    RolePicker(double fairness, RandomGenerator random) {
        this.fairness = fairness;
        this.random = random;
    }

    Map<UUID, Role> pick(List<UUID> players, int murderers) {
        Map<UUID, Role> roles = new HashMap<>();
        List<UUID> left = new ArrayList<>(players);
        for (int i = 0; i < murderers && left.size() > 1; i++) roles.put(draw(left, Role.MURDERER), Role.MURDERER);
        if (!left.isEmpty()) roles.put(draw(left, Role.SHERIFF), Role.SHERIFF);
        for (UUID id : left) roles.put(id, Role.INNOCENT);
        since.forEach((role, map) -> {
            for (UUID id : players) {
                if (roles.get(id) == role) map.put(id, 0);
                else map.merge(id, 1, Integer::sum);
            }
        });
        return roles;
    }

    private UUID draw(List<UUID> from, Role role) {
        double[] chance = new double[from.size()];
        double total = 0;
        for (int i = 0; i < chance.length; i++) {
            // Someone new counts as average, not as someone who has waited for ever.
            chance[i] = 1 + fairness * Math.min(10, since.get(role).getOrDefault(from.get(i), 1));
            total += chance[i];
        }
        double at = random.nextDouble() * total;
        for (int i = 0; i < chance.length - 1; i++) {
            at -= chance[i];
            if (at < 0) return from.remove(i);
        }
        return from.removeLast();
    }
}
