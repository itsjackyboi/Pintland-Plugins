package com.pintland.econ.treasury;

import com.pintland.econ.treasury.EconomyRecords.AccountMeta;
import com.pintland.econ.treasury.EconomyRecords.Alert;
import com.pintland.econ.treasury.EconomyRecords.Flow;
import com.pintland.econ.treasury.TreasuryStore.StorageException;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;

/**
 * Everything the economy remembers that isn't a balance: account ownership/status,
 * the fixed money supply, metrics history, trade flows, alerts, price factors and
 * which players have already received their starting stipend. Read by the dashboard.
 */
public interface EconomyStateStore {

    // accounts
    void upsertMeta(AccountMeta meta) throws StorageException;

    AccountMeta meta(String id) throws StorageException;

    List<AccountMeta> allMeta() throws StorageException;

    // key/value (money supply etc.)
    OptionalLong getLong(String key) throws StorageException;

    void putLong(String key, long value) throws StorageException;

    // metrics history
    void addMetrics(long ts, Map<String, Double> values) throws StorageException;

    /** [ts, value] pairs, oldest first. */
    List<double[]> metricSeries(String key, long sinceTs) throws StorageException;

    // trade flows
    void addFlow(Flow flow) throws StorageException;

    List<Flow> flowsSince(long ts) throws StorageException;

    // alerts
    void addAlert(Alert alert) throws StorageException;

    List<Alert> recentAlerts(int limit) throws StorageException;

    // dynamic price factors (town -> material -> factor)
    Map<String, Map<String, Double>> priceFactors() throws StorageException;

    void setPriceFactor(String town, String material, double factor) throws StorageException;

    // starting stipend
    /** Records the player as seen; returns true if this is the first time. */
    boolean markSeen(UUID player, long ts) throws StorageException;

    void markAllSeen(Collection<UUID> players, long ts) throws StorageException;

    // prosperity (Tier 3b Part 2)
    record ProsperityRow(String town, String band, double index, long updated) {
    }

    Map<String, ProsperityRow> prosperity() throws StorageException;

    void setProsperity(String town, String band, double index, long ts) throws StorageException;

    /** Net change of an account since ts (all ledger rows except seeding/minting/burning). */
    long netChangeSince(String account, long ts) throws StorageException;

    /** Total value of completed shop trades in a town since ts, in cents. */
    long tradeVolumeSince(String town, long ts) throws StorageException;

    // ledger analytics
    /** Sum of money that moved INTO accounts since ts, excluding seeding/minting/leak corrections. */
    long volumeSince(long ts) throws StorageException;

    List<LedgerEntry> queryLedger(String account, String type, String text, long sinceTs, int limit, int offset)
            throws StorageException;
}
