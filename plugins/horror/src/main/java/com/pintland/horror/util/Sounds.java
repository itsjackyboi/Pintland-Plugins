package com.pintland.horror.util;

import java.util.Locale;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Plays the plugin's sounds to one player at a time. Sound names are looked up under sounds: in
 * config.yml, so any of them can point at a custom pack sound or a vanilla one.
 */
public final class Sounds {

    private final JavaPlugin plugin;

    public Sounds(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public String key(String name) {
        return plugin.getConfig().getString("sounds." + name, "tipsyvibes:" + name);
    }

    public SoundCategory category() {
        try {
            return SoundCategory.valueOf(plugin.getConfig().getString("sound-category", "master").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return SoundCategory.MASTER;
        }
    }

    /** A sound that follows the listener, as if it were inside their head. Only they hear it. */
    public void playSelf(Player listener, String name, double volume, double pitch) {
        if (volume > 0) {
            listener.playSound(listener, key(name), category(), (float) volume, (float) pitch);
        }
    }

    /**
     * A sound at a place in the world, heard only by this listener, with normal distance falloff.
     * Minecraft's falloff reaches silence at 16 blocks times the volume (for volumes above 1).
     */
    public void playAt(Player listener, Location at, String name, double volume, double pitch) {
        if (volume > 0) {
            listener.playSound(at, key(name), category(), (float) volume, (float) pitch);
        }
    }

    public void stop(Player listener, String name) {
        listener.stopSound(key(name), category());
    }
}
