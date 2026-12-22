package com.pintland.hungergames.game;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.UUID;

/**
 * Another plugin (the minigames hub) that runs a round. It saves and restores the players, protects the city and cleans up,
 * so this plugin's own snapshots, protection and world journal stay out of it. Called on the main thread.
 */
public interface RoundHost {

    /** Puts a block down that is taken away again after the round. */
    void place(Block block, BlockData data);

    /** Marks an entity to be removed after the round. */
    void track(Entity entity);

    boolean teleport(Player player, Location to);

    /** The countdown is over. */
    void started();

    /** A player was eliminated. {@code killer} is the player who killed them, or null. */
    void death(UUID victim, UUID killer);

    /** The round was won. {@code winner} is null if nobody survived. */
    void ended(UUID winner);

    /** The round stopped before anyone won. */
    void failed(String reason);
}
