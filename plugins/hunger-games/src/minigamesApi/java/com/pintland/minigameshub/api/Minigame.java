package com.pintland.minigameshub.api;

import org.bukkit.Material;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A minigame that the minigames hub can put to a vote.
 *
 * <p>A game plugin registers one of these with Bukkit's services manager when the minigames hub is installed:
 * <pre>
 *   getServer().getServicesManager().register(Minigame.class, game, plugin, ServicePriority.Normal);
 * </pre>
 * Bukkit removes the registration when the game plugin is disabled. The minigames hub looks the games up every time
 * it builds a vote, so adding a game is just installing its plugin.
 *
 * <p>Every method is called on the main server thread.
 *
 * <p>The hub saves every player before {@link #start} and restores them afterwards, so a game never touches a player's
 * own things.
 *
 * <p>The easiest way to write one is to extend {@code com.pintland.minigameshub.kit.SimpleGame}.
 */
public interface Minigame {

    /** Permanent id: 1-32 characters of a-z 0-9 - _ (e.g. "molehunt"). Stats are stored under it. */
    String id();

    /** The API version the game was written for: 2. The hub refuses a game that asks for one it doesn't have. */
    int apiVersion();

    /** Name on the vote menu and in announcements, e.g. "MoleHunt". */
    String displayName();

    /** A line or two for the vote menu tooltip. Plain text. */
    default List<String> description() {
        return List.of();
    }

    /** Vote menu icon. */
    default Material icon() {
        return Material.PAPER;
    }

    /** The game is only offered when at least this many players are in the session. */
    default int minPlayers() {
        return 2;
    }

    /** The game is only offered when at most this many players are in the session. 0 = no limit. */
    default int maxPlayers() {
        return 0;
    }

    /** Where the game can be played: a town, the wild or both. With more than one possible place, players vote. */
    Set<GamePlace> places();

    /** Things to vote on before the match, such as a mode. Asked right after the game wins the vote. */
    default List<OptionVote> optionVotes() {
        return List.of();
    }

    /** Can players build and break in the wild? Never applies in a town. */
    default boolean buildInWild() {
        return false;
    }

    /** What the random spot must be like, for games played in the wild. */
    default WildRequest wild() {
        return WildRequest.NORMAL;
    }

    /** The play area the match needs, given the options players voted for (vote id to choice id). */
    default AreaRequest area(Map<String, String> options) {
        return AreaRequest.of(100, 30);
    }

    /**
     * The same for one town, for games that need something set up there first. Asked for every town whenever the hub
     * checks where the game can be played, so keep it quick. {@link MinigameTown#center} isn't known yet at that point.
     *
     * @return null if this town isn't set up for the game: it's then not offered
     */
    default AreaRequest area(MinigameTown town, Map<String, String> options) {
        return area(options);
    }

    /**
     * The same, for games whose play area depends on how many people play. This is the one the hub asks.
     *
     * @param town    null in the wild
     * @param players how many are going into the match, without those sitting it out. 1 in a solo test
     */
    default AreaRequest area(MinigameTown town, Map<String, String> options, int players) {
        return town == null ? area(options) : area(town, options);
    }

    /**
     * May this player put this block down? Only asked in the wild, for games without {@link #buildInWild()}. The
     * block is removed again after the match, or earlier with {@link MinigameMatch#removeBlock}.
     */
    default boolean mayPlace(MinigameMatch match, org.bukkit.entity.Player player, org.bukkit.block.Block block,
                             org.bukkit.inventory.ItemStack item) {
        return false;
    }

    /** Commands of this game's own plugin that players may use during a match, besides the ones in the config. */
    default List<String> commands() {
        return List.of();
    }

    /**
     * How long someone who logs off can come back, in seconds. After that they're out, as if they had left.
     * -1 = the game decides, and calls {@link MinigameMatch#release} if it wants to let them go.
     */
    default int rejoinSeconds() {
        return 0;
    }

    /** Longest match in minutes; after that it's stopped and counts as broken. 0 = the minigames hub's own limit. */
    default int maxMinutes() {
        return 0;
    }

    /**
     * A player is gone for good. Take them out of the game and end it if too few are left. The minigames hub gives them
     * their things back right after this.
     *
     * @return true if they were still in it: the minigames hub then counts one death. False if they were already out
     */
    default boolean playerLeft(MinigameMatch match, UUID player, LeaveReason reason) {
        return true;
    }

    /** Someone who logged off is back in time. */
    default void playerBack(MinigameMatch match, org.bukkit.entity.Player player) {}

    /** Null if the game can start right now, else a short reason, e.g. "a match is already running". */
    default String unavailableReason() {
        return null;
    }

    /**
     * Start a match with exactly {@link MinigameMatch#players()}. They are standing in the play area with an empty
     * inventory, in survival mode. Call {@link MinigameMatch#started()} when play begins, report every elimination
     * with {@link MinigameMatch#death}, and call {@link MinigameMatch#end} once. If it can't start, call
     * {@link MinigameMatch#abort} or throw.
     */
    void start(MinigameMatch match);

    /**
     * Stop now: an admin skipped the match, it ran too long, or the server is stopping. Cancel your tasks and forget
     * the match. Players are restored right after this. Calls to the match are
     * ignored from now on.
     */
    void stop(MinigameMatch match);
}
