package com.pintland.log.server.scrap;

import com.google.gson.JsonObject;
import com.pintland.log.common.Envelope;
import com.pintland.log.common.Messages;
import com.pintland.log.common.Protocol;
import com.pintland.log.server.PintlandLogPlugin;
import com.pintland.log.server.db.LogRepository;
import com.pintland.log.server.entry.EntryService;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;

/**
 * Sharing a page: tear it out (a real written book, the original stays), send a copy to another
 * player's log, or post it to Discord (only ever on the player's own click).
 */
public final class ShareService {

    private final PintlandLogPlugin plugin;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final Map<UUID, Long> lastDiscord = new ConcurrentHashMap<>();

    public ShareService(PintlandLogPlugin plugin) {
        this.plugin = plugin;
    }

    public void handle(Player p, Messages.EntryAction a) {
        if (a.itemId() == null || a.action() == null) {
            return;
        }
        String uuid = p.getUniqueId().toString();
        plugin.database().submit(() -> {
            var item = plugin.repository().get(a.itemId());
            if (item.isEmpty() || !plugin.canRead(uuid, item.get().owner())) {
                return null;
            }
            // A new sailor's own uploaded picture waits for an admin before anyone else sees it.
            boolean shares = "send".equals(a.action()) || "discord".equals(a.action());
            if (shares && needsReview(item.get(), uuid)) {
                plugin.repository().setMetaFlag(item.get().id(), "review", "pending");
                return "review";
            }
            return item.get();
        }).whenComplete((res, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if ("review".equals(res)) {
                notice(p, "Pictures from your computer are checked by an admin before they're shared. It's in the queue.");
                Bukkit.getOnlinePlayers().stream().filter(op -> op.hasPermission("pintland.log.admin"))
                        .forEach(op -> op.sendMessage("§6[Captain's Log] §f" + p.getName() + " wants to share a picture. /log review"));
                return;
            }
            LogRepository.ItemView item = res instanceof LogRepository.ItemView v ? v : null;
            if (err != null || item == null) {
                notice(p, "That page could not be found.");
                return;
            }
            switch (a.action()) {
                case "tear-out" -> tearOut(p, item);
                case "send" -> send(p, item, a.target());
                case "send-layout" -> sendLayout(p, item, a.target());
                case "discord" -> discord(p, item);
                case "waypoints" -> waypoints(p, item);
                default -> notice(p, "Unknown action.");
            }
        }));
    }

    /** DB thread. Kings share freely; a new sailor's uploaded image needs an admin's yes first. */
    private boolean needsReview(LogRepository.ItemView item, String uuid) throws java.sql.SQLException {
        if (!"image".equals(item.type())) {
            return false;
        }
        boolean king = plugin.repository().activeProfile(uuid).filter(id -> !"new".equals(id)).isPresent();
        if (king) {
            return false;
        }
        try {
            var m = com.google.gson.JsonParser.parseString(item.meta() == null ? "{}" : item.meta()).getAsJsonObject();
            return !(m.has("review") && "approved".equals(m.get("review").getAsString()));
        } catch (RuntimeException e) {
            return true;
        }
    }

    /** "Waypoints" on a chart page: offer that lore event's stops (Xaero [Add] prompts if installed). */
    private void waypoints(Player p, LogRepository.ItemView item) {
        String event = null;
        if (item.meta() != null) {
            var m = com.google.gson.JsonParser.parseString(item.meta()).getAsJsonObject();
            if (m.has("event")) {
                event = m.get("event").getAsString();
            }
        }
        if (event == null || !"route-map".equals(item.type())) {
            notice(p, "This page isn't a chart of a voyage.");
            return;
        }
        plugin.lore().sendWaypoints(p, event, false, msg -> notice(p, msg.replaceAll("§.", "")));
    }

    public void notice(Player p, String text) {
        plugin.channel().send(p, Envelope.json(Protocol.NOTICE, new Messages.Notice(text)));
    }

    /** A real written book with the page's text. Tearing out copies; the log keeps its page. */
    private void tearOut(Player p, LogRepository.ItemView item) {
        ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
        BookMeta meta = (BookMeta) book.getItemMeta();
        String title = title(item);
        meta.setTitle(title.length() > 32 ? title.substring(0, 32) : title);
        meta.setAuthor(p.getName());
        String body = item.text() == null || item.text().isBlank() ? "[sketch]" : item.text();
        String head = item.pintlandText() == null ? "" : item.pintlandText() + "\n\n";
        List<Component> pages = new ArrayList<>();
        String all = head + body;
        for (int i = 0; i < all.length() && pages.size() < 100; i += 240) {
            pages.add(Component.text(all.substring(i, Math.min(all.length(), i + 240))));
        }
        meta.pages(pages);
        book.setItemMeta(meta);
        p.getInventory().addItem(book).values().forEach(left -> p.getWorld().dropItemNaturally(p.getLocation(), left));
        notice(p, "Torn out: \"" + title + "\" is in your inventory. The page is still in your log.");
    }

    /** Copy into another player's log as a received note, with who sent it. */
    private void send(Player p, LogRepository.ItemView item, String targetName) {
        if (targetName == null || targetName.isBlank()) {
            notice(p, "Send it to whom?");
            return;
        }
        @SuppressWarnings("deprecation") OfflinePlayer target = Bukkit.getOfflinePlayer(targetName);
        if (!target.hasPlayedBefore() && !target.isOnline()) {
            notice(p, targetName + " has never set foot on the Isles.");
            return;
        }
        String to = target.getUniqueId().toString();
        JsonObject meta = new JsonObject();
        meta.addProperty("from", p.getName());
        meta.addProperty("title", "A note from " + p.getName());
        String text = item.text() == null || item.text().isBlank() ? "[sketch]" : item.text();
        var stamp = plugin.dates().now();
        var copy = new LogRepository.NewItem(UUID.randomUUID().toString(), LogRepository.Owner.player(to), "log", "received-note",
                System.currentTimeMillis(), stamp.absoluteDay(), stamp.text(), null, null, null, null, null, meta.toString());
        plugin.database().submit(() -> {
            plugin.repository().create(copy, text, LogRepository.FORMAT_TEXT, p.getUniqueId().toString(), "send-" + UUID.randomUUID());
            return plugin.repository().get(copy.id()).orElseThrow();
        }).whenComplete((view, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (err != null) {
                notice(p, "Could not send it. Try again.");
                return;
            }
            notice(p, "Sent a copy to " + targetName + ".");
            Player online = target.getPlayer();
            if (online != null) {
                plugin.channel().pushEntry(online, EntryService.Dto.entry(view));
                online.sendMessage("§6[Log] §r" + p.getName() + " slipped a note into your log.");
            }
        }));
    }

    /**
     * Send a page's layout (not its words or pictures) to a friend. It reaches their inbox; keeping
     * it adds it to their page templates. Writing boxes become empty notes for them to fill.
     */
    private void sendLayout(Player p, LogRepository.ItemView item, String targetName) {
        if (!com.pintland.log.common.Protocol.TYPE_ARRANGEMENT.equals(item.type()) || item.text() == null) {
            notice(p, "Only a page you arranged at the desk can be sent as a layout.");
            return;
        }
        if (targetName == null || targetName.isBlank()) {
            notice(p, "Send it to whom?");
            return;
        }
        @SuppressWarnings("deprecation") OfflinePlayer target = Bukkit.getOfflinePlayer(targetName);
        if (!target.hasPlayedBefore() && !target.isOnline()) {
            notice(p, targetName + " has never set foot on the Isles.");
            return;
        }
        JsonObject layout;
        try {
            JsonObject am = com.google.gson.JsonParser.parseString(item.text()).getAsJsonObject();
            layout = new JsonObject();
            for (String k : new String[] {"paper", "aging", "doodles"}) {
                if (am.has(k)) {
                    layout.add(k, am.get(k));
                }
            }
            com.google.gson.JsonArray blocks = new com.google.gson.JsonArray();
            if (am.get("blocks") instanceof com.google.gson.JsonArray arr) {
                for (var el : arr) {
                    if (!el.isJsonObject()) {
                        continue;
                    }
                    JsonObject b = el.getAsJsonObject().deepCopy();
                    String kind = b.has("kind") ? b.get("kind").getAsString() : "entry";
                    if ("entry".equals(kind)) { // their words and pictures stay with them
                        b.addProperty("kind", "note");
                        b.addProperty("text", "Your words here");
                        b.remove("entry");
                        b.remove("part");
                    }
                    blocks.add(b);
                }
            }
            layout.add("blocks", blocks);
            layout.addProperty("name", p.getName() + "'s layout");
        } catch (RuntimeException e) {
            notice(p, "That page's layout could not be read.");
            return;
        }
        String to = target.getUniqueId().toString();
        JsonObject meta = new JsonObject();
        meta.addProperty("from", p.getName());
        meta.addProperty("title", "A page layout from " + p.getName());
        meta.addProperty("layout", layout.toString());
        meta.addProperty("suggestedTab", "log");
        var stamp = plugin.dates().now();
        var copy = new LogRepository.NewItem(UUID.randomUUID().toString(), LogRepository.Owner.player(to),
                com.pintland.log.common.Protocol.TAB_INBOX, "layout-gift", System.currentTimeMillis(), stamp.absoluteDay(), stamp.text(),
                null, null, null, null, null, meta.toString());
        plugin.database().submit(() -> {
            plugin.repository().create(copy, "A page layout to fill with your own words and pictures.", LogRepository.FORMAT_TEXT,
                    p.getUniqueId().toString(), "layout-" + UUID.randomUUID());
            return plugin.repository().get(copy.id()).orElseThrow();
        }).whenComplete((view, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (err != null) {
                notice(p, "Could not send it. Try again.");
                return;
            }
            notice(p, "Sent your layout to " + targetName + ".");
            Player online = target.getPlayer();
            if (online != null) {
                plugin.channel().pushEntry(online, EntryService.Dto.entry(view));
                online.sendMessage("\u00a76[Log] \u00a7r" + p.getName() + " sent you a page layout. It's in your book's inbox.");
            }
        }));
    }

    /** Post to Discord, only when the player asks. Off unless a webhook URL is configured. */
    private void discord(Player p, LogRepository.ItemView item) {
        String url = plugin.logConfig().discordWebhook();
        if (url == null || url.isBlank()) {
            notice(p, "Discord posting is not set up on this server.");
            return;
        }
        long now = System.currentTimeMillis();
        Long last = lastDiscord.get(p.getUniqueId());
        if (last != null && now - last < 60_000) {
            notice(p, "Easy, Captain. One post a minute.");
            return;
        }
        lastDiscord.put(p.getUniqueId(), now);
        String text = item.text() == null || item.text().isBlank() ? "[sketch]" : item.text();
        if (text.length() > 1800) {
            text = text.substring(0, 1800) + "...";
        }
        JsonObject body = new JsonObject();
        body.addProperty("username", "Captain's Log");
        body.addProperty("content", "**" + p.getName() + "**, " + (item.pintlandText() == null ? "" : item.pintlandText())
                + "\n> " + title(item) + "\n" + text);
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
        http.sendAsync(req, HttpResponse.BodyHandlers.discarding()).whenComplete((res, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) {
                notice(p, err == null && res.statusCode() < 300 ? "Posted to Discord." : "Discord did not accept it.");
            }
        }));
    }

    private static String title(LogRepository.ItemView item) {
        try {
            if (item.meta() != null) {
                var m = com.google.gson.JsonParser.parseString(item.meta()).getAsJsonObject();
                if (m.has("title")) {
                    return m.get("title").getAsString();
                }
            }
        } catch (RuntimeException ignored) {
            // fall through
        }
        return item.pintlandText() == null ? "A page from the Captain's Log" : item.pintlandText();
    }
}
