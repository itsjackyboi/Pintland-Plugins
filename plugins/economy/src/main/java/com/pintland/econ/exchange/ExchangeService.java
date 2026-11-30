package com.pintland.econ.exchange;

import com.pintland.econ.health.AlertSink;
import com.pintland.econ.money.Money;
import com.pintland.econ.tax.TaxEngine;
import com.pintland.econ.time.CalendarClock;
import com.pintland.econ.treasury.EconomyRecords.AccountMeta;
import com.pintland.econ.treasury.EconomyRecords.AlertLevel;
import com.pintland.econ.treasury.EconomyRecords.Kind;
import com.pintland.econ.treasury.EconomyRecords.OwnerType;
import com.pintland.econ.treasury.EconomyRecords.Status;
import com.pintland.econ.treasury.EconomyStateStore;
import com.pintland.econ.treasury.LedgerType;
import com.pintland.econ.treasury.TreasuryService;
import com.pintland.econ.treasury.TreasuryStore;
import com.pintland.econ.treasury.TreasuryStore.StorageException;
import com.pintland.econ.treasury.TxResult;
import org.bukkit.OfflinePlayer;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import java.util.logging.Logger;

/**
 * Currency exchange money logic (pure: no Bukkit types except OfflinePlayer, which tests fake).
 *
 * Every booth owns an fx:&lt;booth&gt; account, so each trade is a TRANSFER and nothing is minted:
 * <pre>
 *   player buys tokens:  player --(price + tax)--> fx:booth --(spread + tax)--> town treasury
 *   player sells tokens: fx:booth --(price - tax)--> player,  fx:booth --(spread + tax)--> town
 * </pre>
 * So a standard booth's cash moves at the mid rate and the town earns the whole spread. A black
 * market keeps its spread in its own GM-funded pool and pays no tax.
 *
 * Booth items (tokens or plain items) are an item reserve counted in the database: nothing
 * physical to steal or duplicate. Items are not Duckets; issuing tokens never changes M2.
 *
 * Order of operations makes every failure safe: reserve the booth's stock / check its cash,
 * then move the player's money, and undo the first step if the second fails.
 */
public final class ExchangeService {

    /** What one trade costs or pays, all in cents. */
    public record Quote(Booth booth, Medium medium, int qty, boolean buy, long mid, long unit, long total, long spread,
                        long tax, long cash, long boothOutflow) {
    }

    public enum Refusal {
        DISABLED, CLOSED, UNKNOWN_MEDIUM, NOT_TRADED_HERE, NO_RATE, BAD_AMOUNT, OVER_TRADE_LIMIT, OVER_DAILY_LIMIT,
        OUT_OF_STOCK, BOOTH_FULL, BOOTH_CANT_PAY, PLAYER_CANT_PAY, NOT_ENOUGH_ITEMS, NO_ROOM, ERROR
    }

    /** ok, or refused with a reason. {@code confiscated}: the trade went through but the watch took the goods/money. */
    public record Outcome(boolean ok, Refusal refusal, Quote quote, boolean confiscated) {
        static Outcome refuse(Refusal r, Quote q) {
            return new Outcome(false, r, q, false);
        }
    }

    /** The player's inventory, as far as exchange cares. The server adapter uses real ItemStacks. */
    public interface Hands {
        int count(Medium m);

        boolean canFit(Medium m, int qty);

        /** Removes exactly qty, or nothing and returns false. */
        boolean take(Medium m, int qty);

        /** Adds qty (anything that doesn't fit is dropped at the player's feet). */
        void give(Medium m, int qty);
    }

    /** A rate as shown to players: the effective mid and what one unit costs / pays. */
    public record RateView(String town, Medium medium, long baseMid, long mid, double spread, double modifier,
                           boolean overridden, long buyUnit, long sellUnit) {
    }

    private final TreasuryService treasury;
    private final TreasuryStore accounts;
    private final ExchangeStore store;
    private final EconomyStateStore state;
    private final Supplier<ExchangeSettings> settings;
    private final Supplier<Collection<Booth>> booths;
    private final BiFunction<String, String, Double> fxModifier;
    private final ToDoubleFunction<String> taxRate;
    private final TaxEngine.TaxFunction taxFn;
    private final CalendarClock clock;
    private final AlertSink alerts;
    private final Random random;
    private final Logger log;
    /** "booth|reason" already alerted; cleared when the booth recovers, so alerts don't repeat every trade. */
    private final Set<String> alerted = new HashSet<>();

    /**
     * @param fxModifier (town, medium) -> product of the Modifier Registry's fx:&lt;medium&gt; modifiers (1.0 = none)
     * @param taxRate    town -> transaction tax rate (standard booths only)
     */
    public ExchangeService(TreasuryService treasury, TreasuryStore accounts, ExchangeStore store, EconomyStateStore state,
                           Supplier<ExchangeSettings> settings, Supplier<Collection<Booth>> booths,
                           BiFunction<String, String, Double> fxModifier, ToDoubleFunction<String> taxRate,
                           TaxEngine.TaxFunction taxFn, CalendarClock clock, AlertSink alerts, Random random, Logger log) {
        this.treasury = treasury;
        this.accounts = accounts;
        this.store = store;
        this.state = state;
        this.settings = settings;
        this.booths = booths;
        this.fxModifier = fxModifier;
        this.taxRate = taxRate;
        this.taxFn = taxFn;
        this.clock = clock;
        this.alerts = alerts;
        this.random = random;
        this.log = log;
    }

    // ---- rates ----------------------------------------------------------------------------

    /** The rate a booth trades at, or null if its town has none for that medium. */
    public RateView rate(Booth booth, Medium medium) {
        RateView town = rate(booth.town(), medium);
        if (town == null) {
            return null;
        }
        double spread = booth.spread() >= 0 ? booth.spread()
                : booth.blackMarket() ? settings.get().blackMarket().spread() : town.spread();
        return new RateView(town.town(), medium, town.baseMid(), town.mid(), spread, town.modifier(), town.overridden(),
                buyUnit(town.mid(), spread), sellUnit(town.mid(), spread));
    }

    /** A town's rate for a medium: staff override, else config, times fx modifiers. Null if none. */
    public RateView rate(String town, Medium medium) {
        ExchangeSettings.Rate base = settings.get().rate(town, medium.id());
        ExchangeStore.RateOverride o = null;
        try {
            o = store.rateOverrides().get(town + "|" + medium.id());
        } catch (StorageException e) {
            log.warning("[Exchange] Could not read rate overrides: " + e.getMessage());
        }
        if (base == null && o == null) {
            return null;
        }
        long baseMid = o != null ? o.mid() : base.mid();
        double spread = o != null ? o.spread() : base.spread();
        double mod = fxModifier.apply(town, medium.id());
        long mid = Math.max(1, Math.round(baseMid * mod));
        return new RateView(town, medium, baseMid, mid, spread, mod, o != null, buyUnit(mid, spread), sellUnit(mid, spread));
    }

    /**
     * Rate shocks reuse the Modifier Registry: a MATERIAL modifier whose target is "fx:&lt;medium&gt;"
     * (e.g. /pintecon modifier add * fx:shanty_shell -20% 2d Shell glut). Only those count: an "all
     * prices" or category modifier is about goods, not currencies. Per-scope and total caps apply.
     */
    public static double fxFactor(String town, String medium, Collection<com.pintland.econ.modifier.Modifier> all,
                                  com.pintland.econ.modifier.Categories categories,
                                  com.pintland.econ.modifier.ModifierSettings s, long now) {
        String target = "fx:" + medium;
        List<com.pintland.econ.modifier.Modifier> fx = all.stream()
                .filter(m -> m.scope() == com.pintland.econ.modifier.Modifier.Scope.MATERIAL && m.target().equalsIgnoreCase(target))
                .toList();
        return fx.isEmpty() ? 1.0 : com.pintland.econ.modifier.PriceComposer.factor(town, target, 1.0, fx, categories, s, now);
    }

    /** What a player pays per unit: mid plus half the spread, rounded UP (against the player). */
    public static long buyUnit(long mid, double spread) {
        return mid + half(mid, spread, RoundingMode.CEILING);
    }

    /** What a player gets per unit: mid minus half the spread, rounded UP (so the player gets less), never below 0. */
    public static long sellUnit(long mid, double spread) {
        return Math.max(0, mid - half(mid, spread, RoundingMode.CEILING));
    }

    private static long half(long mid, double spread, RoundingMode mode) {
        return BigDecimal.valueOf(mid).multiply(BigDecimal.valueOf(spread)).divide(BigDecimal.valueOf(2), 0, mode)
                .longValueExact();
    }

    public Quote quote(Booth booth, Medium medium, int qty, boolean buy) {
        RateView r = rate(booth, medium);
        if (r == null || qty <= 0) {
            return null;
        }
        long unit = buy ? r.buyUnit() : r.sellUnit();
        long total = Math.multiplyExact(unit, (long) qty);
        long spread = Math.abs(unit - r.mid()) * qty;
        long tax = booth.blackMarket() ? 0 : Math.max(0, Math.min(total, taxFn.taxFor(total, taxRate.applyAsDouble(booth.town()))));
        long cash = buy ? total + tax : total - tax;
        // A standard booth sends spread + tax to the town, so it pays out mid x qty in all on a sell.
        long outflow = buy ? 0 : booth.blackMarket() ? cash : cash + spread + tax;
        return new Quote(booth, medium, qty, buy, r.mid(), unit, total, spread, tax, cash, outflow);
    }

    // ---- trading --------------------------------------------------------------------------

    public Outcome buy(OfflinePlayer player, Hands hands, Booth booth, String mediumId, int qty) {
        Medium medium = settings.get().medium(mediumId);
        Outcome pre = precheck(player, booth, medium, qty, true);
        if (pre != null) {
            return pre;
        }
        Quote q = quote(booth, medium, qty, true);
        if (q.unit() <= 0) {
            return Outcome.refuse(Refusal.NO_RATE, q);
        }
        Outcome limits = limits(player, booth, q);
        if (limits != null) {
            return limits;
        }
        if (!hands.canFit(medium, qty)) {
            return Outcome.refuse(Refusal.NO_ROOM, q);
        }
        try {
            // 1. reserve the booth's stock (guarded >= 0)
            if (store.adjustStock(booth.name(), medium.id(), -qty, Long.MAX_VALUE).isEmpty()) {
                alertOnce(booth, "stock:" + medium.id(), AlertLevel.WARNING, "Exchange booth " + booth.name()
                        + " has run out of " + medium.plainName() + " and stopped selling it.");
                return Outcome.refuse(Refusal.OUT_OF_STOCK, q);
            }
            // 2. take the player's money into the booth; undo the reservation if that fails
            TxResult paid = treasury.collectFromPlayer(player, booth.account(), q.cash(), LedgerType.FX,
                    "bought " + qty + " " + medium.id(), "exchange");
            if (!paid.success()) {
                store.adjustStock(booth.name(), medium.id(), qty, Long.MAX_VALUE);
                return Outcome.refuse(paid.status() == TxResult.Status.INSUFFICIENT_FUNDS
                        ? Refusal.PLAYER_CANT_PAY : Refusal.ERROR, q);
            }
            boolean confiscated = booth.blackMarket() && raided();
            if (confiscated) {
                // The watch seizes the payment for the town; the goods never change hands.
                store.adjustStock(booth.name(), medium.id(), qty, Long.MAX_VALUE);
                if (treasury.isTown(booth.town())) {
                    treasury.move(booth.account(), booth.town(), q.cash(), LedgerType.FX, "confiscated by the watch", "exchange");
                }
            } else {
                townsCut(booth, q);
                hands.give(medium, qty);
            }
            record(player, booth, q, confiscated);
            alerted.remove(booth.name() + "|stock:" + medium.id());
            return new Outcome(true, null, q, confiscated);
        } catch (StorageException e) {
            log.severe("[Exchange] Buy at " + booth.name() + " failed in the database: " + e.getMessage());
            return Outcome.refuse(Refusal.ERROR, q);
        }
    }

    public Outcome sell(OfflinePlayer player, Hands hands, Booth booth, String mediumId, int qty) {
        Medium medium = settings.get().medium(mediumId);
        Outcome pre = precheck(player, booth, medium, qty, false);
        if (pre != null) {
            return pre;
        }
        Quote q = quote(booth, medium, qty, false);
        if (q.cash() <= 0) {
            return Outcome.refuse(Refusal.NO_RATE, q);
        }
        Outcome limits = limits(player, booth, q);
        if (limits != null) {
            return limits;
        }
        if (hands.count(medium) < qty) {
            return Outcome.refuse(Refusal.NOT_ENOUGH_ITEMS, q);
        }
        long cash = treasury.accountBalance(booth.account()).orElse(0);
        if (cash < q.boothOutflow()) {
            alertOnce(booth, "cash", AlertLevel.WARNING, "Exchange booth " + booth.name() + " is out of Duckets ("
                    + Money.format(cash) + ") and has stopped buying.");
            return Outcome.refuse(Refusal.BOOTH_CANT_PAY, q);
        }
        try {
            // 1. reserve room in the booth's stock (guarded <= max-stock)
            if (store.adjustStock(booth.name(), medium.id(), qty, settings.get().maxStock()).isEmpty()) {
                return Outcome.refuse(Refusal.BOOTH_FULL, q);
            }
            // 2. take the items
            if (!hands.take(medium, qty)) {
                store.adjustStock(booth.name(), medium.id(), -qty, Long.MAX_VALUE);
                return Outcome.refuse(Refusal.NOT_ENOUGH_ITEMS, q);
            }
            boolean confiscated = booth.blackMarket() && raided();
            if (confiscated) {
                // The watch takes the goods; nobody is paid and they leave the economy.
                store.adjustStock(booth.name(), medium.id(), -qty, Long.MAX_VALUE);
                record(player, booth, q, true);
                return new Outcome(true, null, q, true);
            }
            // 3. pay the player from the booth; give the items back if that fails
            TxResult paid = treasury.payPlayer(player, booth.account(), q.cash(), LedgerType.FX,
                    "sold " + qty + " " + medium.id(), "exchange");
            if (!paid.success()) {
                hands.give(medium, qty);
                store.adjustStock(booth.name(), medium.id(), -qty, Long.MAX_VALUE);
                return Outcome.refuse(paid.status() == TxResult.Status.INSUFFICIENT_FUNDS
                        ? Refusal.BOOTH_CANT_PAY : Refusal.ERROR, q);
            }
            townsCut(booth, q);
            record(player, booth, q, false);
            return new Outcome(true, null, q, false);
        } catch (StorageException e) {
            log.severe("[Exchange] Sell at " + booth.name() + " failed in the database: " + e.getMessage());
            return Outcome.refuse(Refusal.ERROR, q);
        }
    }

    private Outcome precheck(OfflinePlayer player, Booth booth, Medium medium, int qty, boolean buy) {
        if (!settings.get().enabled()) {
            return Outcome.refuse(Refusal.DISABLED, null);
        }
        if (medium == null) {
            return Outcome.refuse(Refusal.UNKNOWN_MEDIUM, null);
        }
        if (qty <= 0) {
            return Outcome.refuse(Refusal.BAD_AMOUNT, null);
        }
        if (!booth.trades(medium.id())) {
            return Outcome.refuse(Refusal.NOT_TRADED_HERE, null);
        }
        if (!isOpen(booth)) {
            return Outcome.refuse(Refusal.CLOSED, null);
        }
        return rate(booth, medium) == null ? Outcome.refuse(Refusal.NO_RATE, null) : null;
    }

    private Outcome limits(OfflinePlayer player, Booth booth, Quote q) {
        ExchangeSettings s = settings.get();
        if (q.total() > s.perTradeMax()) {
            return Outcome.refuse(Refusal.OVER_TRADE_LIMIT, q);
        }
        try {
            long used = store.dailyVolume(player.getUniqueId().toString(), booth.name(), clock.today());
            if (used + q.total() > s.perPlayerDaily()) {
                return Outcome.refuse(Refusal.OVER_DAILY_LIMIT, q);
            }
        } catch (StorageException e) {
            return Outcome.refuse(Refusal.ERROR, q);
        }
        return null;
    }

    /** Remaining Duckets this player may trade at this booth today. */
    public long dailyLeft(OfflinePlayer player, Booth booth) {
        try {
            return Math.max(0, settings.get().perPlayerDaily()
                    - store.dailyVolume(player.getUniqueId().toString(), booth.name(), clock.today()));
        } catch (StorageException e) {
            return 0;
        }
    }

    /** Standard booths pass spread + tax to their town at once. A black market keeps its spread. */
    private void townsCut(Booth booth, Quote q) {
        long cut = booth.blackMarket() ? 0 : q.spread() + q.tax();
        if (cut <= 0 || !treasury.isTown(booth.town())) {
            return;
        }
        TxResult r = treasury.move(booth.account(), booth.town(), cut, LedgerType.FX,
                "exchange spread" + (q.tax() > 0 ? " + tax " + Money.plain(q.tax()) : ""), "exchange");
        if (!r.success()) {
            log.warning("[Exchange] Could not pass " + Money.plain(cut) + " spread from " + booth.name() + " to "
                    + booth.town() + " (" + r.status() + "); it stays in the booth.");
        }
    }

    private void record(OfflinePlayer player, Booth booth, Quote q, boolean confiscated) throws StorageException {
        long now = clock.now();
        String id = player.getUniqueId().toString();
        store.addDailyVolume(id, booth.name(), clock.dayIndex(now), q.total());
        store.addFxTrade(new ExchangeStore.FxTrade(now, booth.name(), booth.town(), id, q.medium().id(),
                q.buy() ? q.qty() : -q.qty(), q.unit(), q.total(), booth.blackMarket() ? 0 : q.spread(), q.tax(), confiscated));
        log.info("[" + (booth.blackMarket() ? "BlackMarket" : "Exchange") + "] " + (confiscated ? "CONFISCATED " : "")
                + player.getName() + (q.buy() ? " bought " : " sold ") + q.qty() + " " + q.medium().id() + " at "
                + booth.name() + " for " + Money.plain(q.cash()) + " (unit " + Money.plain(q.unit()) + ", mid "
                + Money.plain(q.mid()) + ")");
    }

    private boolean raided() {
        ExchangeSettings.BlackMarket bm = settings.get().blackMarket();
        return bm.confiscation() && random.nextDouble() < bm.confiscateChance();
    }

    // ---- booths: accounts, float, black-market hours -----------------------------------

    /** Opens fx: accounts for booths that don't have one; a standard booth's opening float comes from its town. */
    public void ensure() throws StorageException {
        for (Booth b : booths.get()) {
            if (!accounts.ensureAccount(b.account(), 0, "exchange")) {
                continue;
            }
            state.upsertMeta(new AccountMeta(b.account(), Kind.FX, b.town(), OwnerType.TOWN, b.town(), Status.OK,
                    clock.now(), b.blackMarket() ? "black market" : null));
            long give = 0;
            if (!b.blackMarket() && treasury.isTown(b.town())) {
                give = Math.min(settings.get().floatStart(), treasury.getBalance(b.town()).orElse(0));
                if (give > 0) {
                    treasury.move(b.town(), b.account(), give, LedgerType.TOPUP, "opening float for " + b.name(), "exchange");
                }
            }
            log.info("[Exchange] Opened booth " + b.name() + (b.blackMarket()
                    ? " (black market: empty until a GM funds it with /pintecon exchange fund)"
                    : " with a " + Money.format(give) + " float from " + b.town()));
        }
    }

    /** A booth that left exchange.yml: its cash goes back to its town (black market: to the reserve). */
    public void retireOrphans() throws StorageException {
        Set<String> live = new HashSet<>();
        booths.get().forEach(b -> live.add(b.account()));
        for (AccountMeta m : state.allMeta()) {
            if (m.kind() != Kind.FX || live.contains(m.id())) {
                continue;
            }
            long bal = treasury.accountBalance(m.id()).orElse(0);
            if (bal > 0) {
                boolean bm = "black market".equals(m.note());
                String to = !bm && treasury.isTown(m.town()) ? m.town() : TreasuryService.RESERVE;
                treasury.move(m.id(), to, bal, LedgerType.SWEEP, "booth closed", "exchange");
                log.info("[Exchange] Closed booth " + m.id() + ": " + Money.plain(bal) + " returned to " + to);
            }
        }
    }

    /** A booth that couldn't be topped up to its float target because its town ran short. */
    public record Shortfall(String booth, String town, long missing) {
    }

    /**
     * Hourly, standard booths only (the black market is never auto-funded): cash above max goes to the
     * town as income, cash below target is topped up from the town as far as it can afford (no floor).
     * A shortfall is reported and alerted, but is NOT counted as a missed town obligation (bankruptcy).
     */
    public List<Shortfall> sweep() {
        ExchangeSettings s = settings.get();
        List<Shortfall> out = new ArrayList<>();
        for (Booth b : booths.get()) {
            if (b.blackMarket() || !treasury.isTown(b.town())) {
                continue;
            }
            long bal = treasury.accountBalance(b.account()).orElse(-1);
            if (bal < 0) {
                continue;
            }
            if (bal > s.floatMax()) {
                if (treasury.move(b.account(), b.town(), bal - s.floatMax(), LedgerType.SWEEP, "booth surplus", "sweep").success()) {
                    log.info("[Exchange] SWEEP " + Money.plain(bal - s.floatMax()) + " " + b.name() + " -> " + b.town());
                }
            } else if (bal < s.floatTarget()) {
                long need = s.floatTarget() - bal;
                long give = Math.min(need, treasury.getBalance(b.town()).orElse(0));
                if (give > 0 && treasury.move(b.town(), b.account(), give, LedgerType.TOPUP, "booth top-up", "sweep").success()) {
                    log.info("[Exchange] TOPUP " + Money.plain(give) + " " + b.town() + " -> " + b.name());
                }
                if (give < need) {
                    out.add(new Shortfall(b.name(), b.town(), need - give));
                    alertOnce(b, "float", AlertLevel.WARNING, "Exchange booth " + b.name() + " is " + Money.plain(need - give)
                            + " short of its float: " + b.town() + " can't afford the top-up.");
                    continue;
                }
            }
            alerted.remove(b.name() + "|float");
            alerted.remove(b.name() + "|cash");
        }
        return out;
    }

    /** Explicit, logged GM transfer reserve -> booth (how a black market is funded). */
    public TxResult fund(Booth booth, long amount, String reason, String by) {
        TxResult r = treasury.move(TreasuryService.RESERVE, booth.account(), amount, LedgerType.ADMIN, "fund booth: " + reason, by);
        if (r.success()) {
            alerted.remove(booth.name() + "|cash");
            log.info("[Exchange] FUND " + Money.plain(amount) + " reserve -> " + booth.name() + " by " + by + " (" + reason + ")");
        }
        return r;
    }

    /** Explicit, logged GM transfer booth -> reserve. */
    public TxResult drain(Booth booth, long amount, String reason, String by) {
        TxResult r = treasury.move(booth.account(), TreasuryService.RESERVE, amount, LedgerType.ADMIN, "drain booth: " + reason, by);
        if (r.success()) {
            log.info("[Exchange] DRAIN " + Money.plain(amount) + " " + booth.name() + " -> reserve by " + by + " (" + reason + ")");
        }
        return r;
    }

    /** Removing a booth: its cash goes to its town (black market: the reserve). Stock rows are dropped. */
    public void close(Booth booth) throws StorageException {
        long bal = treasury.accountBalance(booth.account()).orElse(0);
        if (bal > 0) {
            String to = !booth.blackMarket() && treasury.isTown(booth.town()) ? booth.town() : TreasuryService.RESERVE;
            treasury.move(booth.account(), to, bal, LedgerType.SWEEP, "booth closed", "exchange");
        }
        store.clearStock(booth.name());
    }

    /** Standard booths are always open; a black market only inside its random (or GM-set) hours. */
    public boolean isOpen(Booth booth) {
        return !booth.blackMarket() || openUntil(booth) > clock.now();
    }

    public long openUntil(Booth booth) {
        try {
            return state.getLong(bmKey(booth)).orElse(0);
        } catch (StorageException e) {
            return 0;
        }
    }

    /** GM control: open for minutes (0 = close now). */
    public void setOpen(Booth booth, int minutes) throws StorageException {
        state.putLong(bmKey(booth), minutes <= 0 ? 0 : clock.now() + minutes * 60_000L);
    }

    /** Every check-minutes: each closed black market rolls to open for a while. Returns those that opened. */
    public List<Booth> rollBlackMarkets() {
        ExchangeSettings.BlackMarket bm = settings.get().blackMarket();
        List<Booth> opened = new ArrayList<>();
        for (Booth b : booths.get()) {
            if (!b.blackMarket() || isOpen(b) || random.nextDouble() >= bm.openChance()) {
                continue;
            }
            try {
                setOpen(b, bm.openMinutes());
                opened.add(b);
                alerts.alert(AlertLevel.INFO, b.account(), "Black market " + b.name() + " is open until "
                        + clock.format(openUntil(b)) + ".");
            } catch (StorageException e) {
                log.warning("[BlackMarket] Could not open " + b.name() + ": " + e.getMessage());
            }
        }
        return opened;
    }

    private static String bmKey(Booth b) {
        return "fx_bm_open:" + b.name();
    }

    // ---- stock & rates (staff) --------------------------------------------------------------

    public Map<String, Long> stock(Booth booth) {
        try {
            return store.boothStock(booth.name());
        } catch (StorageException e) {
            return Map.of();
        }
    }

    /** Sets a booth's stock of a medium (items, not money: M2 is untouched). */
    public void setStock(Booth booth, Medium medium, long qty) throws StorageException {
        long have = store.boothStock(booth.name()).getOrDefault(medium.id(), 0L);
        store.adjustStock(booth.name(), medium.id(), Math.max(0, qty) - have, Long.MAX_VALUE);
        alerted.remove(booth.name() + "|stock:" + medium.id());
        log.info("[Exchange] STOCK " + booth.name() + " " + medium.id() + " " + have + " -> " + Math.max(0, qty));
    }

    public void setRate(String town, Medium medium, long mid, double spread, String reason, String by) throws StorageException {
        long now = clock.now();
        store.setRateOverride(new ExchangeStore.RateOverride(town, medium.id(), mid, spread, now, by, reason));
        store.addRateChange(new ExchangeStore.RateChange(now, town, medium.id(), mid, spread, reason, by));
        log.info("[Exchange] RATE " + town + "/" + medium.id() + " mid " + Money.plain(mid) + " spread " + spread
                + " by " + by + " (" + reason + ")");
    }

    public boolean resetRate(String town, Medium medium, String by) throws StorageException {
        boolean had = store.removeRateOverride(town, medium.id());
        if (had) {
            ExchangeSettings.Rate base = settings.get().rate(town, medium.id());
            store.addRateChange(new ExchangeStore.RateChange(clock.now(), town, medium.id(), base == null ? 0 : base.mid(),
                    base == null ? 0 : base.spread(), "reset to config", by));
            log.info("[Exchange] RATE " + town + "/" + medium.id() + " reset to config by " + by);
        }
        return had;
    }

    /** Every town x medium with a rate, for /pintecon exchange rates, the API and the dashboard. */
    public List<RateView> allRates() {
        List<RateView> out = new ArrayList<>();
        Set<String> towns = new java.util.LinkedHashSet<>(settings.get().rates().keySet());
        treasury.towns().forEach(t -> towns.add(t.id()));
        for (String town : towns) {
            for (Medium m : settings.get().media().values()) {
                RateView r = rate(town, m);
                if (r != null) {
                    out.add(r);
                }
            }
        }
        return out;
    }

    /**
     * Hourly: if an effective rate moved under fx: modifiers since the last history row, record it,
     * so the history shows story-driven shocks as well as staff changes.
     */
    public int recordEffectiveRates() {
        int n = 0;
        try {
            for (RateView r : allRates()) {
                List<ExchangeStore.RateChange> h = store.rateHistory(r.town(), r.medium().id(), 0);
                long last = h.isEmpty() ? -1 : h.get(h.size() - 1).mid();
                if (last != r.mid()) {
                    store.addRateChange(new ExchangeStore.RateChange(clock.now(), r.town(), r.medium().id(), r.mid(),
                            r.spread(), h.isEmpty() ? "baseline" : "effective (modifiers)", "exchange"));
                    n++;
                }
            }
        } catch (StorageException e) {
            log.warning("[Exchange] Could not record rate history: " + e.getMessage());
        }
        return n;
    }

    /** Duckets traded per booth since ts (for status and the dashboard). */
    public Map<String, Long> volumeSince(long ts) {
        Map<String, Long> out = new LinkedHashMap<>();
        try {
            for (ExchangeStore.FxTrade t : store.fxTradesSince(ts)) {
                out.merge(t.booth(), t.total(), Long::sum);
            }
        } catch (StorageException e) {
            log.warning("[Exchange] Could not read exchange trades: " + e.getMessage());
        }
        return out;
    }

    private void alertOnce(Booth booth, String what, AlertLevel level, String message) {
        if (alerted.add(booth.name() + "|" + what)) {
            alerts.alert(level, booth.account(), message);
        }
    }

    public CalendarClock clock() {
        return clock;
    }

    public ExchangeSettings settings() {
        return settings.get();
    }
}
