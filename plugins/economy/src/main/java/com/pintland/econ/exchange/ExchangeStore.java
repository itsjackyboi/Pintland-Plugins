package com.pintland.econ.exchange;

import com.pintland.econ.treasury.TreasuryStore.StorageException;

import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

/** Persistence for currency exchange (Tier 3b Part 4). Balances stay in the treasury table as fx: accounts. */
public interface ExchangeStore {

    /** A staff override of a town's rate for a medium (config holds the base rate). */
    record RateOverride(String town, String medium, long mid, double spread, long updated, String by, String reason) {
    }

    /** One rate change for the history: an override set/reset, or the effective rate moving under modifiers. */
    record RateChange(long ts, String town, String medium, long mid, double spread, String reason, String by) {
    }

    /** One completed exchange trade. qty > 0 = the player bought the medium, < 0 = sold it. */
    record FxTrade(long ts, String booth, String town, String player, String medium, int qty, long unit, long total,
                   long spread, long tax, boolean confiscated) {
    }

    Map<String, RateOverride> rateOverrides() throws StorageException;   // key "town|medium"

    void setRateOverride(RateOverride o) throws StorageException;

    boolean removeRateOverride(String town, String medium) throws StorageException;

    void addRateChange(RateChange c) throws StorageException;

    List<RateChange> rateHistory(String town, String medium, long sinceTs) throws StorageException;

    /** Item reserve per medium for a booth. */
    Map<String, Long> boothStock(String booth) throws StorageException;

    /** Adds delta to a booth's stock of a medium; empty (nothing changed) if it would go below 0 or above max. */
    OptionalLong adjustStock(String booth, String medium, long delta, long max) throws StorageException;

    void clearStock(String booth) throws StorageException;

    /** Duckets (cents) a player has traded at a booth on a calendar day. */
    long dailyVolume(String player, String booth, long day) throws StorageException;

    void addDailyVolume(String player, String booth, long day, long cents) throws StorageException;

    void addFxTrade(FxTrade t) throws StorageException;

    List<FxTrade> fxTradesSince(long ts) throws StorageException;
}
