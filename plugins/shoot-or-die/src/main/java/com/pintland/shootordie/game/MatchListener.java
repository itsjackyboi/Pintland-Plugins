package com.pintland.shootordie.game;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.UUID;

/**
 * Another plugin (the minigames hub) that runs one match. It saves and restores the players and cleans up the world, so this
 * plugin's own snapshots and block tracker stay out of it. Normal arenas have none.
 */
public interface MatchListener {

    boolean teleport(Player player, Location to);

    /** Marks an entity to be removed after the match. */
    void track(Entity entity);

    /** Takes a cobweb or wool block a player placed away again. */
    void removeBlock(Block block);

    /** The first round begins. */
    void started();

    /** A player was eliminated (not when they leave). {@code killer} is the trident holder who got them, or null. */
    void eliminated(UUID victim, UUID killer);

    /**
     * The match is over and everyone has been released.
     *
     * @param winner    the last player standing, or null
     * @param completed true if it ran to a win (or no-winner) ending, false if it was stopped or emptied out
     */
    void ended(UUID winner, boolean completed);
}
