package com.pintland.econ.sim;

import com.pintland.econ.config.TownDef;
import com.pintland.econ.money.Money;
import com.pintland.econ.roster.RosterItem;
import com.pintland.econ.roster.RosterShop;
import com.pintland.econ.tax.TaxEngine;
import com.pintland.econ.toll.TollCooldowns;
import com.pintland.econ.toll.TollZone;
import com.pintland.econ.treasury.LedgerEntry;
import com.pintland.econ.treasury.LedgerType;
import com.pintland.econ.treasury.SqliteTreasuryStore;
import com.pintland.econ.treasury.TreasuryService;
import com.pintland.econ.treasury.TreasuryStore;
import com.pintland.econ.treasury.TxResult;
import com.pintland.econ.wage.WageEntry;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.OfflinePlayer;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * A miniature Pintland: the REAL treasury (SQLite store + TreasuryService), tax engine,
 * toll cooldowns and wage rules, wired to a fake Vault economy and a fake EconomyShopGUI.
 *
 * The fake ESGUI behaves like the real one where money is concerned: a buy WITHDRAWS
 * the price from the player (money leaves the economy: "burned"), a sell DEPOSITS it
 * (money enters: "minted"). Those are the only places money may appear or vanish, plus
 * admin treasury commands. PintEcon's only addition is the tax it deposits, which must
 * be money the player really paid on top (buy) or really didn't receive (sell). So:
 *
 *   sum(players) + sum(treasuries) == start + minted - burned + taxDeposited + adminIn - adminOut
 *   and, on EVERY trade, taxDeposited <= what the player actually overpaid / was withheld.
 *
 * If PintEcon ever creates or destroys a single cent, one of these breaks.
 */
final class SimWorld implements AutoCloseable {

    static final Logger QUIET = Logger.getAnonymousLogger();

    static {
        QUIET.setLevel(Level.OFF);
    }

    /** How the fake ESGUI misbehaves on a trade, to probe PintEcon's defences. */
    enum Esgui { NORMAL, IGNORES_SET_PRICE, ABORTS_WITHOUT_POST, POST_IS_LATE }

    final Map<String, TownDef> towns = new LinkedHashMap<>();
    final TreasuryStore store;
    final TreasuryService treasury;
    final TaxEngine tax;
    final TollCooldowns tollCooldowns = new TollCooldowns();
    final Map<String, Double> rates = new HashMap<>();

    final Map<UUID, Long> wallet = new HashMap<>();             // fake Vault balances (cents)
    final Map<UUID, Map<String, Integer>> inventory = new HashMap<>();
    final Map<String, Integer> stockLeft = new HashMap<>();      // section/key -> stock (Premium)
    final Map<String, Integer> sellRoom = new HashMap<>();       // section/key -> sell-limit room

    long start;
    long minted;
    long burned;
    long adminNet;
    long taxDeposited;
    /** Trades where PintEcon deposited more tax than the player actually paid (must stay 0). */
    long taxMintViolations;
    long now = 1_000_000;

    final Map<String, Long> stats = new LinkedHashMap<>();

    SimWorld(Path dir, TaxEngine.TaxFunction taxFunction) throws Exception {
        for (String t : List.of("aleforge", "providence", "shanty_town", "roto_kaiishi")) {
            towns.put(t, new TownDef(t, t, 1_000_00));
        }
        rates.put("roto_kaiishi", 0.0);
        store = new SqliteTreasuryStore(dir.resolve("sim.db"));
        store.open();
        treasury = new TreasuryService(store, fakeVault(), QUIET, () -> towns);
        treasury.syncTowns();
        tax = new TaxEngine(t -> rates.getOrDefault(t, 0.05), taxFunction);
        start = 4 * 1_000_00;
    }

    UUID addPlayer(long cents) {
        UUID id = UUID.randomUUID();
        wallet.put(id, cents);
        inventory.put(id, new HashMap<>());
        start += cents;
        return id;
    }

    // ---- fake Vault ---------------------------------------------------------------

    private Economy fakeVault() {
        return (Economy) Proxy.newProxyInstance(Economy.class.getClassLoader(), new Class<?>[]{Economy.class},
                (proxy, m, args) -> switch (m.getName()) {
                    case "getName" -> "FakeVault";
                    case "isEnabled" -> true;
                    case "has" -> wallet.get(id(args[0])) >= Money.fromDouble((Double) args[1]);
                    case "getBalance" -> Money.toDouble(wallet.get(id(args[0])));
                    case "withdrawPlayer" -> {
                        long amt = Money.fromDouble((Double) args[1]);
                        UUID p = id(args[0]);
                        if (amt < 0 || wallet.get(p) < amt) {
                            yield new EconomyResponse(0, Money.toDouble(wallet.get(p)), EconomyResponse.ResponseType.FAILURE, "funds");
                        }
                        wallet.merge(p, -amt, Long::sum);
                        yield new EconomyResponse((Double) args[1], Money.toDouble(wallet.get(p)), EconomyResponse.ResponseType.SUCCESS, null);
                    }
                    case "depositPlayer" -> {
                        long amt = Money.fromDouble((Double) args[1]);
                        UUID p = id(args[0]);
                        wallet.merge(p, amt, Long::sum);
                        yield new EconomyResponse((Double) args[1], Money.toDouble(wallet.get(p)), EconomyResponse.ResponseType.SUCCESS, null);
                    }
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "FakeVault";
                    default -> throw new UnsupportedOperationException("FakeVault." + m.getName());
                });
    }

    private static UUID id(Object offlinePlayer) {
        return ((OfflinePlayer) offlinePlayer).getUniqueId();
    }

    static OfflinePlayer player(UUID id) {
        return (OfflinePlayer) Proxy.newProxyInstance(OfflinePlayer.class.getClassLoader(), new Class<?>[]{OfflinePlayer.class},
                (proxy, m, args) -> switch (m.getName()) {
                    case "getUniqueId" -> id;
                    case "getName" -> "p-" + id.toString().substring(0, 4);
                    case "hashCode" -> id.hashCode();
                    case "equals" -> args[0] instanceof OfflinePlayer o && o.getUniqueId().equals(id);
                    case "toString" -> "Player(" + id + ")";
                    default -> throw new UnsupportedOperationException("OfflinePlayer." + m.getName());
                });
    }

    // ---- fake EconomyShopGUI trade -------------------------------------------------

    record Trade(boolean success, long playerDelta, long taxDeposited, TaxEngine.Outcome outcome) {
    }

    /** One ESGUI trade, run through PintEcon's real TaxEngine exactly like EsguiTaxListener does. */
    Trade trade(UUID p, RosterShop shop, RosterItem item, int amount, boolean buy, Esgui behaviour) {
        double unit = buy ? item.buy() : item.sell();
        if (unit < 0 || amount <= 0) {
            return new Trade(false, 0, 0, TaxEngine.Outcome.NO_QUOTE);
        }
        String fp = (buy ? "BUY_SCREEN" : "SELL_SCREEN") + ":[" + shop.section() + "/" + item.key() + "]";
        double price = unit * amount;
        now += 50;

        // PreTransactionEvent
        TaxEngine.Quote q = tax.quote(p, fp, price, buy, amount, Map.of(shop.town(), 1.0), "sim", now);
        double charged = q == null ? price : Money.toDouble(q.adjustedCents());
        if (behaviour == Esgui.IGNORES_SET_PRICE) {
            charged = price;
        }
        if (behaviour == Esgui.ABORTS_WITHOUT_POST) {
            return new Trade(false, 0, 0, TaxEngine.Outcome.NO_QUOTE);
        }

        // ESGUI executes the trade
        long before = wallet.get(p);
        long taxActuallyPaid = 0;
        String stockKey = shop.section() + "/" + item.key();
        boolean ok;
        if (buy) {
            int stock = item.stock() == null ? Integer.MAX_VALUE : stockLeft.getOrDefault(stockKey, item.stock());
            long cost = Money.fromDouble(charged);
            ok = stock >= amount && wallet.get(p) >= cost;
            if (ok) {
                taxActuallyPaid = cost - Money.fromDouble(price, java.math.RoundingMode.CEILING);
                wallet.merge(p, -cost, Long::sum);
                burned += cost;
                inventory.get(p).merge(item.material(), amount, Integer::sum);
                if (item.stock() != null) {
                    stockLeft.put(stockKey, stock - amount);
                }
            }
        } else {
            int have = inventory.get(p).getOrDefault(item.material(), 0);
            int room = item.sellLimit() == null ? Integer.MAX_VALUE : sellRoom.getOrDefault(stockKey, item.sellLimit());
            ok = have >= amount && room >= amount;
            if (ok) {
                long pay = Money.fromDouble(charged);
                taxActuallyPaid = Money.fromDouble(price, java.math.RoundingMode.FLOOR) - pay;
                wallet.merge(p, pay, Long::sum);
                minted += pay;
                inventory.get(p).merge(item.material(), -amount, Integer::sum);
                if (item.sellLimit() != null) {
                    sellRoom.put(stockKey, room - amount);
                }
                if (Boolean.TRUE.equals(item.refillOnSell()) && item.stock() != null) {
                    stockLeft.merge(stockKey, amount, Integer::sum);
                }
            }
        }

        // PostTransactionEvent
        long postAt = behaviour == Esgui.POST_IS_LATE ? now + TaxEngine.STALE_MS + 1 : now;
        TaxEngine.Settlement s = tax.settle(p, fp, ok, amount, charged, postAt);
        long deposited = 0;
        if (s.outcome() == TaxEngine.Outcome.DEPOSIT) {
            for (var e : s.taxByTown().entrySet()) {
                if (treasury.deposit(e.getKey(), e.getValue(), LedgerType.TAX, "sim", "sim").success()) {
                    deposited += e.getValue();
                }
            }
        }
        taxDeposited += deposited;
        if (deposited > Math.max(0, taxActuallyPaid)) {
            taxMintViolations++;
        }
        stats.merge("trade." + s.outcome(), 1L, Long::sum);
        return new Trade(ok, wallet.get(p) - before, deposited, s.outcome());
    }

    // ---- tolls & wages (same calls TollListener / WageScheduler make) --------------

    TxResult enterToll(UUID p, TollZone zone) {
        if (!tollCooldowns.shouldCharge(p, zone.name(), now, zone.cooldownMillis())) {
            stats.merge("toll.free(cooldown)", 1L, Long::sum);
            return null;
        }
        TxResult r = treasury.collectFromPlayer(player(p), zone.town(), zone.fee(), LedgerType.TOLL, "toll", "sim");
        stats.merge("toll." + r.status(), 1L, Long::sum);
        return r;
    }

    /** Mirrors WageScheduler.tick: mark settled first, pay, restore the clock only on storage errors. */
    TxResult wageTick(WageEntry w) throws TreasuryStore.StorageException {
        OptionalLong last = store.wageLastSettled(w.npcId());
        if (last.isEmpty()) {
            store.setWageLastSettled(w.npcId(), now);
            return null;
        }
        if (!w.isDue(last.getAsLong(), now)) {
            return null;
        }
        store.setWageLastSettled(w.npcId(), now);
        TxResult r = w.payer().isTown()
                ? treasury.transfer(w.payer().townId(), w.town(), w.amount(), LedgerType.WAGE, "wage", "sim")
                : treasury.collectFromPlayer(player(w.payer().playerId()), w.town(), w.amount(), LedgerType.WAGE, "wage", "sim");
        if (r.status() == TxResult.Status.STORAGE_ERROR) {
            store.setWageLastSettled(w.npcId(), last.getAsLong());
        }
        stats.merge("wage." + r.status(), 1L, Long::sum);
        return r;
    }

    void admin(String town, long cents, boolean deposit) {
        TxResult r = deposit ? treasury.deposit(town, cents, LedgerType.ADMIN, "sim", "admin")
                : treasury.withdraw(town, cents, LedgerType.ADMIN, "sim", "admin");
        if (r.success()) {
            adminNet += deposit ? cents : -cents;
        }
        stats.merge("admin." + r.status(), 1L, Long::sum);
    }

    // ---- invariants ---------------------------------------------------------------

    long playersTotal() {
        return wallet.values().stream().mapToLong(Long::longValue).sum();
    }

    long treasuriesTotal() throws TreasuryStore.StorageException {
        return store.balances().values().stream().mapToLong(Long::longValue).sum();
    }

    /** Returns null when every invariant holds, else a description of the first violation. */
    String violation() throws TreasuryStore.StorageException {
        if (taxMintViolations > 0) {
            return "TAX MINTED: " + taxMintViolations + " trade(s) deposited more tax than the player paid";
        }
        long expected = start + minted - burned + taxDeposited + adminNet;
        long actual = playersTotal() + treasuriesTotal();
        if (actual != expected) {
            return "MONEY CREATED/DESTROYED: expected total " + Money.plain(expected) + ", found " + Money.plain(actual)
                    + " (diff " + Money.plain(actual - expected) + ")";
        }
        for (var e : store.balances().entrySet()) {
            if (e.getValue() < 0) {
                return "NEGATIVE TREASURY " + e.getKey();
            }
            long ledger = store.recent(e.getKey(), Integer.MAX_VALUE).stream().mapToLong(LedgerEntry::delta).sum();
            if (ledger != e.getValue()) {
                return "LEDGER MISMATCH " + e.getKey() + ": ledger " + ledger + " vs balance " + e.getValue();
            }
        }
        for (var e : wallet.entrySet()) {
            if (e.getValue() < 0) {
                return "NEGATIVE PLAYER " + e.getKey();
            }
        }
        return null;
    }

    @Override
    public void close() {
        store.close();
    }
}
