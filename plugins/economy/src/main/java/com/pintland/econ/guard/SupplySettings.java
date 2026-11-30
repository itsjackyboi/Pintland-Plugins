package com.pintland.econ.guard;

import com.pintland.econ.money.Money;
import com.pintland.econ.roster.RosterShop.TillSpec;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;

import java.util.logging.Logger;

/**
 * money-supply: and tills: sections of config.yml. Amounts in cents.
 *
 * @param enabled        fixed money supply on (Vault guard, auditor, tills enforced)
 * @param reserveSeed    Duckets the Isles Reserve starts with at genesis (only used once)
 * @param stipend        paid from the reserve to each new player on first join
 * @param auditMinutes   how often the auditor recounts every balance
 * @param autoCorrect    let the reserve absorb leaks so the total stays exactly fixed
 * @param tillDefaults   till settings for roster shops without their own "till:"
 * @param sweepMinutes   how often tills are swept/topped up
 */
public record SupplySettings(boolean enabled, long reserveSeed, long stipend, int auditMinutes, boolean autoCorrect,
                             TillSpec tillDefaults, int sweepMinutes) {

    public static SupplySettings load(ConfigurationSection ms, ConfigurationSection tills, Logger log) {
        ms = ms != null ? ms : new MemoryConfiguration();
        tills = tills != null ? tills : new MemoryConfiguration();
        int audit = Math.max(1, ms.getInt("audit-minutes", 5));
        long target = Money.fromDouble(Math.max(0, tills.getDouble("default-target", 500)));
        long max = Math.max(target, Money.fromDouble(tills.getDouble("default-max", 2000)));
        long start = Math.min(max, Money.fromDouble(Math.max(0, tills.getDouble("default-start", 500))));
        SupplySettings s = new SupplySettings(
                ms.getBoolean("enabled", true),
                Money.fromDouble(Math.max(0, ms.getDouble("reserve-seed", 100_000))),
                Money.fromDouble(Math.max(0, ms.getDouble("new-player-stipend", 100))),
                audit,
                ms.getBoolean("auto-correct-leaks", true),
                new TillSpec(start, target, max),
                Math.max(5, tills.getInt("sweep-minutes", 60)));
        log.info("[Config] Money supply " + (s.enabled ? "FIXED (audit every " + audit + "m, auto-correct "
                + s.autoCorrect + ", stipend " + Money.plain(s.stipend) + ")" : "not fixed")
                + "; till defaults start/target/max " + Money.plain(start) + "/" + Money.plain(target) + "/"
                + Money.plain(max) + ", sweep every " + s.sweepMinutes + "m");
        return s;
    }
}
