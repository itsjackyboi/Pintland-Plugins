package com.pintland.krunker.rules.modes;

import com.pintland.krunker.rules.Kill;
import com.pintland.krunker.rules.Match;
import com.pintland.krunker.rules.Mode;
import com.pintland.krunker.rules.ModeSettings;
import com.pintland.krunker.rules.ModeType;
import com.pintland.krunker.rules.Objective;
import com.pintland.krunker.rules.Side;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class KillConfirmed implements Mode {

    public static final ModeType TYPE = new ModeType("confirmed", "Kill Confirmed",
            "Grab enemy tags to score. Grab your team's to deny.",
            4, ModeType.TEAMS, true, ModeSettings.of(300, 25), KillConfirmed::new);

    private final Map<Integer, Side> tags = new HashMap<>();
    private Match match;
    private int nextId;

    @Override
    public void start(Match match) {
        this.match = match;
    }

    @Override
    public void killed(Kill kill) {
        int id = nextId++;
        tags.put(id, match.side(kill.victim()));
        match.events().tagDropped(id, kill.victim());
    }

    @Override
    public void touched(UUID player, Objective objective) {
        if (!(objective instanceof Objective.Tag tag)) return;
        Side owner = tags.remove(tag.id());
        if (owner == null) return;
        boolean denied = owner.equals(match.side(player));
        match.events().tagTaken(tag.id(), player, denied);
        match.countObjective(player);
        if (!denied) match.award(match.side(player), player, 1);
    }
}
