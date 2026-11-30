package com.pintland.econ.till;

import com.pintland.econ.guard.PaymentContext;
import com.pintland.econ.money.Money;
import com.pintland.econ.tax.TaxEngine;
import com.pintland.econ.treasury.EconomyRecords.Flow;
import com.pintland.econ.treasury.EconomyStateStore;
import com.pintland.econ.treasury.LedgerType;
import com.pintland.econ.treasury.TreasuryService;
import com.pintland.econ.treasury.TreasuryStore;
import com.pintland.econ.treasury.TxResult;

import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.logging.Logger;

/**
 * Everything that happens around one EconomyShopGUI trade, free of Bukkit/ESGUI types so
 * the simulation drives exactly this code:
 *
 *   pre():  with a fixed supply the trade must belong to exactly one shop till; a sell is
 *           refused if the till can't pay for it. Tax is quoted, and the Vault guard is told
 *           that this player's payment is balanced against the till.
 *   post(): clears the guard context, records the trade flow, and moves the tax from the
 *           till to the town (fixed supply) - or deposits it (legacy mode).
 *
 * ESGUI itself moves the money between player and Vault; the guard mirrors it in the till.
 */
public final class ShopTradeCoordinator {

    /** One trade as seen in PreTransactionEvent / PostTransactionEvent. section/town null = not a town shop. */
    public record Trade(UUID player, String playerName, String fingerprint, boolean buy, double price, int amount,
                        String section, String town, String material, String shopTitle,
                        Map<String, Double> weightsByTown, String what) {
    }

    /** cancelMessage != null means cancel the trade and tell the player; newPrice != null means setPrice. */
    public record PreDecision(String cancelMessage, Double newPrice) {
        static PreDecision cancel(String message) {
            return new PreDecision(message, null);
        }

        static PreDecision go(Double newPrice) {
            return new PreDecision(null, newPrice);
        }

        public boolean cancelled() {
            return cancelMessage != null;
        }
    }

    public record PostResult(TaxEngine.Settlement settlement, Map<String, Long> taxMoved) {
    }

    private final TreasuryService treasury;
    private final TaxEngine tax;
    private final PaymentContext context;
    private final EconomyStateStore state;
    private final BooleanSupplier fixedSupply;
    private final BooleanSupplier taxEnabled;
    private final LongSupplier clock;
    private final Logger log;

    public ShopTradeCoordinator(TreasuryService treasury, TaxEngine tax, PaymentContext context,
                                EconomyStateStore state, BooleanSupplier fixedSupply, BooleanSupplier taxEnabled,
                                LongSupplier clock, Logger log) {
        this.treasury = treasury;
        this.tax = tax;
        this.context = context;
        this.state = state;
        this.fixedSupply = fixedSupply;
        this.taxEnabled = taxEnabled;
        this.clock = clock;
        this.log = log;
    }

    public PreDecision pre(Trade t) {
        tax.cancel(t.player());
        context.clear(t.player());
        boolean fixed = fixedSupply.getAsBoolean();
        String till = t.section() == null ? null : TreasuryService.tillId(t.section());
        if (fixed && (till == null || treasury.accountBalance(till).isEmpty())) {
            log.info("[Till] BLOCKED " + t.playerName() + ": " + t.what() + " has no shop till (fixed money supply).");
            return PreDecision.cancel("This shop isn't open for trade.");
        }

        TaxEngine.Quote quote = taxEnabled.getAsBoolean()
                ? tax.quote(t.player(), t.fingerprint(), t.price(), t.buy(), t.amount(), t.weightsByTown(), t.what(),
                clock.getAsLong())
                : null;

        if (fixed && !t.buy()) {
            long cost = quote != null ? quote.baseCents() : Money.fromDouble(t.price(), RoundingMode.FLOOR);
            long cash = treasury.accountBalance(till).orElse(0);
            if (cash < cost) {
                tax.cancel(t.player());
                log.info("[Till] REFUSED " + t.playerName() + " selling to " + t.section() + ": needs "
                        + Money.plain(cost) + ", till has " + Money.plain(cash) + ".");
                return PreDecision.cancel(t.shopTitle() + " can't afford to buy that right now.");
            }
        }
        if (fixed) {
            context.set(t.player(), till, t.what());
        }
        return PreDecision.go(quote == null ? null : Money.toDouble(quote.adjustedCents()));
    }

    /** Something cancelled the trade after pre(); nothing must be settled for it. */
    public void cancelled(UUID player) {
        tax.cancel(player);
        context.clear(player);
    }

    public PostResult post(Trade t, boolean success, int postAmount, double postPrice) {
        context.clear(t.player());
        TaxEngine.Settlement s = tax.settle(t.player(), t.fingerprint(), success, postAmount, postPrice, clock.getAsLong());
        if (success && t.section() != null && state != null) {
            try {
                state.addFlow(new Flow(clock.getAsLong(), t.section(), t.town(), t.material(),
                        t.buy() ? postAmount : -postAmount, Money.fromDouble(postPrice), t.playerName()));
            } catch (TreasuryStore.StorageException e) {
                log.warning("[Till] Could not record trade flow: " + e.getMessage());
            }
        }
        Map<String, Long> moved = new LinkedHashMap<>();
        if (s.outcome() != TaxEngine.Outcome.DEPOSIT) {
            return new PostResult(s, moved);
        }
        boolean fixed = fixedSupply.getAsBoolean();
        String till = t.section() == null ? null : TreasuryService.tillId(t.section());
        for (Map.Entry<String, Long> e : s.taxByTown().entrySet()) {
            String reason = s.what() + " by " + t.playerName();
            TxResult r = fixed && till != null
                    ? treasury.move(till, e.getKey(), e.getValue(), LedgerType.TAX, reason, t.playerName())
                    : treasury.deposit(e.getKey(), e.getValue(), LedgerType.TAX, reason, t.playerName());
            if (r.success()) {
                moved.put(e.getKey(), e.getValue());
            } else {
                log.warning("[Tax] Could not move " + Money.plain(e.getValue()) + " tax to " + e.getKey() + " ("
                        + r.status() + ") for " + reason + "; it stays in the till.");
            }
        }
        return new PostResult(s, moved);
    }
}
