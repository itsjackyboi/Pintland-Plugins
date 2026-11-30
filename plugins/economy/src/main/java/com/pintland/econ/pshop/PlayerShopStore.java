package com.pintland.econ.pshop;

import com.pintland.econ.treasury.TreasuryStore.StorageException;

import java.util.List;

/** Persistence for lots and player-owned shops (Tier 3b Part 5). Shop cash lives in till:pshop_ accounts. */
public interface PlayerShopStore {

    enum LotStatus { FOR_SALE, OWNED }

    enum ShopStatus { OPEN, CLOSED, ENDED }

    /**
     * A shop lot: a WorldGuard region a player can buy to run a shop on.
     *
     * @param shop          the current shop's id while OWNED, else null
     * @param rentPaidUntil rent is paid (in advance) up to this time
     * @param lien          reserved for Tier 4 (a bank's claim); a liened lot can't be sold or transferred
     */
    record Lot(String id, String town, String world, String region, boolean managedRegion, long price, long rent,
               LotStatus status, String owner, String shop, long rentPaidUntil, String lien) {

        public Lot sold(String newOwner, String shopId, long paidUntil) {
            return new Lot(id, town, world, region, managedRegion, price, rent, LotStatus.OWNED, newOwner, shopId, paidUntil, lien);
        }

        public Lot vacant() {
            return new Lot(id, town, world, region, managedRegion, price, rent, LotStatus.FOR_SALE, null, null, 0, null);
        }

        public Lot withRentPaidUntil(long t) {
            return new Lot(id, town, world, region, managedRegion, price, rent, status, owner, shop, t, lien);
        }

        public Lot withTerms(long newPrice, long newRent) {
            return new Lot(id, town, world, region, managedRegion, newPrice, newRent, status, owner, shop, rentPaidUntil, lien);
        }
    }

    /**
     * One ownership of a lot. A new owner gets a NEW shop (and till), so cash and stats never carry over.
     *
     * @param npcId            hired clerk (Citizens NPC id) or -1
     * @param licencePaidUntil licence is paid (in advance) up to this time
     */
    record Shop(String id, String lot, String town, String owner, String ownerName, String name, ShopStatus status,
                int npcId, long created, long licencePaidUntil, long ended, String endReason) {

        public String till() {
            return "till:pshop_" + id;
        }

        public Shop withStatus(ShopStatus s) {
            return new Shop(id, lot, town, owner, ownerName, name, s, npcId, created, licencePaidUntil, ended, endReason);
        }

        public Shop withNpc(int npc) {
            return new Shop(id, lot, town, owner, ownerName, name, status, npc, created, licencePaidUntil, ended, endReason);
        }

        public Shop withLicencePaidUntil(long t) {
            return new Shop(id, lot, town, owner, ownerName, name, status, npcId, created, t, ended, endReason);
        }

        public Shop withOwner(String uuid, String playerName) {
            return new Shop(id, lot, town, uuid, playerName, name, status, npcId, created, licencePaidUntil, ended, endReason);
        }

        public Shop withName(String n) {
            return new Shop(id, lot, town, owner, ownerName, n, status, npcId, created, licencePaidUntil, ended, endReason);
        }

        public Shop ended(long ts, String reason) {
            return new Shop(id, lot, town, owner, ownerName, name, ShopStatus.ENDED, -1, created, licencePaidUntil, ts, reason);
        }
    }

    /** A container block that holds a shop's stock. */
    record Container(String shop, String world, int x, int y, int z) {
        public String key() {
            return world + ":" + x + ":" + y + ":" + z;
        }
    }

    /**
     * Something a shop sells: {@code unit} items like {@code item} (an ItemStack serialized with amount 1)
     * for {@code price} cents. {@code custom} = the item has a name, lore, enchantments or other data.
     */
    record Listing(long id, String shop, byte[] item, String material, boolean custom, int unit, long price, long created) {
    }

    /** Items (or nothing but a note) held for a former shop owner. */
    record Escrow(long id, String owner, byte[] item, int qty, String reason, long ts) {
    }

    /** One shop's day. Amounts in cents. */
    record DayStats(String shop, long day, int sales, long revenue, long tax, long wages, long rent, long licence) {
    }

    // lots
    List<Lot> lots() throws StorageException;

    Lot lot(String id) throws StorageException;

    void putLot(Lot lot) throws StorageException;

    void removeLot(String id) throws StorageException;

    // shops
    List<Shop> shops(boolean includeEnded) throws StorageException;

    Shop shop(String id) throws StorageException;

    void putShop(Shop shop) throws StorageException;

    /** How many shops a lot has ever had (for the next shop id). */
    int shopCount(String lot) throws StorageException;

    // containers
    List<Container> containers() throws StorageException;

    /** False if that block is already registered (to any shop). */
    boolean addContainer(Container c) throws StorageException;

    boolean removeContainer(String world, int x, int y, int z) throws StorageException;

    void removeContainers(String shop) throws StorageException;

    // listings
    List<Listing> listings(String shop) throws StorageException;

    long addListing(Listing l) throws StorageException;

    boolean removeListing(String shop, long id) throws StorageException;

    boolean setListingPrice(String shop, long id, long price) throws StorageException;

    void removeListings(String shop) throws StorageException;

    // escrow
    void addEscrow(String owner, byte[] item, int qty, String reason, long ts) throws StorageException;

    List<Escrow> escrow(String owner) throws StorageException;

    boolean removeEscrow(long id) throws StorageException;

    // stats
    void addStats(DayStats delta) throws StorageException;

    List<DayStats> stats(String shop, long sinceDay) throws StorageException;

    /** Adds one trade between a buyer and a shop owner on a day; returns {trades, volume} so far that day. */
    long[] addWash(String buyer, String owner, long day, long cents) throws StorageException;
}
