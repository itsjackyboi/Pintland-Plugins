package com.pintland.econ.guard;

import com.pintland.econ.money.Money;
import com.pintland.econ.treasury.EconomyRecords.AccountMeta;
import com.pintland.econ.treasury.EconomyRecords.Kind;
import com.pintland.econ.treasury.EconomyRecords.OwnerType;
import com.pintland.econ.treasury.EconomyRecords.Status;
import com.pintland.econ.treasury.EconomyStateStore;
import com.pintland.econ.treasury.LedgerType;
import com.pintland.econ.treasury.TreasuryService;
import com.pintland.econ.treasury.TreasuryStore;
import com.pintland.econ.treasury.TreasuryStore.StorageException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalLong;
import java.util.function.LongSupplier;
import java.util.logging.Logger;

/**
 * Owns the fixed money supply (M2): every Ducket in player balances plus every PintEcon
 * account. Set once at "genesis"; afterwards only {@link #mint}/{@link #burn} change it,
 * and the auditor checks the real total against it.
 */
public final class SupplyService {

    static final String KEY_M2 = "m2";
    static final String KEY_GENESIS = "genesis_ts";
    static final String KEY_LAST_DRIFT = "last_drift";

    /**
     * One recount, bucketed by account kind (see AccountKinds).
     *
     * @param tills       every shop till (town- and player-owned)
     * @param playerTills the player-owned part of {@code tills}
     * @param fx          currency-exchange booths
     * @param other       kinds reserved for later tiers (bank:, escrow:, insure:, company:)
     */
    public record Audit(long ts, long m2, long players, long towns, long tills, long playerTills, long fx, long other,
                        long reserve, long drift) {
        public long accounts() {
            return towns + tills + fx + other + reserve;
        }
    }

    private final TreasuryStore store;
    private final EconomyStateStore state;
    private final LongSupplier playersTotal;
    private final Logger log;

    /** @param playersTotal sum of every player's balance in cents (the server reads all Vault accounts) */
    public SupplyService(TreasuryStore store, EconomyStateStore state, LongSupplier playersTotal, Logger log) {
        this.store = store;
        this.state = state;
        this.playersTotal = playersTotal;
        this.log = log;
    }

    public boolean initialized() {
        try {
            return state.getLong(KEY_M2).isPresent();
        } catch (StorageException e) {
            return false;
        }
    }

    public long m2() throws StorageException {
        return state.getLong(KEY_M2).orElse(0);
    }

    /**
     * Fixes the money supply: creates the Isles Reserve with {@code reserveSeed} (the one
     * deliberate creation of money, logged as SEED), then records M2 = all player balances
     * + all accounts. Idempotent: does nothing once initialised.
     */
    public void genesis(long reserveSeed) throws StorageException {
        if (initialized()) {
            return;
        }
        store.ensureAccount(TreasuryService.RESERVE, reserveSeed, "genesis");
        state.upsertMeta(new AccountMeta(TreasuryService.RESERVE, Kind.RESERVE, null, OwnerType.NONE, null,
                Status.OK, System.currentTimeMillis(), "Isles Reserve"));
        long players = playersTotal.getAsLong();
        long accounts = store.balances().values().stream().mapToLong(Long::longValue).sum();
        long m2 = players + accounts;
        state.putLong(KEY_M2, m2);
        state.putLong(KEY_GENESIS, System.currentTimeMillis());
        log.info("[Supply] GENESIS: money supply fixed at " + Money.format(m2) + " Duckets (players "
                + Money.format(players) + ", accounts " + Money.format(accounts) + " incl. reserve "
                + Money.format(reserveSeed) + "). From now on Duckets only move, they are never created.");
    }

    /** Compares the real total with M2. Does not change anything. */
    public Audit audit() throws StorageException {
        long players = playersTotal.getAsLong();
        java.util.Set<String> playerOwned = new java.util.HashSet<>();
        for (AccountMeta m : state.allMeta()) {
            if (m.ownerType() == OwnerType.PLAYER) {
                playerOwned.add(m.id());
            }
        }
        long towns = 0;
        long tills = 0;
        long playerTills = 0;
        long fx = 0;
        long other = 0;
        long reserve = 0;
        for (Map.Entry<String, Long> e : store.balances().entrySet()) {
            long v = e.getValue();
            switch (com.pintland.econ.account.AccountKinds.of(e.getKey())) {
                case RESERVE -> reserve += v;
                case TOWN -> towns += v;
                case TILL -> {
                    tills += v;
                    if (playerOwned.contains(e.getKey())) {
                        playerTills += v;
                    }
                }
                case FX -> fx += v;
                default -> other += v;
            }
        }
        long m2 = m2();
        long drift = players + towns + tills + fx + other + reserve - m2;
        state.putLong(KEY_LAST_DRIFT, drift);
        return new Audit(System.currentTimeMillis(), m2, players, towns, tills, playerTills, fx, other, reserve, drift);
    }

    /**
     * Restores M2 after a leak by moving the difference into/out of the reserve.
     * Money that appeared outside PintEcon (drift > 0) is taken from the reserve; money
     * that vanished (drift < 0) is given back to it. Returns the part it could NOT correct
     * (the reserve can't go negative).
     */
    public long correctLeak(Audit a) throws StorageException {
        if (a.drift() == 0) {
            return 0;
        }
        long fix = a.drift() > 0 ? -Math.min(a.drift(), a.reserve()) : -a.drift();
        if (fix != 0) {
            store.apply(TreasuryService.RESERVE, fix, LedgerType.LEAK,
                    "auditor: " + (a.drift() > 0 ? "money created" : "money destroyed") + " outside PintEcon ("
                            + Money.plain(Math.abs(a.drift())) + ")", "auditor");
        }
        return a.drift() + fix;
    }

    /** Deliberately grows the money supply by paying {@code amount} into an account. */
    public OptionalLong mint(String account, long amount, String reason, String actor) throws StorageException {
        OptionalLong after = store.apply(account, amount, LedgerType.MINT, reason, actor);
        if (after.isPresent()) {
            state.putLong(KEY_M2, m2() + amount);
            log.warning("[Supply] MINT " + Money.plain(amount) + " into " + account + " by " + actor + " (" + reason
                    + "). Money supply is now " + Money.format(m2()) + ".");
        }
        return after;
    }

    /** Deliberately shrinks the money supply by destroying {@code amount} from an account. */
    public OptionalLong burn(String account, long amount, String reason, String actor) throws StorageException {
        OptionalLong after = store.apply(account, -amount, LedgerType.BURN, reason, actor);
        if (after.isPresent()) {
            state.putLong(KEY_M2, m2() - amount);
            log.warning("[Supply] BURN " + Money.plain(amount) + " from " + account + " by " + actor + " (" + reason
                    + "). Money supply is now " + Money.format(m2()) + ".");
        }
        return after;
    }

    /** Metrics row for the dashboard. velocity = money moved into accounts in the last 24h / M2. */
    public Map<String, Double> metrics(Audit a) throws StorageException {
        long day = System.currentTimeMillis() - 86_400_000L;
        double velocity = a.m2() == 0 ? 0 : (double) state.volumeSince(day) / a.m2();
        Map<String, Double> m = new LinkedHashMap<>();
        m.put("m2", Money.toDouble(a.m2()));
        m.put("players", Money.toDouble(a.players()));
        m.put("towns", Money.toDouble(a.towns()));
        m.put("tills", Money.toDouble(a.tills()));
        m.put("player_tills", Money.toDouble(a.playerTills()));
        m.put("fx", Money.toDouble(a.fx()));
        m.put("other", Money.toDouble(a.other()));
        m.put("reserve", Money.toDouble(a.reserve()));
        m.put("drift", Money.toDouble(a.drift()));
        m.put("velocity", velocity);
        return m;
    }
}
