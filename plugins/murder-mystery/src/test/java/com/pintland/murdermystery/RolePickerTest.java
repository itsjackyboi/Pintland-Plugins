package com.pintland.murdermystery;

import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RolePickerTest {

    private static List<UUID> players(int n) {
        return Stream.generate(UUID::randomUUID).limit(n).toList();
    }

    @Test
    void theRightNumberOfEach() {
        for (int n = 4; n <= 12; n++) {
            int murderers = n >= 9 ? 2 : 1;
            Map<UUID, Role> roles = new RolePicker(1, new Random(n)).pick(players(n), murderers);
            assertEquals(n, roles.size());
            assertEquals(murderers, Collections.frequency(roles.values(), Role.MURDERER));
            assertEquals(1, Collections.frequency(roles.values(), Role.SHERIFF));
        }
    }

    @Test
    void everyoneGetsTheirTurnButNobodyIsCertain() {
        List<UUID> six = players(6);
        RolePicker picker = new RolePicker(1, new Random(8));
        Map<UUID, Integer> times = new HashMap<>();
        int twice = 0, matches = 6000;
        UUID last = null;
        for (int i = 0; i < matches; i++) {
            UUID now = picker.pick(six, 1).entrySet().stream().filter(e -> e.getValue() == Role.MURDERER).findFirst().orElseThrow().getKey();
            if (now.equals(last)) twice++;
            times.merge(now, 1, Integer::sum);
            last = now;
        }
        for (int t : times.values()) assertTrue(Math.abs(t - 1000) < 100, times.toString());
        // Pure chance would be one in six. Less often is the point, but never is a giveaway.
        assertTrue(twice > matches / 50 && twice < matches / 10, "twice in a row: " + twice);
    }

    @Test
    void theArrowPointsWhereYouWouldTurn() {
        // Yaw 0 looks south (+z). East (+x) is then to your left.
        assertEquals("↑", Hint.arrow(0, 10, 0));
        assertEquals("←", Hint.arrow(10, 0, 0));
        assertEquals("→", Hint.arrow(-10, 0, 0));
        assertEquals("↓", Hint.arrow(0, -10, 0));
        assertEquals("↑", Hint.arrow(10, 0, -90));
        assertEquals("↗", Hint.arrow(-7, 7, 360));
    }
}
