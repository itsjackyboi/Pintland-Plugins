package com.pintland.econ.guard;

import com.pintland.econ.money.Money;
import com.pintland.econ.treasury.LedgerType;
import com.pintland.econ.treasury.TreasuryService;
import com.pintland.econ.treasury.TreasuryStore;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import net.milkbowl.vault.economy.EconomyResponse.ResponseType;
import org.bukkit.OfflinePlayer;

import java.math.RoundingMode;
import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The Vault economy every other plugin sees. It forwards to the real provider
 * (Essentials) but makes every payment a TRANSFER, so the money supply never changes:
 *
 *   deposit to a player   = first debit the counterparty account (shop till during an ESGUI
 *                           trade, else the Isles Reserve). If it can't afford it, the payment
 *                           is REFUSED - no plugin can pay out money that doesn't exist.
 *   withdraw from a player = take it from the player, then credit the counterparty.
 *
 * Amounts are rounded to whole cents, against the player (deposits down, withdrawals up),
 * so balances never accumulate fractions the ledger can't see. Banks aren't supported.
 * When {@code active} is false (money-supply.enabled: false) everything passes straight through.
 */
public final class GuardedEconomy implements Economy {

    private final Economy delegate;
    private final TreasuryStore store;
    private final PaymentContext context;
    private final BooleanSupplier active;
    private final Function<String, UUID> nameToId;
    private final Supplier<String> caller;
    private final Logger log;

    /**
     * @param nameToId resolves the deprecated name-based Vault calls to a player id (null if unknown)
     * @param caller   names the plugin making the current call, for the ledger
     */
    public GuardedEconomy(Economy delegate, TreasuryStore store, PaymentContext context, BooleanSupplier active,
                          Function<String, UUID> nameToId, Supplier<String> caller, Logger log) {
        this.delegate = delegate;
        this.store = store;
        this.context = context;
        this.active = active;
        this.nameToId = nameToId;
        this.caller = caller;
        this.log = log;
    }

    public Economy delegate() {
        return delegate;
    }

    // ---- the guarded money paths ------------------------------------------------------

    private EconomyResponse guardedDeposit(UUID player, String who, double amount, DoubleFunction<EconomyResponse> call) {
        if (!active.getAsBoolean()) {
            return call.apply(amount);
        }
        if (Double.isNaN(amount) || amount < 0) {
            return fail(who, "Cannot deposit a negative amount");
        }
        long cents = Money.fromDouble(amount, RoundingMode.FLOOR);
        if (cents == 0) {
            return new EconomyResponse(0, safeBalance(who, player), ResponseType.SUCCESS, null);
        }
        String account = context.account(player).orElse(TreasuryService.RESERVE);
        LedgerType type = account.equals(TreasuryService.RESERVE) ? LedgerType.GUARD : LedgerType.TRADE;
        String by = caller.get();
        String reason = "paid " + who + (by == null ? "" : " via " + by)
                + context.label(player).map(l -> " (" + l + ")").orElse("");
        OptionalLong after;
        try {
            after = store.apply(account, -cents, type, reason, by == null ? "vault" : by);
        } catch (TreasuryStore.StorageException e) {
            log.log(Level.SEVERE, "[Guard] Database error; refused a " + Money.plain(cents) + " payment to " + who, e);
            return fail(who, "Economy database unavailable");
        }
        if (after.isEmpty()) {
            log.warning("[Guard] REFUSED " + Money.plain(cents) + " to " + who + (by == null ? "" : " from " + by)
                    + ": " + account + " can't fund it (fixed money supply).");
            return fail(who, account.equals(TreasuryService.RESERVE)
                    ? "The Isles Reserve can't fund this payment" : "The shop can't afford this");
        }
        EconomyResponse r = call.apply(Money.toDouble(cents));
        if (!r.transactionSuccess()) {
            refund(account, cents, type, "refund: deposit to " + who + " failed (" + r.errorMessage + ")");
        }
        return r;
    }

    private EconomyResponse guardedWithdraw(UUID player, String who, double amount, DoubleFunction<EconomyResponse> call,
                                            DoubleFunction<EconomyResponse> undo) {
        if (!active.getAsBoolean()) {
            return call.apply(amount);
        }
        if (Double.isNaN(amount) || amount < 0) {
            return fail(who, "Cannot withdraw a negative amount");
        }
        long cents = Money.fromDouble(amount, RoundingMode.CEILING);
        if (cents == 0) {
            return new EconomyResponse(0, safeBalance(who, player), ResponseType.SUCCESS, null);
        }
        EconomyResponse r = call.apply(Money.toDouble(cents));
        if (!r.transactionSuccess()) {
            return r;
        }
        String account = context.account(player).orElse(TreasuryService.RESERVE);
        LedgerType type = account.equals(TreasuryService.RESERVE) ? LedgerType.GUARD : LedgerType.TRADE;
        String by = caller.get();
        String reason = "charged " + who + (by == null ? "" : " via " + by)
                + context.label(player).map(l -> " (" + l + ")").orElse("");
        try {
            store.apply(account, cents, type, reason, by == null ? "vault" : by);
            return r;
        } catch (TreasuryStore.StorageException e) {
            log.log(Level.SEVERE, "[Guard] Database error after charging " + who + "; refunding them.", e);
            undo.apply(Money.toDouble(cents));
            return fail(who, "Economy database unavailable");
        }
    }

    private void refund(String account, long cents, LedgerType type, String reason) {
        try {
            store.apply(account, cents, type, reason, "guard");
        } catch (TreasuryStore.StorageException e) {
            log.log(Level.SEVERE, "[Guard] Could not refund " + Money.plain(cents) + " to " + account
                    + "; the auditor will report the difference.", e);
        }
    }

    private EconomyResponse fail(String who, String message) {
        return new EconomyResponse(0, safeBalance(who, null), ResponseType.FAILURE, message);
    }

    private double safeBalance(String who, UUID id) {
        try {
            return delegate.getBalance(who);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static String name(OfflinePlayer p) {
        return p.getName() != null ? p.getName() : p.getUniqueId().toString();
    }

    // ---- Economy: money movement ----------------------------------------------------------

    @Override
    public EconomyResponse depositPlayer(OfflinePlayer p, double amount) {
        return guardedDeposit(p.getUniqueId(), name(p), amount, a -> delegate.depositPlayer(p, a));
    }

    @Override
    public EconomyResponse depositPlayer(OfflinePlayer p, String world, double amount) {
        return guardedDeposit(p.getUniqueId(), name(p), amount, a -> delegate.depositPlayer(p, world, a));
    }

    @Override
    @Deprecated
    public EconomyResponse depositPlayer(String p, double amount) {
        return guardedDeposit(nameToId.apply(p), p, amount, a -> delegate.depositPlayer(p, a));
    }

    @Override
    @Deprecated
    public EconomyResponse depositPlayer(String p, String world, double amount) {
        return guardedDeposit(nameToId.apply(p), p, amount, a -> delegate.depositPlayer(p, world, a));
    }

    @Override
    public EconomyResponse withdrawPlayer(OfflinePlayer p, double amount) {
        return guardedWithdraw(p.getUniqueId(), name(p), amount, a -> delegate.withdrawPlayer(p, a),
                a -> delegate.depositPlayer(p, a));
    }

    @Override
    public EconomyResponse withdrawPlayer(OfflinePlayer p, String world, double amount) {
        return guardedWithdraw(p.getUniqueId(), name(p), amount, a -> delegate.withdrawPlayer(p, world, a),
                a -> delegate.depositPlayer(p, world, a));
    }

    @Override
    @Deprecated
    public EconomyResponse withdrawPlayer(String p, double amount) {
        return guardedWithdraw(nameToId.apply(p), p, amount, a -> delegate.withdrawPlayer(p, a),
                a -> delegate.depositPlayer(p, a));
    }

    @Override
    @Deprecated
    public EconomyResponse withdrawPlayer(String p, String world, double amount) {
        return guardedWithdraw(nameToId.apply(p), p, amount, a -> delegate.withdrawPlayer(p, world, a),
                a -> delegate.depositPlayer(p, world, a));
    }

    // ---- Economy: banks (would hold money outside the ledger, so not supported) ------------

    private EconomyResponse noBanks() {
        return active.getAsBoolean()
                ? new EconomyResponse(0, 0, ResponseType.NOT_IMPLEMENTED, "Banks are not supported (PintEcon fixed supply)")
                : null;
    }

    @Override
    public boolean hasBankSupport() {
        return !active.getAsBoolean() && delegate.hasBankSupport();
    }

    @Override
    public EconomyResponse createBank(String name, String player) {
        EconomyResponse r = noBanks();
        return r != null ? r : delegate.createBank(name, player);
    }

    @Override
    public EconomyResponse createBank(String name, OfflinePlayer player) {
        EconomyResponse r = noBanks();
        return r != null ? r : delegate.createBank(name, player);
    }

    @Override
    public EconomyResponse deleteBank(String name) {
        EconomyResponse r = noBanks();
        return r != null ? r : delegate.deleteBank(name);
    }

    @Override
    public EconomyResponse bankBalance(String name) {
        EconomyResponse r = noBanks();
        return r != null ? r : delegate.bankBalance(name);
    }

    @Override
    public EconomyResponse bankHas(String name, double amount) {
        EconomyResponse r = noBanks();
        return r != null ? r : delegate.bankHas(name, amount);
    }

    @Override
    public EconomyResponse bankWithdraw(String name, double amount) {
        EconomyResponse r = noBanks();
        return r != null ? r : delegate.bankWithdraw(name, amount);
    }

    @Override
    public EconomyResponse bankDeposit(String name, double amount) {
        EconomyResponse r = noBanks();
        return r != null ? r : delegate.bankDeposit(name, amount);
    }

    @Override
    public EconomyResponse isBankOwner(String name, String player) {
        EconomyResponse r = noBanks();
        return r != null ? r : delegate.isBankOwner(name, player);
    }

    @Override
    public EconomyResponse isBankOwner(String name, OfflinePlayer player) {
        EconomyResponse r = noBanks();
        return r != null ? r : delegate.isBankOwner(name, player);
    }

    @Override
    public EconomyResponse isBankMember(String name, String player) {
        EconomyResponse r = noBanks();
        return r != null ? r : delegate.isBankMember(name, player);
    }

    @Override
    public EconomyResponse isBankMember(String name, OfflinePlayer player) {
        EconomyResponse r = noBanks();
        return r != null ? r : delegate.isBankMember(name, player);
    }

    @Override
    public List<String> getBanks() {
        return active.getAsBoolean() ? List.of() : delegate.getBanks();
    }

    // ---- Economy: read-only / account management (straight through) -------------------------

    @Override
    public boolean isEnabled() {
        return delegate.isEnabled();
    }

    /**
     * Must be the wrapped provider's own name. EssentialsX decides whether to hand its own
     * balance reads to "an external Vault economy" by name ("EssentialsX Economy" = itself).
     * A different name made Essentials route /balance through this guard, which delegates
     * back to Essentials: infinite recursion (StackOverflowError on /money).
     */
    @Override
    public String getName() {
        return delegate.getName();
    }

    @Override
    public int fractionalDigits() {
        return delegate.fractionalDigits();
    }

    @Override
    public String format(double amount) {
        return delegate.format(amount);
    }

    @Override
    public String currencyNamePlural() {
        return delegate.currencyNamePlural();
    }

    @Override
    public String currencyNameSingular() {
        return delegate.currencyNameSingular();
    }

    @Override
    @Deprecated
    public boolean hasAccount(String p) {
        return delegate.hasAccount(p);
    }

    @Override
    public boolean hasAccount(OfflinePlayer p) {
        return delegate.hasAccount(p);
    }

    @Override
    @Deprecated
    public boolean hasAccount(String p, String world) {
        return delegate.hasAccount(p, world);
    }

    @Override
    public boolean hasAccount(OfflinePlayer p, String world) {
        return delegate.hasAccount(p, world);
    }

    @Override
    @Deprecated
    public double getBalance(String p) {
        return delegate.getBalance(p);
    }

    @Override
    public double getBalance(OfflinePlayer p) {
        return delegate.getBalance(p);
    }

    @Override
    @Deprecated
    public double getBalance(String p, String world) {
        return delegate.getBalance(p, world);
    }

    @Override
    public double getBalance(OfflinePlayer p, String world) {
        return delegate.getBalance(p, world);
    }

    @Override
    @Deprecated
    public boolean has(String p, double amount) {
        return delegate.has(p, amount);
    }

    @Override
    public boolean has(OfflinePlayer p, double amount) {
        return delegate.has(p, amount);
    }

    @Override
    @Deprecated
    public boolean has(String p, String world, double amount) {
        return delegate.has(p, world, amount);
    }

    @Override
    public boolean has(OfflinePlayer p, String world, double amount) {
        return delegate.has(p, world, amount);
    }

    @Override
    @Deprecated
    public boolean createPlayerAccount(String p) {
        return delegate.createPlayerAccount(p);
    }

    @Override
    public boolean createPlayerAccount(OfflinePlayer p) {
        return delegate.createPlayerAccount(p);
    }

    @Override
    @Deprecated
    public boolean createPlayerAccount(String p, String world) {
        return delegate.createPlayerAccount(p, world);
    }

    @Override
    public boolean createPlayerAccount(OfflinePlayer p, String world) {
        return delegate.createPlayerAccount(p, world);
    }
}
