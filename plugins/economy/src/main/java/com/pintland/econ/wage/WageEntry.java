package com.pintland.econ.wage;

/**
 * One NPC's wage: every {@code intervalMinutes}, {@code payer} pays {@code amount}
 * cents into the treasury of {@code town} (the NPC's home town).
 */
public record WageEntry(int npcId, Payer payer, String town, long amount, int intervalMinutes) {

    public long intervalMillis() {
        return intervalMinutes * 60_000L;
    }

    /** True when a wage last settled at {@code lastSettled} should be settled again at {@code now}. */
    public boolean isDue(long lastSettled, long now) {
        return now - lastSettled >= intervalMillis();
    }
}
