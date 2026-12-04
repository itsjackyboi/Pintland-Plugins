package com.pintland.gamenight.api;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * One match that Game Night started. Implemented by Game Night, handed to {@link GameNightGame#start}.
 * The report methods may be called from any thread; Game Night handles them on the main thread.
 */
public interface GameNightMatch {

    /** The {@link GameNightGame#id()} of the game being played. */
    String gameId();

    /** Everyone sent into this match, in queue order. */
    List<UUID> players();

    /** The players of {@link #players()} who are online right now. */
    List<Player> onlinePlayers();

    /**
     * The random spot every player was teleported to (games with {@link GameNightGame#needsRandomLocation()}),
     * or the centre of the city (games with {@link GameNightGame#needsCity()}). Null otherwise.
     */
    Location location();

    /** The city players voted for, or null if the game doesn't use cities. */
    GameNightCity city();

    /** False once the match has ended, been aborted or been stopped. Reports are ignored then. */
    boolean isActive();

    /**
     * A player was eliminated (counts as one death). {@code killer} is the player who got the kill, or null
     * if nobody did (fall, timer, border, mobs...). Only players in {@link #players()} are counted.
     */
    void death(UUID victim, UUID killer);

    /**
     * The match is over and every player has been restored and released. {@code winners} is everyone who won
     * (a whole team in a team game). Empty = nobody won. Game Night records the result, sends players back
     * and moves on to the next vote.
     */
    void end(Collection<UUID> winners);

    /** The match couldn't start or broke. Nothing is recorded and Game Night moves on. */
    void abort(String reason);
}
