package com.pintland.econ.tax;

import com.pintland.econ.money.Money;

import java.math.RoundingMode;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.ToDoubleFunction;

/**
 * The tax lifecycle for one shop trade, free of Bukkit/ESGUI types so the
 * simulation tests drive exactly the code the server runs.
 *
 *   quote()  - on PreTransactionEvent: works out the tax and the adjusted price,
 *              and remembers it for this player under a trade fingerprint.
 *   cancel() - the trade was cancelled; forget the quote.
 *   settle() - on PostTransactionEvent: returns the tax to deposit, but ONLY if the
 *              fingerprint matches, the trade succeeded, it isn't stale, and ESGUI
 *              reports that it actually charged/paid the adjusted price. Any doubt
 *              means no deposit: a missed tax is a small loss, a deposit the player
 *              never paid would create money.
 */
public final class TaxEngine {

    public static final long STALE_MS = 5_000;

    /** Tax in cents for one town's share; normally TaxCalculator::taxFor. */
    @FunctionalInterface
    public interface TaxFunction {
        long taxFor(long shareCents, double rate);
    }

    public record Quote(long baseCents, long adjustedCents, Map<String, Long> taxByTown) {
        public long total() {
            return taxByTown.values().stream().mapToLong(Long::longValue).sum();
        }
    }

    public enum Outcome { DEPOSIT, NO_QUOTE, FINGERPRINT_MISMATCH, STALE, TRADE_FAILED, PRICE_NOT_APPLIED }

    public record Settlement(Outcome outcome, Map<String, Long> taxByTown, boolean buy, String what, String detail) {
    }

    private record Pending(long at, String fingerprint, boolean buy, int amount, Quote quote, String what) {
    }

    private final ToDoubleFunction<String> rateFor;
    private final TaxFunction taxFunction;
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();

    public TaxEngine(ToDoubleFunction<String> rateFor, TaxFunction taxFunction) {
        this.rateFor = rateFor;
        this.taxFunction = taxFunction;
    }

    /**
     * @param esguiPrice    total trade price ESGUI is about to charge/pay
     * @param weightsByTown town -> share weight of this trade; null key = untaxed share
     * @return the quote (caller must setPrice(adjustedCents)), or null if no tax is due
     */
    public Quote quote(UUID player, String fingerprint, double esguiPrice, boolean buy, int amount,
                       Map<String, Double> weightsByTown, String what, long now) {
        pending.remove(player);
        // Round against the player: what they pay rounds up, what they receive rounds down.
        long base = Money.fromDouble(esguiPrice, buy ? RoundingMode.CEILING : RoundingMode.FLOOR);
        Map<String, Long> tax = TaxCalculator.taxByTown(base, weightsByTown, rateFor, taxFunction);
        if (tax.isEmpty()) {
            return null;
        }
        Quote q = new Quote(base, 0, tax);
        q = new Quote(base, TaxCalculator.adjustedPrice(base, q.total(), buy), tax);
        pending.put(player, new Pending(now, fingerprint, buy, amount, q, what));
        return q;
    }

    public void cancel(UUID player) {
        pending.remove(player);
    }

    /**
     * @param postAmount items ESGUI says it completed
     * @param postPrice  price ESGUI says it charged/paid
     */
    public Settlement settle(UUID player, String fingerprint, boolean success, int postAmount, double postPrice, long now) {
        Pending p = pending.remove(player);
        if (p == null) {
            return new Settlement(Outcome.NO_QUOTE, Map.of(), false, "", "");
        }
        if (!p.fingerprint().equals(fingerprint)) {
            return new Settlement(Outcome.FINGERPRINT_MISMATCH, Map.of(), p.buy(), p.what(),
                    "quoted " + p.fingerprint() + ", settled " + fingerprint);
        }
        if (now - p.at() > STALE_MS) {
            return new Settlement(Outcome.STALE, Map.of(), p.buy(), p.what(), (now - p.at()) + " ms old");
        }
        if (!success) {
            return new Settlement(Outcome.TRADE_FAILED, Map.of(), p.buy(), p.what(), "");
        }
        double scale = p.amount() > 0 && postAmount > 0 && postAmount < p.amount()
                ? (double) postAmount / p.amount() : 1.0;
        long expected = Math.round(p.quote().adjustedCents() * scale);
        long reported = Money.fromDouble(postPrice);
        if (Math.abs(reported - expected) > 1) {
            return new Settlement(Outcome.PRICE_NOT_APPLIED, Map.of(), p.buy(), p.what(),
                    "expected " + Money.plain(expected) + ", ESGUI reported " + Money.plain(reported));
        }
        Map<String, Long> scaled = new java.util.LinkedHashMap<>();
        p.quote().taxByTown().forEach((town, tax) -> {
            long t = Math.round(tax * scale);
            if (t > 0) {
                scaled.put(town, t);
            }
        });
        return new Settlement(Outcome.DEPOSIT, scaled, p.buy(), p.what(), "");
    }
}
