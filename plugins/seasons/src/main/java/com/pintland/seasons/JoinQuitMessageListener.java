package com.pintland.seasons;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.util.List;
import java.util.Random;
import java.util.regex.Pattern;

/**
 * Replaces the "X joined the game" / "X left the game" lines with one picked at random from
 * {@code join-quit-messages} in config.yml.
 *
 * <p>This rewrites the event's own message rather than broadcasting a new one, so anything that
 * hides a join (vanish, silent join) keeps working: if the message has already been removed by
 * the time this runs, it is left removed.
 */
public final class JoinQuitMessageListener implements Listener {

    /** {@code &6} codes, plus {@code &#rrggbb} hex colours. */
    private static final LegacyComponentSerializer AMPERSAND = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();

    private final PintlandSeasonsPlugin plugin;
    private final Random random = new Random();

    private boolean enabled;
    private String colour = "";
    private MessagePool join = new MessagePool(List.of());
    private MessagePool quit = new MessagePool(List.of());

    public JoinQuitMessageListener(PintlandSeasonsPlugin plugin) {
        this.plugin = plugin;
    }

    /** Re-reads the message lists. Called from {@link PintlandSeasonsPlugin#loadSettings()}. */
    public void reload() {
        ConfigurationSection root = plugin.getConfig().getConfigurationSection("join-quit-messages");
        if (root == null) {
            enabled = false;
            return;
        }
        enabled = root.getBoolean("enabled", true);
        colour = root.getString("colour", "&e");
        join = new MessagePool(root.getStringList("join"));
        quit = new MessagePool(root.getStringList("quit"));
        if (enabled) {
            warnIfEssentialsOverrides();
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onJoin(PlayerJoinEvent event) {
        if (!enabled || event.joinMessage() == null) {
            return;
        }
        Component message = joinMessage(event.getPlayer());
        if (message != null) {
            event.joinMessage(message);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onQuit(PlayerQuitEvent event) {
        if (!enabled || event.quitMessage() == null) {
            return;
        }
        Component message = quitMessage(event.getPlayer());
        if (message != null) {
            event.quitMessage(message);
        }
    }

    /** A freshly picked join line for this player, or null if there are none to pick from. */
    public Component joinMessage(Player player) {
        String template = join.pick(random);
        // The joining player is already counted as online.
        return template == null ? null : render(template, player, Bukkit.getOnlinePlayers().size());
    }

    /** A freshly picked quit line for this player, or null if there are none to pick from. */
    public Component quitMessage(Player player) {
        String template = quit.pick(random);
        // The leaving player is still counted as online while the quit event runs.
        return template == null ? null : render(template, player, Math.max(0, Bukkit.getOnlinePlayers().size() - 1));
    }

    private Component render(String template, Player player, int online) {
        PintlandDate date = plugin.currentDate();
        Season season = plugin.currentSeason();
        return AMPERSAND.deserialize(colour + template)
                .replaceText(literal("{PLAYER}", player.displayName()))
                .replaceText(literal("{USERNAME}", Component.text(player.getName())))
                .replaceText(literal("{ONLINE}", Component.text(online)))
                .replaceText(literal("{SEASON}", Component.text(season.displayName())))
                .replaceText(literal("{DAY}", Component.text(date.kegDayName())));
    }

    /** Matches {@code {PLAYER}}, {@code {player}}, {@code {Player}}... */
    private static TextReplacementConfig literal(String token, ComponentLike value) {
        return TextReplacementConfig.builder()
                .match(Pattern.compile(Pattern.quote(token), Pattern.CASE_INSENSITIVE))
                .replacement(value)
                .build();
    }

    /**
     * EssentialsX's own custom-join-message / custom-quit-message run after this listener and
     * replace whatever it set, so these lists would silently never show. Say so in the console.
     */
    private void warnIfEssentialsOverrides() {
        Plugin essentials = Bukkit.getPluginManager().getPlugin("Essentials");
        if (essentials == null) {
            return;
        }
        File file = new File(essentials.getDataFolder(), "config.yml");
        if (!file.isFile()) {
            return;
        }
        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        for (String key : List.of("custom-join-message", "custom-quit-message")) {
            String value = config.getString(key, "none");
            if (!"none".equalsIgnoreCase(value)) {
                plugin.getLogger().warning("Essentials has " + key + ": \"" + value + "\", which overrides "
                        + "PintlandSeasons' join-quit-messages. Set it to \"none\" in plugins/Essentials/config.yml "
                        + "and run /essentials reload.");
            }
        }
    }
}
