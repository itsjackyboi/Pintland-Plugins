package com.pintland.shootordie.config;

import com.pintland.shootordie.game.SupportItem;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

/** Typed view of config.yml. Re-created on /sod reload. */
public final class Settings {

    public record ItemSettings(boolean enabled, int amount, String name, Color color,
                               int duration, int amplifier, int removeAfter, Material material) {}

    public record SoundSpec(Key key, float volume, float pitch) {}

    // game
    public final int minPlayers, maxPlayers, lobbyCountdown, startCountdown, killTimer;
    public final int spawnDelayMin, spawnDelayMax, unclaimedTime, intermission, endDelay;
    public final boolean autoStart, returnToLobby, fallDamage, environmentDamage, freezeDuringCountdown;
    // weapon
    public final boolean oneHitKill, melee;
    public final double damageMultiplier;
    public final int returnAfter;
    public final String weaponName;
    public final List<String> weaponLore;
    public final Color weaponBeam;
    // border
    public final double defaultBorderSize, borderDamage, pushStrength;
    // minigames
    public final double minigameBorderSize;
    public final int warningDistance, graceTime, checkInterval;
    // shrink
    public final boolean shrinkPercentMode;
    public final double shrinkPerRound, shrinkPercent, minSize;
    public final int shrinkAnimation;
    // voting
    public final int voteWindowAfterStart;
    public final boolean randomFirstRound;
    // drops
    public final int dropFirstDelay, dropIntervalMin, dropIntervalMax, dropAttempts;
    public final double ringMin, ringMax, dropSpacing;

    public final Map<SupportItem, ItemSettings> items = new EnumMap<>(SupportItem.class);
    private final Map<String, SoundSpec> sounds = new HashMap<>();

    public Settings(FileConfiguration c, Logger log) {
        minPlayers = Math.max(2, c.getInt("game.min-players", 3));
        maxPlayers = Math.max(minPlayers, c.getInt("game.max-players", 16));
        autoStart = c.getBoolean("game.auto-start", true);
        lobbyCountdown = Math.max(0, c.getInt("game.lobby-countdown", 10));
        startCountdown = Math.max(1, c.getInt("game.start-countdown", 5));
        killTimer = Math.max(1, c.getInt("game.kill-timer", 20));
        int dMin = Math.max(0, c.getInt("game.weapon-spawn-delay.min", 3));
        int dMax = Math.max(dMin, c.getInt("game.weapon-spawn-delay.max", 8));
        spawnDelayMin = dMin;
        spawnDelayMax = dMax;
        unclaimedTime = Math.max(1, c.getInt("game.unclaimed-weapon-time", 15));
        intermission = Math.max(1, c.getInt("game.intermission", 3));
        endDelay = Math.max(1, c.getInt("game.end-delay", 10));
        returnToLobby = !"original".equalsIgnoreCase(c.getString("game.return-to", "lobby"));
        fallDamage = c.getBoolean("game.fall-damage", false);
        environmentDamage = c.getBoolean("game.environment-damage", false);
        freezeDuringCountdown = c.getBoolean("game.freeze-during-countdown", true);

        oneHitKill = c.getBoolean("weapon.one-hit-kill", true);
        damageMultiplier = Math.max(0, c.getDouble("weapon.damage-multiplier", 1.0));
        melee = c.getBoolean("weapon.melee", true);
        returnAfter = Math.max(1, c.getInt("weapon.return-after", 4));
        weaponName = c.getString("weapon.name", "<gold>Hot Trident");
        weaponLore = new ArrayList<>(c.getStringList("weapon.lore"));
        weaponBeam = color(c.getString("weapon.beam-color"), Color.AQUA, log);

        defaultBorderSize = Math.max(4, c.getDouble("border.default-size", 60));
        double size = c.getDouble("minigames.border-size", c.getDouble("game-night.border-size", 0)); // its old name
        minigameBorderSize = size > 0 ? Math.max(4, size) : defaultBorderSize;
        warningDistance = Math.max(0, c.getInt("border.warning-distance", 3));
        borderDamage = Math.max(0, c.getDouble("border.damage", 2.0));
        graceTime = Math.max(1, c.getInt("border.grace-time", 3));
        checkInterval = Math.max(1, c.getInt("border.check-interval-ticks", 5));
        pushStrength = Math.max(0.1, c.getDouble("border.push-strength", 0.6));

        shrinkPercentMode = "percent".equalsIgnoreCase(c.getString("shrink.mode", "blocks"));
        shrinkPerRound = Math.max(0, c.getDouble("shrink.per-round", 6));
        shrinkPercent = Math.min(90, Math.max(0, c.getDouble("shrink.percent", 15)));
        minSize = Math.max(4, c.getDouble("shrink.min-size", 12));
        shrinkAnimation = Math.max(1, Math.min(intermission, c.getInt("shrink.animation", 3)));

        voteWindowAfterStart = Math.max(0, c.getInt("voting.window-after-start", 5));
        randomFirstRound = c.getBoolean("voting.random-first-round", true);

        dropFirstDelay = Math.max(0, c.getInt("drops.first-delay", 4));
        int iMin = Math.max(0, c.getInt("drops.interval.min", 1));
        dropIntervalMin = iMin;
        dropIntervalMax = Math.max(iMin, c.getInt("drops.interval.max", 3));
        double rMin = clamp(c.getDouble("drops.ring.min", 0.35), 0.0, 0.95);
        ringMin = rMin;
        ringMax = clamp(c.getDouble("drops.ring.max", 0.80), rMin, 0.95);
        dropSpacing = Math.max(0, c.getDouble("drops.min-spacing", 4));
        dropAttempts = Math.max(1, c.getInt("drops.max-attempts", 20));

        for (SupportItem item : SupportItem.values()) {
            ConfigurationSection s = c.getConfigurationSection("items." + item.id);
            if (s == null) {
                items.put(item, new ItemSettings(false, 1, item.id, Color.WHITE, 0, 0, 10, item.defaultMaterial));
                continue;
            }
            Material mat = item.defaultMaterial;
            if (item == SupportItem.WOOL) {
                Material m = Material.matchMaterial(s.getString("material", "PINK_WOOL"));
                if (m != null && m.isBlock() && m.name().endsWith("_WOOL")) mat = m;
                else log.warning("items.wool.material must be a wool block, using PINK_WOOL");
            }
            items.put(item, new ItemSettings(
                    s.getBoolean("enabled", true),
                    Math.max(1, Math.min(64, s.getInt("amount", 1))),
                    s.getString("name", item.id),
                    color(s.getString("color"), Color.WHITE, log),
                    Math.max(1, s.getInt("duration", 5)),
                    Math.max(0, s.getInt("amplifier", 0)),
                    Math.max(1, s.getInt("remove-after", 10)),
                    mat));
        }

        ConfigurationSection snd = c.getConfigurationSection("sounds");
        if (snd != null) {
            for (String id : snd.getKeys(false)) {
                String key = snd.getString(id + ".key");
                if (key == null || key.isBlank()) continue;
                try {
                    sounds.put(id, new SoundSpec(Key.key(key.toLowerCase(Locale.ROOT)),
                            (float) snd.getDouble(id + ".volume", 1.0), (float) snd.getDouble(id + ".pitch", 1.0)));
                } catch (Exception e) {
                    log.warning("Invalid sound key for sounds." + id + ": " + key);
                }
            }
        }
    }

    public ItemSettings item(SupportItem item) {
        return items.get(item);
    }

    public List<SupportItem> enabledItems() {
        List<SupportItem> list = new ArrayList<>();
        for (SupportItem item : SupportItem.values()) {
            if (items.get(item).enabled()) list.add(item);
        }
        return list;
    }

    public void play(Audience audience, String id) {
        SoundSpec s = sounds.get(id);
        if (s != null) audience.playSound(Sound.sound(s.key(), Sound.Source.MASTER, s.volume(), s.pitch()));
    }

    public void play(Audience audience, String id, float pitch) {
        SoundSpec s = sounds.get(id);
        if (s != null) audience.playSound(Sound.sound(s.key(), Sound.Source.MASTER, s.volume(), pitch));
    }

    /** Positional sound at a location for everyone nearby. */
    public void playAt(Location loc, String id) {
        SoundSpec s = sounds.get(id);
        if (s != null && loc.getWorld() != null) {
            loc.getWorld().playSound(Sound.sound(s.key(), Sound.Source.MASTER, s.volume(), s.pitch()),
                    loc.getX(), loc.getY(), loc.getZ());
        }
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    private static Color color(String hex, Color def, Logger log) {
        if (hex == null) return def;
        String h = hex.trim();
        if (h.startsWith("#")) h = h.substring(1);
        try {
            return Color.fromRGB(Integer.parseInt(h, 16) & 0xFFFFFF);
        } catch (NumberFormatException e) {
            log.warning("Invalid colour '" + hex + "', expected #RRGGBB");
            return def;
        }
    }
}
