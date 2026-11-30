package com.pintland.econ.prosperity;

import com.pintland.econ.config.TownDef;
import com.pintland.econ.prosperity.ProsperitySettings.Band;
import com.pintland.econ.time.CalendarClock;
import com.pintland.econ.treasury.EconomyStateStore;
import com.pintland.econ.treasury.EconomyStateStore.ProsperityRow;
import com.pintland.econ.treasury.TreasuryService;
import com.pintland.econ.treasury.TreasuryStore.StorageException;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * Recomputes every town's prosperity on a schedule and keeps its restock band. The roster
 * push reads the bands to scale ESGUI restock timers, so a poor town restocks slowly (down to
 * the floor, never zero) and a booming town quickly. Prosperity moves no money.
 */
public final class ProsperityService {

    public record Town(String town, double index, Band band) {
    }

    private final TreasuryService treasury;
    private final EconomyStateStore state;
    private final Supplier<ProsperitySettings> settings;
    private final CalendarClock clock;
    private final Logger log;

    public ProsperityService(TreasuryService treasury, EconomyStateStore state, Supplier<ProsperitySettings> settings,
                             CalendarClock clock, Logger log) {
        this.treasury = treasury;
        this.state = state;
        this.settings = settings;
        this.clock = clock;
        this.log = log;
    }

    /** Recomputes all towns. Returns true if any town changed band (the caller then re-pushes rosters). */
    public boolean update() throws StorageException {
        ProsperitySettings s = settings.get();
        if (!s.enabled()) {
            return false;
        }
        long now = clock.now();
        long since = now - s.flowDays() * 86_400_000L;
        Map<String, ProsperityRow> before = state.prosperity();
        boolean changed = false;
        for (TownDef t : treasury.towns()) {
            long bal = treasury.getBalance(t.id()).orElse(0);
            double idx = Prosperity.index(bal, t.healthyBalance(), state.netChangeSince(t.id(), since),
                    state.tradeVolumeSince(t.id(), since), s);
            ProsperityRow old = before.get(t.id());
            Band current = old == null ? null : Prosperity.named(old.band(), s);
            Band next = Prosperity.band(idx, current, s);
            state.setProsperity(t.id(), next.name(), idx, now);
            if (current == null || !current.name().equals(next.name())) {
                changed |= current != null;
                log.info("[Prosperity] " + t.id() + " is " + next.name() + String.format(java.util.Locale.ROOT,
                        " (index %.2f): shops restock at x%.2f speed", idx, next.restock())
                        + (current == null ? "" : " (was " + current.name() + ")"));
            }
        }
        return changed;
    }

    /** Current band per town (towns never computed are "steady"-equivalent: restock x1). */
    public Map<String, Town> current() {
        ProsperitySettings s = settings.get();
        Map<String, Town> out = new HashMap<>();
        try {
            for (ProsperityRow r : state.prosperity().values()) {
                Band b = Prosperity.named(r.band(), s);
                if (b != null) {
                    out.put(r.town(), new Town(r.town(), r.index(), b));
                }
            }
        } catch (StorageException e) {
            log.warning("[Prosperity] Could not read bands: " + e.getMessage());
        }
        return out;
    }

    /** town -> band, for the roster push. Empty when prosperity is off (restock unscaled). */
    public Map<String, Band> bands() {
        Map<String, Band> out = new HashMap<>();
        if (settings.get().enabled()) {
            current().forEach((town, t) -> out.put(town, t.band()));
        }
        return out;
    }
}
