package com.pintland.log.server.quote;

import com.google.gson.JsonObject;
import com.pintland.log.common.Messages;
import com.pintland.log.server.PintlandLogPlugin;
import io.papermc.paper.event.player.AsyncChatEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Remembers the last N chat lines each player actually received, so a saved quote is exactly
 * what was said. The client only ever sends back an id; the words come from the server's copy.
 */
public final class QuoteService implements Listener {

    private final PintlandLogPlugin plugin;
    private final Map<UUID, Deque<Messages.QuoteLine>> recent = new ConcurrentHashMap<>();
    private final AtomicLong ids = new AtomicLong();

    public QuoteService(PintlandLogPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        String text = PlainTextComponentSerializer.plainText().serialize(e.message()).strip();
        if (text.isEmpty()) {
            return;
        }
        Messages.QuoteLine line = new Messages.QuoteLine(Long.toString(ids.incrementAndGet(), 36),
                e.getPlayer().getName(), text, System.currentTimeMillis());
        int max = Math.max(1, plugin.logConfig().quoteBuffer());
        for (Audience viewer : e.viewers()) {
            if (viewer instanceof Player p) {
                Deque<Messages.QuoteLine> d = recent.computeIfAbsent(p.getUniqueId(), k -> new ArrayDeque<>());
                synchronized (d) {
                    d.addFirst(line);
                    while (d.size() > max) {
                        d.removeLast();
                    }
                }
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        recent.remove(e.getPlayer().getUniqueId());
    }

    /** Newest first. */
    public List<Messages.QuoteLine> recentFor(Player p) {
        Deque<Messages.QuoteLine> d = recent.get(p.getUniqueId());
        if (d == null) {
            return List.of();
        }
        synchronized (d) {
            return new ArrayList<>(d);
        }
    }

    /** Save one line to the player's Quotes tab. Returns false if the id is unknown or too old. */
    public boolean save(Player p, String id) {
        Optional<Messages.QuoteLine> line = recentFor(p).stream().filter(l -> l.id().equals(id)).findFirst();
        if (line.isEmpty()) {
            return false;
        }
        String region = plugin.regionAt(p.getLocation());
        JsonObject meta = new JsonObject();
        meta.addProperty("who", line.get().who());
        meta.addProperty("where", region == null ? "the open sea" : plugin.firstVisitNames().apply(region));
        meta.addProperty("said", line.get().at());
        // a quote is saved on purpose, so it is always written; it just follows the player's routing
        plugin.entries().writeRaw(p, plugin.prefs().decide(p.getUniqueId(), "quote", java.util.Map.of(), "quotes", null).tab(), "quote", line.get().text(), meta);
        return true;
    }
}
