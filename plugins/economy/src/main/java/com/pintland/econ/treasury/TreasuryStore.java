package com.pintland.econ.treasury;

import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

/**
 * Persistence for treasury balances, the ledger and small bits of economy state.
 * All amounts are cents. Every balance change writes its ledger row in the same
 * transaction, so the ledger always reconciles with the balances.
 *
 * Implementations must be safe to call from the main server thread; the SQLite
 * one serialises access with a single connection.
 */
public interface TreasuryStore extends AutoCloseable {

    void open() throws StorageException;

    @Override
    void close();

    /** Creates the town with the starting balance (logged as SEED) if it doesn't exist yet. Returns true if created. */
    boolean ensureTown(String town, long startingBalance, String actor) throws StorageException;

    /** Creates any account (town, till:..., reserve) if missing. Returns true if created. */
    boolean ensureAccount(String id, long startingBalance, String actor) throws StorageException;

    OptionalLong balance(String town) throws StorageException;

    /** Every town that has a row, including ones no longer in config. */
    Map<String, Long> balances() throws StorageException;

    /**
     * Adds {@code delta} (may be negative) to the town's balance and logs it.
     * Returns the new balance, or empty if the town doesn't exist or the balance would go negative.
     */
    OptionalLong apply(String town, long delta, LedgerType type, String reason, String actor) throws StorageException;

    /**
     * Moves {@code amount} from one treasury to another atomically (two ledger rows).
     * Returns the payer's new balance, or empty if either town is missing or the payer can't afford it.
     */
    OptionalLong transfer(String from, String to, long amount, LedgerType type, String reason, String actor)
            throws StorageException;

    List<LedgerEntry> recent(String town, int limit) throws StorageException;

    /** Last time (epoch millis) the wage for this NPC was settled, paid or skipped. */
    OptionalLong wageLastSettled(int npcId) throws StorageException;

    void setWageLastSettled(int npcId, long epochMillis) throws StorageException;

    void clearWageState(int npcId) throws StorageException;

    /** Thrown when the backing store fails (disk, corruption, driver). Money never moves when this is thrown. */
    final class StorageException extends Exception {
        public StorageException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
