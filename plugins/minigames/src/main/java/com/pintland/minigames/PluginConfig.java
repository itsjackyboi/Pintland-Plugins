package com.pintland.minigames;

import org.bukkit.configuration.file.FileConfiguration;

import java.util.logging.Logger;

/** Typed, immutable snapshot of config.yml. Rebuilt on every reload. */
public record PluginConfig(int defaultRadius, long cooldownMillis, int checkIntervalTicks, String inviteMessage) {

    public static final int MIN_RADIUS = 1;
    public static final int MAX_RADIUS = 128;

    static final String DEFAULT_INVITE = "<gray>[<white><game></white>]</gray> <green>Click here to play!</green>";

    public static PluginConfig load(FileConfiguration cfg, Logger log) {
        int radius = cfg.getInt("default-radius", 8);
        if (radius < MIN_RADIUS || radius > MAX_RADIUS) {
            log.warning("default-radius " + radius + " is out of range " + MIN_RADIUS + "-" + MAX_RADIUS + "; using 8.");
            radius = 8;
        }

        long cooldownSeconds = cfg.getLong("cooldown-seconds", 300);
        if (cooldownSeconds < 0) {
            log.warning("cooldown-seconds cannot be negative; using 300.");
            cooldownSeconds = 300;
        }

        int interval = cfg.getInt("check-interval-ticks", 20);
        if (interval < 1) {
            log.warning("check-interval-ticks must be at least 1; using 20.");
            interval = 20;
        }

        String message = cfg.getString("invite-message", DEFAULT_INVITE);
        if (message == null || message.isBlank()) {
            message = DEFAULT_INVITE;
        }

        return new PluginConfig(radius, cooldownSeconds * 1000L, interval, message);
    }
}
