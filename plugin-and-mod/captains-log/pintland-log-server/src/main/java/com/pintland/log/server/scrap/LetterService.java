package com.pintland.log.server.scrap;

import com.google.gson.JsonObject;
import com.pintland.log.server.PintlandLogPlugin;
import com.pintland.log.server.SoftEvents;
import com.pintland.log.server.db.LogRepository;
import com.pintland.log.server.entry.EntryService;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.Plugin;

/**
 * EssentialsX mail as sealed envelopes tucked between the journal's pages.
 *
 * <ul>
 *   <li>New mail: {@code net.essentialsx.api.v2.events.UserMailEvent} (recipient, sender, text, time).</li>
 *   <li>Backlog on join: {@code IUser.getMailMessages()}; each mail is delivered once (seen key).</li>
 *   <li>Breaking the seal marks it read in Essentials too ({@code setMailList}), so /mail agrees.</li>
 * </ul>
 * Everything goes through reflection, so there is no dependency on EssentialsX. Clearing mail in
 * Essentials never removes the book's copy.
 */
public final class LetterService implements Listener {

    private static final String MAIL_EVENT = "net.essentialsx.api.v2.events.UserMailEvent";
    private final PintlandLogPlugin plugin;

    public LetterService(PintlandLogPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean hook() {
        if (essentials() == null) {
            return false;
        }
        return SoftEvents.listen(plugin, MAIL_EVENT, EventPriority.MONITOR, this::onMail);
    }

    private Plugin essentials() {
        Plugin p = Bukkit.getPluginManager().getPlugin("Essentials");
        return p != null && p.isEnabled() ? p : null;
    }

    private void onMail(Event e) {
        if (Boolean.TRUE.equals(SoftEvents.get(e, "isCancelled"))) {
            return;
        }
        Object recipient = SoftEvents.get(e, "getRecipient");
        Object mail = SoftEvents.get(e, "getMessage");
        if (recipient == null || mail == null) {
            return;
        }
        Object uuid = SoftEvents.get(recipient, "getUUID");
        if (!(uuid instanceof UUID id)) {
            return;
        }
        deliver(id, mail);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        Object user = user(e.getPlayer());
        if (user == null) {
            return;
        }
        if (SoftEvents.get(user, "getMailMessages") instanceof List<?> mails) {
            for (Object m : mails) {
                if (!Boolean.TRUE.equals(SoftEvents.get(m, "isRead"))) {
                    deliver(e.getPlayer().getUniqueId(), m);
                }
            }
        }
    }

    private Object user(Player p) {
        Plugin ess = essentials();
        if (ess == null) {
            return null;
        }
        try {
            Method m = ess.getClass().getMethod("getUser", Player.class);
            return m.invoke(ess, p);
        } catch (ReflectiveOperationException ex) {
            return null;
        }
    }

    private void deliver(UUID player, Object mail) {
        String from = String.valueOf(SoftEvents.get(mail, "getSenderUsername"));
        String text = String.valueOf(SoftEvents.get(mail, "getMessage"));
        long sent = SoftEvents.get(mail, "getTimeSent") instanceof Long l ? l : System.currentTimeMillis();
        String key = from + "|" + sent + "|" + text.hashCode();
        JsonObject meta = new JsonObject();
        meta.addProperty("from", from);
        meta.addProperty("opened", false);
        meta.addProperty("sent", sent);
        meta.addProperty("mailKey", key);
        meta.addProperty("seal-color", plugin.sealColorOf(from));
        String uuid = player.toString();
        var stamp = plugin.dates().now();
        var item = new LogRepository.NewItem(UUID.randomUUID().toString(), LogRepository.Owner.player(uuid), "journal", "letter",
                sent, stamp.absoluteDay(), stamp.text(), null, null, null, null, null, meta.toString());
        plugin.database().submit(() -> {
            if (!plugin.repository().markSeen(uuid, "mail", key, System.currentTimeMillis())) {
                return null; // already in the book
            }
            plugin.repository().create(item, text, LogRepository.FORMAT_TEXT, "mail:" + from, "mail-" + UUID.randomUUID());
            return plugin.repository().get(item.id()).orElse(null);
        }).whenComplete((view, err) -> {
            if (err != null) {
                plugin.getLogger().log(Level.WARNING, "Could not tuck a letter into the book", err);
                return;
            }
            if (view != null) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    Player online = Bukkit.getPlayer(player);
                    if (online != null) {
                        plugin.channel().pushEntry(online, EntryService.Dto.entry(view));
                    }
                });
            }
        });
    }

    /** Break the seal: mark it opened in the book and read in Essentials. */
    public void open(Player p, String itemId) {
        String uuid = p.getUniqueId().toString();
        plugin.database().submit(() -> {
            var item = plugin.repository().get(itemId);
            if (item.isEmpty() || !item.get().owner().id().equals(uuid) || !"letter".equals(item.get().type())) {
                return null;
            }
            plugin.repository().setMetaFlag(itemId, "opened", true);
            return plugin.repository().get(itemId).orElse(null);
        }).whenComplete((view, err) -> {
            if (err != null || view == null) {
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                markReadInEssentials(p, view.meta());
                plugin.channel().pushEntry(p, EntryService.Dto.entry(view));
            });
        });
    }

    private void markReadInEssentials(Player p, String metaJson) {
        Object user = user(p);
        if (user == null || metaJson == null) {
            return;
        }
        try {
            JsonObject meta = com.google.gson.JsonParser.parseString(metaJson).getAsJsonObject();
            String key = meta.has("mailKey") ? meta.get("mailKey").getAsString() : "";
            if (!(SoftEvents.get(user, "getMailMessages") instanceof List<?> mails) || mails.isEmpty()) {
                return;
            }
            Class<?> mailCls = mails.get(0).getClass();
            Constructor<?> ctor = mailCls.getConstructor(boolean.class, boolean.class, String.class, UUID.class, long.class, long.class, String.class);
            ArrayList<Object> updated = new ArrayList<>();
            for (Object m : mails) {
                String from = String.valueOf(SoftEvents.get(m, "getSenderUsername"));
                String text = String.valueOf(SoftEvents.get(m, "getMessage"));
                long sent = (Long) SoftEvents.get(m, "getTimeSent");
                boolean match = key.equals(from + "|" + sent + "|" + text.hashCode());
                if (match && !Boolean.TRUE.equals(SoftEvents.get(m, "isRead"))) {
                    updated.add(ctor.newInstance(true, Boolean.TRUE.equals(SoftEvents.get(m, "isLegacy")), from,
                            SoftEvents.get(m, "getSenderUUID"), sent, (Long) SoftEvents.get(m, "getTimeExpire"), text));
                } else {
                    updated.add(m);
                }
            }
            Method set = user.getClass().getMethod("setMailList", ArrayList.class);
            set.invoke(user, updated);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            plugin.getLogger().fine("Could not mark mail read in Essentials: " + ex);
        }
    }
}
