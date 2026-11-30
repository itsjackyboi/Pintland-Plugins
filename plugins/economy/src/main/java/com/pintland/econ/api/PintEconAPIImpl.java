package com.pintland.econ.api;

import com.pintland.econ.PintEconPlugin;
import com.pintland.econ.config.TownDef;
import com.pintland.econ.guard.SupplyService;
import com.pintland.econ.health.HealthLevel;
import com.pintland.econ.money.Money;
import com.pintland.econ.roster.RosterItem;
import com.pintland.econ.roster.RosterShop;
import com.pintland.econ.roster.RosterShop.TillSpec;
import com.pintland.econ.treasury.EconomyRecords.AccountMeta;
import com.pintland.econ.treasury.EconomyRecords.Alert;
import com.pintland.econ.treasury.EconomyRecords.Flow;
import com.pintland.econ.treasury.LedgerEntry;
import com.pintland.econ.treasury.TreasuryService;
import com.pintland.econ.treasury.TreasuryStore.StorageException;
import org.bukkit.OfflinePlayer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The server's implementation; registered in Bukkit's ServicesManager by PintEcon. */
public final class PintEconAPIImpl implements PintEconAPI {

    private final PintEconPlugin plugin;

    public PintEconAPIImpl(PintEconPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public Supply supply() {
        String guard = plugin.guardStatus();
        if (!plugin.fixedSupply()) {
            return new Supply(false, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, guard);
        }
        try {
            SupplyService.Audit a = plugin.supply().audit();
            double velocity = plugin.supply().metrics(a).getOrDefault("velocity", 0.0);
            return new Supply(true, a.m2(), a.players(), a.towns(), a.tills(), a.playerTills(), a.fx(), a.other(),
                    a.reserve(), a.drift(), velocity, guard);
        } catch (StorageException e) {
            return new Supply(true, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, "database error");
        }
    }

    @Override
    public List<Player> players() {
        List<Player> out = new ArrayList<>();
        for (OfflinePlayer p : plugin.getServer().getOfflinePlayers()) {
            try {
                var eco = plugin.treasury().economy();
                if (eco.hasAccount(p)) {
                    out.add(new Player(p.getName() == null ? "?" : p.getName(), p.getUniqueId().toString(),
                            Money.fromDouble(eco.getBalance(p))));
                }
            } catch (RuntimeException ignored) {
                // skip unreadable accounts
            }
        }
        out.sort(Comparator.comparingLong(Player::balance).reversed());
        return out;
    }

    @Override
    public List<Town> towns() {
        List<Town> out = new ArrayList<>();
        long since = System.currentTimeMillis() - 86_400_000L;
        var prosper = plugin.prosperity().current();
        for (TownDef t : plugin.treasury().towns()) {
            AccountMeta meta = meta(t.id());
            Map<String, Long> income = new LinkedHashMap<>();
            for (LedgerEntry e : ledger(t.id(), null, null, since, 5_000, 0)) {
                if (e.delta() > 0) {
                    income.merge(e.type().name(), e.delta(), Long::sum);
                }
            }
            List<Till> tills = new ArrayList<>();
            for (RosterShop s : plugin.rosters().shopsOf(t.id())) {
                String id = TreasuryService.tillId(s.section());
                long bal = plugin.treasury().accountBalance(id).orElse(-1);
                if (bal < 0) {
                    continue;
                }
                AccountMeta tm = meta(id);
                TillSpec spec = plugin.tills().specFor(s);
                tills.add(new Till(s.section(), s.title().replaceAll("&[0-9a-fk-or]", ""), t.id(), bal, spec.target(),
                        spec.max(), level(id), tm == null ? "OK" : tm.status().name(),
                        tm == null ? "TOWN" : tm.ownerType().name(), tm == null ? t.id() : tm.ownerId()));
            }
            var p = prosper.get(t.id());
            out.add(new Town(t.id(), t.displayName(), plugin.treasury().getBalance(t.id()).orElse(0), t.healthyBalance(),
                    level(t.id()), meta == null ? "OK" : meta.status().name(), meta == null ? 0 : meta.statusSince(),
                    meta == null ? null : meta.note(), income, tills, p == null ? -1 : p.index(),
                    p == null ? "unknown" : p.band().name(), p == null ? 1.0 : p.band().restock()));
        }
        return out;
    }

    @Override
    public List<Price> prices() {
        Map<String, Map<String, Double>> factors = Map.of();
        try {
            factors = plugin.store().priceFactors();
        } catch (StorageException ignored) {
            // base prices only
        }
        List<Price> out = new ArrayList<>();
        for (RosterShop s : plugin.rosters().shops()) {
            for (RosterItem i : s.items()) {
                double d = factors.getOrDefault(s.town(), Map.of()).getOrDefault(i.material(), 1.0);
                double f = plugin.modifiers().effective(s.town(), i.material(), d);
                out.add(new Price(s.town(), s.section(), i.material(), i.buy() < 0 ? -1 : i.buy() * f,
                        i.sell() < 0 ? -1 : i.sell() * f, f, s.volatility().name(), d, d == 0 ? 1 : f / d));
            }
        }
        return out;
    }

    @Override
    public List<Alert> alerts(int limit) {
        try {
            return plugin.store().recentAlerts(limit);
        } catch (StorageException e) {
            return List.of();
        }
    }

    @Override
    public List<LedgerEntry> ledger(String account, String type, String text, long sinceMillis, int limit, int offset) {
        try {
            return plugin.store().queryLedger(account, type, text, sinceMillis, Math.min(limit, 5_000), offset);
        } catch (StorageException e) {
            return List.of();
        }
    }

    @Override
    public List<double[]> metric(String key, long sinceMillis) {
        try {
            return plugin.store().metricSeries(key, sinceMillis);
        } catch (StorageException e) {
            return List.of();
        }
    }

    @Override
    public List<Flow> flows(long sinceMillis) {
        try {
            return plugin.store().flowsSince(sinceMillis);
        } catch (StorageException e) {
            return List.of();
        }
    }

    @Override
    public String currencyPlural() {
        return plugin.config().currencyPlural();
    }

    @Override
    public List<ModifierView> modifiers() {
        long now = plugin.clock().now();
        List<ModifierView> out = new ArrayList<>();
        for (var m : plugin.modifiers().all()) {
            out.add(new ModifierView(m.id(), m.label(), m.reason(), m.source(), m.startsAt(), m.expiresAt(), m.activeAt(now)));
        }
        return out;
    }

    @Override
    public List<double[]> priceHistory(String town, String material, long sinceMillis) {
        try {
            return plugin.store().priceHistory(town, material, sinceMillis);
        } catch (StorageException e) {
            return List.of();
        }
    }

    @Override
    public String formatTime(long ts) {
        return plugin.clock().format(ts);
    }

    @Override
    public List<Booth> exchangeBooths() {
        var fx = plugin.exchange();
        var volume = fx.volumeSince(plugin.clock().now() - 86_400_000L);
        List<Booth> out = new ArrayList<>();
        for (var b : plugin.booths().all()) {
            String trigger = (b.region() != null ? "region " + b.region() : "") + (b.region() != null && b.npcId() >= 0 ? ", " : "")
                    + (b.npcId() >= 0 ? "NPC " + b.npcId() : "");
            out.add(new Booth(b.name(), b.town(), b.blackMarket(), fx.isOpen(b), b.blackMarket() ? fx.openUntil(b) : 0,
                    plugin.treasury().accountBalance(b.account()).orElse(0), fx.stock(b), b.media(),
                    volume.getOrDefault(b.name(), 0L), trigger.isEmpty() ? "none" : trigger));
        }
        return out;
    }

    @Override
    public List<FxRate> exchangeRates() {
        List<FxRate> out = new ArrayList<>();
        for (var r : plugin.exchange().allRates()) {
            out.add(new FxRate(r.town(), r.medium().id(), r.medium().plainName(), r.baseMid(), r.mid(), r.buyUnit(),
                    r.sellUnit(), r.spread(), r.modifier(), r.overridden()));
        }
        return out;
    }

    @Override
    public List<double[]> exchangeRateHistory(String town, String medium, long sinceMillis) {
        try {
            List<double[]> out = new ArrayList<>();
            for (var c : plugin.store().rateHistory(town, medium, sinceMillis)) {
                out.add(new double[]{c.ts(), c.mid()});
            }
            return out;
        } catch (StorageException e) {
            return List.of();
        }
    }

    @Override
    public List<Lot> lots() {
        List<Lot> out = new ArrayList<>();
        try {
            Map<String, String> owners = new LinkedHashMap<>();
            for (var s : plugin.playerShops().store().shops(false)) {
                owners.put(s.id(), s.ownerName());
            }
            for (var l : plugin.playerShops().store().lots()) {
                out.add(new Lot(l.id(), l.town(), l.price(), l.rent(), l.status().name(),
                        l.shop() == null ? null : owners.get(l.shop()), l.shop(), l.rentPaidUntil(), l.lien()));
            }
        } catch (StorageException e) {
            return List.of();
        }
        return out;
    }

    @Override
    public List<PlayerShop> playerShops() {
        List<PlayerShop> out = new ArrayList<>();
        var service = plugin.playerShops();
        try {
            for (var s : service.store().shops(false)) {
                var t = service.totals(s, 7);
                out.add(new PlayerShop(s.id(), s.lot(), s.town(), s.ownerName(), s.name(), s.status().name(),
                        service.closedReason(s) == null, plugin.treasury().accountBalance(s.till()).orElse(0), s.npcId(),
                        service.clerkCurrent(s), service.store().listings(s.id()).size(), plugin.shopContainers().count(s.id()),
                        t.sales(), t.revenue(), t.revenue() - t.tax() - t.wages() - t.rent() - t.licence()));
            }
        } catch (StorageException e) {
            return List.of();
        }
        return out;
    }

    private AccountMeta meta(String id) {
        try {
            return plugin.store().meta(id);
        } catch (StorageException e) {
            return null;
        }
    }

    private String level(String account) {
        HealthLevel l = plugin.health() == null ? null : plugin.health().level(account);
        return l == null ? "UNKNOWN" : l.name();
    }
}
