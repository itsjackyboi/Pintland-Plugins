package com.pintland.krunker.rules.modes;

import com.pintland.krunker.rules.Kill;
import com.pintland.krunker.rules.Match;
import com.pintland.krunker.rules.Mode;
import com.pintland.krunker.rules.ModeSettings;
import com.pintland.krunker.rules.ModeType;
import com.pintland.krunker.rules.Side;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class Bounty implements Mode {

    public static final ModeType TYPE = new ModeType("bounty", "Bounty", "Hunt your secret target for 3 points.",
            3, ModeType.SOLO, true,
            ModeSettings.of(300, 20).with("target-points", 3).with("other-points", 1), Bounty::new);

    private final Map<UUID, UUID> targets = new HashMap<>();
    private Match match;

    @Override
    public void start(Match match) {
        this.match = match;
        // One random circle, so everyone starts out hunted by exactly one player.
        List<UUID> circle = new ArrayList<>(match.active());
        Collections.shuffle(circle, match.random());
        for (int i = 0; circle.size() > 1 && i < circle.size(); i++) assign(circle.get(i), circle.get((i + 1) % circle.size()));
    }

    @Override
    public void killed(Kill kill) {
        UUID killer = kill.killer();
        if (killer == null) return;
        boolean target = kill.victim().equals(targets.get(killer));
        match.award(match.side(killer), killer, match.settings().get(target ? "target-points" : "other-points"));
        if (!target) return;
        match.countObjective(killer);
        if (match.playing()) pick(killer, kill.victim());
    }

    @Override
    public void left(UUID player, Side side) {
        targets.remove(player);
        for (UUID hunter : List.copyOf(targets.keySet())) {
            if (player.equals(targets.get(hunter))) pick(hunter, player);
        }
    }

    /** A random new target, not the last one unless nobody else is left. */
    private void pick(UUID hunter, UUID last) {
        List<UUID> others = new ArrayList<>(match.active());
        others.remove(hunter);
        if (others.size() > 1) others.remove(last);
        if (!others.isEmpty()) assign(hunter, others.get(match.random().nextInt(others.size())));
    }

    private void assign(UUID hunter, UUID target) {
        targets.put(hunter, target);
        match.events().newTarget(hunter, target);
    }

    public UUID target(UUID hunter) {
        return targets.get(hunter);
    }
}
