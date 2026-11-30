package com.pintland.econ.sim;

import com.pintland.econ.exchange.Booth;
import com.pintland.econ.exchange.ExchangeService;
import com.pintland.econ.exchange.ExchangeService.Outcome;
import com.pintland.econ.exchange.ExchangeService.Refusal;
import com.pintland.econ.exchange.ExchangeSettings;
import com.pintland.econ.exchange.ExchangeSettings.BlackMarket;
import com.pintland.econ.exchange.ExchangeSettings.Rate;
import com.pintland.econ.exchange.Medium;
import com.pintland.econ.modifier.Categories;
import com.pintland.econ.modifier.Modifier;
import com.pintland.econ.modifier.ModifierSettings;
import com.pintland.econ.money.Money;
import com.pintland.econ.treasury.SqliteTreasuryStore;
import com.pintland.econ.treasury.TreasuryService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tier 3b Part 4: currency exchange on the strict fixed-supply world. After EVERY action,
 * players + accounts == M2 exactly, and every medium unit is accounted for (in hands or in a
 * booth's stock, minus what the watch seized). Report: build/reports/exchange-simulation.md
 */
class ExchangeSimulationTest {

    static final StringBuilder REPORT = new StringBuilder();
    static final Medium SHELL = new Medium("shell", Medium.Kind.TOKEN, "&bShell", "NAUTILUS_SHELL", List.of());
    static final Medium MARK = new Medium("mark", Medium.Kind.TOKEN, "&6Mark", "GOLD_NUGGET", List.of());

    static final Booth SHANTY = booth("shanty_bureau", "shanty_town", Booth.Type.STANDARD);
    static final Booth PROV = booth("prov_bureau", "providence", Booth.Type.STANDARD);
    static final Booth ALE = booth("ale_bureau", "aleforge", Booth.Type.STANDARD);
    static final Booth DEN = booth("roto_den", "roto_kaiishi", Booth.Type.BLACK_MARKET);

    @TempDir
    Path dir;

    static Booth booth(String name, String town, Booth.Type type) {
        return new Booth(name, town, type, null, null, false, -1, List.of(), -1);
    }

    static ExchangeSettings settings(boolean confiscation, double confiscateChance) {
        Map<String, Medium> media = new LinkedHashMap<>();
        media.put("shell", SHELL);
        media.put("mark", MARK);
        Map<String, Map<String, Rate>> rates = new LinkedHashMap<>();
        rates.put("shanty_town", Map.of("shell", new Rate(1_00, 0.06), "mark", new Rate(11_00, 0.12)));
        rates.put("providence", Map.of("shell", new Rate(1_10, 0.10), "mark", new Rate(10_00, 0.04)));
        rates.put("aleforge", Map.of("shell", new Rate(1_05, 0.10), "mark", new Rate(10_50, 0.08)));
        rates.put("roto_kaiishi", Map.of("shell", new Rate(1_00, 0.08), "mark", new Rate(10_25, 0.08)));
        return new ExchangeSettings(true, media, rates, 500_00, 2_000_00, 500_00, 500_00, 2_000_00, 10_000, true, 6,
                new BlackMarket(0.30, 0.25, 60, 60, confiscation, confiscateChance));
    }

    private ClosedWorld world(String name, Map<UUID, Long> players, ExchangeSettings s) throws Exception {
        ClosedWorld w = new ClosedWorld(Files.createTempDirectory(dir, name), FixedSupplySimulationTest.ROUND,
                100_000_00, 10_000_00, players);
        w.enableExchange(s, FixedSupplySimulationTest.ROUND, List.of(SHANTY, PROV, ALE, DEN));
        return w;
    }

    private static void ok(ClosedWorld w) throws Exception {
        assertNull(w.violation(true));
    }

    // ---- pure maths ------------------------------------------------------------------------

    @Test
    void unitPricesRoundAgainstThePlayer() {
        assertEquals(103, ExchangeService.buyUnit(100, 0.06));
        assertEquals(97, ExchangeService.sellUnit(100, 0.06));
        assertEquals(108, ExchangeService.buyUnit(105, 0.05), "half spread 2.625 -> 3");
        assertEquals(102, ExchangeService.sellUnit(105, 0.05));
        assertEquals(2, ExchangeService.buyUnit(1, 0.06), "a cent always costs at least a cent of spread");
        assertEquals(0, ExchangeService.sellUnit(1, 0.06));
        for (long mid = 1; mid < 5_000; mid += 7) {
            for (double s : new double[]{0, 0.01, 0.04, 0.06, 0.3, 1.0}) {
                assertTrue(ExchangeService.sellUnit(mid, s) <= mid && mid <= ExchangeService.buyUnit(mid, s),
                        "sell <= mid <= buy, so a round trip at one booth never pays");
            }
        }
    }

    @Test
    void fxModifiersMoveOnlyTheirCurrencyAndAreCapped() {
        Modifier all = new Modifier(1, "*", Modifier.Scope.ALL, "", Modifier.Op.MUL, 1.5, "t", "boom", 0, 0);
        Modifier glut = new Modifier(2, "shanty_town", Modifier.Scope.MATERIAL, "fx:shell", Modifier.Op.MUL, 0.8, "t", "glut", 0, 0);
        Modifier crash = new Modifier(3, "*", Modifier.Scope.MATERIAL, "fx:mark", Modifier.Op.MUL, 9, "t", "mania", 0, 0);
        Categories cats = new Categories(Map.of());
        List<Modifier> mods = List.of(all, glut, crash);
        assertEquals(0.8, ExchangeService.fxFactor("shanty_town", "shell", mods, cats, ModifierSettings.DEFAULTS, 10), 1e-9);
        assertEquals(1.0, ExchangeService.fxFactor("providence", "shell", mods, cats, ModifierSettings.DEFAULTS, 10), 1e-9,
                "town-wide price modifiers are about goods, not currency");
        assertEquals(2.0, ExchangeService.fxFactor("aleforge", "mark", mods, cats, ModifierSettings.DEFAULTS, 10), 1e-9,
                "per-scope cap");
    }

    // ---- standard booths -------------------------------------------------------------------

    @Test
    void aStandardBoothTradesAtMidAndTheTownEarnsTheSpread() throws Exception {
        UUID p = UUID.randomUUID();
        try (ClosedWorld w = world("std", Map.of(p, 1_000_00L), settings(false, 0))) {
            String till = SHANTY.account();
            assertEquals(500_00, w.treasury.accountBalance(till).getAsLong(), "opening float came from the town");
            long town0 = w.treasury.getBalance("shanty_town").getAsLong();
            w.fx.setStock(SHANTY, SHELL, 1_000);

            Outcome buy = w.fxTrade(p, SHANTY, "shell", 100, true);
            assertTrue(buy.ok());
            assertEquals(103_00 + 5_15, buy.quote().cash(), "100 x 1.03 + 5% tax");
            assertEquals(100, w.hands(p).count(SHELL));
            assertEquals(500_00 + 100_00, w.treasury.accountBalance(till).getAsLong(), "booth keeps mid x qty");
            ok(w);

            Outcome sell = w.fxTrade(p, SHANTY, "shell", 100, false);
            assertTrue(sell.ok());
            assertEquals(97_00 - 4_85, sell.quote().cash());
            assertEquals(500_00, w.treasury.accountBalance(till).getAsLong(), "and pays out mid x qty");
            assertEquals(town0 + 3_00 + 5_15 + 3_00 + 4_85, w.treasury.getBalance("shanty_town").getAsLong(),
                    "town: both spreads + both taxes");
            assertEquals(1_000_00 - 16_00, w.wallet.get(p), "the round trip cost the player exactly the town's take");
            assertEquals(1_000, w.mediumInWorld("shell"));
            ok(w);
        }
        REPORT.append("- **Standard booth**: trades at the mid rate; the spread and tax go to the town on every trade. "
                + "A round trip costs the player exactly what the town earns. ✅\n");
    }

    @Test
    void refusalsMoveNothingAndAlertOnce() throws Exception {
        UUID p = UUID.randomUUID();
        try (ClosedWorld w = world("refuse", Map.of(p, 1_000_00L), settings(false, 0))) {
            long m2 = w.supply.m2();
            assertEquals(Refusal.OUT_OF_STOCK, w.fxTrade(p, SHANTY, "shell", 5, true).refusal());
            assertEquals(Refusal.OUT_OF_STOCK, w.fxTrade(p, SHANTY, "shell", 5, true).refusal());
            assertEquals(1, w.alerts.stream().filter(a -> a.contains("run out of")).count(), "alerted once, not per click");
            w.fx.setStock(SHANTY, MARK, 100);
            assertEquals(Refusal.OVER_TRADE_LIMIT, w.fxTrade(p, SHANTY, "mark", 50, true).refusal(), "50 x 11.66 > 500");
            assertEquals(Refusal.NOT_ENOUGH_ITEMS, w.fxTrade(p, SHANTY, "mark", 1, false).refusal());
            assertEquals(Refusal.UNKNOWN_MEDIUM, w.fxTrade(p, SHANTY, "pearl", 1, true).refusal());
            w.handsFull = true;
            assertEquals(Refusal.NO_ROOM, w.fxTrade(p, SHANTY, "mark", 1, true).refusal());
            w.handsFull = false;
            assertEquals(1_000_00, w.wallet.get(p));
            assertEquals(100, w.fx.stock(SHANTY).get("mark"));
            assertEquals(m2, w.supply.m2());
            ok(w);
        }
    }

    @Test
    void dailyLimitsResetOnTheNextCalendarDay() throws Exception {
        UUID p = UUID.randomUUID();
        try (ClosedWorld w = world("daily", Map.of(p, 10_000_00L), settings(false, 0))) {
            w.fx.setStock(PROV, MARK, 1_000);
            int bought = 0;
            Outcome o;
            while ((o = w.fxTrade(p, PROV, "mark", 40, true)).ok()) {
                bought += 40;
            }
            assertEquals(Refusal.OVER_DAILY_LIMIT, o.refusal());
            assertTrue(bought * 10_20L <= 2_000_00, "never past the daily limit");
            w.now += 86_400_000L;
            assertTrue(w.fxTrade(p, PROV, "mark", 40, true).ok(), "a new day");
            ok(w);
        }
    }

    @Test
    void failedPayoutsGiveTheItemsBack() throws Exception {
        UUID p = UUID.randomUUID();
        try (ClosedWorld w = world("fail", Map.of(p, 1_000_00L), settings(false, 0))) {
            w.fx.setStock(ALE, MARK, 100);
            assertTrue(w.fxTrade(p, ALE, "mark", 10, true).ok());
            long booth = w.treasury.accountBalance(ALE.account()).getAsLong();
            w.providerRefusesDeposits = true; // Essentials refuses to pay the player (e.g. max-money)
            Outcome o = w.fxTrade(p, ALE, "mark", 10, false);
            assertFalse(o.ok());
            assertEquals(Refusal.ERROR, o.refusal());
            assertEquals(10, w.hands(p).count(MARK), "the marks came back");
            assertEquals(90, w.fx.stock(ALE).get("mark"), "the stock reservation was undone");
            assertEquals(booth, w.treasury.accountBalance(ALE.account()).getAsLong(), "the booth was refunded");
            ok(w);
        }
        REPORT.append("- **Failure injection**: when the economy refuses a payout mid-trade, the player gets their items "
                + "back, the booth gets its Duckets back and the stock reservation is undone. ✅\n");
    }

    // ---- black market ----------------------------------------------------------------------

    @Test
    void theBlackMarketIsGmFundedUntaxedAndOnlyOpenSometimes() throws Exception {
        UUID p = UUID.randomUUID();
        try (ClosedWorld w = world("bm", Map.of(p, 1_000_00L), settings(false, 0))) {
            assertEquals(0, w.treasury.accountBalance(DEN.account()).getAsLong(), "never funded by a town");
            long roto = w.treasury.getBalance("roto_kaiishi").getAsLong();
            w.fx.setStock(DEN, SHELL, 500);
            assertEquals(Refusal.CLOSED, w.fxTrade(p, DEN, "shell", 10, true).refusal());

            w.fxRandom = new Random(0) {
                @Override
                public double nextDouble() {
                    return 0.1; // below open-chance 0.25
                }
            };
            assertEquals(List.of(DEN), w.fx.rollBlackMarkets());
            assertTrue(w.fx.isOpen(DEN));

            Outcome buy = w.fxTrade(p, DEN, "shell", 100, true);
            assertTrue(buy.ok());
            assertEquals(115_00, buy.quote().cash(), "spread 0.30: 1.15 per shell, no tax");
            assertEquals(0, buy.quote().tax());
            assertEquals(115_00, w.treasury.accountBalance(DEN.account()).getAsLong(), "the den keeps its spread");
            assertEquals(roto, w.treasury.getBalance("roto_kaiishi").getAsLong(), "Roto's treasury gets nothing");

            w.fx.sweep();
            assertEquals(115_00, w.treasury.accountBalance(DEN.account()).getAsLong(), "the sweep never touches a black market");

            assertTrue(w.fx.fund(DEN, 200_00, "seed the den", "GM").success());
            assertEquals(100_000_00 - 4 * 10_000_00 - 200_00, w.treasury.accountBalance(TreasuryService.RESERVE).getAsLong(),
                    "funding is an explicit reserve transfer");
            assertTrue(w.fxTrade(p, DEN, "shell", 100, false).ok());
            w.now += 61 * 60_000L;
            assertFalse(w.fx.isOpen(DEN), "closed again after open-minutes");
            ok(w);
        }
        REPORT.append("- **Black market**: funded only by an explicit GM transfer from the reserve, never by a town or "
                + "the sweep; no tax; keeps its spread; closed outside its random hours. ✅\n");
    }

    @Test
    void confiscationNeverCreatesOrDestroysDuckets() throws Exception {
        UUID p = UUID.randomUUID();
        try (ClosedWorld w = world("raid", Map.of(p, 5_000_00L), settings(true, 0.5))) {
            w.fx.fund(DEN, 1_000_00, "seed", "GM");
            w.fx.setStock(DEN, SHELL, 5_000);
            w.fx.setOpen(DEN, 100_000);
            int raids = 0;
            long seized = 0;
            Random r = new Random(3);
            for (int i = 0; i < 300; i++) {
                boolean buy = r.nextBoolean() || w.hands(p).count(SHELL) < 10;
                Outcome o = w.fxTrade(p, DEN, "shell", 1 + r.nextInt(10), buy);
                if (o.ok() && o.confiscated()) {
                    raids++;
                    if (!buy) {
                        seized += o.quote().qty();
                    }
                }
                ok(w);
                w.now += 3_600_000L; // spread over days so the daily limit doesn't stop it
            }
            assertTrue(raids > 50, "about half the trades were raided");
            assertEquals(5_000 - seized, w.mediumInWorld("shell"), "every shell is in a pocket, the stock, or seized");
        }
        REPORT.append("- **Confiscation (off by default)**: 300 trades at a 50% raid chance: Duckets are conserved "
                + "exactly (seized payments go to the town treasury) and every token is accounted for. ✅\n");
    }

    // ---- hostile agents ----------------------------------------------------------------------

    @Test
    void crossTownArbitrageIsProfitableButBounded() throws Exception {
        UUID bot = UUID.randomUUID();
        // Untaxed (tax would wipe out this margin), so the bot actually profits and we see what bounds it.
        ExchangeSettings s = settings(false, 0);
        try (ClosedWorld w = new ClosedWorld(Files.createTempDirectory(dir, "arb"), FixedSupplySimulationTest.ROUND,
                100_000_00, 10_000_00, Map.of(bot, 5_000_00L))) {
            w.enableExchange(s, (price, rate) -> 0, List.of(SHANTY, PROV, ALE, DEN));
            w.fx.setStock(PROV, MARK, 10_000);
            long start = w.wallet.get(bot);
            long shantyTown0 = w.treasury.getBalance("shanty_town").getAsLong() + w.treasury.accountBalance(SHANTY.account()).getAsLong();
            // Buy marks in Providence at 10.20, sell them in Shanty Town at 10.34 (before tax).
            int days = 5;
            for (int h = 0; h < days * 24; h++) {
                for (int i = 0; i < 20; i++) {
                    if (w.hands(bot).count(MARK) < 40) {
                        w.fxTrade(bot, PROV, "mark", 40, true);
                    }
                    if (w.hands(bot).count(MARK) >= 40) {
                        w.fxTrade(bot, SHANTY, "mark", 40, false); // per-trade cap: sell in lots of 40
                    }
                    ok(w);
                }
                w.now += 3_600_000L;
                w.fx.sweep();
                ok(w);
            }
            long profit = w.wallet.get(bot) + w.hands(bot).count(MARK) * 10_00L - start;
            long sales = w.store.fxTradesSince(0).stream().filter(t -> t.booth().equals(SHANTY.name())).count();
            REPORT.append("- Arbitrage bot made ").append(sales).append(" sales in ").append(days).append(" days.\n");
            long shantyNow = w.treasury.getBalance("shanty_town").getAsLong() + w.treasury.accountBalance(SHANTY.account()).getAsLong();
            REPORT.append("- **Cross-town arbitrage bot** (buy marks in Providence, sell in Shanty Town, ").append(days)
                    .append(" days): net ").append(Money.plain(profit)).append(" Duckets. Capped by the daily limit (")
                    .append(Money.plain(2_000_00)).append(" per booth per day) and booth cash. Untaxed run: at 5% shop tax this route loses money. Shanty Town (treasury + booth) moved ")
                    .append(Money.plain(shantyNow - shantyTown0)).append(". Supply exact after every action. ✅\n");
            assertTrue(profit > 0, "arbitrage is built in: it pays");
            // Providence's daily limit allows 160 marks/day (4 x 40 x 10.20 <= 2000); each earns 10.34 - 10.20.
            assertTrue(profit <= days * 160L * 14, "and is capped by the daily limits: " + profit);
        }
    }

    @Test
    void fuzzConservesDucketsAndMedia() throws Exception {
        Map<UUID, Long> players = new HashMap<>();
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            UUID id = UUID.randomUUID();
            ids.add(id);
            players.put(id, 2_000_00L);
        }
        Random r = new Random(42);
        List<Booth> all = List.of(SHANTY, PROV, ALE, DEN);
        List<Medium> media = List.of(SHELL, MARK);
        int actions = 20_000;
        long ok = 0;
        try (ClosedWorld w = world("fuzz", players, settings(true, 0.1))) {
            Map<String, Long> issued = new HashMap<>(Map.of("shell", 0L, "mark", 0L));
            Map<String, Long> seized = new HashMap<>(Map.of("shell", 0L, "mark", 0L));
            for (int i = 0; i < actions; i++) {
                Booth b = all.get(r.nextInt(all.size()));
                Medium m = media.get(r.nextInt(media.size()));
                UUID p = ids.get(r.nextInt(ids.size()));
                int roll = r.nextInt(100);
                if (roll < 40) {
                    Outcome o = w.fxTrade(p, b, m.id(), 1 + r.nextInt(30), true);
                    ok += o.ok() ? 1 : 0;
                } else if (roll < 80) {
                    Outcome o = w.fxTrade(p, b, m.id(), 1 + r.nextInt(30), false);
                    ok += o.ok() ? 1 : 0;
                    if (o.ok() && o.confiscated()) {
                        seized.merge(m.id(), (long) o.quote().qty(), Long::sum);
                    }
                } else if (roll < 84) {
                    long before = w.fx.stock(b).getOrDefault(m.id(), 0L);
                    long to = r.nextInt(500);
                    w.fx.setStock(b, m, to);
                    issued.merge(m.id(), to - before, Long::sum);
                } else if (roll < 88) {
                    w.fx.sweep();
                } else if (roll < 90) {
                    w.fx.fund(b, 1 + r.nextInt(300_00), "fuzz", "GM");
                } else if (roll < 92) {
                    w.fx.drain(b, 1 + r.nextInt(300_00), "fuzz", "GM");
                } else if (roll < 94) {
                    w.fx.setRate(b.town(), m, 50 + r.nextInt(2_000), r.nextDouble() * 0.5, "fuzz", "GM");
                } else if (roll < 96) {
                    w.fxMods.add(new Modifier(i, r.nextBoolean() ? "*" : b.town(), Modifier.Scope.MATERIAL, "fx:" + m.id(),
                            Modifier.Op.MUL, 0.3 + r.nextDouble() * 3, "fuzz", "shock", w.now, w.now + 3_600_000L));
                } else if (roll < 98) {
                    w.fx.setOpen(DEN, r.nextInt(120));
                } else {
                    w.providerRefusesDeposits = !w.providerRefusesDeposits;
                }
                w.now += 60_000L;
                String v = w.violation(i % 500 == 0);
                if (v != null) {
                    throw new AssertionError("after action " + i + ": " + v);
                }
                for (Medium x : media) {
                    assertEquals(issued.get(x.id()) - seized.get(x.id()), w.mediumInWorld(x.id()),
                            "medium " + x.id() + " after action " + i);
                }
            }
            ok(w);
        }
        REPORT.append("- **Fuzz**: ").append(actions).append(" random exchange actions (").append(ok)
                .append(" completed trades) - buys, sells, sweeps, GM funding and draining, rate changes, rate shocks, "
                        + "black-market hours, raids and payout failures. Money supply exact after every action; every "
                        + "token accounted for. ✅\n");
    }

    @Test
    void stockRatesAndLimitsSurviveARestart() throws Exception {
        Path db = Files.createTempDirectory(dir, "restart").resolve("x.db");
        SqliteTreasuryStore a = new SqliteTreasuryStore(db);
        a.open();
        a.adjustStock("b", "shell", 40, 100);
        assertTrue(a.adjustStock("b", "shell", 61, 100).isEmpty(), "max-stock guard");
        assertTrue(a.adjustStock("b", "shell", -41, 100).isEmpty(), "never below zero");
        a.addDailyVolume("p", "b", 9, 12_00);
        a.addDailyVolume("p", "b", 9, 3_00);
        a.setRateOverride(new com.pintland.econ.exchange.ExchangeStore.RateOverride("aleforge", "shell", 2_00, 0.1, 5, "GM", "x"));
        a.close();
        SqliteTreasuryStore b = new SqliteTreasuryStore(db);
        b.open();
        try {
            assertEquals(40, b.boothStock("b").get("shell"));
            assertEquals(15_00, b.dailyVolume("p", "b", 9));
            assertEquals(0, b.dailyVolume("p", "b", 10));
            assertEquals(2_00, b.rateOverrides().get("aleforge|shell").mid());
        } finally {
            b.close();
        }
    }

    @Test
    void aRemovedBoothsCashGoesHome() throws Exception {
        try (ClosedWorld w = world("orphan", Map.of(), settings(false, 0))) {
            w.fx.fund(DEN, 300_00, "seed", "GM");
            long ale = w.treasury.getBalance("aleforge").getAsLong();
            long reserve = w.treasury.accountBalance(TreasuryService.RESERVE).getAsLong();
            w.booths.remove(ALE);
            w.booths.remove(DEN);
            w.fx.retireOrphans();
            assertEquals(ale + 500_00, w.treasury.getBalance("aleforge").getAsLong(), "standard float back to its town");
            assertEquals(reserve + 300_00, w.treasury.accountBalance(TreasuryService.RESERVE).getAsLong(), "black market to the reserve");
            ok(w);
        }
    }

    @Test
    void effectiveRateShocksAreRecordedInTheHistory() throws Exception {
        try (ClosedWorld w = world("hist", Map.of(), settings(false, 0))) {
            assertTrue(w.fx.recordEffectiveRates() > 0, "baseline");
            assertEquals(0, w.fx.recordEffectiveRates(), "nothing moved");
            w.fxMods.add(new Modifier(1, "*", Modifier.Scope.MATERIAL, "fx:shell", Modifier.Op.MUL, 0.5, "t", "glut", 0, 0));
            assertEquals(4, w.fx.recordEffectiveRates(), "every town's shell rate moved");
            var h = w.store.rateHistory("shanty_town", "shell", 0);
            assertEquals(50, h.get(h.size() - 1).mid());
        }
    }

    @AfterAll
    static void writeReport() throws Exception {
        Path out = Path.of("build/reports/exchange-simulation.md");
        Files.createDirectories(out.getParent());
        Files.writeString(out, "# Currency exchange simulation (Tier 3b Part 4)\n\n" + REPORT);
    }
}
