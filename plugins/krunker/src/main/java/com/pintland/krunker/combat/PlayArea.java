package com.pintland.krunker.combat;

import org.bukkit.Location;

/** Where players may be: inside the borders and not in a closed building. */
@FunctionalInterface
public interface PlayArea {

    PlayArea ANYWHERE = at -> true;

    boolean allows(Location at);
}
