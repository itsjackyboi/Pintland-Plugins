package com.pintland.horror.effects;

import java.time.Duration;
import java.util.List;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import net.kyori.adventure.title.TitlePart;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Full-screen images. Each image is one glyph in the pack's bitmap font (assets/tipsyvibes/font/
 * scare.json) with a large height and ascent, sent as a title with zero fade. Swapping glyphs
 * every few ticks gives the catch scare its motion; real video is not possible in vanilla.
 */
public final class ScreenImages {

    private final JavaPlugin plugin;

    public ScreenImages(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    /** Glyphs are configured as hex code points, e.g. "E000". Bad entries are skipped. */
    public static String glyph(String hex) {
        try {
            return new String(Character.toChars(Integer.parseInt(hex.trim(), 16)));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private Component image(String glyph) {
        Key font = Key.key(plugin.getConfig().getString("screen-images.font", "tipsyvibes:scare"));
        return Component.text(glyph).font(font);
    }

    /** Shows one image for `ticks`, then clears it. */
    public void flash(Player p, String glyph, int ticks) {
        p.showTitle(Title.title(image(glyph), Component.empty(),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(ticks * 50L), Duration.ZERO)));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) {
                p.clearTitle();
            }
        }, ticks);
    }

    /** Cycles through `glyphs`, one every `interval` ticks, for `total` ticks, then clears. */
    public void animate(Player p, List<String> glyphs, int interval, int total) {
        if (glyphs.isEmpty()) {
            return;
        }
        int step = Math.max(1, interval);
        p.sendTitlePart(TitlePart.TIMES, Title.Times.times(Duration.ZERO, Duration.ofMillis((step + 2) * 50L), Duration.ZERO));
        for (int t = 0, i = 0; t < total; t += step, i++) {
            String g = glyphs.get(i % glyphs.size());
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline()) {
                    p.sendTitlePart(TitlePart.SUBTITLE, Component.empty());
                    p.sendTitlePart(TitlePart.TITLE, image(g));
                }
            }, t);
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) {
                p.clearTitle();
            }
        }, total);
    }
}
