package com.pintland.krunker.rules;

import java.util.function.IntPredicate;
import java.util.function.Supplier;

/**
 * Describes a mode before it is played.
 *
 * @param teams    whether this many players are split into teams
 * @param classes  false when everyone gets the mode's own weapons instead of a class
 * @param defaults numbers used for anything missing in config.yml
 */
public record ModeType(String id, String name, String goal, int minPlayers, IntPredicate teams, boolean classes,
                       ModeSettings defaults, Supplier<Mode> create) {

    public static final IntPredicate SOLO = players -> false;
    public static final IntPredicate TEAMS = players -> true;
}
