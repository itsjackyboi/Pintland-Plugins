package com.pintland.minigameshub.rules;

import com.pintland.minigameshub.api.Minigame;
import com.pintland.minigameshub.api.MinigameMatch;
import com.pintland.minigameshub.area.Area;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.scoreboard.Scoreboard;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/** The rules of one match: who is in it, where it is, and what they may do there. */
public final class RuleSet {

    final MinigameMatch match;
    final Minigame game;
    final Area area;
    /** In a town nothing can be changed or opened, whatever the game says. */
    final boolean town;
    /** Nobody gets out of the play area. Always on in a town. */
    final boolean edge;
    /** Players may build and break (wild only). */
    final boolean build;
    /** Read by a few events off the main thread. */
    final Set<UUID> in = ConcurrentHashMap.newKeySet();
    volatile boolean live;
    volatile boolean pvp = true;

    final Set<Inventory> menus = Collections.newSetFromMap(new WeakHashMap<>());
    final Set<UUID> moving = ConcurrentHashMap.newKeySet();
    /** What each player's sidebar was before a game put up its own. */
    final Map<UUID, Scoreboard> boards = new HashMap<>();
    final Map<UUID, Location> lastInside = new HashMap<>();

    public RuleSet(MinigameMatch match, Minigame game, Area area, boolean town, boolean edge, boolean build) {
        this.match = match;
        this.game = game;
        this.area = area;
        this.town = town;
        this.edge = town || edge;
        this.build = build && !town;
    }

    boolean has(Player p) {
        return in.contains(p.getUniqueId());
    }

    /** Near enough to the play area that things appearing there may come from the match. */
    boolean around(Location l) {
        return area != null && area.containsColumn(l, 8);
    }
}
