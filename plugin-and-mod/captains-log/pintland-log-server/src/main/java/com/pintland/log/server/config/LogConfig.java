package com.pintland.log.server.config;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

/** Typed view of config.yml. Re-created on /log reload. */
public final class LogConfig {

    private final FileConfiguration cfg;

    public LogConfig(FileConfiguration cfg) {
        this.cfg = cfg;
    }

    public String databaseFile() {
        return cfg.getString("database.file", "log.db");
    }

    public boolean debug() {
        return cfg.getBoolean("debug", false);
    }

    public int pageCharLimit() {
        return cfg.getInt("limits.journal-page-chars", 20000);
    }

    public Set<String> clientWritableTabs() {
        return Set.copyOf(cfg.getStringList("limits.client-writable-tabs"));
    }

    /**
     * Whether travel (first visits now, the route map later) is recorded in this game mode.
     * Matches Bukkit's GameMode names, ignoring case. Default: survival only.
     */
    public boolean tracksTravel(String gameMode) {
        List<String> modes = cfg.isList("tracking.game-modes") ? cfg.getStringList("tracking.game-modes") : List.of("SURVIVAL");
        return modes.stream().anyMatch(m -> m.equalsIgnoreCase(gameMode));
    }

    /**
     * Whether this automatic event is written in this game mode ({@code events.<type>.game-modes}).
     * Deaths, notable items and NPC meetings default to survival and adventure, so creative
     * building never fills the log; Ducket transactions count in any mode.
     */
    public boolean eventAllowsMode(String type, String gameMode) {
        String key = "events." + type + ".game-modes";
        List<String> modes;
        if (cfg.isList(key)) {
            modes = cfg.getStringList(key);
        } else if (type.startsWith("duckets") || type.equals("gm")) {
            return true;
        } else {
            modes = List.of("SURVIVAL", "ADVENTURE");
        }
        return modes.stream().anyMatch(m -> m.equalsIgnoreCase(gameMode));
    }

    /** Smallest balance change (either way) that earns a log entry. */
    public long ducketThreshold() {
        return cfg.getLong("events.duckets.threshold", 1000);
    }

    public List<Map<?, ?>> notableItemRules() {
        return cfg.getMapList("events.notable-item.match");
    }

    public int backupKeep() {
        return cfg.getInt("backups.keep", 14);
    }

    public boolean backupsEnabled() {
        return cfg.getBoolean("backups.enabled", true);
    }

    /** Largest stored sketch, compressed. */
    public int sketchMaxBytes() {
        return cfg.getInt("limits.sketch-kb", 256) * 1024;
    }

    /** Discord webhook for the "post to Discord" button. Empty means off. */
    public String discordWebhook() {
        return cfg.getBoolean("discord.enabled", false) ? cfg.getString("discord.webhook-url", "") : "";
    }

    /** How often a recording lore event samples where its players are. */
    public int loreSampleSeconds() {
        return cfg.getInt("lore-events.sample-seconds", 5);
    }

    /** Largest area (blocks across) a Concept chart covers. */
    public int loreMaxSpan() {
        return cfg.getInt("lore-events.max-span", 1500);
    }

    public int quoteBuffer() {
        return cfg.getInt("quotes.remember-lines", 20);
    }

    public boolean eventEnabled(String type) {
        return cfg.getBoolean("events." + type + ".enabled", true);
    }

    public List<String> firstVisitIgnore() {
        return cfg.getStringList("events.first-visit.ignore-regions");
    }

    public Map<String, String> firstVisitNames() {
        Map<String, String> out = new HashMap<>();
        ConfigurationSection s = cfg.getConfigurationSection("events.first-visit.names");
        if (s != null) {
            for (String key : s.getKeys(false)) {
                out.put(key, s.getString(key));
            }
        }
        return out;
    }

    public Customization customization() {
        return new Customization(Set.copyOf(cfg.getStringList("customization.locks")),
                cfg.getInt("customization.max-custom-tabs", 12),
                cfg.getInt("customization.max-wording-length", 300),
                cfg.getBoolean("customization.allow-own-wording", true),
                cfg.getBoolean("customization.pigments-need-items", true),
                Math.max(0, cfg.getInt("customization.press-minutes", 20)),
                cfg.getBoolean("customization.press-consumes-item", false),
                cfg.getBoolean("customization.allow-uploads", true),
                cfg.getInt("customization.max-image-kb", 256),
                cfg.getInt("customization.image-quota-mb", 50),
                cfg.getBoolean("customization.photo-notes", true));
    }
}
