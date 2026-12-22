package com.pintland.krunker.rules;

import com.pintland.krunker.rules.modes.Bounty;
import com.pintland.krunker.rules.modes.CaptureTheFlag;
import com.pintland.krunker.rules.modes.FreeForAll;
import com.pintland.krunker.rules.modes.GunGame;
import com.pintland.krunker.rules.modes.KillConfirmed;
import com.pintland.krunker.rules.modes.KingOfTheHill;
import com.pintland.krunker.rules.modes.LastTeamStanding;
import com.pintland.krunker.rules.modes.OneInTheChamber;
import com.pintland.krunker.rules.modes.TeamDeathmatch;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Every mode. Adding one = write its class and add its TYPE here. */
public final class ModeCatalog {

    public static final List<ModeType> ALL = List.of(FreeForAll.TYPE, GunGame.TYPE, KingOfTheHill.TYPE,
            OneInTheChamber.TYPE, Bounty.TYPE, TeamDeathmatch.TYPE, KillConfirmed.TYPE, CaptureTheFlag.TYPE,
            LastTeamStanding.TYPE);

    private ModeCatalog() {}

    public static ModeType byId(String id) {
        for (ModeType type : ALL) {
            if (type.id().equalsIgnoreCase(id)) return type;
        }
        return null;
    }

    /** Up to {@code choices} random modes from {@code enabled} that this many players can play. */
    public static List<ModeType> offer(Collection<ModeType> enabled, int players, int choices, Random random) {
        List<ModeType> fitting = new ArrayList<>();
        for (ModeType type : enabled) {
            if (players >= type.minPlayers()) fitting.add(type);
        }
        Collections.shuffle(fitting, random);
        return List.copyOf(fitting.subList(0, Math.min(choices, fitting.size())));
    }
}
