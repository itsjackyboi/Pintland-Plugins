package com.pintland.krunker.combat;

import com.pintland.krunker.classes.KrunkerClass;
import com.pintland.krunker.movement.DoubleJump;
import com.pintland.krunker.rules.Side;
import org.bukkit.entity.Player;

/** One player in a {@link Fight}. */
public final class Fighter {

    final Player player;
    final Side.Team team;
    final DoubleJump jump = new DoubleJump();
    KrunkerClass cls;
    long protectedUntil;
    long lastFought = Long.MIN_VALUE / 2;

    Fighter(Player player, Side.Team team) {
        this.player = player;
        this.team = team;
    }

    public KrunkerClass cls() {
        return cls;
    }
}
