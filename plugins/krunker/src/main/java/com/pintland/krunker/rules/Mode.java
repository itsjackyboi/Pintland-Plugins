package com.pintland.krunker.rules;

import java.util.UUID;

/**
 * The rules of one mode. {@link Match} keeps the clock, scores, sudden death and quitters; a mode only says
 * what earns points. A new object is made for every match.
 */
public interface Mode {

    void start(Match match);

    /** A death that counts. Scores and streaks of the players are already updated. */
    default void killed(Kill kill) {}

    /** Called once a second while playing, sudden death included. */
    default void second() {}

    default void touched(UUID player, Objective objective) {}

    /** {@code player} is already gone from the match. */
    default void left(UUID player, Side side) {}

    /** False between rounds, when nobody can die. */
    default boolean killsCount() {
        return true;
    }

    /** False once a player is out for good. */
    default boolean inPlay(UUID player) {
        return true;
    }

    /** False while a dead player has to wait for the next round, or is out for good. */
    default boolean canRespawn(UUID player) {
        return inPlay(player);
    }

    /** Higher is better. Decides who leads when time runs out. */
    default long standing(Side side, int score) {
        return score;
    }
}
