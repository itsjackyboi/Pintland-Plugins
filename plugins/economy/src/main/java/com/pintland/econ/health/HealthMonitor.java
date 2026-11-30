package com.pintland.econ.health;

import com.pintland.econ.config.TownDef;
import com.pintland.econ.money.Money;
import com.pintland.econ.roster.RosterShop;
import com.pintland.econ.roster.RosterShop.TillSpec;
import com.pintland.econ.treasury.EconomyRecords.AccountMeta;
import com.pintland.econ.treasury.EconomyRecords.AlertLevel;
import com.pintland.econ.treasury.EconomyRecords.Kind;
import com.pintland.econ.treasury.EconomyRecords.OwnerType;
import com.pintland.econ.treasury.EconomyRecords.Status;
import com.pintland.econ.treasury.EconomyStateStore;
import com.pintland.econ.treasury.TreasuryService;
import com.pintland.econ.treasury.TreasuryStore.StorageException;

import java.util.Collection;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Watches town treasuries and shop tills and decides when they're in trouble.
 *
 * Towns: HEALTHY -> WATCH -> WARNING -> CRITICAL by share of their healthy balance, alerting
 * on each step DOWN. A town is BANKRUPT when its treasury is empty AND it fails an obligation
 * (topping up a till, paying a town wage). Bankruptcy is sticky: shops keep selling but stop
 * buying as tills empty, town wages skip, tolls still collect - and it stays BANKRUPT until a
 * GM runs /pintecon town resolve, even if money comes back. That's the canon-event trigger.
 *
 * Shops: BANKRUPT when the till is empty and its town couldn't top it up. A player-owned shop
 * reverts to its town. A town shop reopens on its own once its till is back at target.
 */
public final class HealthMonitor {

    private final TreasuryService treasury;
    private final EconomyStateStore state;
    private final Supplier<HealthSettings> settings;
    private final Supplier<Collection<RosterShop>> shops;
    private final Function<RosterShop, TillSpec> tillSpec;
    private final AlertSink sink;
    private final LongSupplier clock;
    private final Logger log;
    private final Map<String, HealthLevel> last = new HashMap<>();

    public HealthMonitor(TreasuryService treasury, EconomyStateStore state, Supplier<HealthSettings> settings,
                         Supplier<Collection<RosterShop>> shops, Function<RosterShop, TillSpec> tillSpec,
                         AlertSink sink, LongSupplier clock, Logger log) {
        this.treasury = treasury;
        this.state = state;
        this.settings = settings;
        this.shops = shops;
        this.tillSpec = tillSpec;
        this.sink = sink;
        this.clock = clock;
        this.log = log;
    }

    /** Re-checks every town and till. Called after every till sweep and audit. */
    public void checkAll() {
        for (TownDef t : treasury.towns()) {
            checkTown(t);
        }
        for (RosterShop s : shops.get()) {
            checkShop(s);
        }
    }

    public HealthLevel level(String account) {
        return last.get(account);
    }

    public HealthLevel checkTown(TownDef town) {
        try {
            AccountMeta meta = state.meta(town.id());
            if (meta != null && meta.status() == Status.BANKRUPT) {
                last.put(town.id(), HealthLevel.BANKRUPT);
                return HealthLevel.BANKRUPT;
            }
            long bal = treasury.getBalance(town.id()).orElse(0);
            HealthLevel prev = last.get(town.id());
            HealthLevel now = HealthRules.level(bal, town.healthyBalance(), prev == HealthLevel.BANKRUPT ? null : prev,
                    settings.get());
            last.put(town.id(), now);
            if (prev != null && now.worseThan(prev)) {
                sink.alert(alertFor(now), town.id(), town.displayName() + " treasury is " + now.name() + ": "
                        + Money.format(bal) + " (" + pct(bal, town.healthyBalance()) + " of its healthy "
                        + Money.format(town.healthyBalance()) + ").");
            } else if (prev != null && prev.worseThan(now)) {
                log.info("[Health] " + town.id() + " recovered to " + now + " (" + Money.plain(bal) + ").");
            }
            return now;
        } catch (StorageException e) {
            log.log(Level.WARNING, "[Health] Could not check " + town.id(), e);
            return null;
        }
    }

    /**
     * A town couldn't pay something it owed. With an empty treasury that makes it bankrupt;
     * otherwise it's a warning.
     */
    public void obligationFailed(String townId, String what) {
        TownDef town = treasury.town(townId);
        if (town == null) {
            return;
        }
        try {
            AccountMeta meta = meta(townId, Kind.TOWN, townId);
            if (meta.status() == Status.BANKRUPT) {
                return;
            }
            long bal = treasury.getBalance(townId).orElse(0);
            if (bal > 0) {
                sink.alert(AlertLevel.WARNING, townId, town.displayName() + " couldn't fully pay: " + what
                        + " (treasury " + Money.format(bal) + ").");
                return;
            }
            String reason = "treasury empty, couldn't pay: " + what;
            state.upsertMeta(meta.withStatus(Status.BANKRUPT, clock.getAsLong(), reason));
            last.put(townId, HealthLevel.BANKRUPT);
            sink.alert(AlertLevel.BANKRUPT, townId, town.displayName().toUpperCase(Locale.ROOT) + " IS BANKRUPT - "
                    + reason + ". Shops will stop buying as their tills empty; town wages skip. Resolve with "
                    + "/pintecon town resolve " + townId + " after the canon event.");
            sink.townBankrupt(townId, reason);
        } catch (StorageException e) {
            log.log(Level.WARNING, "[Health] Could not record bankruptcy of " + townId, e);
        }
    }

    /** GM clears a town's bankruptcy (after the canon event). Returns false if it wasn't bankrupt. */
    public boolean resolve(String townId, String note, String actor) {
        try {
            AccountMeta meta = state.meta(townId);
            if (meta == null || meta.status() != Status.BANKRUPT) {
                return false;
            }
            state.upsertMeta(meta.withStatus(Status.OK, clock.getAsLong(), "resolved by " + actor
                    + (note == null || note.isBlank() ? "" : ": " + note)));
            last.remove(townId);
            sink.alert(AlertLevel.INFO, townId, treasury.town(townId).displayName() + " bankruptcy resolved by " + actor
                    + (note == null || note.isBlank() ? "" : " (" + note + ")") + ".");
            return true;
        } catch (StorageException e) {
            log.log(Level.WARNING, "[Health] Could not resolve " + townId, e);
            return false;
        }
    }

    public HealthLevel checkShop(RosterShop shop) {
        String till = TreasuryService.tillId(shop.section());
        long bal = treasury.accountBalance(till).orElse(-1);
        if (bal < 0) {
            return null;
        }
        try {
            AccountMeta meta = meta(till, Kind.TILL, shop.town());
            TillSpec spec = tillSpec.apply(shop);
            if (meta.status() == Status.BANKRUPT) {
                if (bal >= spec.target()) {
                    state.upsertMeta(meta.withStatus(Status.OK, clock.getAsLong(), "reopened"));
                    last.put(till, HealthLevel.HEALTHY);
                    sink.alert(AlertLevel.INFO, till, shop.section() + " has cash again and is buying from players.");
                    return HealthLevel.HEALTHY;
                }
                return HealthLevel.BANKRUPT;
            }
            long townCash = treasury.getBalance(shop.town()).orElse(0);
            // "Empty" = less than a Ducket (or 1% of target): a till holding loose change can't buy anything.
            boolean tillEmpty = bal < Math.max(100, spec.target() / 100);
            if (tillEmpty && townCash == 0 && spec.target() > 0) {
                boolean wasPlayer = meta.ownerType() == OwnerType.PLAYER;
                AccountMeta updated = meta.withStatus(Status.BANKRUPT, clock.getAsLong(), "till and town treasury empty");
                if (wasPlayer) {
                    updated = updated.withOwner(OwnerType.TOWN, shop.town());
                }
                state.upsertMeta(updated);
                last.put(till, HealthLevel.BANKRUPT);
                sink.alert(AlertLevel.BANKRUPT, till, shop.section() + " is BANKRUPT: its till is empty and "
                        + shop.town() + " can't refill it." + (wasPlayer ? " It was player-owned and now belongs to "
                        + shop.town() + " again." : " It keeps selling but can't buy from players."));
                sink.shopBankrupt(shop.section(), shop.town(), wasPlayer);
                return HealthLevel.BANKRUPT;
            }
            HealthLevel lvl = HealthRules.level(bal, Math.max(spec.target(), 1), last.get(till), settings.get());
            last.put(till, lvl);
            return lvl;
        } catch (StorageException e) {
            log.log(Level.WARNING, "[Health] Could not check till " + till, e);
            return null;
        }
    }

    private AccountMeta meta(String id, Kind kind, String town) throws StorageException {
        AccountMeta m = state.meta(id);
        if (m == null) {
            m = new AccountMeta(id, kind, town, OwnerType.TOWN, town, Status.OK, clock.getAsLong(), null);
            state.upsertMeta(m);
        }
        return m;
    }

    private static AlertLevel alertFor(HealthLevel l) {
        return switch (l) {
            case WATCH -> AlertLevel.WATCH;
            case WARNING -> AlertLevel.WARNING;
            case CRITICAL -> AlertLevel.CRITICAL;
            case BANKRUPT -> AlertLevel.BANKRUPT;
            default -> AlertLevel.INFO;
        };
    }

    private static String pct(long part, long whole) {
        return whole <= 0 ? "?" : Math.round(100.0 * part / whole) + "%";
    }
}
