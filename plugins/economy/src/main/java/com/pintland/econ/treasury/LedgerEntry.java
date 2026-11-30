package com.pintland.econ.treasury;

/**
 * One row of the treasury audit log.
 *
 * @param delta        signed change in cents (negative = money left the treasury)
 * @param balanceAfter treasury balance in cents right after this entry
 * @param actor        who caused it: a player name, "console", "npc:12", ...
 */
public record LedgerEntry(long id, long timestampMillis, String town, long delta, long balanceAfter,
                          LedgerType type, String reason, String actor) {
}
