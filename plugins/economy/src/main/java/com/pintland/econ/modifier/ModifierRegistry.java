package com.pintland.econ.modifier;

import com.pintland.econ.time.CalendarClock;
import com.pintland.econ.treasury.TreasuryStore.StorageException;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * Every price modifier in force: staff-made ones (persisted, with start/expiry) plus the
 * standing trade relations written in config.yml. Later tiers add modifiers through
 * {@link #add} with their own source (an EconomicEvent, a tariff policy...).
 *
 * Changes take effect at the next price cycle (with the hourly drift update), or immediately
 * with /pintecon roster push all - ESGUI files are never rewritten more often than that.
 */
public final class ModifierRegistry {

    private final MarketStore store;
    private final Supplier<ModifierSettings> settings;
    private final Supplier<Categories> categories;
    private final CalendarClock clock;
    private final Logger log;

    public ModifierRegistry(MarketStore store, Supplier<ModifierSettings> settings, Supplier<Categories> categories,
                            CalendarClock clock, Logger log) {
        this.store = store;
        this.settings = settings;
        this.categories = categories;
        this.clock = clock;
        this.log = log;
    }

    /** Modifiers that are live now or scheduled for later (standing ones included). */
    public List<Modifier> all() {
        List<Modifier> out = new ArrayList<>(settings.get().standing());
        try {
            out.addAll(store.modifiers(false, clock.now()));
        } catch (StorageException e) {
            log.warning("[Modifier] Could not read modifiers: " + e.getMessage());
        }
        return out;
    }

    /** Validates and stores a modifier. Returns its id. */
    public long add(Modifier m, String by) throws StorageException {
        if (m.value() <= 0) {
            throw new IllegalArgumentException("factor must be above 0");
        }
        if (m.scope() == Modifier.Scope.CATEGORY && !categories.get().exists(m.target())) {
            throw new IllegalArgumentException("unknown category '" + m.target() + "' (categories: " + categories.get().names() + ")");
        }
        if (m.expiresAt() != 0 && m.expiresAt() <= m.startsAt()) {
            throw new IllegalArgumentException("it would end before it starts");
        }
        long id = store.addModifier(m, by);
        log.info("[Modifier] ADD #" + id + " " + m.label() + " (" + m.reason() + ") by " + by
                + (m.expiresAt() == 0 ? ", no end" : ", ends " + clock.format(m.expiresAt())));
        return id;
    }

    public boolean remove(long id, String by) throws StorageException {
        boolean ok = store.removeModifier(id, by, clock.now());
        if (ok) {
            log.info("[Modifier] REMOVE #" + id + " by " + by);
        }
        return ok;
    }

    public PriceComposer.Explanation explain(String town, String material, double drift) {
        return PriceComposer.explain(town, material, drift, all(), categories.get(), settings.get(), clock.now());
    }

    public double effective(String town, String material, double drift) {
        return explain(town, material, drift).factor();
    }

    public Categories categories() {
        return categories.get();
    }

    public CalendarClock clock() {
        return clock;
    }
}
