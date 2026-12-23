package com.pintland.minigameshub.api;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One match that the minigames hub started. Implemented by the minigames hub, handed to {@link Minigame#start}.
 * The report methods may be called from any thread; the minigames hub handles them on the main thread.
 */
public interface MinigameMatch {

    /** The {@link Minigame#id()} of the game being played. */
    String gameId();

    /** Everyone sent into this match, in queue order. */
    List<UUID> players();

    /** The players of {@link #players()} who are online right now. */
    List<Player> onlinePlayers();

    /** The middle of the play area. */
    Location location();

    /** The town the match is in, or null in the wild. */
    MinigameTown town();

    /** Town or wild. */
    GamePlace place();

    /** The town's name, or "The Wild". */
    String placeName();

    /** The play area. */
    PlayArea area();

    /** The choice that won an {@link OptionVote}, by its id. Null if there was no such vote. */
    String option(String voteId);

    /** Every option result, vote id to choice id. */
    Map<String, String> options();

    /** True for a solo test (/minigames test): one player, nothing is recorded. */
    boolean isTest();

    /** Is this player in the match right now? False once they've left it and been restored. */
    boolean isPlaying(UUID player);

    /**
     * Puts a block in the world for this match. Players can use it (open it, if it's a chest) and it's put back
     * afterwards, even after a crash. Works in towns too.
     */
    void placeBlock(Block block, BlockData data);

    /** Puts back what was there before {@link #placeBlock}, or before a player placed a block. */
    void removeBlock(Block block);

    /** True if the block was put there during this match. */
    boolean isMatchBlock(Block block);

    /** Marks an entity you spawned (item, display, mob...) so it's removed after the match, even after a crash. */
    <T extends Entity> T track(T entity);

    /** Opens a menu your game made. Menus of other plugins, such as shops, stay closed during a match. */
    void openMenu(Player player, Inventory menu);

    /**
     * Moves a player during the match. Teleports by commands and other plugins are refused, so use this one. It
     * never puts anyone outside the edge.
     */
    boolean teleport(Player player, Location to);

    /** Can players hurt each other? On by default once {@link #started()} was called. */
    void setPvp(boolean on);

    /**
     * Puts a player in the voice group with this name, with Simple Voice Chat: they hear everyone in it at any distance
     * and nobody outside hears them. Use it for teams. Call it again to move them, or with null to take them out. The hub
     * takes everyone out when they leave the match. Not for secret teams: others can see who is in a group. Does nothing
     * without the voice chat, or if it's switched off. Since 2.5.0.
     */
    void voiceGroup(UUID player, String name);

    /** Play has begun. Version 2 games must call this soon after {@link Minigame#start}, or they count as stuck. */
    void started();

    /** Lets one player go before the match is over: they get their things back now, or when they next join. */
    void release(UUID player);

    /** False once the match has ended, been aborted or been stopped. Reports are ignored then. */
    boolean isActive();

    /**
     * A player was eliminated (counts as one death). {@code killer} is the player who got the kill, or null
     * if nobody did (fall, timer, border, mobs...). Only players in {@link #players()} are counted.
     */
    void death(UUID victim, UUID killer);

    /**
     * The match is over. {@code winners} is
     * everyone who won (a whole team in a team game). Empty = nobody won. The minigames hub records the result, restores
     * everyone and the world, and moves on.
     */
    void end(Collection<UUID> winners);

    /** The match couldn't start or broke. Nothing is recorded and the minigames hub moves on. */
    void abort(String reason);
}
