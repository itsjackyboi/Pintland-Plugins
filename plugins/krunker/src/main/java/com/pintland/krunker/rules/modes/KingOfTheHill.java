package com.pintland.krunker.rules.modes;

import com.pintland.krunker.rules.Match;
import com.pintland.krunker.rules.Mode;
import com.pintland.krunker.rules.ModeSettings;
import com.pintland.krunker.rules.ModeType;
import com.pintland.krunker.rules.Side;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public final class KingOfTheHill implements Mode {

    public static final ModeType TYPE = new ModeType("koth", "King of the Hill", "Hold the zone alone to score.",
            2, players -> players >= 4, true, ModeSettings.of(300, 90).with("move-seconds", 60), KingOfTheHill::new);

    private Match match;
    private int elapsed;
    private int number;

    @Override
    public void start(Match match) {
        this.match = match;
        match.events().hillMoved(0);
    }

    @Override
    public void second() {
        Set<UUID> inside = new HashSet<>(match.events().hillOccupants());
        inside.retainAll(match.active());
        Set<Side> holders = new HashSet<>();
        for (UUID id : inside) holders.add(match.side(id));
        if (holders.size() == 1) {
            for (UUID id : inside) match.countObjective(id);
            match.award(holders.iterator().next(), inside.size() == 1 ? inside.iterator().next() : null, 1);
        }
        if (match.playing() && ++elapsed % match.settings().get("move-seconds") == 0) {
            match.events().hillMoved(++number);
        }
    }
}
