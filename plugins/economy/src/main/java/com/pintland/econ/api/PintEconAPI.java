package com.pintland.econ.api;

import com.pintland.econ.treasury.EconomyRecords.Alert;
import com.pintland.econ.treasury.EconomyRecords.Flow;
import com.pintland.econ.treasury.LedgerEntry;

import java.util.List;
import java.util.Map;

/**
 * READ-ONLY view of the Pintland economy for other plugins (the GM dashboard, a future
 * newspaper or wiki exporter). Nothing here can move money.
 *
 * <pre>
 * PintEconAPI api = Bukkit.getServicesManager().load(PintEconAPI.class);
 * </pre>
 *
 * Methods marked MAIN THREAD read player balances through Vault and must be called from the
 * server thread. The rest only read PintEcon's database and are safe from any thread.
 */
public interface PintEconAPI {

    // ---- views ----------------------------------------------------------------------

    /** Money by holder. tills includes playerTills; fx = exchange booths; other = kinds reserved for later tiers. */
    record Supply(boolean fixed, long m2, long players, long towns, long tills, long playerTills, long fx, long other,
                  long reserve, long drift, double velocity24h, String guardStatus) {
    }

    record Till(String section, String title, String town, long balance, long target, long max, String level,
                String status, String ownerType, String ownerId) {
    }

    /** prosperity 0-1; band = restock band name; restock = restock speed multiplier (Tier 3b Part 2). */
    record Town(String id, String name, long balance, long healthy, String level, String status, long statusSince,
                String note, Map<String, Long> income24h, List<Till> tills, double prosperity, String band,
                double restock) {
    }

    record Player(String name, String uuid, long balance) {
    }

    /**
     * A shop's current price. buy/sell = roster base x factor; factor = drift x modifiers (the
     * effective factor); ESGUI's local swing comes on top in game.
     */
    record Price(String town, String section, String material, double buy, double sell, double factor,
                 String volatility, double drift, double modifiers) {
    }

    /** A price modifier (Tier 3b Part 3). expiresAt 0 = never; id 0 = standing (config.yml). */
    record ModifierView(long id, String label, String reason, String source, long startsAt, long expiresAt,
                        boolean active) {
    }

    // ---- MAIN THREAD ----------------------------------------------------------------

    /** Recounts the money supply (every player balance + every account). MAIN THREAD. */
    Supply supply();

    /** Every player with a balance, richest first. MAIN THREAD. */
    List<Player> players();

    // ---- any thread -----------------------------------------------------------------

    List<Town> towns();

    /** Current shop prices: roster base x global drift factor (ESGUI's local swing is on top of this). */
    List<Price> prices();

    List<Alert> alerts(int limit);

    /** Newest first. Filters may be null/blank. Amounts in cents. */
    List<LedgerEntry> ledger(String account, String type, String text, long sinceMillis, int limit, int offset);

    /** [timestampMillis, value] pairs, oldest first. Keys: m2, players, towns, tills, reserve, drift, velocity. */
    List<double[]> metric(String key, long sinceMillis);

    List<Flow> flows(long sinceMillis);

    String currencyPlural();

    /** Live and scheduled price modifiers. */
    List<ModifierView> modifiers();

    /** Effective price factor over time for one town/material: [ts, factor], oldest first. */
    List<double[]> priceHistory(String town, String material, long sinceMillis);

    /** Formats a time the way staff see it everywhere (12-hour, configured time zone). */
    String formatTime(long ts);

    // ---- currency exchange (Tier 3b Part 4) ------------------------------------------

    /**
     * An exchange booth. cash = Duckets in its fx: account; stock = units held per medium;
     * openUntil = when a black market closes (0 = closed; standard booths are always open).
     */
    record Booth(String name, String town, boolean blackMarket, boolean open, long openUntil, long cash,
                 Map<String, Long> stock, List<String> media, long volume24h, String trigger) {
    }

    /** One town's rate for one medium, in cents per unit. modifier = fx: rate-shock factor (1 = none). */
    record FxRate(String town, String medium, String mediumName, long baseMid, long mid, long buy, long sell,
                  double spread, double modifier, boolean staffRate) {
    }

    List<Booth> exchangeBooths();

    List<FxRate> exchangeRates();

    /** Mid rate over time for one town/medium: [ts, midCents], oldest first. */
    List<double[]> exchangeRateHistory(String town, String medium, long sinceMillis);

    // ---- player shops (Tier 3b Part 5) ------------------------------------------------

    /** A shop lot. owner/shop are null while FOR_SALE; rentPaidUntil 0 = no rent. */
    record Lot(String id, String town, long price, long rent, String status, String ownerName, String shop,
               long rentPaidUntil, String lien) {
    }

    /**
     * A live player shop. trading = open to customers right now (owner online or clerk paid);
     * revenue7d/net7d over the last 7 days, in cents.
     */
    record PlayerShop(String id, String lot, String town, String ownerName, String name, String status, boolean trading,
                      long till, int clerkNpc, boolean clerkPaid, int listings, int containers, int sales7d,
                      long revenue7d, long net7d) {
    }

    List<Lot> lots();

    /** MAIN THREAD (checks who is online). */
    List<PlayerShop> playerShops();
}
