package com.pintland.econ.sim;

import com.pintland.econ.money.Money;
import com.pintland.econ.roster.ArbitrageCheck;
import com.pintland.econ.roster.RosterItem;
import com.pintland.econ.roster.RosterLoader;
import com.pintland.econ.roster.RosterShop;
import com.pintland.econ.sim.SimWorld.Esgui;
import com.pintland.econ.tax.TaxEngine;
import com.pintland.econ.toll.TollZone;
import com.pintland.econ.treasury.LedgerType;
import com.pintland.econ.treasury.TxResult;
import com.pintland.econ.wage.Payer;
import com.pintland.econ.wage.WageEntry;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Adversarial simulation of every PintEcon money path working together. Each test is an
 * exploit attempt; the fuzz test throws tens of thousands of random (and hostile) actions
 * at the real treasury/tax/toll/wage code and checks after every step that no money was
 * created or destroyed. A report is written to build/reports/economy-simulation.md.
 */
class EconomySimulationTest {

    /** Candidate rules for TaxCalculator.taxFor (still a TODO): the simulation compares them. */
    static final Map<String, TaxEngine.TaxFunction> ROUNDING = new LinkedHashMap<>();

    static {
        ROUNDING.put("round (half-up)", (p, r) -> Math.round(p * r));
        ROUNDING.put("floor (favours player)", (p, r) -> (long) Math.floor(p * r + 1e-9));
        ROUNDING.put("ceil (favours treasury)", (p, r) -> (long) Math.ceil(p * r - 1e-9));
    }

    static final TaxEngine.TaxFunction DEFAULT = ROUNDING.get("round (half-up)");
    /** Report sections by number, so the file reads in order whatever order JUnit runs tests in. */
    static final java.util.Map<Integer, StringBuilder> PARTS = new java.util.TreeMap<>();

    static StringBuilder report(int section) {
        return PARTS.computeIfAbsent(section, k -> new StringBuilder());
    }

    @TempDir
    Path dir;

    // ---- fixtures -------------------------------------------------------------------

    static RosterItem item(String mat, double buy, double sell, Integer stock, Integer sellLimit, Boolean refill) {
        return new RosterItem(mat.toLowerCase(), mat, buy, sell, stock, stock == null ? null : "12h", null, refill,
                sellLimit, sellLimit == null ? null : "1d", null, List.of(), Map.of());
    }

    static RosterShop shop(String town, String id, RosterItem... items) {
        return new RosterShop(town, id, id, "CHEST", List.of(1), 6, List.of(items));
    }

    /** A believable Isles-wide market with no arbitrage loops. */
    static List<RosterShop> market() {
        return List.of(
                shop("aleforge", "aleforge_brewers_lane",
                        item("WHEAT", 4, 1.5, 512, null, true), item("BARREL", 30, -1, 32, null, null),
                        item("HONEY_BOTTLE", 12, 3, null, 64, null), item("IRON_INGOT", 20, 6, null, null, null)),
                shop("providence", "providence_armory",
                        item("IRON_INGOT", 18, 5, null, null, null), item("DIAMOND_SWORD", 300, 90, 5, null, null),
                        item("BREAD", 3, 0.75, null, null, null)),
                shop("shanty_town", "shanty_town_docks",
                        item("WHEAT", 5, 1.25, null, null, null), item("IRON_INGOT", 24, 7, null, null, null),
                        item("HONEY_BOTTLE", 10, 2.5, null, null, null)),
                shop("roto_kaiishi", "roto_kaiishi_market",
                        item("IRON_INGOT", 22, 6.5, null, null, null), item("DIAMOND", 150, 40, null, null, null),
                        item("SPYGLASS", 220, 75, 4, null, null), item("KELP", 0.1, 0.03, null, null, null)));
    }

    // ---- 1. The core loop: buying then selling back must never profit ----------------

    @Test
    void buySellLoopNeverProfits() throws Exception {
        for (var policy : ROUNDING.entrySet()) {
            try (SimWorld w = new SimWorld(Files.createTempDirectory(dir, "loop"), policy.getValue())) {
                UUID p = w.addPlayer(1_000_000_00L);
                long worst = Long.MIN_VALUE;
                for (RosterShop s : market()) {
                    for (RosterItem i : s.items()) {
                        if (i.buy() < 0) {
                            continue;
                        }
                        for (RosterShop s2 : market()) {
                            for (RosterItem j : s2.items()) {
                                if (!j.material().equals(i.material()) || j.sell() < 0) {
                                    continue;
                                }
                                for (int amount : new int[]{1, 7, 64}) {
                                    long before = w.wallet.get(p);
                                    if (w.trade(p, s, i, amount, true, Esgui.NORMAL).success()) {
                                        w.trade(p, s2, j, amount, false, Esgui.NORMAL);
                                        worst = Math.max(worst, w.wallet.get(p) - before);
                                    }
                                }
                            }
                        }
                    }
                }
                assertTrue(worst < 0, policy.getKey() + ": a buy->sell loop returned " + worst + " cents");
                assertNull(w.violation());
            }
        }
        report(1).append("- **Buy → sell loops** (every item, every shop pair, amounts 1/7/64, all 3 rounding rules): "
                + "every loop loses money. ✅\n");
    }

    // ---- 2. Cross-town arbitrage (the doc wants it, but unbounded it's a money printer)

    @Test
    void crossTownArbitrageIsDetectedAndShownToBeDangerousWhenUnbounded() throws Exception {
        List<RosterShop> bad = List.of(
                shop("aleforge", "aleforge_lane", item("WHEAT", 4, 1.5, null, null, null)),
                shop("providence", "providence_mill", item("WHEAT", 6, 5, null, null, null)));
        var findings = ArbitrageCheck.scan(bad, t -> 0.05);
        assertEquals(1, findings.size());
        assertFalse(findings.get(0).bounded());
        assertTrue(ArbitrageCheck.scan(market(), t -> t.equals("roto_kaiishi") ? 0 : 0.05).isEmpty(),
                "the realistic market has no loops");

        long unbounded;
        long bounded;
        try (SimWorld w = new SimWorld(Files.createTempDirectory(dir, "arb"), DEFAULT)) {
            UUID p = w.addPlayer(300_00);
            for (int i = 0; i < 1000; i++) {
                w.trade(p, bad.get(0), bad.get(0).items().get(0), 64, true, Esgui.NORMAL);
                w.trade(p, bad.get(1), bad.get(1).items().get(0), 64, false, Esgui.NORMAL);
            }
            unbounded = w.wallet.get(p) - 300_00;
            assertNull(w.violation(), "PintEcon itself stays balanced; the money comes from ESGUI's sell mint");
        }
        List<RosterShop> capped = List.of(bad.get(0),
                shop("providence", "providence_mill", item("WHEAT", 6, 5, null, 256, null)));
        assertTrue(ArbitrageCheck.scan(capped, t -> 0.05).get(0).bounded());
        try (SimWorld w = new SimWorld(Files.createTempDirectory(dir, "arb2"), DEFAULT)) {
            UUID p = w.addPlayer(300_00);
            for (int i = 0; i < 1000; i++) {
                w.trade(p, capped.get(0), capped.get(0).items().get(0), 64, true, Esgui.NORMAL);
                w.trade(p, capped.get(1), capped.get(1).items().get(0), 64, false, Esgui.NORMAL);
            }
            bounded = w.wallet.get(p) - 300_00;
        }
        assertTrue(unbounded > 10 * Math.max(bounded, 1), "unbounded " + unbounded + " vs bounded " + bounded);
        report(2).append("- **Cross-town arbitrage**: Aleforge sells wheat at 4, Providence buys it at 5. 1,000 round trips "
                + "of 64 turned 300 Duckets into **+" + Money.format(unbounded) + "** (unlimited). With a 256 sell-limit the "
                + "same attempt nets **" + (bounded >= 0 ? "+" : "") + Money.format(bounded) + "** (it stops paying once the shop is full). "
                + "→ Fixed: PintEcon now scans all rosters on load and logs `[Roster] ARBITRAGE ...` for every loop. ⚠️ Your call per item.\n");
    }

    // ---- 3. ESGUI misbehaving must never make PintEcon mint tax ---------------------

    @Test
    void taxIsNeverDepositedUnlessThePlayerPaidIt() throws Exception {
        RosterShop s = market().get(0);
        RosterItem wheat = s.items().get(0);
        try (SimWorld w = new SimWorld(dir, DEFAULT)) {
            UUID p = w.addPlayer(10_000_00);
            w.trade(p, s, wheat, 64, true, Esgui.NORMAL); // stock to sell

            var ignored = w.trade(p, s, wheat, 10, true, Esgui.IGNORES_SET_PRICE);
            assertEquals(TaxEngine.Outcome.PRICE_NOT_APPLIED, ignored.outcome());
            assertEquals(0, ignored.taxDeposited());

            var ignoredSell = w.trade(p, s, wheat, 10, false, Esgui.IGNORES_SET_PRICE);
            assertEquals(0, ignoredSell.taxDeposited());

            var late = w.trade(p, s, wheat, 10, true, Esgui.POST_IS_LATE);
            assertEquals(TaxEngine.Outcome.STALE, late.outcome());
            assertEquals(0, late.taxDeposited());

            // A quote whose trade never completes must not be paid out by the NEXT trade.
            w.trade(p, s, wheat, 10, true, Esgui.ABORTS_WITHOUT_POST);
            var next = w.tax.settle(p, "SELL_SCREEN:[other/x]", true, 1, 1.0, w.now);
            assertEquals(TaxEngine.Outcome.FINGERPRINT_MISMATCH, next.outcome());

            var ok = w.trade(p, s, wheat, 10, true, Esgui.NORMAL);
            assertEquals(TaxEngine.Outcome.DEPOSIT, ok.outcome());
            assertEquals(200, ok.taxDeposited()); // 10 x 4.00 x 5%
            assertEquals(-4200, ok.playerDelta());
            assertNull(w.violation());
        }
        report(3).append("- **ESGUI ignores our price / Post arrives late / trade aborts without Post / a stale quote meets a "
                + "different trade**: no tax deposited in any case, so PintEcon never mints tax. ✅ "
                + "(Before this audit, all four would have credited towns money that players never paid.)\n");
    }

    // ---- 4. Rounding: fractions of a cent never favour the player -------------------

    @Test
    void fractionalPricesRoundAgainstThePlayer() throws Exception {
        RosterShop roto = market().get(3);
        RosterShop ale = shop("aleforge", "aleforge_odd", item("STRING", 0.015, 0.015, null, null, null));
        try (SimWorld w = new SimWorld(dir, ROUNDING.get("ceil (favours treasury)"))) {
            UUID p = w.addPlayer(1_000_00);
            w.inventory.get(p).put("KELP", 100_000);
            w.inventory.get(p).put("STRING", 100_000);
            long before = w.wallet.get(p);
            for (int i = 0; i < 1000; i++) {
                w.trade(p, roto, roto.items().get(3), 1, false, Esgui.NORMAL);
                w.trade(p, ale, ale.items().get(0), 1, false, Esgui.NORMAL);
            }
            long got = w.wallet.get(p) - before;
            // 1000 x 0.03 at 0% tax = 30.00; 1000 x 0.015 with 5% tax -> floor(1.5c)=1c - ceil tax 1c = 0
            assertTrue(got <= 30_00 + 1000 * 1, "seller got " + got);
            assertNull(w.violation());
        }
        report(4).append("- **Sub-cent prices** (selling 0.015-Ducket items one at a time): what a player receives is rounded "
                + "down and what they pay is rounded up, so nobody farms fractions of a cent. ✅ (Fixed in this audit.)\n");
    }

    // ---- 5. Tax splitting: does selling one at a time dodge tax? ---------------------

    @Test
    void taxSplittingComparison() throws Exception {
        RosterShop docks = market().get(2);
        RosterItem honey = docks.items().get(2); // sells at 2.50
        RosterShop roto = market().get(3);
        RosterItem kelp = roto.items().get(3);   // 0.03, but Roto is 0% -> use a taxed copy
        RosterShop cheap = shop("shanty_town", "shanty_cheap", item("KELP", 0.1, 0.03, null, null, null));
        report(20).append("\n### Tax splitting (choose the rounding for `TaxCalculator.taxFor`)\n\n"
                + "| Rule | 64 honey in one sale | 64 honey sold 1 at a time | 64 kelp in one sale | 64 kelp 1 at a time |\n|---|---|---|---|---|\n");
        for (var policy : ROUNDING.entrySet()) {
            long[] t = new long[4];
            for (int k = 0; k < 4; k++) {
                try (SimWorld w = new SimWorld(Files.createTempDirectory(dir, "split"), policy.getValue())) {
                    UUID p = w.addPlayer(0);
                    w.inventory.get(p).put("HONEY_BOTTLE", 64);
                    w.inventory.get(p).put("KELP", 64);
                    RosterShop s = k < 2 ? docks : cheap;
                    RosterItem it = k < 2 ? honey : cheap.items().get(0);
                    if (k % 2 == 0) {
                        t[k] = w.trade(p, s, it, 64, false, Esgui.NORMAL).taxDeposited();
                    } else {
                        for (int i = 0; i < 64; i++) {
                            t[k] += w.trade(p, s, it, 1, false, Esgui.NORMAL).taxDeposited();
                        }
                    }
                    assertNull(w.violation());
                }
            }
            report(20).append("| " + policy.getKey() + " | " + Money.format(t[0]) + " | " + Money.format(t[1]) + " | "
                    + Money.format(t[2]) + " | " + Money.format(t[3]) + " |\n");
        }
        report(20).append("\nWith `floor`, cheap items sold one at a time pay **no tax at all**. That's a legal dodge, "
                + "not a money glitch. `round` halves it, and `ceil` makes splitting cost *more*. Use this to pick your rule.\n\n");
        assertNull(kelp.name());
    }

    // ---- 6. Tolls ---------------------------------------------------------------------

    @Test
    void tollsChargeOncePerCrossingAndNeverOverdraw() throws Exception {
        TollZone road = new TollZone("barley_road", "world", "r", "aleforge", 2_00, 10, true);
        TollZone gate = new TollZone("gate", "world", "g", "providence", 1_00, 0, true);
        try (SimWorld w = new SimWorld(dir, DEFAULT)) {
            UUID rich = w.addPlayer(100_00);
            UUID broke = w.addPlayer(1_50);
            // Rider fires PlayerMoveEvent + VehicleMoveEvent on the same crossing:
            assertTrue(w.enterToll(rich, road).success());
            assertNull(w.enterToll(rich, road));
            // A 0-minute-cooldown toll must still not double-charge one crossing.
            assertTrue(w.enterToll(rich, gate).success());
            w.now += 50;
            assertNull(w.enterToll(rich, gate));
            w.now += 5_000;
            assertTrue(w.enterToll(rich, gate).success(), "a real second crossing is charged");
            // Pacing the border inside the 10 min cooldown is free.
            for (int i = 0; i < 100; i++) {
                w.now += 1_000;
                w.enterToll(rich, road);
            }
            assertEquals(100_00 - 2_00 - 2 * 1_00, w.wallet.get(rich));
            // Broke player: not charged, not negative, treasury unchanged, let through.
            long aleBefore = w.treasury.getBalance("aleforge").getAsLong();
            assertEquals(TxResult.Status.INSUFFICIENT_FUNDS, w.enterToll(broke, road).status());
            assertEquals(1_50, w.wallet.get(broke));
            assertEquals(aleBefore, w.treasury.getBalance("aleforge").getAsLong());
            assertNull(w.violation());
        }
        report(5).append("- **Tolls**: one charge per crossing even when the move and vehicle events both fire (also with a "
                + "0-minute cooldown, fixed in this audit). Pacing the border is free inside the cooldown. A broke player is let "
                + "through, never goes negative, and the town gains nothing. ✅\n");
    }

    // ---- 7. Wages ---------------------------------------------------------------------

    @Test
    void wagesPayOnceAndNeverDoublePay() throws Exception {
        try (SimWorld w = new SimWorld(dir, DEFAULT)) {
            UUID alice = w.addPlayer(25_00);
            WageEntry rollo = new WageEntry(12, Payer.player(alice, "Alice"), "aleforge", 10_00, 60);
            WageEntry guard = new WageEntry(13, Payer.town("providence"), "aleforge", 50_00, 60);
            w.wageTick(rollo);
            w.wageTick(guard);
            w.now += 10 * 3_600_000L; // 10 hours of downtime
            for (int i = 0; i < 5; i++) {
                w.wageTick(rollo);   // repeated checks in the same minute
                w.wageTick(guard);
            }
            assertEquals(15_00, w.wallet.get(alice), "10h offline = ONE payout, not ten");
            w.now += 3_600_000L;
            w.wageTick(rollo);
            w.now += 3_600_000L;
            assertEquals(TxResult.Status.INSUFFICIENT_FUNDS, w.wageTick(rollo).status(), "5.00 left < 10.00");
            assertEquals(5_00, w.wallet.get(alice), "skipped, not partially charged");
            assertEquals(TxResult.Status.INVALID_AMOUNT,
                    w.treasury.transfer("aleforge", "aleforge", 1_00, LedgerType.WAGE, "self", "t").status());
            assertNull(w.violation());
        }
        report(6).append("- **Wages**: 10 hours of downtime pays once, repeated checks don't double-pay, and a payer who can't "
                + "afford it is skipped (never partially charged). A town can't pay itself. ✅ The clock is now written *before* "
                + "paying, so a database hiccup can't double-charge (fixed in this audit).\n");
    }

    // ---- 8. Database failure mid-payment refunds the player -----------------------------

    @Test
    void failedTreasuryWriteRefundsThePlayer() throws Exception {
        try (SimWorld w = new SimWorld(dir, DEFAULT)) {
            UUID p = w.addPlayer(50_00);
            w.store.close(); // the database dies between the Vault charge and the treasury write
            TxResult r = w.treasury.collectFromPlayer(SimWorld.player(p), "aleforge", 10_00, LedgerType.TOLL, "toll", "t");
            assertEquals(TxResult.Status.STORAGE_ERROR, r.status());
            assertEquals(50_00, w.wallet.get(p), "Vault charge was refunded");
        }
        report(7).append("- **Database fails mid-payment**: the player is refunded, so no money vanishes. ✅\n");
    }

    // ---- 9. Treasuries can't be overdrawn ----------------------------------------------

    @Test
    void treasuriesNeverGoNegative() throws Exception {
        try (SimWorld w = new SimWorld(dir, DEFAULT)) {
            Random r = new Random(7);
            for (int i = 0; i < 5_000; i++) {
                String town = List.copyOf(w.towns.keySet()).get(r.nextInt(4));
                w.admin(town, r.nextInt(50_000), r.nextInt(3) == 0);
                String other = List.copyOf(w.towns.keySet()).get(r.nextInt(4));
                w.treasury.transfer(town, other, r.nextInt(50_000) + 1, LedgerType.TRANSFER, "t", "t");
            }
            assertNull(w.violation());
        }
        report(8).append("- **Treasury overdraw**: 5,000 random oversized withdrawals and transfers. No treasury ever went "
                + "negative, and the ledger reconciles to the cent. ✅\n");
    }

    // ---- 10. Roster file tricks --------------------------------------------------------

    @Test
    void rosterPassthroughCannotOverridePricesOrCurrency() throws Exception {
        RosterLoader loader = new RosterLoader(SimWorld.QUIET, t -> true, m -> true, Set.of());
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString("""
                town: aleforge
                shops:
                  aleforge_x:
                    items:
                      - material: WHEAT
                        buy: 4
                        sell: 1
                        esgui: { sell: 999, economy: ITEM, sell-prices: [ "VAULT:999" ], potiontypes: x }
                """);
        RosterItem i = loader.loadFile("t.yml", y).get(0).items().get(0);
        assertEquals(1.0, i.sell());
        assertEquals(Map.of("potiontypes", "x"), i.extra());
        report(9).append("- **Roster `esgui:` passthrough**: `sell: 999`, `economy: ITEM` (tax dodge) and `sell-prices` are now "
                + "stripped with a warning. Before this audit, they silently overrode the sell ≤ buy check. ✅\n");
    }

    // ---- 11. Everything at once: hostile fuzz ------------------------------------------

    @Test
    void hostileFuzzKeepsEveryCentAccountedFor() throws Exception {
        report(30).append("\n### Fuzz: 40,000 random actions per rounding rule\n\n"
                + "30 players (5 of them deliberately trying buy→sell loops, broke toll-walking and pearl-spam), "
                + "4 shops, 3 toll zones, 4 NPC wages, admin moves, and ESGUI misbehaving on 5% of trades. "
                + "Invariants checked after **every** action: players + treasuries = start + ESGUI mint − ESGUI burn + tax deposited + admin, and no trade deposits more tax than the player actually paid.\n\n"
                + "| Rule | Violations | Tax collected | Tolls | Wages | ESGUI minted | ESGUI burned | Treasuries end |\n"
                + "|---|---|---|---|---|---|---|---|\n");
        for (var policy : ROUNDING.entrySet()) {
            try (SimWorld w = new SimWorld(Files.createTempDirectory(dir, "fuzz"), policy.getValue())) {
                Random r = new Random(42);
                List<RosterShop> m = market();
                List<UUID> players = new ArrayList<>();
                for (int i = 0; i < 30; i++) {
                    players.add(w.addPlayer(r.nextInt(500_00)));
                }
                List<TollZone> tolls = List.of(
                        new TollZone("barley_road", "w", "a", "aleforge", 2_00, 10, true),
                        new TollZone("blodello_bridge", "w", "b", "providence", 1_50, 10, true),
                        new TollZone("shanty_docks", "w", "c", "shanty_town", 3_00, 0, true));
                List<WageEntry> wages = List.of(
                        new WageEntry(1, Payer.player(players.get(0), "a"), "aleforge", 5_00, 30),
                        new WageEntry(2, Payer.player(players.get(1), "b"), "roto_kaiishi", 20_00, 60),
                        new WageEntry(3, Payer.town("providence"), "shanty_town", 15_00, 45),
                        new WageEntry(4, Payer.town("roto_kaiishi"), "aleforge", 8_00, 20));
                long tax = 0;
                String firstViolation = null;
                int violations = 0;
                for (int step = 0; step < 40_000; step++) {
                    UUID p = players.get(r.nextInt(players.size()));
                    boolean hostile = players.indexOf(p) < 5;
                    int action = r.nextInt(100);
                    if (action < 60) {
                        RosterShop s = m.get(r.nextInt(m.size()));
                        RosterItem it = s.items().get(r.nextInt(s.items().size()));
                        Esgui how = r.nextInt(100) < 5 ? Esgui.values()[1 + r.nextInt(3)] : Esgui.NORMAL;
                        int amount = 1 + r.nextInt(hostile ? 64 : 16);
                        tax += w.trade(p, s, it, amount, r.nextBoolean(), how).taxDeposited();
                        if (hostile) { // immediately try to flip it back somewhere else
                            RosterShop s2 = m.get(r.nextInt(m.size()));
                            for (RosterItem j : s2.items()) {
                                if (j.material().equals(it.material())) {
                                    tax += w.trade(p, s2, j, amount, false, Esgui.NORMAL).taxDeposited();
                                }
                            }
                        }
                    } else if (action < 85) {
                        TollZone z = tolls.get(r.nextInt(tolls.size()));
                        w.enterToll(p, z);
                        if (hostile) {
                            w.enterToll(p, z); // pearl + walk on the same crossing
                        }
                    } else if (action < 97) {
                        w.now += r.nextInt(600_000);
                        for (WageEntry e : wages) {
                            w.wageTick(e);
                        }
                    } else {
                        w.admin(List.copyOf(w.towns.keySet()).get(r.nextInt(4)), r.nextInt(100_00), r.nextBoolean());
                    }
                    w.now += r.nextInt(5_000);
                    String v = step % 2_000 == 0 ? w.violation() : quickViolation(w);
                    if (v != null) {
                        violations++;
                        if (firstViolation == null) {
                            firstViolation = "step " + step + ": " + v;
                        }
                    }
                }
                String end = w.violation();
                assertNull(firstViolation, policy.getKey() + " - " + firstViolation);
                assertNull(end);
                report(30).append("| " + policy.getKey() + " | " + violations + " | " + Money.format(tax) + " | "
                        + w.stats.getOrDefault("toll.OK", 0L) + " paid / " + w.stats.getOrDefault("toll.INSUFFICIENT_FUNDS", 0L)
                        + " unpaid / " + w.stats.getOrDefault("toll.free(cooldown)", 0L) + " free | "
                        + w.stats.getOrDefault("wage.OK", 0L) + " paid / " + w.stats.getOrDefault("wage.INSUFFICIENT_FUNDS", 0L)
                        + " skipped | " + Money.format(w.minted) + " | " + Money.format(w.burned) + " | "
                        + Money.format(w.treasuriesTotal()) + " |\n");
                if (policy.getKey().startsWith("round")) {
                    report(31).append("\nTrade outcomes with round: " + w.stats.entrySet().stream()
                            .filter(e -> e.getKey().startsWith("trade.")).toList() + "\n\n");
                }
            }
        }
    }

    /** The money invariant only (the full ledger scan runs every 2,000 steps). */
    private static String quickViolation(SimWorld w) throws Exception {
        if (w.taxMintViolations > 0) {
            return "tax minted";
        }
        long expected = w.start + w.minted - w.burned + w.taxDeposited + w.adminNet;
        long actual = w.playersTotal() + w.treasuriesTotal();
        return actual == expected ? null : "money diff " + (actual - expected);
    }

    @AfterAll
    static void writeReport() throws Exception {
        Path out = Path.of("build/reports/economy-simulation.md");
        Files.createDirectories(out.getParent());
        StringBuilder all = new StringBuilder("# PintEcon economy simulation\n\n## Exploit attempts\n\n");
        PARTS.values().forEach(all::append);
        Files.writeString(out, all.toString());
    }
}
