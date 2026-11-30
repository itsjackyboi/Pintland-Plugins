package gg.pintland.audio;

import java.io.IOException;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/**
 * On join, offers the player a one-click pairing code.
 *
 * <p>v1.0 sent a {@code pintland://} link. That needs OS protocol registration
 * the installer never performed, so the app had to be run once before any link
 * worked -- which broke a real player -- and Minecraft cannot open custom
 * schemes at all, so it also needed an http bounce page just to launch the
 * handler.
 *
 * <p>{@link ClickEvent#copyToClipboard} needs none of that: the app watches the
 * clipboard while its pairing screen is open and links itself. Three fallbacks
 * remain mandatory rather than optional, because clipboard click events do not
 * reach everyone: they need client 1.15+, chat-rewriting proxies can strip them,
 * and Bedrock players via Geyser get no click events at all. Hence {@code /pa
 * code} printing selectable text, and the paste box in the app.
 */
public final class JoinListener implements Listener {

    private final PintlandAudioPlugin plugin;
    private final RegionTracker tracker;

    public JoinListener(PintlandAudioPlugin plugin, RegionTracker tracker) {
        this.plugin = plugin;
        this.tracker = tracker;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();

        // Built fresh on every join rather than captured at enable. Capturing
        // meant /pa reload silently had no effect on what players were sent,
        // which is very hard to tell apart from "my edit didn't save".
        String wsUrl = plugin.publicWsUrl();
        String code;
        try {
            code = PairingCode.encode(wsUrl, plugin.tokens().tokenFor(player.getUniqueId()));
        } catch (IOException e) {
            plugin.getLogger().warning("could not issue a pairing token for "
                + player.getName() + ": " + e.getMessage());
            tracker.seed(player);
            return;
        }

        Component message = Component.text()
                .append(Component.text("♫ Pintland Audio ", NamedTextColor.GOLD, TextDecoration.BOLD))
                .append(Component.text("— ", NamedTextColor.GRAY))
                .append(Component.text("[Click to copy your link code]",
                            NamedTextColor.AQUA, TextDecoration.UNDERLINED)
                        .clickEvent(ClickEvent.copyToClipboard(code))
                        .hoverEvent(HoverEvent.showText(Component.text(
                            "Copies your code. Open Pintland Audio and it links itself."))))
                .build();

        player.sendMessage(message);

        // Seed the current region so movement tracking has state and audio can
        // start the moment their app connects.
        tracker.seed(player);
    }
}
