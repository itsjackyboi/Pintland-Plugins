package com.pintland.titles.server;

import java.util.Locale;
import org.bukkit.configuration.file.FileConfiguration;

/** config.yml, read once per load. */
public record TitlesConfig(int cooldownSeconds, boolean scrollOnReturn, String rumorRotation, String dateFallback,
                           boolean dayCardOnJoin, boolean debug) {

    public static TitlesConfig from(FileConfiguration c) {
        String rotation = c.getString("rumor-rotation", "daily").toLowerCase(Locale.ROOT);
        if (!rotation.equals("daily") && !rotation.equals("random") && !rotation.equals("first")) {
            rotation = "daily";
        }
        return new TitlesConfig(Math.max(0, c.getInt("cooldown-seconds", 300)), c.getBoolean("scroll-on-return", true),
                rotation, c.getString("date.fallback", ""), c.getBoolean("day-card.on-join", true), c.getBoolean("debug", false));
    }
}
