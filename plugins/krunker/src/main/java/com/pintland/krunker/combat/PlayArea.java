package com.pintland.krunker.combat;

import org.bukkit.Location;

/** Where players may be: inside the borders and reachable on foot. Game Night's play area answers this. */
@FunctionalInterface
public interface PlayArea {

    PlayArea ANYWHERE = at -> true;

    boolean allows(Location at);
}
