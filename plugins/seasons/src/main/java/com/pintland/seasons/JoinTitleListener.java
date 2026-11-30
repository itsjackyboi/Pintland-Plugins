package com.pintland.seasons;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.time.Duration;

/**
 * Shows the Pintland date front and centre when a player joins:
 *
 * <pre>
 *              Mooringday
 *      in the 12th Keg of Goldsun
 * </pre>
 *
 * <p>The day name goes in the title and the keg/season in the subtitle, because the full date is
 * too long to read comfortably on one line.
 */
public final class JoinTitleListener implements Listener {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private final PintlandSeasonsPlugin plugin;

    public JoinTitleListener(PintlandSeasonsPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!plugin.getConfig().getBoolean("join-title.enabled", true)) {
            return;
        }
        Player player = event.getPlayer();

        // Titles sent in the same tick as the join are routinely swallowed while the client is
        // still finishing its own load, so give it a moment before showing anything. On a busy
        // server the client can still be on the loading-terrain screen well after this fires --
        // if players report never seeing it, this is the first number to raise.
        long delay = Math.max(0L, plugin.getConfig().getLong("join-title.delay-ticks", 40L));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline() && !titlesModShowsDate(player)) {
                show(player);
            }
        }, delay);
    }

    /**
     * Players with the Pintland Titles mod get a full day card from the PintlandTitles plugin instead,
     * so this plain title would only sit on top of it. Everyone else still gets this one. The mod's
     * client announces the {@code pintland:titles} channel on join, which is all this checks: no
     * dependency on either jar.
     */
    private boolean titlesModShowsDate(Player player) {
        return plugin.getConfig().getBoolean("join-title.leave-to-titles-mod", true)
                && Bukkit.getPluginManager().isPluginEnabled("PintlandTitles")
                && player.getListeningPluginChannels().contains("pintland:titles");
    }

    /** Shows the date card immediately. Also driven by {@code /pintland title} for testing. */
    public void show(Player player) {
        PintlandDate date = plugin.currentDate();
        Season season = plugin.currentSeason();

        Component title = LEGACY.deserialize(season.colour() + "§l" + date.kegDayName());
        Component subtitle = LEGACY.deserialize("§7" + date.kegPhrase(season));

        player.showTitle(Title.title(title, subtitle, Title.Times.times(
                ticks("fade-in-ticks", 10L),
                ticks("stay-ticks", 70L),
                ticks("fade-out-ticks", 20L))));
    }

    private Duration ticks(String key, long fallback) {
        long value = Math.max(0L, plugin.getConfig().getLong("join-title." + key, fallback));
        return Duration.ofMillis(value * 50L);
    }
}
