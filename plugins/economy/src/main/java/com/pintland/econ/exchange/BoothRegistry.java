package com.pintland.econ.exchange;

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
 * exchange.yml: hand-editable, and rewritten by /pintecon exchange booth ...
 *
 * <pre>
 * booths:
 *   aleforge_bureau:
 *     town: aleforge
 *     type: standard          # or black_market
 *     world: world
 *     region: pintecon_fx_aleforge_bureau
 *     managed-region: true    # PintEcon created the region and deletes it with the booth
 *     npc: 12                 # Citizens NPC id (optional)
 *     media: [shanty_shell]   # optional; empty = every medium the town has a rate for
 *     spread: 0.08            # optional override
 * </pre>
 */
public final class BoothRegistry {

    private final File file;
    private final Logger log;
    private final Map<String, Booth> booths = new TreeMap<>();

    public BoothRegistry(File dataFolder, Logger log) {
        this.file = new File(dataFolder, "exchange.yml");
        this.log = log;
    }

    public void load() {
        booths.clear();
        if (!file.exists()) {
            log.info("[Exchange] exchange.yml not found yet; 0 booths. It is created by /pintecon exchange booth create.");
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection sec = yaml.getConfigurationSection("booths");
        if (sec != null) {
            for (String key : sec.getKeys(false)) {
                ConfigurationSection s = sec.getConfigurationSection(key);
                String name = key.toLowerCase(Locale.ROOT);
                if (s == null || s.getString("town") == null || !name.matches("[a-z0-9_]{1,32}")) {
                    log.warning("[Exchange] Skipping exchange.yml booth '" + key + "': needs a town and a 1-32 char a-z0-9_ name.");
                    continue;
                }
                Booth.Type type = s.getString("type", "standard").toLowerCase(Locale.ROOT).startsWith("black")
                        ? Booth.Type.BLACK_MARKET : Booth.Type.STANDARD;
                String region = s.getString("region");
                booths.put(name, new Booth(name, s.getString("town").toLowerCase(Locale.ROOT), type, s.getString("world"),
                        region == null ? null : region.toLowerCase(Locale.ROOT), s.getBoolean("managed-region", false),
                        s.getInt("npc", -1), s.getStringList("media").stream().map(m -> m.toLowerCase(Locale.ROOT)).toList(),
                        s.getDouble("spread", -1)));
            }
        }
        log.info("[Exchange] Loaded " + booths.size() + " booth(s) from exchange.yml.");
    }

    public Collection<Booth> all() {
        return Collections.unmodifiableCollection(booths.values());
    }

    public Booth get(String name) {
        return name == null ? null : booths.get(name.toLowerCase(Locale.ROOT));
    }

    public Booth byNpc(int npcId) {
        return booths.values().stream().filter(b -> b.npcId() == npcId && npcId >= 0).findFirst().orElse(null);
    }

    public Booth byRegion(String world, Collection<String> regionIds) {
        return booths.values().stream()
                .filter(b -> b.region() != null && b.world() != null && b.world().equals(world) && regionIds.contains(b.region()))
                .findFirst().orElse(null);
    }

    public boolean put(Booth booth) {
        booths.put(booth.name(), booth);
        return save();
    }

    public boolean remove(String name) {
        booths.remove(name.toLowerCase(Locale.ROOT));
        return save();
    }

    private boolean save() {
        YamlConfiguration yaml = file.exists() ? YamlConfiguration.loadConfiguration(file) : new YamlConfiguration();
        yaml.options().setHeader(List.of(
                "PintEcon exchange booths. Managed by /pintecon exchange booth, safe to edit by hand (then /pintecon reload).",
                "type: standard (town float, spread to the treasury) or black_market (GM-funded pool, no tax, random hours).",
                "region: a WorldGuard region id in 'world'. npc: a Citizens NPC id. media: [] = every medium the town rates."));
        yaml.set("booths", null);
        for (Booth b : booths.values()) {
            String p = "booths." + b.name() + ".";
            yaml.set(p + "town", b.town());
            yaml.set(p + "type", b.blackMarket() ? "black_market" : "standard");
            if (b.region() != null) {
                yaml.set(p + "world", b.world());
                yaml.set(p + "region", b.region());
                yaml.set(p + "managed-region", b.managedRegion());
            }
            if (b.npcId() >= 0) {
                yaml.set(p + "npc", b.npcId());
            }
            yaml.set(p + "media", b.media());
            if (b.spread() >= 0) {
                yaml.set(p + "spread", b.spread());
            }
        }
        try {
            yaml.save(file);
            return true;
        } catch (IOException ex) {
            log.severe("[Exchange] Could not save exchange.yml: " + ex.getMessage());
            return false;
        }
    }
}
