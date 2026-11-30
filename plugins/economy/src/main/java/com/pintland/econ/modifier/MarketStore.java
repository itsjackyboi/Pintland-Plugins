package com.pintland.econ.modifier;

import com.pintland.econ.treasury.TreasuryStore.StorageException;

import java.util.List;
import java.util.Map;

/** Persistence for price modifiers and the effective-price history (Tier 3b Part 3). */
public interface MarketStore {

    /** Stores a modifier; returns its new id. */
    long addModifier(Modifier m, String createdBy) throws StorageException;

    /** Marks a modifier removed (kept for history). False if no such live modifier. */
    boolean removeModifier(long id, String removedBy, long ts) throws StorageException;

    /** Live (not removed) modifiers; with {@code includeEnded=false} only those not yet expired at {@code now}. */
    List<Modifier> modifiers(boolean includeEnded, long now) throws StorageException;

    /** Records effective factors; keys are "town|MATERIAL". */
    void addPriceHistory(long ts, Map<String, Double> factors) throws StorageException;

    /** [ts, factor] pairs, oldest first. */
    List<double[]> priceHistory(String town, String material, long sinceTs) throws StorageException;

    /** The most recent recorded factor per "town|MATERIAL". */
    Map<String, Double> latestPriceFactors() throws StorageException;
}
