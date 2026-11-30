package com.pintland.econ.sim;

import com.pintland.econ.money.Money;
import com.pintland.econ.pshop.PlayerShopService;
import com.pintland.econ.pshop.PlayerShopSettings;
import com.pintland.econ.pshop.PlayerShopStore;
import com.pintland.econ.pshop.PlayerShopStore.Lot;
import com.pintland.econ.pshop.PlayerShopStore.LotStatus;
import com.pintland.econ.pshop.PlayerShopStore.Shop;
import com.pintland.econ.pshop.PlayerShopStore.ShopStatus;
import com.pintland.econ.tax.TaxPolicy;
import com.pintland.econ.treasury.EconomyRecords;
import com.pintland.econ.treasury.SqliteTreasuryStore;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tier 3b Part 5: player-owned shops on the strict fixed-supply world. After every action the
 * money supply is exact, and every stocked item is in a chest, a pocket or escrow.
 * Report: build/reports/player-shop-simulation.md
 */
class PlayerShopSimulationTest {

    static final StringBuilder REPORT = new StringBuilder();
    static final long DAY = 86_400_000L;
    static final TaxPolicy TAX = new TaxPolicy(true, 0.05, Map.of("roto_kaiishi", 0.0), Map.of(), true,
            new TaxPolicy.Property(true, 7), new TaxPolicy.Licence(true, 30, 0, Map.of("roto_kaiishi", 250_00L)));

    @TempDir
    Path dir;

    private ClosedWorld world(String name, Map<UUID, Long> players) throws Exception {
        ClosedWorld w = new ClosedWorld(Files.createTempDirectory(dir, name), FixedSupplySimulationTest.ROUND,
                100_000_00, 10_000_00, players);
        w.enablePlayerShops(PlayerShopSettings.DEFAULTS, TAX, FixedSupplySimulationTest.ROUND);
        w.ambient.put("aleforge|WHEAT", 4_00L);
        return w;
    }

    private static void lot(ClosedWorld w, String id, String town, long price, long rent) throws Exception {
        w.store.putLot(new Lot(id, town, "world", "pintecon_lot_" + id, true, price, rent, LotStatus.FOR_SALE, null, null, 0, null));
    }

    private static Shop shopOf(ClosedWorld w, UUID owner) throws Exception {
        return w.store.shops(false).stream().filter(s -> s.owner().equals(owner.toString())).findFirst().orElseThrow();
    }

    private static byte[] item(String mat) {
        return mat.getBytes(StandardCharsets.UTF_8);
    }

    private static void ok(ClosedWorld w) throws Exception {
        assertNull(w.violation(true));
    }

    @Test
    void buyingALotPaysTheTownPriceRentAndLicence() throws Exception {
        UUID a = UUID.randomUUID();
        UUID r = UUID.randomUUID();
        try (ClosedWorld w = world("buy", Map.of(a, 2_000_00L, r, 2_000_00L))) {
            lot(w, "ale1", "aleforge", 1_000_00, 50_00);
            lot(w, "ale2", "aleforge", 1_000_00, 50_00);
            lot(w, "roto1", "roto_kaiishi", 500_00, 20_00);
            long ale0 = w.treasury.getBalance("aleforge").getAsLong();
            assertTrue(w.shops.buyLot(ClosedWorld.player(a), "A", "ale1").ok());
            assertEquals(2_000_00 - 1_050_00, w.wallet.get(a), "price + first week's rent");
            assertEquals(ale0 + 1_050_00, w.treasury.getBalance("aleforge").getAsLong());
            assertTrue(w.shopWorld.members.get("ale1").contains(a), "owner can build in the lot");
            assertFalse(w.shops.buyLot(ClosedWorld.player(a), "A", "ale2").ok(), "one lot per player by default");
            assertFalse(w.shops.buyLot(ClosedWorld.player(r), "R", "ale1").ok(), "already sold");

            assertTrue(w.shops.buyLot(ClosedWorld.player(r), "R", "roto1").ok());
            assertEquals(2_000_00 - 500_00 - 20_00 - 250_00, w.wallet.get(r), "Roto adds its flat licence");
            Shop s = shopOf(w, r);
            assertEquals(EconomyRecords.OwnerType.PLAYER, w.store.meta(s.till()).ownerType(), "counted as a player till");
            ok(w);
        }
    }

    @Test
    void salesPayTheTillMinusTaxAndOnlyWhileStaffed() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID buyer = UUID.randomUUID();
        try (ClosedWorld w = world("sale", Map.of(owner, 2_000_00L, buyer, 1_000_00L))) {
            lot(w, "ale1", "aleforge", 1_000_00, 50_00);
            w.shops.buyLot(ClosedWorld.player(owner), "Owner", "ale1");
            Shop s = shopOf(w, owner);
            assertTrue(w.shops.addListing(s, item("WHEAT"), "WHEAT", false, 10, 50_00).ok());
            long listing = w.store.listings(s.id()).get(0).id();
            w.shopWorld.chests.put(s.id(), new HashMap<>(Map.of("WHEAT", 100)));

            assertFalse(w.shopBuy(buyer, s.id(), listing, 1).ok(), "owner offline, no clerk: closed");
            w.shopWorld.online.add(owner);
            assertFalse(w.shopBuy(owner, s.id(), listing, 1).ok(), "no buying from your own shop");

            long town0 = w.treasury.getBalance("aleforge").getAsLong();
            PlayerShopService.Sale sale = w.shopBuy(buyer, s.id(), listing, 2);
            assertTrue(sale.ok(), sale.message());
            assertEquals(100_00, sale.price());
            assertEquals(5_00, sale.tax());
            assertEquals(1_000_00 - 100_00, w.wallet.get(buyer));
            assertEquals(20, w.inventory.get(buyer).get("WHEAT"));
            assertEquals(80, w.shopWorld.chests.get(s.id()).get("WHEAT"));
            assertEquals(95_00, w.treasury.accountBalance(s.till()).getAsLong(), "net of tax");
            assertEquals(town0 + 5_00, w.treasury.getBalance("aleforge").getAsLong());
            assertFalse(w.shopBuy(buyer, s.id(), listing, 9).ok(), "only 8 lots left");
            ok(w);

            // A paid clerk keeps the shop open while the owner is away.
            w.shopWorld.online.remove(owner);
            assertTrue(w.shops.chargeClerk(s).ok());
            w.shops.setClerk(s, 77);
            s = shopOf(w, owner);
            assertTrue(w.shopBuy(buyer, s.id(), listing, 1).ok(), "clerk on duty");
            w.now += 3 * DAY; // wages stop being paid
            assertNotNull(w.shops.closedReason(s));
            w.shops.tick();
            assertTrue(w.shopWorld.events.contains("dismiss 77"), "an unpaid clerk quits");
            assertEquals(-1, shopOf(w, owner).npcId());
            ok(w);

            var t = w.shops.totals(shopOf(w, owner), 7);
            assertEquals(2, t.sales());
            assertEquals(150_00, t.revenue());
        }
        REPORT.append("- **Sales**: the customer pays the shop's till; the town's tax goes to the town; the shop only trades "
                + "while its owner is online or a paid clerk is on duty; owners can't buy from themselves. ✅\n");
    }

    @Test
    void pricesStayInsideTheTownGuideline() throws Exception {
        UUID owner = UUID.randomUUID();
        try (ClosedWorld w = world("guard", Map.of(owner, 2_000_00L))) {
            lot(w, "ale1", "aleforge", 1_000_00, 50_00);
            w.shops.buyLot(ClosedWorld.player(owner), "O", "ale1");
            Shop s = shopOf(w, owner);
            // Aleforge sells wheat at 4.00: allowed 2.00-12.00 per item.
            assertFalse(w.shops.addListing(s, item("WHEAT"), "WHEAT", false, 10, 10_00).ok(), "1.00 each is too cheap");
            assertFalse(w.shops.addListing(s, item("WHEAT"), "WHEAT", false, 10, 130_00).ok(), "13.00 each is too dear");
            assertTrue(w.shops.addListing(s, item("WHEAT"), "WHEAT", false, 10, 20_00).ok());
            assertTrue(w.shops.addListing(s, item("WHEAT"), "WHEAT", true, 1, 999_00).ok(), "a custom item is exempt");
            assertTrue(w.shops.addListing(s, item("ELYTRA"), "ELYTRA", false, 1, 5_000_00).ok(), "no town price: no guideline");
            w.shopSettings = new PlayerShopSettings(true, 1, 3, 30, 0.1, true, 100_00, 0.5, 3.0, false,
                    Map.of("ELYTRA", new long[]{100_00, 300_00}), 20_00, 1440, 24, 20, 2_000_00);
            assertFalse(w.shops.addListing(s, item("ELYTRA"), "ELYTRA", false, 1, 5_000_00).ok(), "override applies");
        }
    }

    @Test
    void unpaidRentRepossessesTheShopAndEscrowsTheStock() throws Exception {
        UUID owner = UUID.randomUUID();
        try (ClosedWorld w = world("rent", Map.of(owner, 1_070_00L))) {
            lot(w, "ale1", "aleforge", 1_000_00, 50_00);
            w.shops.buyLot(ClosedWorld.player(owner), "O", "ale1");
            Shop s = shopOf(w, owner);
            w.shopWorld.online.add(owner);
            w.shopWorld.chests.put(s.id(), new HashMap<>(Map.of("WHEAT", 64, "BREAD", 10)));
            assertEquals(20_00, w.wallet.get(owner));

            w.now += 7 * DAY + 1; // rent due; wallet 20 < 50
            w.shops.tick();
            assertTrue(w.shopWorld.events.stream().anyMatch(e -> e.contains("overdue")), "owner warned");
            assertEquals(ShopStatus.OPEN, shopOf(w, owner).status(), "still in grace");
            ok(w);

            w.now += 4 * DAY; // past 3 days' grace
            w.shops.tick();
            Shop ended = w.store.shop(s.id());
            assertEquals(ShopStatus.ENDED, ended.status());
            assertEquals(LotStatus.FOR_SALE, w.store.lot("ale1").status(), "the lot is back with the town");
            assertFalse(w.shopWorld.members.get("ale1").contains(owner));
            assertEquals(74, w.store.escrow(owner.toString()).stream().mapToInt(PlayerShopStore.Escrow::qty).sum(),
                    "every item held for the owner");
            assertTrue(w.alerts.contains("SHOP-BANKRUPT " + s.id() + " reverted=true"));
            var meta = w.store.meta(s.till());
            assertEquals(EconomyRecords.OwnerType.TOWN, meta.ownerType());
            assertEquals(EconomyRecords.Status.BANKRUPT, meta.status());
            ok(w);
        }
        REPORT.append("- **Repossession**: rent unpaid past the grace period makes the shop BANKRUPT; the lot returns to the "
                + "town, the owner loses build rights and every item in the shop's chests is escrowed, none deleted. ✅\n");
    }

    @Test
    void rentComesFromTheTillFirstThenTheWallet() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID buyer = UUID.randomUUID();
        try (ClosedWorld w = world("rent2", Map.of(owner, 1_100_00L, buyer, 500_00L))) {
            lot(w, "ale1", "aleforge", 1_000_00, 50_00);
            w.shops.buyLot(ClosedWorld.player(owner), "O", "ale1");
            Shop s = shopOf(w, owner);
            w.shops.addListing(s, item("WHEAT"), "WHEAT", false, 10, 40_00);
            w.shopWorld.chests.put(s.id(), new HashMap<>(Map.of("WHEAT", 10)));
            w.shopWorld.online.add(owner);
            w.shopSettings = new PlayerShopSettings(true, 1, 3, 30, 0.1, false, 100_00, 0.5, 3.0, false, Map.of(), 20_00,
                    1440, 24, 20, 2_000_00); // no auto-collect
            assertTrue(w.shopBuy(buyer, s.id(), w.store.listings(s.id()).get(0).id(), 1).ok());
            assertEquals(38_00, w.treasury.accountBalance(s.till()).getAsLong());
            w.now += 7 * DAY + 1;
            w.shops.tick();
            assertEquals(0, w.treasury.accountBalance(s.till()).getAsLong(), "till spent first");
            assertEquals(50_00 - 12_00, w.wallet.get(owner), "wallet covered the 12.00 short");
            assertTrue(w.store.lot("ale1").rentPaidUntil() > w.now);
            ok(w);
        }
    }

    @Test
    void transfersChargeTheNewOwnerAndPayOutTheOld() throws Exception {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();
        try (ClosedWorld w = world("transfer", Map.of(a, 2_000_00L, b, 2_000_00L, c, 1_000_00L))) {
            lot(w, "ale1", "aleforge", 1_000_00, 50_00);
            w.shops.buyLot(ClosedWorld.player(a), "A", "ale1");
            Shop s = shopOf(w, a);
            w.shops.addListing(s, item("WHEAT"), "WHEAT", false, 1, 4_00);
            w.shopWorld.chests.put(s.id(), new HashMap<>(Map.of("WHEAT", 50)));
            w.shopWorld.online.add(a);
            w.shopSettings = new PlayerShopSettings(true, 1, 3, 30, 0.1, false, 100_00, 0.5, 3.0, false, Map.of(), 20_00,
                    1440, 24, 20, 2_000_00);
            w.shopBuy(c, s.id(), w.store.listings(s.id()).get(0).id(), 10);
            w.shops.chargeClerk(s);
            w.shops.setClerk(s, 5);
            long aWallet = w.wallet.get(a);
            long till = w.treasury.accountBalance(s.till()).getAsLong();
            assertTrue(w.shops.offer(shopOf(w, a), b).ok());
            var r = w.shops.accept(ClosedWorld.player(b), "B");
            assertTrue(r.ok(), r.message());
            assertEquals(aWallet + till, w.wallet.get(a), "old owner gets the till");
            assertEquals(2_000_00 - 100_00, w.wallet.get(b), "10% transfer fee");
            assertEquals(b.toString(), w.store.lot("ale1").owner());
            assertTrue(w.shopWorld.members.get("ale1").contains(b));
            assertFalse(w.shopWorld.members.get("ale1").contains(a));
            assertTrue(w.shopWorld.events.contains("reassign 5 " + b), "the clerk now bills the new owner");
            assertFalse(w.shops.accept(ClosedWorld.player(b), "B").ok(), "offers are single-use");
            ok(w);
        }
    }

    @Test
    void failuresRefundAndNothingIsLost() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID buyer = UUID.randomUUID();
        try (ClosedWorld w = world("fail", Map.of(owner, 2_000_00L, buyer, 500_00L))) {
            lot(w, "ale1", "aleforge", 1_000_00, 50_00);
            w.shops.buyLot(ClosedWorld.player(owner), "O", "ale1");
            Shop s = shopOf(w, owner);
            w.shops.addListing(s, item("WHEAT"), "WHEAT", false, 1, 4_00);
            long listing = w.store.listings(s.id()).get(0).id();
            w.shopWorld.chests.put(s.id(), new HashMap<>(Map.of("WHEAT", 20)));
            w.shopWorld.online.add(owner);

            w.shopWorld.stockVanishes = true; // the chest changes between the count and the take
            assertFalse(w.shopBuy(buyer, s.id(), listing, 5).ok());
            assertEquals(500_00, w.wallet.get(buyer), "refunded");
            w.shopWorld.stockVanishes = false;
            w.handsFull = true;
            assertFalse(w.shopBuy(buyer, s.id(), listing, 5).ok());
            w.handsFull = false;
            assertTrue(w.shopBuy(buyer, s.id(), listing, 5).ok());
            ok(w);

            // Vault refuses to pay the owner when the shop ends: the cash waits in escrow.
            w.providerRefusesDeposits = true;
            long till = w.treasury.accountBalance(s.till()).getAsLong();
            assertTrue(w.shops.end(shopOf(w, owner), "test", false, "GM").ok());
            assertEquals(till, w.treasury.accountBalance(PlayerShopService.cashEscrow(owner)).getAsLong());
            ok(w);
            w.providerRefusesDeposits = false;
            long before = w.wallet.get(owner);
            assertEquals(till, w.shops.claimCash(ClosedWorld.player(owner)));
            assertEquals(before + till, w.wallet.get(owner));
            ok(w);
        }
        REPORT.append("- **Failure injection**: stock vanishing mid-purchase refunds the customer; a full inventory refuses "
                + "before any charge; when Vault refuses to pay a closing shop's owner, the cash waits in an escrow "
                + "account (counted in the supply) until they claim it. ✅\n");
    }

    @Test
    void abandonedShopsEndWithoutBankruptcy() throws Exception {
        UUID owner = UUID.randomUUID();
        try (ClosedWorld w = world("abandon", Map.of(owner, 5_000_00L))) {
            lot(w, "ale1", "aleforge", 1_000_00, 0);
            w.shops.buyLot(ClosedWorld.player(owner), "O", "ale1");
            w.shopWorld.seen.put(owner, w.now);
            w.now += 31 * DAY;
            assertEquals(1, w.shops.tick().size());
            assertTrue(w.alerts.stream().noneMatch(a -> a.startsWith("SHOP-BANKRUPT")), "abandonment isn't bankruptcy");
            assertEquals(LotStatus.FOR_SALE, w.store.lot("ale1").status());
            ok(w);
        }
    }

    @Test
    void washTradingIsFlaggedNotBlocked() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID friend = UUID.randomUUID();
        try (ClosedWorld w = world("wash", Map.of(owner, 2_000_00L, friend, 5_000_00L))) {
            lot(w, "ale1", "aleforge", 1_000_00, 50_00);
            w.shops.buyLot(ClosedWorld.player(owner), "O", "ale1");
            Shop s = shopOf(w, owner);
            w.shops.addListing(s, item("WHEAT"), "WHEAT", false, 1, 4_00);
            w.shopWorld.chests.put(s.id(), new HashMap<>(Map.of("WHEAT", 1_000)));
            w.shopWorld.online.add(owner);
            long listing = w.store.listings(s.id()).get(0).id();
            for (int i = 0; i < 25; i++) {
                assertTrue(w.shopBuy(friend, s.id(), listing, 1).ok());
            }
            assertEquals(1, w.alerts.stream().filter(a -> a.contains("Possible wash trading")).count(), "flagged once");
        }
    }

    @Test
    void fuzzConservesMoneyAndItems() throws Exception {
        Map<UUID, Long> players = new HashMap<>();
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            UUID id = UUID.randomUUID();
            ids.add(id);
            players.put(id, 3_000_00L);
        }
        Random r = new Random(11);
        int actions = 15_000;
        int sales = 0;
        Map<String, Integer> refusals = new java.util.TreeMap<>();
        try (ClosedWorld w = world("fuzz", players)) {
            List<String> mats = List.of("WHEAT", "BREAD", "IRON_INGOT");
            for (UUID id : ids) {
                mats.forEach(m -> w.inventory.get(id).put(m, 200));
                w.shopWorld.online.add(id); // most of the time owners are around, so shops trade
            }
            long itemsStart = 8L * 3 * 200;
            for (int i = 0; i < 4; i++) {
                lot(w, "lot" + i, i % 2 == 0 ? "aleforge" : "roto_kaiishi", 100_00 + r.nextInt(200_00), r.nextInt(20_00));
            }
            for (int i = 0; i < actions; i++) {
                UUID p = ids.get(r.nextInt(ids.size()));
                int roll = r.nextInt(100);
                List<Shop> live = w.store.shops(false);
                Shop s = live.isEmpty() ? null : live.get(r.nextInt(live.size()));
                if (roll < 5 || live.size() < 2) {
                    w.shops.buyLot(ClosedWorld.player(p), "p", "lot" + r.nextInt(4));
                } else if (roll < 15 && s != null) {
                    String m = mats.get(r.nextInt(mats.size()));
                    w.shops.addListing(s, item(m), m, r.nextBoolean(), 1 + r.nextInt(8), 1_00 + r.nextInt(60_00));
                } else if (roll < 30 && s != null) {
                    // owner restocks from their own inventory
                    UUID owner = UUID.fromString(s.owner());
                    var listed = w.store.listings(s.id());
                    String m = listed.isEmpty() ? mats.get(r.nextInt(mats.size())) : listed.get(r.nextInt(listed.size())).material();
                    int n = Math.min(w.inventory.get(owner).getOrDefault(m, 0), r.nextInt(60));
                    w.inventory.get(owner).merge(m, -n, Integer::sum);
                    w.shopWorld.chests.computeIfAbsent(s.id(), k -> new HashMap<>()).merge(m, n, Integer::sum);
                } else if (roll < 70 && s != null) {
                    var ls = w.store.listings(s.id());
                    if (!ls.isEmpty()) {
                        var sale = w.shopBuy(p, s.id(), ls.get(r.nextInt(ls.size())).id(), 1 + r.nextInt(5));
                        sales += sale.ok() ? 1 : 0;
                        refusals.merge(sale.ok() ? "ok" : sale.message().replaceAll("[0-9.,]+", "#"), 1, Integer::sum);
                    }
                } else if (roll < 75 && s != null) {
                    w.shops.collect(s, r.nextInt(3) == 0 ? 0 : r.nextInt(200_00));
                } else if (roll < 80) {
                    w.now += r.nextInt(12) * 3_600_000L + r.nextInt(3_600_000); // ~6 months over the run
                    w.shops.tick();
                } else if (roll < 84) {
                    if (r.nextInt(4) != 0) {
                        w.shopWorld.online.add(p);
                    } else {
                        w.shopWorld.online.remove(p);
                        w.shopWorld.seen.put(p, w.now);
                    }
                } else if (roll < 86 && s != null) {
                    if (w.shops.chargeClerk(s).ok()) {
                        w.shops.setClerk(s, 1000 + i);
                    }
                } else if (roll < 88 && s != null) {
                    UUID to = ids.get(r.nextInt(ids.size()));
                    w.shops.offer(s, to);
                    w.shops.accept(ClosedWorld.player(to), "t");
                } else if (roll < 89 && s != null) {
                    w.shops.end(s, "fuzz", r.nextBoolean(), "GM");
                } else if (roll < 91) {
                    w.providerRefusesDeposits = !w.providerRefusesDeposits;
                } else if (roll < 93) {
                    w.shops.claimCash(ClosedWorld.player(p));
                }
                String v = w.violation(i % 500 == 0);
                if (v != null) {
                    throw new AssertionError("after action " + i + ": " + v);
                }
                long items = 0;
                for (var inv : w.inventory.values()) {
                    for (String m : mats) {
                        items += inv.getOrDefault(m, 0);
                    }
                }
                for (var c : w.shopWorld.chests.values()) {
                    items += c.values().stream().mapToInt(Integer::intValue).sum();
                }
                for (UUID id : ids) {
                    items += w.store.escrow(id.toString()).stream().mapToInt(PlayerShopStore.Escrow::qty).sum();
                }
                assertEquals(itemsStart, items, "items after action " + i);
            }
            ok(w);
        }
        REPORT.append("- **Fuzz**: ").append(actions).append(" random actions (").append(sales).append(" sales) - lot "
                + "purchases, listings, restocks, sales, collections, rent/licence rounds across weeks, clerks, transfers, "
                + "closures, repossessions and payout failures. Money supply exact after every action; every item is in a "
                + "chest, a pocket or escrow. ✅\n").append("  - purchase outcomes: ").append(refusals).append("\n");
    }

    @Test
    void shopsSurviveARestart() throws Exception {
        Path db = Files.createTempDirectory(dir, "restart").resolve("x.db");
        SqliteTreasuryStore a = new SqliteTreasuryStore(db);
        a.open();
        a.putLot(new Lot("l1", "aleforge", "world", "r1", true, 100, 10, LotStatus.OWNED, "u", "l1-1", 99, null));
        a.putShop(new Shop("l1-1", "l1", "aleforge", "u", "U", "U's shop", ShopStatus.OPEN, 4, 1, 2, 0, null));
        long id = a.addListing(new PlayerShopStore.Listing(0, "l1-1", item("WHEAT"), "WHEAT", false, 3, 900, 5));
        a.addContainer(new PlayerShopStore.Container("l1-1", "world", 1, 64, 2));
        assertFalse(a.addContainer(new PlayerShopStore.Container("other", "world", 1, 64, 2)), "one shop per block");
        a.addEscrow("u", item("BREAD"), 7, "test", 3);
        a.close();
        SqliteTreasuryStore b = new SqliteTreasuryStore(db);
        b.open();
        try {
            assertEquals("l1-1", b.lot("l1").shop());
            assertEquals(4, b.shop("l1-1").npcId());
            assertEquals(id, b.listings("l1-1").get(0).id());
            assertEquals(1, b.containers().size());
            assertEquals(7, b.escrow("u").get(0).qty());
            assertEquals(1, b.shopCount("l1"));
        } finally {
            b.close();
        }
    }

    @AfterAll
    static void writeReport() throws Exception {
        Path out = Path.of("build/reports/player-shop-simulation.md");
        Files.createDirectories(out.getParent());
        Files.writeString(out, "# Player shop simulation (Tier 3b Part 5)\n\n" + REPORT);
    }
}
