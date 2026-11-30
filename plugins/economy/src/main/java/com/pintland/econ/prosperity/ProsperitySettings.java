package com.pintland.econ.prosperity;

import com.pintland.econ.money.Money;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.logging.Logger;

/**
 * prosperity: section of config.yml.
 *
 * @param weightHealth   weight of treasury ÷ healthy-balance
 * @param weightFlow     weight of the treasury's net change over flowDays
 * @param weightVolume   weight of shop trade volume over flowDays
 * @param busyPerDay     trade volume (cents/day) that counts as fully busy
 * @param bands          restock bands, ordered from poorest to richest
 * @param recoveryMargin index points a town must clear above a band's floor to move UP into it
 */
public record ProsperitySettings(boolean enabled, double weightHealth, double weightFlow, double weightVolume,
                                 int flowDays, long busyPerDay, List<Band> bands, double recoveryMargin,
                                 int updateMinutes) {

    /**
     * @param from    lowest prosperity index (0-1) for this band
     * @param restock how fast shops restock: 0.5 = half speed (timers twice as long), 1.5 = 50% faster
     */
    public record Band(String name, double from, double restock) {
    }

    public static final List<Band> DEFAULT_BANDS = List.of(
            new Band("destitute", 0.00, 0.25),
            new Band("poor", 0.20, 0.50),
            new Band("steady", 0.40, 1.00),
            new Band("thriving", 0.65, 1.25),
            new Band("booming", 0.85, 1.50));

    public static final ProsperitySettings DEFAULTS = new ProsperitySettings(true, 0.5, 0.3, 0.2, 7, 2_000_00,
            DEFAULT_BANDS, 0.05, 60);

    public static ProsperitySettings load(ConfigurationSection s, Logger log) {
        s = s != null ? s : new MemoryConfiguration();
        double wh = Math.max(0, s.getDouble("weights.treasury", 0.5));
        double wf = Math.max(0, s.getDouble("weights.net-flow", 0.3));
        double wv = Math.max(0, s.getDouble("weights.trade-volume", 0.2));
        if (wh + wf + wv <= 0) {
            log.warning("[Config] prosperity weights are all 0; using 0.5 / 0.3 / 0.2.");
            wh = 0.5;
            wf = 0.3;
            wv = 0.2;
        }
        double floor = clamp(s.getDouble("restock-floor", 0.25), 0.05, 1);
        double ceiling = clamp(s.getDouble("restock-ceiling", 1.5), 1, 4);
        List<Band> bands = new ArrayList<>();
        ConfigurationSection b = s.getConfigurationSection("bands");
        if (b != null) {
            for (String name : b.getKeys(false)) {
                bands.add(new Band(name, clamp(b.getDouble(name + ".from", 0), 0, 1),
                        clamp(b.getDouble(name + ".restock", 1), floor, ceiling)));
            }
        }
        if (bands.isEmpty()) {
            for (Band d : DEFAULT_BANDS) {
                bands.add(new Band(d.name(), d.from(), clamp(d.restock(), floor, ceiling)));
            }
        }
        bands.sort(Comparator.comparingDouble(Band::from));
        if (bands.get(0).from() > 0) {
            Band first = bands.get(0);
            bands.set(0, new Band(first.name(), 0, first.restock()));
        }
        ProsperitySettings p = new ProsperitySettings(s.getBoolean("enabled", true), wh, wf, wv,
                Math.max(1, s.getInt("window-days", 7)), Money.fromDouble(Math.max(1, s.getDouble("busy-trade-per-day", 2000))),
                List.copyOf(bands), Math.max(0, s.getDouble("recovery-margin", 0.05)), Math.max(5, s.getInt("update-minutes", 60)));
        StringBuilder sb = new StringBuilder();
        bands.forEach(x -> sb.append(sb.length() > 0 ? ", " : "").append(x.name()).append(" x").append(x.restock()));
        log.info("[Config] Prosperity " + (p.enabled ? "on" : "off") + ": restock bands " + sb + " (floor x" + floor
                + "), weights treasury " + wh + " / flow " + wf + " / volume " + wv);
        return p;
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
