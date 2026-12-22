package com.pintland.murdermystery;

import com.pintland.minigameshub.kit.Texts;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static com.pintland.minigameshub.kit.Texts.tag;

/** The dead only talk to the dead, and whoever left the match can't tell the living what they know. */
final class Silence implements Listener {

    private static final Set<String> TALK = Set.of("msg", "tell", "w", "whisper", "m", "r", "reply", "me", "teammsg", "tm");

    // Chat arrives on its own thread.
    final Set<UUID> alive = ConcurrentHashMap.newKeySet();
    final Set<UUID> dead = ConcurrentHashMap.newKeySet();
    final Set<UUID> gone = ConcurrentHashMap.newKeySet();
    volatile boolean over;
    private final Texts texts;

    Silence(Texts texts) {
        this.texts = texts;
    }

    /**
     * The old chat event on purpose. It comes first, and plugins that copy chat to other places (Discord) listen to
     * it: cancelling the new one would be too late for them.
     */
    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onChat(org.bukkit.event.player.AsyncPlayerChatEvent e) {
        if (over) return;
        UUID id = e.getPlayer().getUniqueId();
        if (gone.contains(id)) {
            e.getRecipients().removeIf(p -> alive.contains(p.getUniqueId()));
        } else if (dead.contains(id)) {
            e.setCancelled(true);
            for (Player p : e.getRecipients()) {
                if (dead.contains(p.getUniqueId())) {
                    texts.send(p, "dead-chat", tag("player", e.getPlayer().getName()), tag("message", e.getMessage()));
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        if (over) return;
        UUID id = e.getPlayer().getUniqueId();
        String label = e.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        Command command = Bukkit.getCommandMap().getCommand(label);
        if (dead.contains(id)) {
            if (command != null && command == Bukkit.getCommandMap().getCommand("pintlandminigameshub:minigames")) return;
            e.setCancelled(true);
            texts.send(e.getPlayer(), "dead-command");
        } else if (gone.contains(id) && TALK.contains(label.substring(label.indexOf(':') + 1))) {
            e.setCancelled(true);
            texts.send(e.getPlayer(), "left-command");
        }
    }
}
