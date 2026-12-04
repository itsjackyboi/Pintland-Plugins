package com.pintland.gamenight.api;

import org.bukkit.Material;

import java.util.List;

/**
 * A minigame that Game Night can put to a vote.
 *
 * <p>A game plugin registers one of these with Bukkit's services manager when Game Night is installed:
 * <pre>
 *   getServer().getServicesManager().register(GameNightGame.class, game, plugin, ServicePriority.Normal);
 * </pre>
 * Bukkit removes the registration when the game plugin is disabled. Game Night looks the games up every time
 * it builds a vote, so adding a game is just installing its plugin.
 *
 * <p>Every method is called on the main server thread.
 *
 * <p>API version 1. Methods added later get default implementations, so a game built against an older copy
 * of this interface keeps working.
 */
public interface GameNightGame {

    /** Permanent id: 1-32 characters of a-z 0-9 - _ (e.g. "molehunt"). Stats are stored under it. */
    String id();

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

    /** The game is only offered when at least this many players are queued. */
    default int minPlayers() {
        return 2;
    }

    /** The game is only offered when at most this many players are queued. 0 = no limit. */
    default int maxPlayers() {
        return 0;
    }

    /**
     * True: before {@link #start} Game Night finds one safe random spot (its own /rtp), teleports every player
     * there, and passes it as {@link GameNightMatch#location()}.
     */
    default boolean needsRandomLocation() {
        return false;
    }

    /**
     * True: after this game wins the vote, players also vote on a city (three random ones from Game Night's
     * list). The winner is passed as {@link GameNightMatch#city()}. Players are NOT teleported: the game
     * decides where in the city they go.
     */
    default boolean needsCity() {
        return false;
    }

    /** Null if the game can start right now, else a short reason, e.g. "a match is already running". */
    default String unavailableReason() {
        return null;
    }

    /**
     * Start a match with exactly {@link GameNightMatch#players()}. Report every elimination with
     * {@link GameNightMatch#death}, then call {@link GameNightMatch#end} once, after every player has been
     * restored and released. If the match can't start, call {@link GameNightMatch#abort} (or throw).
     */
    void start(GameNightMatch match);

    /**
     * Force-stop the match now and restore everyone (an admin ran /gn stop or /gn skip, or the match ran too
     * long). Calls to the match after this are ignored, so it doesn't matter whether you still report.
     */
    void stop(GameNightMatch match);
}
