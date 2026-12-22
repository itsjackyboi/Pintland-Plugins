package com.pintland.krunker.rules.modes;

import com.pintland.krunker.rules.Kill;
import com.pintland.krunker.rules.Match;
import com.pintland.krunker.rules.Mode;
import com.pintland.krunker.rules.ModeSettings;
import com.pintland.krunker.rules.ModeType;

public final class TeamDeathmatch implements Mode {

    public static final ModeType TYPE = new ModeType("tdm", "Team Deathmatch", "Your team needs the most kills.",
            4, ModeType.TEAMS, true, ModeSettings.of(300, 30), TeamDeathmatch::new);

    private Match match;

    @Override
    public void start(Match match) {
        this.match = match;
    }

    @Override
    public void killed(Kill kill) {
        if (kill.killer() != null) match.award(match.side(kill.killer()), kill.killer(), 1);
    }
}
