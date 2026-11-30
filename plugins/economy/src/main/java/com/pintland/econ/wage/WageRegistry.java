package com.pintland.econ.wage;

import com.pintland.econ.money.Money;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.logging.Logger;

/**
 * wages.yml: hand-editable, and rewritten by /pintecon wage set|remove.
 *
 * <pre>
 * wages:
 *   '12':
 *     payer: player:3f2a...   # or town:aleforge
 *     payer-name: Alice        # display only
 *     town: aleforge          # treasury that receives the wage
 *     amount: 10.0
 *     interval-minutes: 60
 * </pre>
 */
public final class WageRegistry {

    private final File file;
    private final Logger log;
    private final Map<Integer, WageEntry> entries = new TreeMap<>();

    public WageRegistry(File dataFolder, Logger log) {
        this.file = new File(dataFolder, "wages.yml");
        this.log = log;
    }

    public void load() {
        entries.clear();
        if (!file.exists()) {
            log.info("[Wage] wages.yml not found yet; 0 wage assignments. It is created by /pintecon wage set.");
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection sec = yaml.getConfigurationSection("wages");
        if (sec != null) {
            for (String key : sec.getKeys(false)) {
                WageEntry entry = parse(key, sec.getConfigurationSection(key));
                if (entry != null) {
                    entries.put(entry.npcId(), entry);
                }
            }
        }
        log.info("[Wage] Loaded " + entries.size() + " wage assignment(s) from wages.yml.");
    }

    private WageEntry parse(String key, ConfigurationSection s) {
        int npcId;
        try {
            npcId = Integer.parseInt(key);
        } catch (NumberFormatException e) {
            log.warning("[Wage] Skipping wages.yml entry '" + key + "': the key must be a Citizens NPC id.");
            return null;
        }
        if (s == null) {
            log.warning("[Wage] Skipping NPC " + key + ": entry is not a section.");
            return null;
        }
        Payer payer = Payer.parse(s.getString("payer"), s.getString("payer-name"));
        String town = s.getString("town");
        long amount = Money.fromDouble(s.getDouble("amount", -1));
        int interval = s.getInt("interval-minutes", -1);
        if (payer == null) {
            log.warning("[Wage] Skipping NPC " + key + ": 'payer' must be player:<uuid> or town:<id>.");
            return null;
        }
        if (town == null || town.isBlank()) {
            log.warning("[Wage] Skipping NPC " + key + ": missing 'town' (the treasury that receives the wage).");
            return null;
        }
        if (amount <= 0 || interval <= 0) {
            log.warning("[Wage] Skipping NPC " + key + ": 'amount' and 'interval-minutes' must be positive.");
            return null;
        }
        return new WageEntry(npcId, payer, town.toLowerCase(), amount, interval);
    }

    public Collection<WageEntry> all() {
        return Collections.unmodifiableCollection(entries.values());
    }

    public WageEntry get(int npcId) {
        return entries.get(npcId);
    }

    /** Adds or replaces, then saves. Returns false if the file couldn't be written (memory still updated). */
    public boolean put(WageEntry entry) {
        entries.put(entry.npcId(), entry);
        return save();
    }

    public boolean remove(int npcId) {
        entries.remove(npcId);
        return save();
    }

    private boolean save() {
        // Re-read first so keys this version doesn't know about survive the rewrite.
        YamlConfiguration yaml = file.exists() ? YamlConfiguration.loadConfiguration(file) : new YamlConfiguration();
        yaml.options().setHeader(java.util.List.of(
                "PintEcon NPC wages. Managed by /pintecon wage, safe to edit by hand (then /pintecon reload).",
                "payer: player:<uuid> or town:<id>. town: the treasury that receives the wage."));
        yaml.set("wages", null);
        for (WageEntry e : entries.values()) {
            String p = "wages." + e.npcId() + ".";
            yaml.set(p + "payer", e.payer().serialize());
            if (!e.payer().isTown()) {
                yaml.set(p + "payer-name", e.payer().playerName());
            }
            yaml.set(p + "town", e.town());
            yaml.set(p + "amount", Money.toDouble(e.amount()));
            yaml.set(p + "interval-minutes", e.intervalMinutes());
        }
        try {
            yaml.save(file);
            return true;
        } catch (IOException ex) {
            log.severe("[Wage] Could not save wages.yml: " + ex.getMessage());
            return false;
        }
    }
}
