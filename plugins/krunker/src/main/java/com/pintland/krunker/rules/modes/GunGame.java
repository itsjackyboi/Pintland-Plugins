package com.pintland.krunker.rules.modes;

import com.pintland.krunker.rules.Kill;
import com.pintland.krunker.rules.Match;
import com.pintland.krunker.rules.Mode;
import com.pintland.krunker.rules.ModeSettings;
import com.pintland.krunker.rules.ModeType;
import com.pintland.krunker.rules.Side;

import java.util.List;
import java.util.UUID;

/** The score is the weapon a player is on: 0 = first weapon. */
public final class GunGame implements Mode {

    /** Item ids in order. The last one must be used up close to win. */
    public static final List<String> WEAPONS = List.of("bow", "crossbow", "trident", "iron_spear", "iron_axe",
            "iron_sword", "mace", "wooden_sword");

    public static final ModeType TYPE = new ModeType("gungame", "Gun Game",
            "Every kill gives you a new weapon. Win with the last one.",
            2, ModeType.SOLO, false, ModeSettings.of(300, 0), GunGame::new);

    private Match match;

    @Override
    public void start(Match match) {
        this.match = match;
        for (UUID id : match.active()) match.events().weaponLevel(id, 0);
    }

    @Override
    public void killed(Kill kill) {
        UUID killer = kill.killer();
        if (killer == null) return;
        Side side = match.side(killer);
        int level = match.score(side);
        if (level == WEAPONS.size() - 1) {
            // An arrow still in the air from an earlier weapon must not win the match.
            if (kill.melee() && WEAPONS.getLast().equals(kill.weapon())) match.finish(side);
            return;
        }
        match.award(side, killer, 1);
        match.events().weaponLevel(killer, level + 1);
    }
}
