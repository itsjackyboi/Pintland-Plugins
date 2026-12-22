package com.pintland.minigameshub.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

/**
 * Brings a version 1 config.yml up to date, once. The old file is kept as config-1.0-backup.yml. Towns, the hub,
 * the wild, champion commands and the round length carry over; vote times and messages start from the new defaults.
 */
public final class ConfigUpgrade {

    private static final List<String> KEEP = List.of("min-players", "games-per-round", "timing.max-match-minutes",
            "timing.finale-seconds", "hub", "random-location", "cities", "champion-commands");

    private ConfigUpgrade() {}

    /** Version 1 was called Game Night and had its own folder. Copy what's in it; the old folder stays as it was. */
    private static void fromOldName(JavaPlugin plugin) {
        File old = new File(plugin.getDataFolder().getParentFile(), "PintlandGameNight");
        if (!old.isDirectory()) return;
        try {
            Files.createDirectories(plugin.getDataFolder().toPath());
            for (String name : List.of("stats.yml", "games.yml", "config.yml")) {
                File from = new File(old, name), to = new File(plugin.getDataFolder(), name);
                if (from.isFile() && !to.exists()) Files.copy(from.toPath(), to.toPath());
            }
            plugin.getLogger().info("Settings and stats were copied from the old PintlandGameNight folder.");
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Couldn't copy the old PintlandGameNight folder", e);
        }
    }

    /** @return the games version 1 had in its disabled-games list */
    public static List<String> run(JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), "config.yml");
        if (!file.isFile()) fromOldName(plugin);
        if (!file.isFile()) return List.of();
        YamlConfiguration old = YamlConfiguration.loadConfiguration(file);
        if (old.contains("config-version") || !old.contains("vote")) return List.of();
        List<String> off = old.getStringList("disabled-games").stream().map(s -> s.toLowerCase(Locale.ROOT)).toList();
        File backup = new File(plugin.getDataFolder(), "config-1.0-backup.yml");
        try (var in = new InputStreamReader(plugin.getResource("config.yml"), StandardCharsets.UTF_8)) {
            if (!backup.exists()) Files.copy(file.toPath(), backup.toPath());
            YamlConfiguration fresh = YamlConfiguration.loadConfiguration(in);
            for (String key : KEEP) {
                if (!old.contains(key)) continue;
                fresh.set(key, null);
                fresh.set(key, old.get(key));
            }
            fresh.save(file);
            plugin.getLogger().info("config.yml was updated for version 2. Your old one is " + backup.getName() + ".");
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Couldn't update config.yml", e);
        }
        return off;
    }
}
