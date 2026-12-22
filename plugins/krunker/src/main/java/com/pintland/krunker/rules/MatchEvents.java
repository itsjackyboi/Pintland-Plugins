package com.pintland.krunker.rules;

import java.util.Set;
import java.util.UUID;

/** What the rules tell the game to show or do. Everything is optional except {@link #over}. */
public interface MatchEvents {

    enum FlagState { HOME, CARRIED, DROPPED }

    void over(Outcome outcome);

    /** Every death that counts, as it happens. The killer is already checked (never a teammate or yourself). */
    default void died(Kill kill) {}

    default void streak(UUID player, int kills) {}

    /** {@code player} may be null when nobody in particular scored (e.g. a round win). */
    default void scored(Side side, UUID player, int points, int total) {}

    default void suddenDeath(int seconds) {}

    default void weaponLevel(UUID player, int level) {}

    default void newTarget(UUID hunter, UUID target) {}

    default void arrowEarned(UUID player) {}

    default void eliminated(UUID player) {}

    default void tagDropped(int id, UUID victim) {}

    default void tagTaken(int id, UUID player, boolean denied) {}

    /** {@code player} carries, dropped, returned or captured the flag; null when it went home by itself. */
    default void flag(Side.Team owner, FlagState state, UUID player) {}

    default void hillMoved(int number) {}

    /** {@code winner} is null when nobody won the round. */
    default void roundOver(int round, Side winner) {}

    /** Everyone still in the match comes back to life for this round. */
    default void roundStarted(int round) {}

    /** Asked once a second in King of the Hill: living players standing in the zone. */
    default Set<UUID> hillOccupants() {
        return Set.of();
    }
}
