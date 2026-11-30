package com.pintland.econ.toll;

import com.pintland.econ.money.Money;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.logging.Logger;

/**
 * tolls.yml: hand-editable, and rewritten by /pintecon toll create|link|remove.
 *
 * <pre>
 * tolls:
 *   barley_road_north:
 *     world: world
 *     region: pintecon_toll_barley_road_north
 *     town: aleforge
 *     fee: 2.0
 *     cooldown-minutes: 10
 *     managed: true        # PintEcon created the region and deletes it with the toll
 * </pre>
 */
public final class TollRegistry {

    private final File file;
    private final Logger log;
    private final Map<String, TollZone> zones = new TreeMap<>();

    public TollRegistry(File dataFolder, Logger log) {
        this.file = new File(dataFolder, "tolls.yml");
        this.log = log;
    }

    public void load(int defaultCooldownMinutes) {
        zones.clear();
        if (!file.exists()) {
            log.info("[Toll] tolls.yml not found yet; 0 toll zones. It is created by /pintecon toll create|link.");
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection sec = yaml.getConfigurationSection("tolls");
        if (sec != null) {
            for (String name : sec.getKeys(false)) {
                ConfigurationSection s = sec.getConfigurationSection(name);
                if (s == null) {
                    continue;
                }
                String world = s.getString("world");
                String region = s.getString("region");
                String town = s.getString("town");
                long fee = Money.fromDouble(s.getDouble("fee", -1));
                int cooldown = s.getInt("cooldown-minutes", defaultCooldownMinutes);
                if (world == null || region == null || town == null || fee <= 0 || cooldown < 0) {
                    log.warning("[Toll] Skipping tolls.yml entry '" + name
                            + "': needs world, region, town, a positive fee and a non-negative cooldown-minutes.");
                    continue;
                }
                zones.put(name.toLowerCase(Locale.ROOT), new TollZone(name.toLowerCase(Locale.ROOT), world,
                        region.toLowerCase(Locale.ROOT), town.toLowerCase(Locale.ROOT), fee, cooldown,
                        s.getBoolean("managed", false)));
            }
        }
        log.info("[Toll] Loaded " + zones.size() + " toll zone(s) from tolls.yml.");
    }

    public Collection<TollZone> all() {
        return Collections.unmodifiableCollection(zones.values());
    }

    public TollZone get(String name) {
        return name == null ? null : zones.get(name.toLowerCase(Locale.ROOT));
    }

    public boolean put(TollZone zone) {
        zones.put(zone.name(), zone);
        return save();
    }

    public boolean remove(String name) {
        zones.remove(name.toLowerCase(Locale.ROOT));
        return save();
    }

    private boolean save() {
        YamlConfiguration yaml = file.exists() ? YamlConfiguration.loadConfiguration(file) : new YamlConfiguration();
        yaml.options().setHeader(List.of(
                "PintEcon toll zones. Managed by /pintecon toll, safe to edit by hand (then /pintecon reload).",
                "region: a WorldGuard region id in 'world'. managed: true = PintEcon deletes the region with the toll."));
        yaml.set("tolls", null);
        for (TollZone z : zones.values()) {
            String p = "tolls." + z.name() + ".";
            yaml.set(p + "world", z.world());
            yaml.set(p + "region", z.region());
            yaml.set(p + "town", z.town());
            yaml.set(p + "fee", Money.toDouble(z.fee()));
            yaml.set(p + "cooldown-minutes", z.cooldownMinutes());
            yaml.set(p + "managed", z.managed());
        }
        try {
            yaml.save(file);
            return true;
        } catch (IOException ex) {
            log.severe("[Toll] Could not save tolls.yml: " + ex.getMessage());
            return false;
        }
    }
}
