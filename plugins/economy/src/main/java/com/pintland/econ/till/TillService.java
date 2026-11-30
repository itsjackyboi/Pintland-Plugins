package com.pintland.econ.till;

import com.pintland.econ.money.Money;
import com.pintland.econ.roster.RosterShop;
import com.pintland.econ.roster.RosterShop.TillSpec;
import com.pintland.econ.treasury.EconomyRecords.AccountMeta;
import com.pintland.econ.treasury.EconomyRecords.Kind;
import com.pintland.econ.treasury.EconomyRecords.OwnerType;
import com.pintland.econ.treasury.EconomyRecords.Status;
import com.pintland.econ.treasury.EconomyStateStore;
import com.pintland.econ.treasury.LedgerType;
import com.pintland.econ.treasury.TreasuryService;
import com.pintland.econ.treasury.TreasuryStore;
import com.pintland.econ.treasury.TxResult;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * Shop tills: each roster shop's own finite cash. Players buying pay into it; players
 * selling are paid out of it, so a shop that runs out of cash stops buying. Tills are
 * town-owned (player-owned shops are a later feature; the owner is already recorded).
 *
 * Tills are only ever funded by TRANSFER from their town's treasury, and the hourly sweep
 * moves money between till and treasury in both directions. Nothing here creates money.
 */
public final class TillService {

    /** Player-owned shop tills: till:pshop_&lt;lot&gt;-&lt;n&gt;. */
    public static final String PLAYER_SHOP_PREFIX = "till:pshop_";

    /** A till that couldn't be topped up to its target because its town ran short. */
    public record Shortfall(String town, String till, long missing) {
    }

    private final TreasuryService treasury;
    private final EconomyStateStore state;
    private final TreasuryStore store;
    private final Supplier<TillSpec> defaults;
    private final Logger log;

    public TillService(TreasuryService treasury, TreasuryStore store, EconomyStateStore state,
                       Supplier<TillSpec> defaults, Logger log) {
        this.treasury = treasury;
        this.store = store;
        this.state = state;
        this.defaults = defaults;
        this.log = log;
    }

    public TillSpec specFor(RosterShop shop) {
        return shop.till() != null ? shop.till() : defaults.get();
    }

    /** Creates missing tills and funds them from their town treasury (as far as it can afford). */
    public void ensure(Collection<RosterShop> shops) throws TreasuryStore.StorageException {
        for (RosterShop shop : shops) {
            String id = TreasuryService.tillId(shop.section());
            if (!store.ensureAccount(id, 0, "roster")) {
                continue;
            }
            state.upsertMeta(new AccountMeta(id, Kind.TILL, shop.town(), OwnerType.TOWN, shop.town(), Status.OK,
                    System.currentTimeMillis(), null));
            long want = specFor(shop).start();
            long can = Math.min(want, treasury.getBalance(shop.town()).orElse(0));
            if (can > 0) {
                treasury.move(shop.town(), id, can, LedgerType.TOPUP, "opening cash for " + shop.section(), "roster");
            }
            log.info("[Till] Opened till for " + shop.section() + " with " + Money.format(can) + " from "
                    + shop.town() + (can < want ? " (wanted " + Money.format(want) + "; treasury too small)" : ""));
        }
    }

    /**
     * Surplus above max goes to the town (income); a till below target is topped up from the
     * town as far as the treasury allows. Returns the tills the town couldn't fully top up.
     */
    public List<Shortfall> sweep(Collection<RosterShop> shops) {
        List<Shortfall> shortfalls = new ArrayList<>();
        for (RosterShop shop : shops) {
            String id = TreasuryService.tillId(shop.section());
            long bal = treasury.accountBalance(id).orElse(-1);
            if (bal < 0) {
                continue;
            }
            TillSpec spec = specFor(shop);
            if (bal > spec.max()) {
                TxResult r = treasury.move(id, shop.town(), bal - spec.max(), LedgerType.SWEEP, "till surplus", "sweep");
                if (r.success()) {
                    log.info("[Till] SWEEP " + Money.plain(bal - spec.max()) + " " + shop.section() + " -> " + shop.town());
                }
            } else if (bal < spec.target()) {
                long need = spec.target() - bal;
                long have = treasury.getBalance(shop.town()).orElse(0);
                long give = Math.min(need, have);
                if (give > 0) {
                    treasury.move(shop.town(), id, give, LedgerType.TOPUP, "till top-up", "sweep");
                    log.info("[Till] TOPUP " + Money.plain(give) + " " + shop.town() + " -> " + shop.section());
                }
                if (give < need) {
                    shortfalls.add(new Shortfall(shop.town(), id, need - give));
                    log.warning("[Till] " + shop.section() + " is " + Money.plain(need - give) + " short of its target: "
                            + shop.town() + " can't afford the top-up.");
                }
            }
        }
        return shortfalls;
    }

    /** Tills whose shop left the rosters: empty them back into their town (or the reserve). */
    public void retireOrphans(Set<String> activeSections) throws TreasuryStore.StorageException {
        for (AccountMeta m : state.allMeta()) {
            if (m.kind() != Kind.TILL || m.id().startsWith(PLAYER_SHOP_PREFIX)) {
                continue; // player-shop tills (Tier 3b Part 5) aren't roster shops; their own service closes them
            }
            String section = m.id().substring(TreasuryService.TILL_PREFIX.length());
            long bal = treasury.accountBalance(m.id()).orElse(0);
            if (!activeSections.contains(section) && bal > 0) {
                String to = treasury.isTown(m.town()) ? m.town() : TreasuryService.RESERVE;
                treasury.move(m.id(), to, bal, LedgerType.SWEEP, "shop closed: " + section, "roster");
                log.info("[Till] Closed till " + section + ": " + Money.plain(bal) + " returned to " + to);
            }
        }
    }
}
