package com.pintland.econ.sim;

import com.pintland.econ.guard.SupplyService;
import com.pintland.econ.money.Money;
import com.pintland.econ.roster.RosterItem;
import com.pintland.econ.roster.RosterShop;
import com.pintland.econ.sim.ClosedWorld.Esgui;
import com.pintland.econ.tax.TaxEngine;
import com.pintland.econ.till.TillService;
import com.pintland.econ.treasury.TreasuryService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase A verification: with the Vault guard, tills and the reserve, the money supply is
 * EXACTLY fixed after every single action - no minting or burning allowance at all.
 * Report: build/reports/fixed-supply-simulation.md
 */
class FixedSupplySimulationTest {

    static final TaxEngine.TaxFunction ROUND = (p, r) -> Math.round(p * r);
    static final Map<Integer, StringBuilder> PARTS = new TreeMap<>();

    @TempDir
    Path dir;

    static StringBuilder report(int n) {
        return PARTS.computeIfAbsent(n, k -> new StringBuilder());
    }

    static RosterItem item(String mat, double buy, double sell) {
        return EconomySimulationTest.item(mat, buy, sell, null, null, null);
    }

    static RosterShop shop(String town, String id, RosterItem... items) {
        return EconomySimulationTest.shop(town, id, items);
    }

    private ClosedWorld world(String name, Map<UUID, Long> players) throws Exception {
        return new ClosedWorld(Files.createTempDirectory(dir, name), ROUND, 100_000_00, 10_000_00, players);
    }

    // ---- genesis ----------------------------------------------------------------------

    @Test
    void genesisFixesTheSupplyAndTownsAreFundedFromTheReserve() throws Exception {
        UUID a = UUID.randomUUID();
        try (ClosedWorld w = world("gen", Map.of(a, 250_00L))) {
            assertEquals(250_00 + 100_000_00, w.supply.m2(), "players + reserve seed; towns came FROM the reserve");
            assertEquals(100_000_00 - 4 * 10_000_00, w.treasury.accountBalance(TreasuryService.RESERVE).getAsLong());
            assertNull(w.violation(true));
        }
        report(1).append("- **Genesis**: the supply is fixed at players + reserve seed. Town treasuries are funded *from* "
                + "the reserve, so creating towns adds nothing. ✅\n");
    }

    @Test
    void guardReportsTheWrappedProvidersName() throws Exception {
        // EssentialsX only keeps /balance on its own storage when the top Vault provider is
        // named "EssentialsX Economy"; any other name made it loop back through the guard.
        try (ClosedWorld w = world("name", Map.of())) {
            assertEquals("FakeEssentials", w.guard.getName());
        }
    }

    // ---- the hostile arbitrage bot -----------------------------------------------------

    @Test
    void arbitrageIsProfitableButEndsWhenTheTillIsEmpty() throws Exception {
        UUID bot = UUID.randomUUID();
        RosterShop lane = shop("aleforge", "aleforge_lane", item("WHEAT", 4, 1.5));
        RosterShop mill = shop("providence", "providence_mill", item("WHEAT", 6, 5));
        long profit;
        int refused = 0;
        long millStart;
        try (ClosedWorld w = world("arb", Map.of(bot, 300_00L))) {
            w.openShops(List.of(lane, mill));
            millStart = w.treasury.accountBalance(TreasuryService.tillId("providence_mill")).getAsLong();
            // A savvy bot that knows roughly how much cash the mill has: buys only what the mill can
            // pay for (5.00 each), sells it, and repeats until the mill can't afford even one.
            for (int i = 0; i < 1_000; i++) {
                long millCash = w.treasury.accountBalance(TreasuryService.tillId("providence_mill")).getAsLong();
                int q = (int) Math.min(64, millCash / 500);
                if (q == 0) {
                    refused += w.trade(bot, mill, mill.items().get(0), 1, false, Esgui.NORMAL).refusal() != null ? 1 : 0;
                    break;
                }
                w.trade(bot, lane, lane.items().get(0), q, true, Esgui.NORMAL);
                w.trade(bot, mill, mill.items().get(0), q, false, Esgui.NORMAL);
                assertNull(w.violation(false), "step " + i);
            }
            profit = w.wallet.get(bot) - 300_00;
            long millEnd = w.treasury.accountBalance(TreasuryService.tillId("providence_mill")).getAsLong();
            assertTrue(millEnd < 5 * 64 * 100, "the mill's till was drained");
            assertTrue(profit > 0, "arbitrage still pays");
            assertTrue(profit <= millStart, "profit can't exceed the cash the mill actually had");
            assertNull(w.violation(true));

            // The town tops the till back up from its treasury - so the bot keeps earning, slowly, from Providence.
            List<TillService.Shortfall> s = w.tills.sweep(List.of(lane, mill));
            assertTrue(s.isEmpty());
            assertNull(w.violation(true));
        }
        report(2).append("- **Hostile arbitrage bot** (buys wheat in Aleforge at 4, sells to Providence's mill at 5, each "
                + "trade sized to what the mill can pay): made **+" + Money.format(profit) + "**, every Ducket of it out of the "
                + "mill's till (opened with " + Money.format(millStart) + "). Then the mill was empty and refused the next sale "
                + "(\"can't afford to buy that right now\"). Each till sweep refills it from Providence's treasury, so a savvy "
                + "trader keeps earning at the pace the town can pay, until Providence itself runs dry. Money supply unchanged "
                + "throughout. ✅\n");
    }

    // ---- bankruptcy -----------------------------------------------------------------------

    /** Records what the HealthMonitor would announce on the server. */
    static final class Recorder implements com.pintland.econ.health.AlertSink {
        final List<String> alerts = new ArrayList<>();
        final List<String> townBankrupt = new ArrayList<>();
        final List<String> shopBankrupt = new ArrayList<>();

        @Override
        public void alert(com.pintland.econ.treasury.EconomyRecords.AlertLevel level, String account, String message) {
            alerts.add(level + " " + account);
        }

        @Override
        public void townBankrupt(String town, String reason) {
            townBankrupt.add(town);
        }

        @Override
        public void shopBankrupt(String section, String town, boolean revertedFromPlayer) {
            shopBankrupt.add(section + (revertedFromPlayer ? " (reverted to town)" : ""));
        }
    }

    @Test
    void aTownCanBeTradedIntoBankruptcy() throws Exception {
        UUID bot = UUID.randomUUID();
        RosterShop lane = shop("aleforge", "aleforge_lane", item("WHEAT", 4, 1.5));
        RosterShop mill = shop("providence", "providence_mill", item("WHEAT", 6, 5));
        RosterShop chapel = shop("providence", "providence_chapel", item("CANDLE", 3, 1));
        Recorder rec = new Recorder();
        int sweeps = 0;
        long profit;
        try (ClosedWorld w = world("bankrupt", Map.of(bot, 1_000_00L))) {
            w.openShops(List.of(lane, mill, chapel));
            // Pretend the chapel was sold to a player earlier (player shops are a later feature).
            var chapelMeta = w.store.meta(TreasuryService.tillId("providence_chapel"));
            w.store.upsertMeta(chapelMeta.withOwner(com.pintland.econ.treasury.EconomyRecords.OwnerType.PLAYER, bot.toString()));
            var health = new com.pintland.econ.health.HealthMonitor(w.treasury, w.store,
                    () -> com.pintland.econ.health.HealthSettings.DEFAULTS, () -> List.of(lane, mill, chapel),
                    w.tills::specFor, rec, () -> w.now, SimWorld.QUIET);
            health.checkAll();

            // Drain the chapel's till by selling candles (bot already owns some), then hammer the mill.
            w.inventory.get(bot).put("CANDLE", 10_000);
            while (rec.townBankrupt.isEmpty() && sweeps < 500) {
                long millCash = w.treasury.accountBalance(TreasuryService.tillId("providence_mill")).getAsLong();
                int q = (int) Math.min(64, millCash / 500);
                if (q > 0) {
                    w.trade(bot, lane, lane.items().get(0), q, true, Esgui.NORMAL);
                    w.trade(bot, mill, mill.items().get(0), q, false, Esgui.NORMAL);
                } else {
                    long chapelCash = w.treasury.accountBalance(TreasuryService.tillId("providence_chapel")).getAsLong();
                    if (chapelCash >= 100) {
                        w.trade(bot, chapel, chapel.items().get(0), (int) Math.min(64, chapelCash / 100), false, Esgui.NORMAL);
                    }
                    for (TillService.Shortfall s : w.tills.sweep(List.of(lane, mill, chapel))) {
                        health.obligationFailed(s.town(), "top up " + s.till());
                    }
                    health.checkAll();
                    sweeps++;
                }
                assertNull(w.violation(false));
            }
            profit = w.wallet.get(bot) - 1_000_00;
            assertEquals(List.of("providence"), rec.townBankrupt, "Providence went bankrupt");
            assertEquals(0, w.treasury.getBalance("providence").getAsLong());
            assertTrue(rec.alerts.containsAll(List.of("WATCH providence", "WARNING providence", "CRITICAL providence",
                    "BANKRUPT providence")), "alerts on the way down: " + rec.alerts);
            // With Providence broke nobody can refill the chapel: selling candles empties it for good.
            long chapelCash;
            while ((chapelCash = w.treasury.accountBalance(TreasuryService.tillId("providence_chapel")).getAsLong()) >= 100) {
                w.trade(bot, chapel, chapel.items().get(0), (int) Math.min(64, chapelCash / 100), false, Esgui.NORMAL);
            }
            w.tills.sweep(List.of(lane, mill, chapel));
            health.checkAll();
            assertTrue(rec.shopBankrupt.contains("providence_chapel (reverted to town)"), rec.shopBankrupt.toString());
            assertEquals(com.pintland.econ.treasury.EconomyRecords.OwnerType.TOWN,
                    w.store.meta(TreasuryService.tillId("providence_chapel")).ownerType());

            // Money flowing back in doesn't lift bankruptcy; only a GM does.
            w.treasury.deposit("providence", 2_000_00, com.pintland.econ.treasury.LedgerType.ADMIN, "relief", "GM");
            health.checkAll();
            assertEquals(com.pintland.econ.health.HealthLevel.BANKRUPT, health.level("providence"));
            assertTrue(health.resolve("providence", "the Cardinal's bailout", "GM"));
            health.checkAll();
            assertFalse(health.level("providence") == com.pintland.econ.health.HealthLevel.BANKRUPT);
            assertNull(w.violation(true));
        }
        report(3).append("- **A town traded into bankruptcy**: an arbitrage bot drained Providence through its mill. Each "
                + "sweep the town refilled the till, so the bot earned **+" + Money.format(profit) + "** over " + sweeps
                + " sweeps, all of it Providence's money. Alerts fired on the way down (WATCH → WARNING → CRITICAL), then "
                + "**BANKRUPT** when it couldn't top up a till with an empty treasury. That's the canon trigger. The "
                + "player-owned chapel went bankrupt and **reverted to Providence**. A relief deposit didn't lift the "
                + "bankruptcy; only `/pintecon town resolve` did. Supply unchanged throughout. ✅\n");
    }

    // ---- dynamic pricing under a fixed supply ----------------------------------------------

    @Test
    void driftingPricesNeverBreakTheFixedSupply() throws Exception {
        var pricing = new com.pintland.econ.pricing.PricingSettings(true, 60, 24, 0.25, 0.15, 0.25, 64);
        List<RosterShop> base = EconomySimulationTest.market();
        UUID ironBaron = UUID.randomUUID();
        UUID trader = UUID.randomUUID();
        double aleIron = 0;
        double provIron = 0;
        try (ClosedWorld w = world("drift", Map.of(ironBaron, 50_000_00L, trader, 2_000_00L))) {
            w.openShops(base);
            Map<String, Map<String, Double>> factors = Map.of();
            for (int hour = 0; hour < 24; hour++) {
                // Prices the shops show this hour = roster base x drift factor (what the push writes).
                List<RosterShop> live = new ArrayList<>();
                for (RosterShop s : base) {
                    Map<String, Double> f = factors.getOrDefault(s.town(), Map.of());
                    List<RosterItem> items = new ArrayList<>();
                    for (RosterItem i : s.items()) {
                        double k = f.getOrDefault(i.material(), 1.0);
                        items.add(new RosterItem(i.key(), i.material(), i.buy() < 0 ? -1 : i.buy() * k,
                                i.sell() < 0 ? -1 : i.sell() * k, null, null, null, null, null, null, null, List.of(), Map.of()));
                    }
                    live.add(new RosterShop(s.town(), s.section(), s.title(), s.icon(), s.npcs(), s.rows(), items));
                }
                // The Iron Baron buys up Aleforge's iron every hour; a trader works the price gaps.
                for (int k = 0; k < 20; k++) {
                    w.trade(ironBaron, live.get(0), live.get(0).items().get(3), 64, true, Esgui.NORMAL);
                    RosterShop from = live.get(1);
                    RosterShop to = live.get(3);
                    w.trade(trader, from, from.items().get(0), 16, true, Esgui.NORMAL);
                    w.trade(trader, to, to.items().get(0), 16, false, Esgui.NORMAL);
                    assertNull(w.violation(false));
                }
                Map<String, java.util.Set<String>> catalog = new HashMap<>();
                base.forEach(s -> s.items().forEach(i -> catalog.computeIfAbsent(s.town(), x -> new java.util.HashSet<>())
                        .add(i.material())));
                factors = com.pintland.econ.pricing.GlobalDrift.update(w.store.flowsSince(0), catalog, factors, pricing);
                w.tills.sweep(base);
                assertNull(w.violation(false));
            }
            aleIron = factors.get("aleforge").getOrDefault("IRON_INGOT", 1.0);
            provIron = factors.get("providence").getOrDefault("IRON_INGOT", 1.0);
            assertEquals(1.0, aleIron, 0.01, "Aleforge's own buying is ESGUI's (local) job; only others' trades move it");
            assertTrue(provIron > 1.05 && provIron <= 1.15, "other towns' iron drifted up, capped: " + provIron);
            assertNull(w.violation(true));
        }
        List<RosterShop> volatileMarket = EconomySimulationTest.market().stream().map(s -> new RosterShop(s.town(),
                s.section(), s.title(), s.icon(), s.npcs(), s.rows(), s.items(), null,
                com.pintland.econ.pricing.Volatility.VOLATILE)).toList();
        var routes = com.pintland.econ.roster.ArbitrageCheck.scan(volatileMarket,
                t -> t.equals("roto_kaiishi") ? 0 : 0.05, 0.15, true);
        assertFalse(routes.isEmpty(), "volatile prices open up routes");
        assertTrue(routes.stream().allMatch(com.pintland.econ.roster.ArbitrageCheck.Finding::bounded));
        assertTrue(com.pintland.econ.roster.ArbitrageCheck.scan(volatileMarket, t -> 0.05, 0.15, false).stream()
                .anyMatch(f -> !f.bounded()), "the same routes WITHOUT tills would be unlimited");
        report(4).append("- **Dynamic pricing under a fixed supply**: 24 simulated hours of an \"Iron Baron\" buying up "
                + "Aleforge's iron while a trader works price gaps between towns. Isles-wide drift raised Providence's iron "
                + String.format(java.util.Locale.ROOT, "**×%.3f**", provIron) + " (capped at ×1.150) while Aleforge's own factor "
                + "stayed ≈×1.000, since local swings are ESGUI's job. With every shop set to \"volatile\", a worst-case arbitrage scan (local prices at their ±40% limits, "
                + "drift at its cap): " + routes.size() + " possible profitable routes, **every one bounded by the selling town's till** (without tills they would all be unlimited). Supply unchanged "
                + "every step. ✅\n");
    }

    // ---- price modifiers (Tier 3b Part 3) -------------------------------------------------

    @Test
    void modifiersNeverCompoundIntoDrift() throws Exception {
        var pricing = new com.pintland.econ.pricing.PricingSettings(true, 60, 24, 0.25, 0.15, 0.25, 64);
        var cats = new com.pintland.econ.modifier.Categories(Map.of("ore", List.of("*_INGOT")));
        List<RosterShop> base = EconomySimulationTest.market();
        Map<String, java.util.Set<String>> catalog = new HashMap<>();
        base.forEach(s -> s.items().forEach(i -> catalog.computeIfAbsent(s.town(), x -> new java.util.HashSet<>())
                .add(i.material())));
        UUID baron = UUID.randomUUID();
        double[] driftWith = new double[1];
        double[] driftWithout = new double[1];
        double effective = 0;
        for (boolean withModifier : new boolean[]{true, false}) {
            try (ClosedWorld w = world("mods" + withModifier, Map.of(baron, 50_000_00L))) {
                w.openShops(base);
                var clock = new com.pintland.econ.time.CalendarClock.RealTimeClock(java.time.ZoneId.of("UTC"), () -> w.now);
                var registry = new com.pintland.econ.modifier.ModifierRegistry(w.store,
                        () -> com.pintland.econ.modifier.ModifierSettings.DEFAULTS, () -> cats, clock, SimWorld.QUIET);
                if (withModifier) {
                    registry.add(new com.pintland.econ.modifier.Modifier(0, "providence",
                            com.pintland.econ.modifier.Modifier.Scope.CATEGORY, "ore", com.pintland.econ.modifier.Modifier.Op.MUL,
                            0.75, "GM", "Patmos ore glut", w.now, 0), "GM");
                }
                for (int hour = 0; hour < 48; hour++) {
                    for (int k = 0; k < 10; k++) {
                        w.trade(baron, base.get(0), base.get(0).items().get(3), 64, true, Esgui.NORMAL); // Aleforge iron
                    }
                    var drift = com.pintland.econ.pricing.GlobalDrift.update(w.store.flowsSince(0), catalog,
                            w.store.priceFactors(), pricing);
                    for (var t : drift.entrySet()) {
                        for (var m : t.getValue().entrySet()) {
                            w.store.setPriceFactor(t.getKey(), m.getKey(), m.getValue());
                        }
                    }
                    w.now += 3_600_000L;
                    assertNull(w.violation(false));
                }
                double d = w.store.priceFactors().get("providence").get("IRON_INGOT");
                if (withModifier) {
                    driftWith[0] = d;
                    effective = registry.effective("providence", "IRON_INGOT", d);
                } else {
                    driftWithout[0] = d;
                }
            }
        }
        assertEquals(driftWithout[0], driftWith[0], 1e-9, "the stored drift is identical with or without the modifier");
        assertEquals(driftWith[0] * 0.75, effective, 1e-9, "the modifier is applied exactly once, at composition");
        report(12).append(String.format(java.util.Locale.ROOT, "- **Price modifiers never compound**: 48 hourly drift cycles "
                + "with a Providence ore ×0.75 modifier. The stored drift for Providence iron ended at ×%.3f, *identical* "
                + "to a run without the modifier. The shelf factor is ×%.3f (drift × 0.75, applied once when the price "
                + "is composed). A modifier fed back through drift would have compounded every hour. ✅\n", driftWith[0], effective));
    }

    // ---- prosperity (Tier 3b Part 2) ------------------------------------------------------

    @Test
    void aDrainedTownSlowsItsRestockButNeverStops() throws Exception {
        UUID bot = UUID.randomUUID();
        RosterShop lane = shop("aleforge", "aleforge_lane", item("WHEAT", 4, 1.5));
        RosterShop mill = shop("providence", "providence_mill", item("WHEAT", 6, 5));
        try (ClosedWorld w = world("prosper", Map.of(bot, 1_000_00L))) {
            w.openShops(List.of(lane, mill));
            var clock = new com.pintland.econ.time.CalendarClock.RealTimeClock(java.time.ZoneId.of("UTC"), () -> w.now);
            var p = new com.pintland.econ.prosperity.ProsperityService(w.treasury, w.store,
                    () -> com.pintland.econ.prosperity.ProsperitySettings.DEFAULTS, clock, SimWorld.QUIET);
            p.update();
            String start = p.current().get("providence").band().name();
            // Drain Providence through its mill (the arbitrage loop) with sweeps in between.
            for (int sweep = 0; sweep < 40 && w.treasury.getBalance("providence").getAsLong() > 0; sweep++) {
                long cash;
                while ((cash = w.treasury.accountBalance(TreasuryService.tillId("providence_mill")).getAsLong()) >= 500) {
                    int q = (int) Math.min(64, cash / 500);
                    w.trade(bot, lane, lane.items().get(0), q, true, Esgui.NORMAL);
                    w.trade(bot, mill, mill.items().get(0), q, false, Esgui.NORMAL);
                }
                w.tills.sweep(List.of(lane, mill));
                w.now += 3_600_000L;
                p.update();
            }
            var prov = p.current().get("providence");
            var ale = p.current().get("aleforge");
            assertEquals("destitute", prov.band().name(), "Providence at index " + prov.index());
            assertEquals(0.25, prov.band().restock(), "the floor: a quarter speed, never zero");
            assertTrue(ale.index() > prov.index());
            assertNull(w.violation(true), "prosperity moves no money");
            report(11).append("- **Prosperity**: Providence started *" + start + "*. Drained by arbitrage, it slid to **"
                    + prov.band().name() + String.format(java.util.Locale.ROOT, "** (index %.2f), so its shops restock at "
                    + "×%.2f speed (a 12h restock takes 2 days). That's the floor: it never stops. Aleforge, which "
                    + "earned the trade, sits at index %.2f. No money moved. ✅\n", prov.index(), prov.band().restock(),
                    ale.index()));
        }
    }

    // ---- account kinds (Tier 3b Part 1) ---------------------------------------------------

    @Test
    void auditBucketsEveryAccountKind() throws Exception {
        RosterShop stall = shop("aleforge", "aleforge_stall", item("BREAD", 3, 1));
        try (ClosedWorld w = world("kinds", Map.of(UUID.randomUUID(), 10_000L))) {
            w.openShops(List.of(stall));
            // An exchange booth funded from the reserve, and the stall's till sold to a player.
            w.store.ensureAccount("fx:shanty_booth", 0, "test");
            assertTrue(w.treasury.move(TreasuryService.RESERVE, "fx:shanty_booth", 1_234_00,
                    com.pintland.econ.treasury.LedgerType.TRANSFER, "booth float", "test").success());
            var till = w.store.meta(TreasuryService.tillId("aleforge_stall"));
            w.store.upsertMeta(till.withOwner(com.pintland.econ.treasury.EconomyRecords.OwnerType.PLAYER, "someone"));

            SupplyService.Audit a = w.supply.audit();
            assertEquals(1_234_00, a.fx());
            assertEquals(a.tills(), a.playerTills(), "the only till is player-owned");
            assertEquals(0, a.drift(), "a new kind is counted, not mistaken for a leak");
            assertEquals(a.m2(), a.players() + a.accounts());
            assertNull(w.violation(true));
        }
        report(10).append("- **Account kinds**: exchange-booth (`fx:`) money and player-owned tills are counted in the "
                + "supply in their own buckets. Adding a kind doesn't register as a leak. ✅\n");
    }

    // ---- other plugins paying through Vault ----------------------------------------------

    @Test
    void otherPluginsPayFromTheReserveAndAreRefusedWhenItsEmpty() throws Exception {
        UUID p = UUID.randomUUID();
        try (ClosedWorld w = world("dice", Map.of(p, 100_00L))) {
            w.caller = "Dice";
            assertTrue(w.guard.withdrawPlayer(ClosedWorld.player(p), 40).transactionSuccess(), "a bet");
            assertTrue(w.guard.depositPlayer(ClosedWorld.player(p), 90).transactionSuccess(), "a win");
            assertEquals(150_00, w.wallet.get(p));
            assertNull(w.violation(true));

            long reserve = w.treasury.accountBalance(TreasuryService.RESERVE).getAsLong();
            var huge = w.guard.depositPlayer(ClosedWorld.player(p), Money.toDouble(reserve + 1));
            assertFalse(huge.transactionSuccess(), "the reserve can't fund it, so the payout is refused");
            assertEquals(150_00, w.wallet.get(p));
            assertFalse(w.guard.depositPlayer(ClosedWorld.player(p), -50).transactionSuccess(), "negative deposit");
            assertFalse(w.guard.withdrawPlayer(ClosedWorld.player(p), -50).transactionSuccess(), "negative withdraw");
            assertNull(w.violation(true));
            var row = w.store.queryLedger(TreasuryService.RESERVE, "GUARD", "Dice", 0, 10, 0);
            assertFalse(row.isEmpty(), "the ledger names the plugin");
        }
        report(3).append("- **Other plugins (Dice, Denizen, SignShop...)**: a bet goes into the reserve and a win comes out of it, "
                + "both named in the ledger (\"via Dice\"). A payout the reserve can't cover is **refused**. Negative amounts "
                + "are refused. ✅\n");
    }

    @Test
    void failedProviderDepositRefundsTheCounterparty() throws Exception {
        UUID p = UUID.randomUUID();
        try (ClosedWorld w = world("refund", Map.of(p, 0L))) {
            long reserve = w.treasury.accountBalance(TreasuryService.RESERVE).getAsLong();
            w.providerRefusesDeposits = true;
            assertFalse(w.guard.depositPlayer(ClosedWorld.player(p), 10).transactionSuccess());
            assertEquals(reserve, w.treasury.accountBalance(TreasuryService.RESERVE).getAsLong(), "refunded");
            assertNull(w.violation(true));
        }
        report(4).append("- **Essentials refuses a deposit** (e.g. max-money): the reserve or till that was debited is "
                + "refunded. ✅\n");
    }

    @Test
    void fractionsOfACentNeverLeak() throws Exception {
        UUID p = UUID.randomUUID();
        try (ClosedWorld w = world("frac", Map.of(p, 10_00L))) {
            for (int i = 0; i < 500; i++) {
                w.guard.depositPlayer(ClosedWorld.player(p), 0.015);
                w.guard.withdrawPlayer(ClosedWorld.player(p), 0.011);
                assertNull(w.violation(false));
            }
            assertTrue(w.wallet.get(p) <= 10_00, "rounding never favours the player");
        }
        report(5).append("- **Fractions of a cent** (500 × pay 0.015 / charge 0.011): payouts round down and charges round up, "
                + "and the supply stays exact to the cent. ✅\n");
    }

    // ---- ESGUI edge cases ----------------------------------------------------------------

    @Test
    void esguiEdgeCasesCantCreateMoney() throws Exception {
        UUID p = UUID.randomUUID();
        RosterShop lane = shop("aleforge", "aleforge_lane", item("WHEAT", 4, 1.5), item("IRON_INGOT", 20, 6));
        try (ClosedWorld w = world("esgui", Map.of(p, 1_000_00L))) {
            w.openShops(List.of(lane));
            w.trade(p, lane, lane.items().get(0), 64, true, Esgui.NORMAL);
            w.trade(p, lane, lane.items().get(0), 10, false, Esgui.IGNORES_SET_PRICE);
            w.trade(p, lane, lane.items().get(0), 10, true, Esgui.IGNORES_SET_PRICE);
            assertNull(w.violation(true));

            // A trade sets the guard context and never finishes; next tick a casino pays the player.
            w.trade(p, lane, lane.items().get(0), 5, true, Esgui.ABORTS_WITHOUT_POST);
            long till = w.treasury.accountBalance(TreasuryService.tillId("aleforge_lane")).getAsLong();
            w.tick++;
            w.guard.depositPlayer(ClosedWorld.player(p), 7);
            assertEquals(till, w.treasury.accountBalance(TreasuryService.tillId("aleforge_lane")).getAsLong(),
                    "the casino win came from the reserve, not the shop's till");
            assertNull(w.violation(true));

            // A section without a till can't trade at all.
            RosterShop ghost = shop("aleforge", "aleforge_ghost", item("STONE", 1, 0.5));
            assertNotNull(w.trade(p, ghost, ghost.items().get(0), 1, true, Esgui.NORMAL).refusal());
        }
        report(6).append("- **ESGUI edge cases**: ignoring our tax price, a trade that never finishes (its till link "
                + "expires at the end of the tick, so a later casino win can't be charged to the shop), and a shop with no "
                + "till (refused). No money created in any case. ✅\n");
    }

    // ---- leaks outside Vault -------------------------------------------------------------

    @Test
    void auditorDetectsAndAbsorbsLeaks() throws Exception {
        UUID p = UUID.randomUUID();
        try (ClosedWorld w = world("leak", Map.of(p, 0L))) {
            w.wallet.merge(p, 500_00L, Long::sum); // /eco give 500, bypassing Vault
            SupplyService.Audit a = w.supply.audit();
            assertEquals(500_00, a.drift());
            assertEquals(0, w.supply.correctLeak(a));
            assertEquals(0, w.supply.audit().drift());
            assertNull(w.violation(true));

            w.wallet.merge(p, -200_00L, Long::sum); // /eco take 200
            SupplyService.Audit b = w.supply.audit();
            assertEquals(-200_00, b.drift());
            w.supply.correctLeak(b);
            assertNull(w.violation(true));
        }
        report(7).append("- **Leaks outside Vault** (`/eco give 500`, `/eco take 200`): the auditor finds the exact drift, and "
                + "the reserve absorbs it, so the supply is fixed again by the next audit. ✅\n");
    }

    @Test
    void deliberateMintAndBurnMoveTheFixedTotal() throws Exception {
        try (ClosedWorld w = world("mint", Map.of())) {
            long m2 = w.supply.m2();
            w.supply.mint(TreasuryService.RESERVE, 5_000_00, "outside influx (Vodkonian gold)", "GM");
            assertEquals(m2 + 5_000_00, w.supply.m2());
            assertTrue(w.supply.burn("aleforge", 999_999_00, "x", "GM").isEmpty(), "can't burn more than exists");
            w.supply.burn("aleforge", 1_000_00, "fire in the treasury", "GM");
            assertEquals(m2 + 4_000_00, w.supply.m2());
            assertNull(w.violation(true));
        }
        report(8).append("- **Deliberate monetary policy**: `supply mint`/`burn` are the only things that change the total. "
                + "They're logged and can't burn money that isn't there. ✅\n");
    }

    // ---- everything at once ----------------------------------------------------------------

    @Test
    void fixedSupplyFuzz() throws Exception {
        Random r = new Random(1234);
        Map<UUID, Long> players = new HashMap<>();
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            UUID id = UUID.randomUUID();
            ids.add(id);
            players.put(id, (long) r.nextInt(500_00));
        }
        List<RosterShop> market = EconomySimulationTest.market();
        int violations = 0;
        String first = null;
        try (ClosedWorld w = world("fuzz", players)) {
            w.openShops(market);
            long m2 = w.supply.m2();
            for (int step = 0; step < 40_000; step++) {
                UUID p = ids.get(r.nextInt(ids.size()));
                int a = r.nextInt(100);
                if (a < 70) {
                    RosterShop s = market.get(r.nextInt(market.size()));
                    RosterItem it = s.items().get(r.nextInt(s.items().size()));
                    Esgui how = r.nextInt(100) < 5 ? Esgui.values()[1 + r.nextInt(2)] : Esgui.NORMAL;
                    w.trade(p, s, it, 1 + r.nextInt(64), r.nextBoolean(), how);
                } else if (a < 85) {
                    w.caller = List.of("Dice", "Denizen", "SignShop", "PlayerVaults").get(r.nextInt(4));
                    if (r.nextBoolean()) {
                        w.guard.depositPlayer(ClosedWorld.player(p), r.nextInt(5_000) / 100.0);
                    } else {
                        w.guard.withdrawPlayer(ClosedWorld.player(p), r.nextInt(5_000) / 100.0);
                    }
                } else if (a < 90) {
                    w.tills.sweep(market);
                } else {
                    UUID q = ids.get(r.nextInt(ids.size()));
                    w.guard.withdrawPlayer(ClosedWorld.player(p), 5); // a player-to-player chest shop sale
                    w.guard.depositPlayer(ClosedWorld.player(q), 5);
                }
                w.tick++;
                String v = w.violation(step % 4_000 == 0);
                if (v != null) {
                    violations++;
                    if (first == null) {
                        first = "step " + step + ": " + v;
                    }
                }
            }
            assertNull(first);
            assertEquals(m2, w.supply.m2());
            assertNull(w.violation(true));
            long tillsTotal = 0;
            for (RosterShop s : market) {
                tillsTotal += w.treasury.accountBalance(TreasuryService.tillId(s.section())).getAsLong();
            }
            report(9).append("\n### Fuzz: 40,000 random actions, fixed supply\n\n30 players trading at 4 shops (5% of trades with "
                    + "ESGUI misbehaving), Dice/Denizen/SignShop/PlayerVaults paying and charging through the guard, "
                    + "player-to-player sales, and till sweeps. Strict check after **every** action: players + accounts "
                    + "= the fixed supply.\n\n| Fixed supply | Violations | Players end | Tills end | Reserve end | Trades |\n"
                    + "|---|---|---|---|---|---|\n| " + Money.format(m2) + " | " + violations + " | "
                    + Money.format(w.playersTotal()) + " | " + Money.format(tillsTotal) + " | "
                    + Money.format(w.treasury.accountBalance(TreasuryService.RESERVE).getAsLong()) + " | "
                    + w.stats.getOrDefault("trades.ok", 0L) + " ok, " + w.stats.getOrDefault("trades.failed", 0L)
                    + " failed, " + w.stats.entrySet().stream().filter(e -> e.getKey().startsWith("refused"))
                    .mapToLong(Map.Entry::getValue).sum() + " refused by tills |\n");
        }
    }

    @AfterAll
    static void writeReport() throws Exception {
        Path out = Path.of("build/reports/fixed-supply-simulation.md");
        Files.createDirectories(out.getParent());
        StringBuilder all = new StringBuilder("# Fixed money supply simulation (Phase A)\n\n");
        PARTS.values().forEach(all::append);
        Files.writeString(out, all.toString());
    }
}
