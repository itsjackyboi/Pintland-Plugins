package com.pintland.dashboard;

import com.pintland.econ.api.PintEconAPI;
import com.pintland.econ.treasury.EconomyRecords.Alert;
import com.pintland.econ.treasury.EconomyRecords.Flow;
import com.pintland.econ.treasury.LedgerEntry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Turns PintEcon's read-only API into the JSON the dashboard page renders. build() reads
 * player balances, so it runs on the server thread; ledger() only reads the database and
 * runs on web threads. Amounts are sent as cents; the page formats them.
 */
final class SnapshotBuilder {

    private static final long DAY = 86_400_000L;
    private final PintEconAPI api;

    SnapshotBuilder(PintEconAPI api) {
        this.api = api;
    }

    String build() {
        long now = System.currentTimeMillis();
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("generatedAt", now);
        root.put("currency", api.currencyPlural());

        PintEconAPI.Supply s = api.supply();
        Map<String, Object> supply = new LinkedHashMap<>();
        supply.put("fixed", s.fixed());
        supply.put("m2", s.m2());
        supply.put("players", s.players());
        supply.put("towns", s.towns());
        supply.put("tills", s.tills());
        supply.put("playerTills", s.playerTills());
        supply.put("fx", s.fx());
        supply.put("other", s.other());
        supply.put("reserve", s.reserve());
        supply.put("drift", s.drift());
        supply.put("velocity", s.velocity24h());
        supply.put("guard", s.guardStatus());
        root.put("supply", supply);

        List<Object> towns = new ArrayList<>();
        for (PintEconAPI.Town t : api.towns()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", t.id());
            m.put("name", t.name());
            m.put("balance", t.balance());
            m.put("healthy", t.healthy());
            m.put("level", t.level());
            m.put("status", t.status());
            m.put("statusSince", t.statusSince());
            m.put("note", t.note());
            m.put("income24h", t.income24h());
            m.put("prosperity", t.prosperity());
            m.put("band", t.band());
            m.put("restock", t.restock());
            List<Object> tills = new ArrayList<>();
            for (PintEconAPI.Till till : t.tills()) {
                Map<String, Object> tm = new LinkedHashMap<>();
                tm.put("section", till.section());
                tm.put("title", till.title());
                tm.put("balance", till.balance());
                tm.put("target", till.target());
                tm.put("max", till.max());
                tm.put("level", till.level());
                tm.put("status", till.status());
                tm.put("owner", till.ownerType());
                tills.add(tm);
            }
            m.put("tills", tills);
            towns.add(m);
        }
        root.put("towns", towns);

        List<Object> alerts = new ArrayList<>();
        for (Alert a : api.alerts(50)) {
            alerts.add(Map.of("ts", a.ts(), "level", a.level().name(), "account", a.account() == null ? "" : a.account(),
                    "message", a.message()));
        }
        root.put("alerts", alerts);

        List<Object> players = new ArrayList<>();
        for (PintEconAPI.Player p : api.players()) {
            if (players.size() >= 100) {
                break;
            }
            players.add(Map.of("name", p.name(), "balance", p.balance()));
        }
        root.put("players", players);

        // Market: per material, every town's current price and the last 24h net flow.
        List<Flow> week = api.flows(now - 7 * DAY);
        Map<String, Integer> net24 = new HashMap<>();
        for (Flow f : week) {
            if (f.ts() >= now - DAY) {
                net24.merge(f.town() + "|" + f.material(), f.qty(), Integer::sum);
            }
        }
        Map<String, List<Object>> market = new TreeMap<>();
        for (PintEconAPI.Price p : api.prices()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("town", p.town());
            row.put("section", p.section());
            row.put("buy", p.buy());
            row.put("sell", p.sell());
            row.put("factor", p.factor());
            row.put("drift", p.drift());
            row.put("modifiers", p.modifiers());
            row.put("volatility", p.volatility());
            row.put("net24h", net24.getOrDefault(p.town() + "|" + p.material(), 0));
            market.computeIfAbsent(p.material(), k -> new ArrayList<>()).add(row);
        }
        root.put("market", market);
        List<Object> mods = new ArrayList<>();
        for (PintEconAPI.ModifierView m : api.modifiers()) {
            Map<String, Object> mm = new LinkedHashMap<>();
            mm.put("id", m.id());
            mm.put("label", m.label());
            mm.put("reason", m.reason());
            mm.put("source", m.source());
            mm.put("active", m.active());
            mm.put("when", m.id() == 0 ? "standing" : !m.active() ? "starts " + api.formatTime(m.startsAt())
                    : m.expiresAt() == 0 ? "no end" : "until " + api.formatTime(m.expiresAt()));
            mods.add(mm);
        }
        root.put("modifiers", mods);

        // Currency exchange (Tier 3b Part 4)
        List<Object> booths = new ArrayList<>();
        for (PintEconAPI.Booth b : api.exchangeBooths()) {
            Map<String, Object> bm = new LinkedHashMap<>();
            bm.put("name", b.name());
            bm.put("town", b.town());
            bm.put("blackMarket", b.blackMarket());
            bm.put("open", b.open());
            bm.put("openUntil", b.openUntil() > 0 ? api.formatTime(b.openUntil()) : "");
            bm.put("cash", b.cash());
            bm.put("stock", b.stock());
            bm.put("media", b.media());
            bm.put("volume24h", b.volume24h());
            bm.put("trigger", b.trigger());
            booths.add(bm);
        }
        List<Object> rates = new ArrayList<>();
        for (PintEconAPI.FxRate r : api.exchangeRates()) {
            Map<String, Object> rm = new LinkedHashMap<>();
            rm.put("town", r.town());
            rm.put("medium", r.medium());
            rm.put("name", r.mediumName());
            rm.put("baseMid", r.baseMid());
            rm.put("mid", r.mid());
            rm.put("buy", r.buy());
            rm.put("sell", r.sell());
            rm.put("spread", r.spread());
            rm.put("modifier", r.modifier());
            rm.put("staffRate", r.staffRate());
            rates.add(rm);
        }
        root.put("exchange", Map.of("booths", booths, "rates", rates));

        // Player shops (Tier 3b Part 5)
        List<Object> pshops = new ArrayList<>();
        for (PintEconAPI.PlayerShop p : api.playerShops()) {
            Map<String, Object> pm = new LinkedHashMap<>();
            pm.put("id", p.id());
            pm.put("lot", p.lot());
            pm.put("town", p.town());
            pm.put("owner", p.ownerName());
            pm.put("name", p.name());
            pm.put("status", p.status());
            pm.put("trading", p.trading());
            pm.put("till", p.till());
            pm.put("clerk", p.clerkNpc());
            pm.put("clerkPaid", p.clerkPaid());
            pm.put("listings", p.listings());
            pm.put("containers", p.containers());
            pm.put("sales7d", p.sales7d());
            pm.put("revenue7d", p.revenue7d());
            pm.put("net7d", p.net7d());
            pshops.add(pm);
        }
        List<Object> lots = new ArrayList<>();
        for (PintEconAPI.Lot l : api.lots()) {
            Map<String, Object> lm = new LinkedHashMap<>();
            lm.put("id", l.id());
            lm.put("town", l.town());
            lm.put("price", l.price());
            lm.put("rent", l.rent());
            lm.put("status", l.status());
            lm.put("owner", l.ownerName() == null ? "" : l.ownerName());
            lm.put("rentPaidUntil", l.rentPaidUntil() > 0 ? api.formatTime(l.rentPaidUntil()) : "");
            lm.put("lien", l.lien() == null ? "" : l.lien());
            lots.add(lm);
        }
        root.put("playerShops", Map.of("shops", pshops, "lots", lots));

        // Traders over 7 days: who buys and sells the most at town shops.
        Map<String, long[]> traders = new HashMap<>();
        for (Flow f : week) {
            long[] t = traders.computeIfAbsent(f.player() == null ? "?" : f.player(), k -> new long[3]);
            if (f.qty() > 0) {
                t[0] += f.priceCents();
            } else {
                t[1] += f.priceCents();
            }
            t[2]++;
        }
        List<Map<String, Object>> traderRows = new ArrayList<>();
        traders.forEach((name, t) -> traderRows.add(Map.of("name", name, "spent", t[0], "earned", t[1], "trades", t[2],
                "net", t[1] - t[0])));
        traderRows.sort(Comparator.comparingLong(m -> -((Long) m.get("net"))));
        root.put("traders", traderRows.size() > 25 ? traderRows.subList(0, 25) : traderRows);

        Map<String, Object> series = new LinkedHashMap<>();
        for (String key : List.of("m2", "players", "towns", "tills", "reserve", "velocity", "drift")) {
            series.put(key, downsample(api.metric(key, now - 7 * DAY), 300));
        }
        root.put("series", series);
        return Json.write(root);
    }

    /** /api/ledger?account=&type=&q=&offset= */
    String ledger(Map<String, String> q) {
        int offset = parse(q.get("offset"), 0);
        List<Object> rows = new ArrayList<>();
        for (LedgerEntry e : api.ledger(q.get("account"), q.get("type"), q.get("q"), 0, 100, Math.max(0, offset))) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ts", e.timestampMillis());
            m.put("account", e.town());
            m.put("delta", e.delta());
            m.put("after", e.balanceAfter());
            m.put("type", e.type().name());
            m.put("reason", e.reason());
            m.put("actor", e.actor());
            rows.add(m);
        }
        return Json.write(Map.of("rows", rows, "offset", offset));
    }

    /**
     * /api/history?town=&material= : effective price factor over 30 days.
     * /api/history?town=&medium=   : exchange mid rate (cents) over 30 days.
     */
    String history(Map<String, String> q) {
        String town = q.getOrDefault("town", "");
        if (q.containsKey("medium")) {
            String medium = q.get("medium").toLowerCase(java.util.Locale.ROOT);
            var pts = downsample(api.exchangeRateHistory(town, medium, System.currentTimeMillis() - 30 * DAY), 300);
            return Json.write(Map.of("town", town, "medium", medium, "points", pts));
        }
        String material = q.getOrDefault("material", "").toUpperCase(java.util.Locale.ROOT);
        var pts = downsample(api.priceHistory(town, material, System.currentTimeMillis() - 30 * DAY), 300);
        return Json.write(Map.of("town", town, "material", material, "points", pts));
    }

    static List<double[]> downsample(List<double[]> points, int max) {
        if (points.size() <= max) {
            return points;
        }
        List<double[]> out = new ArrayList<>(max);
        double step = (double) points.size() / max;
        for (int i = 0; i < max; i++) {
            out.add(points.get((int) Math.floor(i * step)));
        }
        out.add(points.get(points.size() - 1));
        return out;
    }

    private static int parse(String s, int def) {
        try {
            return s == null ? def : Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
