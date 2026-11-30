package com.pintland.econ.pshop;

import com.pintland.econ.health.AlertSink;
import com.pintland.econ.money.Money;
import com.pintland.econ.pshop.PlayerShopStore.DayStats;
import com.pintland.econ.pshop.PlayerShopStore.Listing;
import com.pintland.econ.pshop.PlayerShopStore.Lot;
import com.pintland.econ.pshop.PlayerShopStore.LotStatus;
import com.pintland.econ.pshop.PlayerShopStore.Shop;
import com.pintland.econ.pshop.PlayerShopStore.ShopStatus;
import com.pintland.econ.tax.TaxEngine;
import com.pintland.econ.tax.TaxPolicy;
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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * Player-owned shops (Tier 3b Part 5, option B: chest-backed). Money logic only; the world side
 * (WorldGuard membership, chests, NPCs, online status) comes through {@link World}, so the
 * simulation can drive it.
 *
 * Money, all transfers (nothing is minted):
 * <pre>
 *   buy a lot:     player --(price + first rent + first licence)--> shop till --> town   (LOT / RENT / LICENCE)
 *   a sale:        customer --price--> shop till, then till --tax--> town                (TRADE / TAX)
 *   rent/licence:  till --> town each period, in advance; if the till is short the owner's wallet tops it up first
 *   clerk wage:    owner --> town (the existing wage system)                              (WAGE)
 *   collect:       till --> owner                                                         (PAYOUT)
 *   shop ends:     till --> owner (or an escrow: account if Vault refuses)                (PAYOUT)
 * </pre>
 * A shop whose rent or licence is overdue past the grace period is repossessed: it is BANKRUPT, its
 * lot returns to the town, its stock is escrowed for the owner (never deleted).
 */
public final class PlayerShopService {

    /** The game world, as far as player shops need it. */
    public interface World {
        void grantLot(Lot lot, UUID owner);

        void revokeLot(Lot lot, UUID owner);

        /** Takes every item out of the shop's containers (loading chunks if needed); returns them serialized. */
        List<Escrowed> emptyContainers(Shop shop);

        void dismissClerk(int npcId);

        void reassignClerk(int npcId, UUID newOwner, String newOwnerName);

        boolean online(UUID player);

        /** Last time the player was seen online (now if online). */
        long lastSeen(UUID player);

        void tell(UUID player, String message);
    }

    public record Escrowed(byte[] item, int qty) {
    }

    /** A shop's stock in its containers. */
    public interface Stock {
        int count(Listing l);

        /** Removes exactly n matching items, or nothing and returns false. */
        boolean take(Listing l, int n);

        void putBack(Listing l, int n);
    }

    /** The customer's inventory. */
    public interface Hands {
        boolean canFit(Listing l, int n);

        void give(Listing l, int n);
    }

    public record Result(boolean ok, String message) {
        static Result ok(String m) {
            return new Result(true, m);
        }

        static Result no(String m) {
            return new Result(false, m);
        }
    }

    /** A completed (or refused) purchase. */
    public record Sale(boolean ok, String message, long price, long tax, int items) {
    }

    private record Offer(String shop, UUID to, long expires) {
    }

    private final TreasuryService treasury;
    private final TreasuryStore accounts;
    private final PlayerShopStore store;
    private final EconomyStateStore state;
    private final Supplier<PlayerShopSettings> settings;
    private final Supplier<TaxPolicy> tax;
    private final TaxEngine.TaxFunction taxFn;
    private final BiFunction<String, String, OptionalLong> ambientPrice;
    private final Function<UUID, OfflinePlayer> players;
    private final CalendarClock clock;
    private final AlertSink alerts;
    private final World world;
    private final Logger log;
    private final Map<UUID, Offer> offers = new HashMap<>();
    private final Set<String> warnedToday = new HashSet<>();
    private long warnedDay = -1;

    /**
     * @param ambientPrice (town, MATERIAL) -> the town's effective ambient buy price per item, if a town shop sells it
     */
    public PlayerShopService(TreasuryService treasury, TreasuryStore accounts, PlayerShopStore store, EconomyStateStore state,
                             Supplier<PlayerShopSettings> settings, Supplier<TaxPolicy> tax, TaxEngine.TaxFunction taxFn,
                             BiFunction<String, String, OptionalLong> ambientPrice, Function<UUID, OfflinePlayer> players,
                             CalendarClock clock, AlertSink alerts, World world, Logger log) {
        this.treasury = treasury;
        this.accounts = accounts;
        this.store = store;
        this.state = state;
        this.settings = settings;
        this.tax = tax;
        this.taxFn = taxFn;
        this.ambientPrice = ambientPrice;
        this.players = players;
        this.clock = clock;
        this.alerts = alerts;
        this.world = world;
        this.log = log;
    }

    // ---- lots -------------------------------------------------------------------------------

    /** What buying a lot costs up front: price + first rent period + first licence period. */
    public long upfront(Lot lot) {
        return lot.price() + rentDue(lot) + licenceDue(lot.town());
    }

    private long rentDue(Lot lot) {
        return tax.get().property().enabled() ? lot.rent() : 0;
    }

    private long licenceDue(String town) {
        return tax.get().licence().fee(town);
    }

    private long rentPeriod() {
        return tax.get().property().periodDays() * 86_400_000L;
    }

    private long licencePeriod() {
        return tax.get().licence().periodDays() * 86_400_000L;
    }

    public Result buyLot(OfflinePlayer buyer, String buyerName, String lotId) {
        if (!settings.get().enabled()) {
            return Result.no("Player shops are closed for now.");
        }
        try {
            Lot lot = store.lot(lotId);
            if (lot == null || lot.status() != LotStatus.FOR_SALE) {
                return Result.no("This lot isn't for sale.");
            }
            if (!treasury.isTown(lot.town())) {
                return Result.no("This lot's town isn't open for business.");
            }
            String uuid = buyer.getUniqueId().toString();
            long owned = store.lots().stream().filter(l -> uuid.equals(l.owner())).count();
            if (owned >= settings.get().maxLotsPerPlayer()) {
                return Result.no("You already own " + owned + " lot(s); the limit is " + settings.get().maxLotsPerPlayer() + ".");
            }
            long rent = rentDue(lot);
            long licence = licenceDue(lot.town());
            long total = lot.price() + rent + licence;
            String shopId = lot.id() + "-" + (store.shopCount(lot.id()) + 1);
            Shop shop = new Shop(shopId, lot.id(), lot.town(), uuid, buyerName, buyerName + "'s shop", ShopStatus.OPEN, -1,
                    clock.now(), licence > 0 ? clock.now() + licencePeriod() : 0, 0, null);
            accounts.ensureAccount(shop.till(), 0, "pshop");
            state.upsertMeta(new AccountMeta(shop.till(), Kind.TILL, lot.town(), OwnerType.PLAYER, uuid, Status.OK, clock.now(),
                    "player shop " + shopId));
            if (total > 0) {
                TxResult paid = treasury.collectFromPlayer(buyer, shop.till(), total, LedgerType.LOT,
                        "buys lot " + lot.id(), buyerName);
                if (!paid.success()) {
                    return Result.no("You need " + Money.format(total) + " Duckets (price " + Money.format(lot.price())
                            + (rent > 0 ? " + first rent " + Money.format(rent) : "") + (licence > 0 ? " + licence "
                            + Money.format(licence) : "") + ").");
                }
                pay(shop, lot.price(), LedgerType.LOT, "lot " + lot.id() + " sold");
                pay(shop, rent, LedgerType.RENT, "rent for lot " + lot.id());
                pay(shop, licence, LedgerType.LICENCE, "trading licence");
            }
            store.putShop(shop);
            store.putLot(lot.sold(uuid, shopId, rent > 0 ? clock.now() + rentPeriod() : 0));
            stats(shopId, 0, 0, 0, 0, rent, licence);
            world.grantLot(lot, buyer.getUniqueId());
            log.info("[PShop] LOT " + lot.id() + " bought by " + buyerName + " for " + Money.plain(total) + " -> shop " + shopId);
            alerts.alert(AlertLevel.INFO, shop.till(), buyerName + " bought lot " + lot.id() + " in " + lot.town()
                    + " for " + Money.format(lot.price()) + ".");
            return Result.ok("You own lot " + lot.id() + "! Paid " + Money.format(total) + ". Next: /pintshop chest (look at a "
                    + "chest), then hold an item and /pintshop sell <price>.");
        } catch (StorageException e) {
            log.severe("[PShop] buyLot failed: " + e.getMessage());
            return Result.no("Something went wrong; nothing was charged.");
        }
    }

    /** till -> town; the till always has it (callers fund it first). */
    private void pay(Shop shop, long amount, LedgerType type, String reason) {
        if (amount <= 0) {
            return;
        }
        TxResult r = treasury.move(shop.till(), shop.town(), amount, type, reason, "pshop");
        if (!r.success()) {
            log.warning("[PShop] Could not pass " + Money.plain(amount) + " " + type + " from " + shop.id() + " to "
                    + shop.town() + " (" + r.status() + "); it stays in the till.");
        }
    }

    /**
     * Charges a periodic cost to the town: from the till, topped up from the owner's wallet if the
     * till is short. Nothing moves unless the whole amount can be paid.
     */
    private boolean charge(Shop shop, long amount, LedgerType type, String reason) {
        if (amount <= 0) {
            return true;
        }
        long till = treasury.accountBalance(shop.till()).orElse(0);
        if (till < amount) {
            OfflinePlayer owner = players.apply(UUID.fromString(shop.owner()));
            TxResult top = treasury.collectFromPlayer(owner, shop.till(), amount - till, type, "covers " + reason, "pshop");
            if (!top.success()) {
                return false;
            }
        }
        return treasury.move(shop.till(), shop.town(), amount, type, reason, "pshop").success();
    }

    // ---- listings & prices ------------------------------------------------------------------

    /** Null if the price is allowed, else why not. price is for {@code unit} items. */
    public String checkPrice(Shop shop, String material, boolean custom, int unit, long price) {
        if (price <= 0 || unit <= 0) {
            return "Prices and amounts must be above 0.";
        }
        PlayerShopSettings s = settings.get();
        long[] o = s.overrides().get(material);
        long perItemMin;
        long perItemMax;
        if (o != null) {
            perItemMin = o[0];
            perItemMax = o[1];
        } else {
            if (custom && !s.guardCustom()) {
                return null;
            }
            OptionalLong ambient = ambientPrice.apply(shop.town(), material);
            if (ambient.isEmpty()) {
                return null; // the town doesn't sell it: no reference price
            }
            perItemMin = (long) Math.floor(ambient.getAsLong() * s.minMult());
            perItemMax = (long) Math.ceil(ambient.getAsLong() * s.maxMult());
        }
        long min = perItemMin * unit;
        long max = perItemMax * unit;
        if (price < min || price > max) {
            return "In " + shop.town() + " that has to be between " + Money.format(min) + " and " + Money.format(max)
                    + " for " + unit + " (town price guideline).";
        }
        return null;
    }

    public Result addListing(Shop shop, byte[] item, String material, boolean custom, int unit, long price) {
        String bad = checkPrice(shop, material, custom, unit, price);
        if (bad != null) {
            return Result.no(bad);
        }
        try {
            long id = store.addListing(new Listing(0, shop.id(), item, material, custom, unit, price, clock.now()));
            log.info("[PShop] LIST " + shop.id() + " #" + id + " " + unit + "x " + material + " @ " + Money.plain(price));
            return Result.ok("Listed #" + id + ": " + unit + " x " + material.toLowerCase().replace('_', ' ') + " for "
                    + Money.format(price) + ". Keep it stocked in your shop chests.");
        } catch (StorageException e) {
            return Result.no("Database error; not listed.");
        }
    }

    public Result reprice(Shop shop, long listingId, long price) {
        try {
            Listing l = store.listings(shop.id()).stream().filter(x -> x.id() == listingId).findFirst().orElse(null);
            if (l == null) {
                return Result.no("No listing #" + listingId + " in your shop.");
            }
            String bad = checkPrice(shop, l.material(), l.custom(), l.unit(), price);
            if (bad != null) {
                return Result.no(bad);
            }
            store.setListingPrice(shop.id(), listingId, price);
            return Result.ok("Listing #" + listingId + " now costs " + Money.format(price) + ".");
        } catch (StorageException e) {
            return Result.no("Database error.");
        }
    }

    // ---- trading ------------------------------------------------------------------------------

    /** Null if the shop is trading now, else why not (for customers). */
    public String closedReason(Shop shop) {
        try {
            if (shop.status() == ShopStatus.ENDED) {
                return "This shop has closed down.";
            }
            if (shop.status() == ShopStatus.CLOSED) {
                return "This shop is closed.";
            }
            Lot lot = store.lot(shop.lot());
            if (lot == null || lot.status() != LotStatus.OWNED || !shop.id().equals(lot.shop())) {
                return "This shop has closed down.";
            }
            if (world.online(UUID.fromString(shop.owner())) || clerkCurrent(shop)) {
                return null;
            }
            return "Nobody is minding the shop. Come back when " + shop.ownerName() + " is around.";
        } catch (StorageException e) {
            return "This shop can't trade right now.";
        }
    }

    /** True if the shop's hired clerk has been paid within its interval + grace. */
    public boolean clerkCurrent(Shop shop) {
        if (shop.npcId() < 0) {
            return false;
        }
        try {
            long paid = state.getLong("wage_paid:" + shop.npcId()).orElse(0);
            PlayerShopSettings s = settings.get();
            return clock.now() - paid <= s.clerkIntervalMinutes() * 60_000L + s.clerkGraceHours() * 3_600_000L;
        } catch (StorageException e) {
            return false;
        }
    }

    /**
     * One purchase of {@code units} lots of a listing. Main thread: the stock count, the charge, the
     * removal from the chests and the delivery all happen in one tick, so nothing can change between.
     */
    public Sale purchase(OfflinePlayer customer, String customerName, String shopId, long listingId, int units,
                         Stock stock, Hands hands) {
        try {
            Shop shop = store.shop(shopId);
            if (shop == null) {
                return new Sale(false, "That shop doesn't exist.", 0, 0, 0);
            }
            String closed = closedReason(shop);
            if (closed != null) {
                return new Sale(false, closed, 0, 0, 0);
            }
            if (shop.owner().equals(customer.getUniqueId().toString())) {
                return new Sale(false, "You can't buy from your own shop.", 0, 0, 0);
            }
            Listing l = store.listings(shopId).stream().filter(x -> x.id() == listingId).findFirst().orElse(null);
            if (l == null || units <= 0) {
                return new Sale(false, "That item isn't for sale any more.", 0, 0, 0);
            }
            int items = Math.multiplyExact(l.unit(), units);
            if (stock.count(l) < items) {
                return new Sale(false, "Not enough in stock.", 0, 0, 0);
            }
            if (!hands.canFit(l, items)) {
                return new Sale(false, "You haven't got room for that.", 0, 0, 0);
            }
            long price = Math.multiplyExact(l.price(), (long) units);
            long taxCents = Math.max(0, Math.min(price, taxFn.taxFor(price, tax.get().enabled() ? tax.get().rateFor(shop.town()) : 0)));
            TxResult paid = treasury.collectFromPlayer(customer, shop.till(), price, LedgerType.TRADE,
                    customerName + " bought " + items + " " + l.material(), customerName);
            if (!paid.success()) {
                return new Sale(false, "You can't afford that (" + Money.format(price) + ").", price, taxCents, 0);
            }
            if (!stock.take(l, items)) {
                treasury.payPlayer(customer, shop.till(), price, LedgerType.TRADE, "refund: stock changed", "pshop");
                return new Sale(false, "Not enough in stock.", 0, 0, 0);
            }
            pay(shop, taxCents, LedgerType.TAX, "player-shop sale tax");
            hands.give(l, items);
            stats(shop.id(), 1, price, taxCents, 0, 0, 0);
            wash(customer, customerName, shop, price);
            log.info("[PShop] SALE " + shop.id() + ": " + customerName + " bought " + items + "x " + l.material() + " for "
                    + Money.plain(price) + " (tax " + Money.plain(taxCents) + ")");
            if (world.online(UUID.fromString(shop.owner()))) {
                world.tell(UUID.fromString(shop.owner()), customerName + " bought " + items + " " + l.material().toLowerCase()
                        .replace('_', ' ') + " from your shop for " + Money.format(price) + ".");
            }
            return new Sale(true, "Bought " + items + " for " + Money.format(price) + ".", price, taxCents, items);
        } catch (StorageException e) {
            log.severe("[PShop] purchase failed: " + e.getMessage());
            return new Sale(false, "Something went wrong; nothing was charged.", 0, 0, 0);
        }
    }

    private void wash(OfflinePlayer buyer, String buyerName, Shop shop, long price) throws StorageException {
        PlayerShopSettings s = settings.get();
        long[] t = store.addWash(buyer.getUniqueId().toString(), shop.owner(), clock.today(), price);
        boolean trades = t[0] == s.washTrades();
        boolean volume = t[1] >= s.washVolume() && t[1] - price < s.washVolume();
        if (trades || volume) {
            alerts.alert(AlertLevel.INFO, shop.till(), "Possible wash trading: " + buyerName + " has bought from "
                    + shop.ownerName() + "'s shop " + t[0] + " time(s) today for " + Money.format(t[1]) + " (report only).");
        }
    }

    // ---- owner actions -------------------------------------------------------------------------

    public Result collect(Shop shop, long amount) {
        long bal = treasury.accountBalance(shop.till()).orElse(0);
        long take = amount <= 0 ? bal : Math.min(amount, bal);
        if (take <= 0) {
            return Result.no("Your till is empty.");
        }
        TxResult r = treasury.payPlayer(players.apply(UUID.fromString(shop.owner())), shop.till(), take, LedgerType.PAYOUT,
                "owner collects", shop.ownerName());
        return r.success() ? Result.ok("Collected " + Money.format(take) + " from your till.")
                : Result.no("Couldn't pay you (" + r.status() + ").");
    }

    /** Charges the first clerk wage (owner -> town) before the NPC is created. */
    public Result chargeClerk(Shop shop) {
        long wage = settings.get().clerkWage();
        if (wage <= 0) {
            return Result.ok("");
        }
        TxResult r = treasury.collectFromPlayer(players.apply(UUID.fromString(shop.owner())), shop.town(), wage, LedgerType.WAGE,
                "first wage for a clerk at " + shop.id(), shop.ownerName());
        if (r.success()) {
            stats(shop.id(), 0, 0, 0, wage, 0, 0);
        }
        return r.success() ? Result.ok("") : Result.no("Hiring a clerk costs " + Money.format(wage) + " up front.");
    }

    public void setClerk(Shop shop, int npcId) throws StorageException {
        store.putShop(shop.withNpc(npcId));
        if (npcId >= 0) {
            state.putLong("wage_paid:" + npcId, clock.now());
        }
    }

    /** A clerk wage was paid by the wage system: count it in the shop's P&amp;L. */
    public void wagePaid(int npcId, long amount) {
        try {
            for (Shop s : store.shops(false)) {
                if (s.npcId() == npcId) {
                    state.putLong("wage_paid:" + npcId, clock.now());
                    stats(s.id(), 0, 0, 0, amount, 0, 0);
                }
            }
        } catch (StorageException e) {
            log.warning("[PShop] Could not record clerk wage: " + e.getMessage());
        }
    }

    // ---- transfers ------------------------------------------------------------------------------

    public Result offer(Shop shop, UUID to) {
        try {
            Lot lot = store.lot(shop.lot());
            if (lot != null && lot.lien() != null) {
                return Result.no("This lot is pledged to " + lot.lien() + " and can't change hands.");
            }
        } catch (StorageException e) {
            return Result.no("Database error.");
        }
        offers.put(to, new Offer(shop.id(), to, clock.now() + 120_000L));
        return Result.ok("Offered. They have 2 minutes to type /pintshop accept (they pay the transfer fee).");
    }

    public long transferFee(Lot lot) {
        return Math.round(lot.price() * settings.get().transferFee());
    }

    public Result accept(OfflinePlayer to, String toName) {
        Offer o = offers.remove(to.getUniqueId());
        if (o == null || o.expires() < clock.now()) {
            return Result.no("You have no shop offer waiting.");
        }
        try {
            Shop shop = store.shop(o.shop());
            Lot lot = shop == null ? null : store.lot(shop.lot());
            if (shop == null || shop.status() == ShopStatus.ENDED || lot == null || !shop.id().equals(lot.shop())) {
                return Result.no("That shop is gone.");
            }
            String uuid = to.getUniqueId().toString();
            long owned = store.lots().stream().filter(l -> uuid.equals(l.owner())).count();
            if (owned >= settings.get().maxLotsPerPlayer()) {
                return Result.no("You already own the most lots you can.");
            }
            long fee = transferFee(lot);
            if (fee > 0 && !treasury.collectFromPlayer(to, shop.town(), fee, LedgerType.LOT, "transfer fee for " + lot.id(),
                    toName).success()) {
                return Result.no("The transfer fee is " + Money.format(fee) + ".");
            }
            UUID old = UUID.fromString(shop.owner());
            long bal = treasury.accountBalance(shop.till()).orElse(0);
            if (bal > 0) {
                treasury.payPlayer(players.apply(old), shop.till(), bal, LedgerType.PAYOUT, "till paid out on transfer", "pshop");
            }
            Shop moved = shop.withOwner(uuid, toName).withName(toName + "'s shop");
            store.putShop(moved);
            store.putLot(new Lot(lot.id(), lot.town(), lot.world(), lot.region(), lot.managedRegion(), lot.price(), lot.rent(),
                    LotStatus.OWNED, uuid, shop.id(), lot.rentPaidUntil(), lot.lien()));
            AccountMeta m = state.meta(shop.till());
            if (m != null) {
                state.upsertMeta(m.withOwner(OwnerType.PLAYER, uuid));
            }
            world.revokeLot(lot, old);
            world.grantLot(lot, to.getUniqueId());
            if (shop.npcId() >= 0) {
                world.reassignClerk(shop.npcId(), to.getUniqueId(), toName);
            }
            log.info("[PShop] TRANSFER " + shop.id() + " " + shop.ownerName() + " -> " + toName + " (fee " + Money.plain(fee) + ")");
            world.tell(old, toName + " took over your shop on lot " + lot.id() + ".");
            return Result.ok("The shop on lot " + lot.id() + " is yours. Its chests and their contents came with it.");
        } catch (StorageException e) {
            return Result.no("Database error; nothing changed.");
        }
    }

    // ---- ending a shop ---------------------------------------------------------------------------

    /**
     * Ends a shop: stock escrowed for the owner, clerk dismissed, till paid to the owner, lot back
     * on sale. {@code bankrupt} = repossessed for unpaid rent/licence: the till's account is marked
     * BANKRUPT and the shop-bankrupt hooks fire (a bankrupt player shop reverts to its town).
     */
    public Result end(Shop shop, String reason, boolean bankrupt, String by) {
        if (shop.status() == ShopStatus.ENDED) {
            return Result.no("That shop has already ended.");
        }
        try {
            UUID owner = UUID.fromString(shop.owner());
            int escrowed = 0;
            for (Escrowed e : world.emptyContainers(shop)) {
                store.addEscrow(shop.owner(), e.item(), e.qty(), reason, clock.now());
                escrowed += e.qty();
            }
            if (shop.npcId() >= 0) {
                world.dismissClerk(shop.npcId());
            }
            long bal = treasury.accountBalance(shop.till()).orElse(0);
            if (bal > 0) {
                TxResult paid = treasury.payPlayer(players.apply(owner), shop.till(), bal, LedgerType.PAYOUT,
                        "shop ended: till to owner", "pshop");
                if (!paid.success()) {
                    String esc = cashEscrow(owner);
                    accounts.ensureAccount(esc, 0, "pshop");
                    treasury.move(shop.till(), esc, bal, LedgerType.PAYOUT, "shop ended: held for owner", "pshop");
                }
            }
            store.removeContainers(shop.id());
            store.removeListings(shop.id());
            store.putShop(shop.ended(clock.now(), reason));
            Lot lot = store.lot(shop.lot());
            if (lot != null && shop.id().equals(lot.shop())) {
                store.putLot(lot.vacant());
                world.revokeLot(lot, owner);
            }
            AccountMeta m = state.meta(shop.till());
            if (m != null) {
                AccountMeta updated = m.withOwner(OwnerType.TOWN, shop.town());
                state.upsertMeta(bankrupt ? updated.withStatus(Status.BANKRUPT, clock.now(), reason) : updated);
            }
            log.info("[PShop] ENDED " + shop.id() + " (" + reason + ", by " + by + "): " + escrowed + " item(s) escrowed, "
                    + Money.plain(bal) + " paid out");
            String msg = shop.ownerName() + "'s shop on lot " + shop.lot() + " in " + shop.town() + " has ended: " + reason
                    + ". " + escrowed + " item(s) held for the owner (/pintshop escrow).";
            if (bankrupt) {
                alerts.alert(AlertLevel.BANKRUPT, shop.till(), msg + " The lot is back with " + shop.town() + ".");
                alerts.shopBankrupt(shop.id(), shop.town(), true);
            } else {
                alerts.alert(AlertLevel.INFO, shop.till(), msg);
            }
            world.tell(owner, "Your shop on lot " + shop.lot() + " has ended (" + reason + "). Your stock is waiting: /pintshop escrow");
            return Result.ok("Shop ended. " + escrowed + " item(s) escrowed for " + shop.ownerName() + ".");
        } catch (StorageException e) {
            log.severe("[PShop] Could not end " + shop.id() + ": " + e.getMessage());
            return Result.no("Database error.");
        }
    }

    /** Where a former owner's cash waits if Vault refused to pay them. */
    public static String cashEscrow(UUID owner) {
        return "escrow:pshop_" + owner.toString().replace("-", "");
    }

    /** Pays out any cash held in escrow for this player. */
    public long claimCash(OfflinePlayer p) {
        String esc = cashEscrow(p.getUniqueId());
        long bal = treasury.accountBalance(esc).orElse(0);
        if (bal > 0 && treasury.payPlayer(p, esc, bal, LedgerType.PAYOUT, "escrowed shop cash", "pshop").success()) {
            return bal;
        }
        return 0;
    }

    // ---- the hourly round ----------------------------------------------------------------------

    /** Rent, licence, clerks, abandonment and auto-collect for every live shop. Returns shops ended. */
    public List<String> tick() {
        List<String> ended = new ArrayList<>();
        long now = clock.now();
        if (clock.today() != warnedDay) {
            warnedDay = clock.today();
            warnedToday.clear();
        }
        PlayerShopSettings s = settings.get();
        long grace = s.graceDays() * 86_400_000L;
        try {
            for (Shop shop : store.shops(false)) {
                Lot lot = store.lot(shop.lot());
                if (lot == null || !shop.id().equals(lot.shop())) {
                    continue;
                }
                UUID owner = UUID.fromString(shop.owner());
                boolean online = world.online(owner);
                // abandonment
                if (!online && now - world.lastSeen(owner) > s.abandonDays() * 86_400_000L) {
                    end(shop, "abandoned (owner away " + s.abandonDays() + "+ days)", false, "pshop");
                    ended.add(shop.id());
                    continue;
                }
                // rent, in advance, one period at a time (catches up after downtime)
                long rent = rentDue(lot);
                long paidUntil = lot.rentPaidUntil();
                boolean lapsed = false;
                for (int i = 0; rent > 0 && paidUntil > 0 && now >= paidUntil && i < 12; i++) {
                    if (charge(shop, rent, LedgerType.RENT, "rent for lot " + lot.id())) {
                        paidUntil += rentPeriod();
                        stats(shop.id(), 0, 0, 0, 0, rent, 0);
                    } else {
                        lapsed = now >= paidUntil + grace;
                        warn(shop, "rent", "Rent of " + Money.format(rent) + " for your shop lot " + lot.id() + " is overdue. "
                                + "Put Duckets in your wallet or till before " + clock.format(paidUntil + grace) + ".");
                        break;
                    }
                }
                if (paidUntil != lot.rentPaidUntil()) {
                    store.putLot(lot.withRentPaidUntil(paidUntil));
                }
                // licence
                long fee = licenceDue(shop.town());
                long licUntil = shop.licencePaidUntil();
                if (fee > 0 && licUntil == 0) {
                    licUntil = now; // a licence that started after the shop opened: due now
                }
                for (int i = 0; !lapsed && fee > 0 && now >= licUntil && i < 12; i++) {
                    if (charge(shop, fee, LedgerType.LICENCE, "trading licence")) {
                        licUntil += licencePeriod();
                        stats(shop.id(), 0, 0, 0, 0, 0, fee);
                    } else {
                        lapsed = now >= licUntil + grace;
                        warn(shop, "licence", "Your trading licence (" + Money.format(fee) + ") is overdue. Pay before "
                                + clock.format(licUntil + grace) + ".");
                        break;
                    }
                }
                if (licUntil != shop.licencePaidUntil()) {
                    shop = shop.withLicencePaidUntil(licUntil);
                    store.putShop(shop);
                }
                if (lapsed) {
                    end(shop, "rent or licence unpaid past the grace period", true, "pshop");
                    ended.add(shop.id());
                    continue;
                }
                // clerk
                if (shop.npcId() >= 0 && !clerkCurrent(shop)) {
                    world.dismissClerk(shop.npcId());
                    store.putShop(shop.withNpc(-1));
                    log.info("[PShop] CLERK QUIT " + shop.id() + " (wages unpaid)");
                    world.tell(owner, "Your shop clerk quit: their wages went unpaid. The shop only trades while you're online now.");
                    shop = shop.withNpc(-1);
                }
                // auto-collect
                if (s.autoCollect() && online) {
                    long bal = treasury.accountBalance(shop.till()).orElse(0);
                    if (bal > s.tillKeep()) {
                        treasury.payPlayer(players.apply(owner), shop.till(), bal - s.tillKeep(), LedgerType.PAYOUT,
                                "auto-collect", "pshop");
                    }
                }
            }
        } catch (StorageException e) {
            log.warning("[PShop] Hourly round failed: " + e.getMessage());
        }
        return ended;
    }

    private void warn(Shop shop, String what, String message) {
        if (warnedToday.add(shop.id() + "|" + what)) {
            world.tell(UUID.fromString(shop.owner()), message);
            alerts.alert(AlertLevel.WATCH, shop.till(), shop.ownerName() + "'s shop " + shop.id() + ": " + what + " overdue.");
        }
    }

    // ---- stats ---------------------------------------------------------------------------------

    private void stats(String shop, int sales, long revenue, long taxCents, long wages, long rent, long licence) {
        try {
            store.addStats(new DayStats(shop, clock.today(), sales, revenue, taxCents, wages, rent, licence));
        } catch (StorageException e) {
            log.warning("[PShop] Could not record stats: " + e.getMessage());
        }
    }

    /** Totals over the last {@code days} days (sales, revenue, tax, wages, rent, licence, net). */
    public DayStats totals(Shop shop, int days) {
        int sales = 0;
        long rev = 0;
        long t = 0;
        long w = 0;
        long r = 0;
        long l = 0;
        try {
            for (DayStats d : store.stats(shop.id(), clock.today() - Math.max(0, days - 1))) {
                sales += d.sales();
                rev += d.revenue();
                t += d.tax();
                w += d.wages();
                r += d.rent();
                l += d.licence();
            }
        } catch (StorageException e) {
            log.warning("[PShop] Could not read stats: " + e.getMessage());
        }
        return new DayStats(shop.id(), days, sales, rev, t, w, r, l);
    }

    public PlayerShopStore store() {
        return store;
    }

    public CalendarClock clock() {
        return clock;
    }
}
