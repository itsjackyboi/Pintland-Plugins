package com.pintland.krunker.combat;

import com.pintland.krunker.rules.Kill;
import org.bukkit.entity.Player;

import java.util.UUID;

/** The match that a {@link Fight} belongs to. */
public interface FightHost {

    /** False for teammates, and whenever nobody should take damage. */
    boolean canHurt(UUID attacker, UUID victim);

    /** The player would have died. They are alive, healed and still standing there: respawn them. */
    void defeated(Player victim, Kill kill);

    /** A hit that did damage but wasn't deadly. */
    default void hit(Player attacker, Player victim) {}

    /** Flag carriers can't double jump, throw pearls or lunge. */
    default boolean slowed(UUID player) {
        return false;
    }

    /** One in the Chamber: arrows kill at once and are never free, whatever the style says. */
    default boolean oneArrow() {
        return false;
    }
}
