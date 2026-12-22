package com.pintland.krunker.rules.modes;

import com.pintland.krunker.rules.Kill;
import com.pintland.krunker.rules.Match;
import com.pintland.krunker.rules.Mode;
import com.pintland.krunker.rules.ModeSettings;
import com.pintland.krunker.rules.ModeType;
import com.pintland.krunker.rules.Side;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class OneInTheChamber implements Mode {

    public static final ModeType TYPE = new ModeType("oitc", "One in the Chamber",
            "One arrow, one hit. Kills earn another arrow.",
            2, ModeType.SOLO, false, ModeSettings.of(300, 0).with("lives", 3), OneInTheChamber::new);

    private final Map<UUID, Integer> lives = new HashMap<>();
    private Match match;

    @Override
    public void start(Match match) {
        this.match = match;
        for (UUID id : match.active()) lives.put(id, match.settings().get("lives"));
    }

    @Override
    public void killed(Kill kill) {
        int left = lives.merge(kill.victim(), -1, Integer::sum);
        if (kill.killer() != null) {
            match.award(match.side(kill.killer()), kill.killer(), 1);
            match.events().arrowEarned(kill.killer());
        }
        if (left == 0) match.events().eliminated(kill.victim());
    }

    public int lives(UUID player) {
        return lives.getOrDefault(player, 0);
    }

    @Override
    public boolean inPlay(UUID player) {
        return lives(player) > 0;
    }

    /** Most lives, then most kills. */
    @Override
    public long standing(Side side, int score) {
        return side instanceof Side.Solo solo ? lives(solo.player()) * 100_000L + score : score;
    }
}
