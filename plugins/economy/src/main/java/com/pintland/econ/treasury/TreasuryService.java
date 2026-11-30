package com.pintland.econ.treasury;

import com.pintland.econ.account.AccountKinds;
import com.pintland.econ.config.TownDef;
import com.pintland.econ.money.Money;
import com.pintland.econ.treasury.EconomyRecords.AccountMeta;
import com.pintland.econ.treasury.EconomyRecords.Kind;
import com.pintland.econ.treasury.EconomyRecords.OwnerType;
import com.pintland.econ.treasury.EconomyRecords.Status;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.OfflinePlayer;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalLong;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Public money API. PintEcon's features (and other plugins, via Bukkit's ServicesManager)
 * move money only through here. Amounts are cents.
 *
 * <pre>
 * TreasuryService t = Bukkit.getServicesManager().load(TreasuryService.class);
 * t.deposit("aleforge", Money.parse("12.50"), LedgerType.ADMIN, "festival grant", "MyPlugin");
 * </pre>
 *
 * Accounts: towns ("aleforge"), shop tills ("till:aleforge_brewers_lane") and the Isles
 * Reserve ("reserve"). With a FIXED money supply, nothing here creates or destroys money:
 * deposit() into a town is a transfer from the reserve and withdraw() a transfer back to it.
 * Only {@link com.pintland.econ.guard.SupplyService} may change the total, deliberately.
 *
 * Only towns in config.yml are active; a town removed from config keeps its row but every
 * operation on it returns UNKNOWN_TOWN.
 */
public final class TreasuryService {

    public static final String RESERVE = AccountKinds.RESERVE;
    public static final String TILL_PREFIX = "till:";

    private final TreasuryStore store;
    private final Economy economy;
    private final Logger log;
    private final Supplier<Map<String, TownDef>> towns;
    private final BooleanSupplier fixedSupply;

    /**
     * @param economy     the REAL economy provider, not the guard: PintEcon balances its own
     *                    player payments itself, so they must not be balanced twice
     * @param fixedSupply true once the fixed money supply is active
     */
    public TreasuryService(TreasuryStore store, Economy economy, Logger log, Supplier<Map<String, TownDef>> towns,
                           BooleanSupplier fixedSupply) {
        this.store = store;
        this.economy = economy;
        this.log = log;
        this.towns = towns;
        this.fixedSupply = fixedSupply;
    }

    public TreasuryService(TreasuryStore store, Economy economy, Logger log, Supplier<Map<String, TownDef>> towns) {
        this(store, economy, log, towns, () -> false);
    }

    public static String tillId(String section) {
        return TILL_PREFIX + section;
    }

    public boolean fixedSupply() {
        return fixedSupply.getAsBoolean();
    }

    // ---- Towns ----------------------------------------------------------------

    public boolean isTown(String town) {
        return town != null && towns.get().containsKey(town.toLowerCase(Locale.ROOT));
    }

    public Collection<TownDef> towns() {
        return towns.get().values();
    }

    public TownDef town(String town) {
        return town == null ? null : towns.get().get(town.toLowerCase(Locale.ROOT));
    }

    /**
     * Creates database rows for configured towns that don't have one yet, and warns about
     * orphans. With a fixed supply, a new town's starting balance is transferred from the
     * reserve (as much as it can afford); otherwise it is seeded.
     */
    public void syncTowns() throws TreasuryStore.StorageException {
        for (TownDef def : towns()) {
            boolean fixed = fixedSupply();
            if (store.ensureAccount(def.id(), fixed ? 0 : def.startingBalance(), "config")) {
                if (store instanceof EconomyStateStore state) {
                    state.upsertMeta(new AccountMeta(def.id(), Kind.TOWN, def.id(), OwnerType.TOWN, def.id(),
                            Status.OK, System.currentTimeMillis(), null));
                }
                if (fixed && def.startingBalance() > 0) {
                    long have = accountBalance(RESERVE).orElse(0);
                    long give = Math.min(have, def.startingBalance());
                    if (give > 0) {
                        move(RESERVE, def.id(), give, LedgerType.SEED, "starting treasury", "config");
                    }
                    log.info("[Treasury] Created treasury '" + def.id() + "', funded " + Money.format(give)
                            + " from the Isles Reserve" + (give < def.startingBalance()
                            ? " (wanted " + Money.format(def.startingBalance()) + "; reserve too small)" : "") + ".");
                } else {
                    log.info("[Treasury] Created treasury '" + def.id() + "' with starting balance "
                            + Money.format(fixed ? 0 : def.startingBalance()) + (fixed ? "." : " (logged as SEED)."));
                }
            }
        }
        for (String id : store.balances().keySet()) {
            if (!AccountKinds.isDbOnly(id) && !isTown(id)) {
                log.warning("[Treasury] Town '" + id + "' has a treasury in the database but is not in config.yml. "
                        + "Its balance is kept (and still counts in the money supply) but it is inactive.");
            }
        }
    }

    // ---- Balances -------------------------------------------------------------

    /** Town balance in cents, or empty if the town isn't active or the database failed (logged). */
    public OptionalLong getBalance(String town) {
        if (!isTown(town)) {
            return OptionalLong.empty();
        }
        return accountBalance(norm(town));
    }

    /** Any account's balance (town, till:..., reserve). */
    public OptionalLong accountBalance(String account) {
        try {
            return store.balance(account);
        } catch (TreasuryStore.StorageException e) {
            log.log(Level.SEVERE, "[Treasury] Could not read balance of " + account, e);
            return OptionalLong.empty();
        }
    }

    /** All active towns with balances, in config order. */
    public Map<String, Long> balances() throws TreasuryStore.StorageException {
        Map<String, Long> all = store.balances();
        all.keySet().retainAll(towns.get().keySet());
        return all;
    }

    /** Every account, including tills, the reserve and inactive towns. */
    public Map<String, Long> allAccounts() throws TreasuryStore.StorageException {
        return store.balances();
    }

    public List<LedgerEntry> recent(String account, int limit) throws TreasuryStore.StorageException {
        return store.recent(account.toLowerCase(Locale.ROOT), limit);
    }

    // ---- Movements ------------------------------------------------------------

    /**
     * Puts money into a town. With a fixed supply this is a transfer FROM the Isles Reserve
     * and fails if the reserve can't afford it; otherwise it creates the money.
     */
    public TxResult deposit(String town, long amount, LedgerType type, String reason, String actor) {
        if (amount <= 0) {
            return TxResult.fail(TxResult.Status.INVALID_AMOUNT);
        }
        if (!isTown(town)) {
            return TxResult.fail(TxResult.Status.UNKNOWN_TOWN);
        }
        if (fixedSupply()) {
            TxResult r = move(RESERVE, norm(town), amount, type, reason, actor);
            return r.success() ? TxResult.ok(getBalance(town).orElse(0)) : r;
        }
        return change(norm(town), amount, type, reason, actor);
    }

    /**
     * Takes money out of a town; never below zero. With a fixed supply it goes back to the
     * Isles Reserve; otherwise it is destroyed.
     */
    public TxResult withdraw(String town, long amount, LedgerType type, String reason, String actor) {
        if (amount <= 0) {
            return TxResult.fail(TxResult.Status.INVALID_AMOUNT);
        }
        if (!isTown(town)) {
            return TxResult.fail(TxResult.Status.UNKNOWN_TOWN);
        }
        if (fixedSupply()) {
            return move(norm(town), RESERVE, amount, type, reason, actor);
        }
        return change(norm(town), -amount, type, reason, actor);
    }

    /** Town to town. Fails without moving anything if the payer can't afford it. */
    public TxResult transfer(String from, String to, long amount, LedgerType type, String reason, String actor) {
        if (!isTown(from) || !isTown(to)) {
            return TxResult.fail(TxResult.Status.UNKNOWN_TOWN);
        }
        return move(norm(from), norm(to), amount, type, reason, actor);
    }

    /**
     * Any account to any account (towns, tills, reserve). The money supply is unchanged.
     * Returns the payer's new balance.
     */
    public TxResult move(String from, String to, long amount, LedgerType type, String reason, String actor) {
        if (amount <= 0 || from.equals(to)) {
            return TxResult.fail(TxResult.Status.INVALID_AMOUNT);
        }
        if (!isUsable(from) || !isUsable(to)) {
            return TxResult.fail(TxResult.Status.UNKNOWN_TOWN);
        }
        try {
            OptionalLong after = store.transfer(from, to, amount, type, reason, actor);
            return after.isPresent() ? TxResult.ok(after.getAsLong()) : TxResult.fail(TxResult.Status.INSUFFICIENT_FUNDS);
        } catch (TreasuryStore.StorageException e) {
            log.log(Level.SEVERE, "[Treasury] Transfer " + from + " -> " + to + " failed; no money moved.", e);
            return TxResult.fail(TxResult.Status.STORAGE_ERROR);
        }
    }

    /**
     * Takes money from a player's Vault balance and puts it in an account (town or till). If the
     * account write fails after Vault charged the player, the player is refunded. Uses the real
     * economy provider, so the Vault guard doesn't balance it a second time.
     */
    public TxResult collectFromPlayer(OfflinePlayer player, String account, long amount, LedgerType type,
                                      String reason, String actor) {
        if (amount <= 0) {
            return TxResult.fail(TxResult.Status.INVALID_AMOUNT);
        }
        String id = account.toLowerCase(Locale.ROOT);
        if (!isUsable(id)) {
            return TxResult.fail(TxResult.Status.UNKNOWN_TOWN);
        }
        double vaultAmount = Money.toDouble(amount);
        if (!economy.has(player, vaultAmount)) {
            return TxResult.fail(TxResult.Status.INSUFFICIENT_FUNDS);
        }
        EconomyResponse taken = economy.withdrawPlayer(player, vaultAmount);
        if (!taken.transactionSuccess()) {
            log.warning("[Treasury] Vault refused to withdraw " + Money.plain(amount) + " from " + player.getName()
                    + ": " + taken.errorMessage);
            return TxResult.fail(TxResult.Status.PAYER_REFUSED);
        }
        TxResult result = change(id, amount, type, reason, actor);
        if (!result.success()) {
            EconomyResponse refund = economy.depositPlayer(player, vaultAmount);
            log.severe("[Treasury] Account deposit failed (" + result.status() + ") after charging "
                    + player.getName() + " " + Money.plain(amount) + "; refund "
                    + (refund.transactionSuccess() ? "succeeded" : "FAILED: " + refund.errorMessage));
        }
        return result;
    }

    /**
     * Pays a player out of an account (e.g. a starting stipend from the reserve). The account is
     * debited first; if Vault then refuses the deposit, the account is refunded.
     */
    public TxResult payPlayer(OfflinePlayer player, String account, long amount, LedgerType type,
                              String reason, String actor) {
        if (amount <= 0) {
            return TxResult.fail(TxResult.Status.INVALID_AMOUNT);
        }
        TxResult debit = change(account, -amount, type, reason + " -> " + player.getName(), actor);
        if (!debit.success()) {
            return debit;
        }
        EconomyResponse r = economy.depositPlayer(player, Money.toDouble(amount));
        if (!r.transactionSuccess()) {
            change(account, amount, type, "refund: " + reason, actor);
            log.warning("[Treasury] Could not pay " + player.getName() + " " + Money.plain(amount) + ": " + r.errorMessage);
            return TxResult.fail(TxResult.Status.PAYER_REFUSED);
        }
        return debit;
    }

    public Economy economy() {
        return economy;
    }

    /**
     * Raw balance change. Private on purpose: every public path pairs it with an opposite
     * movement (a Vault charge/payment), so callers can't create money through this API.
     */
    private TxResult change(String account, long delta, LedgerType type, String reason, String actor) {
        if (!isUsable(account)) {
            return TxResult.fail(TxResult.Status.UNKNOWN_TOWN);
        }
        try {
            OptionalLong after = store.apply(account, delta, type, reason, actor);
            return after.isPresent() ? TxResult.ok(after.getAsLong()) : TxResult.fail(TxResult.Status.INSUFFICIENT_FUNDS);
        } catch (TreasuryStore.StorageException e) {
            log.log(Level.SEVERE, "[Treasury] " + type + " on " + account + " (" + Money.plain(delta) + ") failed; no money moved.", e);
            return TxResult.fail(TxResult.Status.STORAGE_ERROR);
        }
    }

    /** Towns must be active in config; every other kind (reserve, till:, fx:, ...) must exist. */
    private boolean isUsable(String account) {
        if (account == null) {
            return false;
        }
        if (AccountKinds.isDbOnly(account)) {
            return accountBalance(account).isPresent();
        }
        return isTown(account);
    }

    private static String norm(String town) {
        return town.toLowerCase(Locale.ROOT);
    }
}
