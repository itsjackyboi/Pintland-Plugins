package com.pintland.lastorders.match;

import com.pintland.lastorders.kit.FightClass;
import com.pintland.lastorders.kit.Gadget;
import com.pintland.lastorders.rules.Tally;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.UUID;

/** One player in the match. */
final class Member {

    final Player player;
    final UUID id;
    final int team;
    final Tally tally;
    FightClass cls;
    Gadget gadget;
    /** Uses of the gadget left this round. */
    int uses;
    boolean alive;
    /** On the team with fewer players. */
    boolean shortHanded;

    // Planting or defusing.
    int progress;
    Location still;
    int lastUse;
    int safeFall;

    // Watching while dead.
    Member watching;

    Member(Player player, int team) {
        this.player = player;
        this.id = player.getUniqueId();
        this.team = team;
        this.tally = new Tally(player.getName());
    }
}
