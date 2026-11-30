package com.pintland.econ.sim;

import com.pintland.econ.config.TownDef;
import com.pintland.econ.exchange.Booth;
import com.pintland.econ.exchange.ExchangeService;
import com.pintland.econ.exchange.ExchangeSettings;
import com.pintland.econ.exchange.Medium;
import com.pintland.econ.health.AlertSink;
import com.pintland.econ.modifier.Categories;
import com.pintland.econ.modifier.Modifier;
import com.pintland.econ.modifier.ModifierSettings;
import com.pintland.econ.time.CalendarClock;
import com.pintland.econ.treasury.EconomyRecords;
import com.pintland.econ.pshop.PlayerShopService;
import com.pintland.econ.pshop.PlayerShopSettings;
import com.pintland.econ.pshop.PlayerShopStore;
import com.pintland.econ.tax.TaxPolicy;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.OptionalLong;
import java.util.Set;
import java.util.ArrayList;
import java.util.Random;
import com.pintland.econ.guard.GuardedEconomy;
import com.pintland.econ.guard.PaymentContext;
import com.pintland.econ.guard.SupplyService;
import com.pintland.econ.money.Money;
import com.pintland.econ.roster.RosterItem;
import com.pintland.econ.roster.RosterShop;
import com.pintland.econ.roster.RosterShop.TillSpec;
import com.pintland.econ.tax.TaxEngine;
import com.pintland.econ.till.ShopTradeCoordinator;
import com.pintland.econ.till.TillService;
import com.pintland.econ.treasury.LedgerEntry;
import com.pintland.econ.treasury.SqliteTreasuryStore;
import com.pintland.econ.treasury.TreasuryService;
import com.pintland.econ.treasury.TreasuryStore;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.OfflinePlayer;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Pintland with a FIXED money supply: the real SupplyService, TreasuryService, Vault guard,
 * TillService and ShopTradeCoordinator, wired to a fake Vault provider (the "Essentials"
 * the guard wraps) and a fake EconomyShopGUI that - like the real one - moves money only by
 * calling the Vault provider it was given, which is the guard.
 *
 * The invariant is strict: sum(players) + sum(accounts) == M2, always. No allowance for
 * money minted or burned by shops; with the guard there is none.
 */
final class ClosedWorld implements AutoCloseable {

    enum Esgui { NORMAL, IGNORES_SET_PRICE, ABORTS_WITHOUT_POST }

    final Map<String, TownDef> towns = new LinkedHashMap<>();
    final SqliteTreasuryStore store;
    final SupplyService supply;
    final TreasuryService treasury;
    final PaymentContext context;
    final GuardedEconomy guard;
    final TillService tills;
    final ShopTradeCoordinator trades;
    final Map<UUID, Long> wallet = new HashMap<>();   // the wrapped provider's balances (cents)
    final Map<UUID, Map<String, Integer>> inventory = new HashMap<>();
    final Map<String, Long> stats = new LinkedHashMap<>();
    long tick = 1;
    long now = 1_000_000;
    boolean providerRefusesDeposits;
    String caller = "Dice";

    ClosedWorld(Path dir, TaxEngine.TaxFunction taxFn, long reserveSeed, long townStart, Map<UUID, Long> players)
            throws Exception {
        for (String t : List.of("aleforge", "providence", "shanty_town", "roto_kaiishi")) {
            towns.put(t, new TownDef(t, t, townStart));
        }
        players.forEach((id, cents) -> {
            wallet.put(id, cents);
            inventory.put(id, new HashMap<>());
        });
        store = new SqliteTreasuryStore(dir.resolve("closed.db"));
        store.open();
        supply = new SupplyService(store, store, this::playersTotal, SimWorld.QUIET);
        Economy provider = fakeProvider();
        treasury = new TreasuryService(store, provider, SimWorld.QUIET, () -> towns, supply::initialized);
        supply.genesis(reserveSeed);
        treasury.syncTowns();
        context = new PaymentContext(() -> tick);
        guard = new GuardedEconomy(provider, store, context, () -> true, n -> null, () -> caller, SimWorld.QUIET);
        TaxEngine tax = new TaxEngine(t -> t.equals("roto_kaiishi") ? 0 : 0.05, taxFn);
        trades = new ShopTradeCoordinator(treasury, tax, context, store, () -> true, () -> true, () -> now, SimWorld.QUIET);
        tills = new TillService(treasury, store, store, () -> new TillSpec(500_00, 500_00, 2_000_00), SimWorld.QUIET);
    }

    void openShops(Collection<RosterShop> shops) throws TreasuryStore.StorageException {
        tills.ensure(shops);
    }

    long playersTotal() {
        return wallet.values().stream().mapToLong(Long::longValue).sum();
    }

    // ---- the wrapped Vault provider ("Essentials") ---------------------------------------

    private Economy fakeProvider() {
        return (Economy) Proxy.newProxyInstance(Economy.class.getClassLoader(), new Class<?>[]{Economy.class},
                (proxy, m, args) -> switch (m.getName()) {
                    case "getName" -> "FakeEssentials";
                    case "isEnabled", "hasAccount" -> true;
                    case "has" -> wallet.get(id(args[0])) >= Money.fromDouble((Double) args[args.length - 1]);
                    case "getBalance" -> args[0] instanceof OfflinePlayer
                            ? Money.toDouble(wallet.get(id(args[0]))) : 0.0;
                    case "withdrawPlayer" -> {
                        UUID p = id(args[0]);
                        long amt = Money.fromDouble((Double) args[args.length - 1]);
                        if (amt < 0 || wallet.get(p) < amt) {
                            yield new EconomyResponse(0, 0, EconomyResponse.ResponseType.FAILURE, "Insufficient funds");
                        }
                        wallet.merge(p, -amt, Long::sum);
                        yield new EconomyResponse(Money.toDouble(amt), Money.toDouble(wallet.get(p)),
                                EconomyResponse.ResponseType.SUCCESS, null);
                    }
                    case "depositPlayer" -> {
                        UUID p = id(args[0]);
                        long amt = Money.fromDouble((Double) args[args.length - 1]);
                        if (providerRefusesDeposits || amt < 0) {
                            yield new EconomyResponse(0, 0, EconomyResponse.ResponseType.FAILURE, "max money reached");
                        }
                        wallet.merge(p, amt, Long::sum);
                        yield new EconomyResponse(Money.toDouble(amt), Money.toDouble(wallet.get(p)),
                                EconomyResponse.ResponseType.SUCCESS, null);
                    }
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "FakeEssentials";
                    default -> throw new UnsupportedOperationException(m.getName());
                });
    }

    private static UUID id(Object o) {
        return ((OfflinePlayer) o).getUniqueId();
    }

    static OfflinePlayer player(UUID id) {
        return SimWorld.player(id);
    }

    // ---- a fake EconomyShopGUI trade, paying through the guard -------------------------

    record Result(boolean success, String refusal, long playerDelta) {
    }

    Result trade(UUID p, RosterShop shop, RosterItem item, int amount, boolean buy, Esgui behaviour) {
        tick++;
        now += 50;
        double unit = buy ? item.buy() : item.sell();
        if (unit < 0) {
            return new Result(false, "not for " + (buy ? "sale" : "buying"), 0);
        }
        double price = unit * amount;
        String fp = (buy ? "BUY" : "SELL") + ":[" + shop.section() + "/" + item.key() + "]";
        ShopTradeCoordinator.Trade t = new ShopTradeCoordinator.Trade(p, "p", fp, buy, price, amount, shop.section(),
                shop.town(), item.material(), shop.title(), Map.of(shop.town(), 1.0), (buy ? "buy " : "sell ") + item.material());
        long before = wallet.get(p);

        ShopTradeCoordinator.PreDecision d = trades.pre(t);
        if (d.cancelled()) {
            stats.merge("refused:" + d.cancelMessage().replaceAll("^.* can't", "can't"), 1L, Long::sum);
            return new Result(false, d.cancelMessage(), 0);
        }
        double charged = d.newPrice() != null && behaviour != Esgui.IGNORES_SET_PRICE ? d.newPrice() : price;
        caller = "EconomyShopGUI-Premium";
        boolean ok;
        if (buy) {
            ok = guard.has(player(p), charged) && guard.withdrawPlayer(player(p), charged).transactionSuccess();
            if (ok) {
                inventory.get(p).merge(item.material(), amount, Integer::sum);
            }
        } else {
            ok = inventory.get(p).getOrDefault(item.material(), 0) >= amount
                    && guard.depositPlayer(player(p), charged).transactionSuccess();
            if (ok) {
                inventory.get(p).merge(item.material(), -amount, Integer::sum);
            }
        }
        caller = "Dice";
        if (behaviour == Esgui.ABORTS_WITHOUT_POST) {
            return new Result(ok, null, wallet.get(p) - before);
        }
        trades.post(t, ok, amount, charged);
        stats.merge(ok ? "trades.ok" : "trades.failed", 1L, Long::sum);
        return new Result(ok, null, wallet.get(p) - before);
    }

    // ---- currency exchange (Tier 3b Part 4) ------------------------------------------------

    ExchangeService fx;
    ExchangeSettings fxSettings;
    final List<Booth> booths = new ArrayList<>();
    final List<Modifier> fxMods = new ArrayList<>();
    final List<String> alerts = new ArrayList<>();
    Random fxRandom = new Random(7);
    boolean handsFull;

    /** Wires the real ExchangeService to this world (rates use the same tax stand-in as the shops). */
    void enableExchange(ExchangeSettings settings, TaxEngine.TaxFunction taxFn, List<Booth> withBooths)
            throws TreasuryStore.StorageException {
        fxSettings = settings;
        booths.addAll(withBooths);
        AlertSink sink = new AlertSink() {
            @Override
            public void alert(EconomyRecords.AlertLevel level, String account, String message) {
                alerts.add(level + " " + message);
            }

            @Override
            public void townBankrupt(String town, String reason) {
            }

            @Override
            public void shopBankrupt(String section, String town, boolean revertedFromPlayer) {
            }
        };
        CalendarClock clock = new CalendarClock.RealTimeClock(ZoneOffset.UTC, () -> now);
        fx = new ExchangeService(treasury, store, store, store, () -> fxSettings, () -> booths,
                (town, medium) -> ExchangeService.fxFactor(town, medium, fxMods, new Categories(Map.of()),
                        ModifierSettings.DEFAULTS, now),
                t -> t.equals("roto_kaiishi") ? 0 : 0.05, taxFn, clock, sink, new Random(0) {
                    @Override
                    public double nextDouble() {
                        return fxRandom.nextDouble();
                    }
                }, SimWorld.QUIET);
        fx.ensure();
    }

    /** A player's inventory as the exchange sees it: media are counted under "fx:<id>". */
    ExchangeService.Hands hands(UUID p) {
        Map<String, Integer> inv = inventory.get(p);
        return new ExchangeService.Hands() {
            @Override
            public int count(Medium m) {
                return inv.getOrDefault("fx:" + m.id(), 0);
            }

            @Override
            public boolean canFit(Medium m, int qty) {
                return !handsFull;
            }

            @Override
            public boolean take(Medium m, int qty) {
                if (count(m) < qty) {
                    return false;
                }
                inv.merge("fx:" + m.id(), -qty, Integer::sum);
                return true;
            }

            @Override
            public void give(Medium m, int qty) {
                inv.merge("fx:" + m.id(), qty, Integer::sum);
            }
        };
    }

    ExchangeService.Outcome fxTrade(UUID p, Booth booth, String medium, int qty, boolean buy) {
        tick++;
        now += 50;
        return buy ? fx.buy(player(p), hands(p), booth, medium, qty) : fx.sell(player(p), hands(p), booth, medium, qty);
    }

    /** Units of a medium in players' hands plus every booth's stock. */
    long mediumInWorld(String medium) throws TreasuryStore.StorageException {
        long n = 0;
        for (Map<String, Integer> inv : inventory.values()) {
            n += inv.getOrDefault("fx:" + medium, 0);
        }
        for (Booth b : booths) {
            n += store.boothStock(b.name()).getOrDefault(medium, 0L);
        }
        return n;
    }

    // ---- player shops (Tier 3b Part 5) -----------------------------------------------------

    PlayerShopService shops;
    PlayerShopSettings shopSettings;
    TaxPolicy shopTax;
    final ShopWorldFake shopWorld = new ShopWorldFake();
    final Map<String, Long> ambient = new HashMap<>();

    /** The game world for player shops: chests per shop, who's online, region members, messages. */
    final class ShopWorldFake implements PlayerShopService.World {
        final Map<String, Map<String, Integer>> chests = new HashMap<>();
        final Set<UUID> online = new HashSet<>();
        final Map<UUID, Long> seen = new HashMap<>();
        final Map<String, Set<UUID>> members = new HashMap<>();
        final List<String> events = new ArrayList<>();
        boolean stockVanishes;

        @Override
        public void grantLot(PlayerShopStore.Lot lot, UUID owner) {
            members.computeIfAbsent(lot.id(), k -> new HashSet<>()).add(owner);
        }

        @Override
        public void revokeLot(PlayerShopStore.Lot lot, UUID owner) {
            members.getOrDefault(lot.id(), new HashSet<>()).remove(owner);
        }

        @Override
        public List<PlayerShopService.Escrowed> emptyContainers(PlayerShopStore.Shop shop) {
            List<PlayerShopService.Escrowed> out = new ArrayList<>();
            Map<String, Integer> c = chests.remove(shop.id());
            if (c != null) {
                c.forEach((mat, n) -> {
                    if (n > 0) {
                        out.add(new PlayerShopService.Escrowed(mat.getBytes(java.nio.charset.StandardCharsets.UTF_8), n));
                    }
                });
            }
            return out;
        }

        @Override
        public void dismissClerk(int npcId) {
            events.add("dismiss " + npcId);
        }

        @Override
        public void reassignClerk(int npcId, UUID newOwner, String newOwnerName) {
            events.add("reassign " + npcId + " " + newOwner);
        }

        @Override
        public boolean online(UUID player) {
            return online.contains(player);
        }

        @Override
        public long lastSeen(UUID player) {
            return online.contains(player) ? now : seen.getOrDefault(player, now);
        }

        @Override
        public void tell(UUID player, String message) {
            events.add("tell " + message);
        }

        PlayerShopService.Stock stock(String shopId) {
            Map<String, Integer> c = chests.computeIfAbsent(shopId, k -> new HashMap<>());
            return new PlayerShopService.Stock() {
                @Override
                public int count(PlayerShopStore.Listing l) {
                    return c.getOrDefault(l.material(), 0);
                }

                @Override
                public boolean take(PlayerShopStore.Listing l, int n) {
                    if (stockVanishes || count(l) < n) {
                        return false;
                    }
                    c.merge(l.material(), -n, Integer::sum);
                    return true;
                }

                @Override
                public void putBack(PlayerShopStore.Listing l, int n) {
                    c.merge(l.material(), n, Integer::sum);
                }
            };
        }
    }

    void enablePlayerShops(PlayerShopSettings s, TaxPolicy tax, TaxEngine.TaxFunction taxFn) {
        shopSettings = s;
        shopTax = tax;
        AlertSink sink = new AlertSink() {
            @Override
            public void alert(EconomyRecords.AlertLevel level, String account, String message) {
                alerts.add(level + " " + message);
            }

            @Override
            public void townBankrupt(String town, String reason) {
            }

            @Override
            public void shopBankrupt(String section, String town, boolean revertedFromPlayer) {
                alerts.add("SHOP-BANKRUPT " + section + " reverted=" + revertedFromPlayer);
            }
        };
        CalendarClock clock = new CalendarClock.RealTimeClock(ZoneOffset.UTC, () -> now);
        shops = new PlayerShopService(treasury, store, store, store, () -> shopSettings, () -> shopTax, taxFn,
                (town, mat) -> ambient.containsKey(town + "|" + mat) ? OptionalLong.of(ambient.get(town + "|" + mat))
                        : OptionalLong.empty(), SimWorld::player, clock, sink, shopWorld, SimWorld.QUIET);
    }

    /** The customer's inventory for player shops: plain materials. */
    PlayerShopService.Hands shopHands(UUID p) {
        Map<String, Integer> inv = inventory.get(p);
        return new PlayerShopService.Hands() {
            @Override
            public boolean canFit(PlayerShopStore.Listing l, int n) {
                return !handsFull;
            }

            @Override
            public void give(PlayerShopStore.Listing l, int n) {
                inv.merge(l.material(), n, Integer::sum);
            }
        };
    }

    PlayerShopService.Sale shopBuy(UUID customer, String shopId, long listing, int units) {
        tick++;
        now += 50;
        return shops.purchase(player(customer), "p-" + customer.toString().substring(0, 4), shopId, listing, units,
                shopWorld.stock(shopId), shopHands(customer));
    }

    // ---- invariants ----------------------------------------------------------------------

    long accountsTotal() throws TreasuryStore.StorageException {
        return store.balances().values().stream().mapToLong(Long::longValue).sum();
    }

    /** null = the money supply is exactly fixed and every ledger reconciles. */
    String violation(boolean ledgers) throws TreasuryStore.StorageException {
        long total = playersTotal() + accountsTotal();
        if (total != supply.m2()) {
            return "SUPPLY CHANGED: M2 " + Money.plain(supply.m2()) + " but players+accounts = " + Money.plain(total)
                    + " (" + Money.plain(total - supply.m2()) + ")";
        }
        for (var e : store.balances().entrySet()) {
            if (e.getValue() < 0) {
                return "NEGATIVE " + e.getKey();
            }
            if (ledgers) {
                long sum = store.recent(e.getKey(), Integer.MAX_VALUE).stream().mapToLong(LedgerEntry::delta).sum();
                if (sum != e.getValue()) {
                    return "LEDGER MISMATCH " + e.getKey();
                }
            }
        }
        for (var e : wallet.entrySet()) {
            if (e.getValue() < 0) {
                return "NEGATIVE PLAYER";
            }
        }
        return null;
    }

    @Override
    public void close() {
        store.close();
    }
}
