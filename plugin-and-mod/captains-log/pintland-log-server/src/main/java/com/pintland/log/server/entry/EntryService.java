package com.pintland.log.server.entry;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pintland.log.common.Messages;
import com.pintland.log.server.PintlandLogPlugin;
import com.pintland.log.server.date.DateProvider;
import com.pintland.log.server.db.LogRepository;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/**
 * Writes automatic entries: first visits, deaths, notable items, Duckets, NPCs, GM notes.
 *
 * <p>An entry type can also drop a companion card into another tab (layout.yml {@code also:}):
 * a first visit adds the place to Places, a big payment adds a Ledger line, a first meeting adds
 * the NPC to People.
 */
public final class EntryService {

    private final PintlandLogPlugin plugin;

    public EntryService(PintlandLogPlugin plugin) {
        this.plugin = plugin;
    }

    /** One automatic entry. Call on the main thread. */
    public void writeAuto(Player player, String type, Map<String, String> extraVars, String region, String meta) {
        writeAuto(player, type, extraVars, region, meta, null, null);
    }

    /**
     * @param companionText text for the companion card in the type's {@code also} tab, or null for none
     * @param companionMeta presentation hints for that card (may be null)
     */
    public void writeAuto(Player player, String type, Map<String, String> extraVars, String region, String meta,
                          String companionText, JsonObject companionMeta) {
        write(player.getUniqueId(), player.getName(), player.getLocation(), type, extraVars, region, meta,
                companionText, companionMeta);
    }

    /** Works for offline players too (GM notes to everyone): location may be null. */
    public void write(UUID player, String playerName, Location loc, String type, Map<String, String> extraVars,
                      String region, String meta, String companionText, JsonObject companionMeta) {
        write(player, playerName, loc, type, extraVars, region, meta, companionText, companionMeta, null);
    }

    /** A custom event from the Defaults Editor ({@code custom-events:} in templates.yml). */
    public void writeCustom(Player player, com.pintland.log.server.events.CustomEvents.Event ev, Map<String, String> extraVars) {
        JsonObject meta = new JsonObject();
        meta.addProperty("icon", ev.icon());
        meta.addProperty("custom", ev.title());
        write(player.getUniqueId(), player.getName(), player.getLocation(), ev.key(), extraVars,
                plugin.regionAt(player.getLocation()), meta.toString(), null, null, ev);
    }

    private void write(UUID player, String playerName, Location loc, String type, Map<String, String> extraVars,
                       String region, String meta, String companionText, JsonObject companionMeta,
                       com.pintland.log.server.events.CustomEvents.Event custom) {
        if (!plugin.logConfig().eventEnabled(type)) {
            return;
        }
        DateProvider.PintlandStamp stamp = plugin.dates().now();
        String uuid = player.toString();
        Map<String, String> vars = new HashMap<>();
        vars.put("player", playerName);
        vars.put("date", stamp.text());
        vars.put("location", region != null ? plugin.firstVisitNames().apply(region) : "the open sea");
        vars.putAll(extraVars);
        // A place can have its own first-visit lines (e.g. Aleforge and its trials).
        // The player's own choices: switched off, below their threshold, another tab, their own words.
        String defaultTab = custom != null ? custom.tab() : plugin.layout().tabForType(type);
        var decision = plugin.prefs() == null ? null
                : plugin.prefs().decide(player, type, vars, defaultTab, custom == null ? null : custom.trigger());
        if (decision != null && !decision.write()) {
            return;
        }
        String mainTab = decision == null ? defaultTab : decision.tab();
        String text;
        if (decision != null && !decision.ownLines().isEmpty()) {
            text = plugin.templates().renderFrom(decision.ownLines(), type + "|own|" + uuid, vars);
        } else if (custom != null) {
            text = plugin.templates().renderFrom(custom.lines().isEmpty() ? java.util.List.of(custom.title() + ".") : custom.lines(),
                    type + "|" + uuid, vars);
        } else {
            text = "first-visit".equals(type) && region != null && plugin.templates().hasPhrase("first-visit-regions", region)
                    ? plugin.templates().phrase("first-visit-regions", region, uuid, vars)
                    : plugin.templates().render(type, uuid, vars);
        }
        long now = System.currentTimeMillis();
        String world = loc == null || loc.getWorld() == null ? null : loc.getWorld().getName();
        Double x = loc == null ? null : round(loc.getX()), y = loc == null ? null : round(loc.getY()), z = loc == null ? null : round(loc.getZ());
        LogRepository.Owner owner = LogRepository.Owner.player(uuid);
        Player writer = Bukkit.getPlayer(player);
        String fxMeta = writer != null && plugin.effects() != null ? plugin.effects().withFx(writer, meta) : meta;
        // "Review" entries wait in the inbox; the player accepts them into a tab and picks the layout.
        boolean review = decision != null && decision.review();
        if (review) {
            fxMeta = suggest(fxMeta, mainTab);
        }
        LogRepository.NewItem item = new LogRepository.NewItem(UUID.randomUUID().toString(), owner,
                review ? com.pintland.log.common.Protocol.TAB_INBOX : mainTab, type, now, stamp.absoluteDay(), stamp.text(), world, x, y, z, region, fxMeta);
        String alsoTab = plugin.layout().alsoTabForType(type);
        if (alsoTab != null && plugin.prefs() != null) {
            alsoTab = plugin.prefs().route(player, alsoTab);
        }
        LogRepository.NewItem companion = alsoTab == null || companionText == null ? null
                : new LogRepository.NewItem(UUID.randomUUID().toString(), owner, review ? com.pintland.log.common.Protocol.TAB_INBOX : alsoTab,
                        type, now, stamp.absoluteDay(), stamp.text(), world, x, y, z, region,
                        review ? suggest(companionMeta == null ? null : companionMeta.toString(), alsoTab)
                                : companionMeta == null ? null : companionMeta.toString());

        plugin.database().submit(() -> {
            LogRepository repo = plugin.repository();
            repo.create(item, text, LogRepository.FORMAT_TEXT, "server", "srv-" + UUID.randomUUID());
            if (companion != null) {
                repo.create(companion, companionText, LogRepository.FORMAT_TEXT, "server", "srv-" + UUID.randomUUID());
            }
            return new LogRepository.ItemView[] {repo.get(item.id()).orElseThrow(),
                    companion == null ? null : repo.get(companion.id()).orElseThrow()};
        }).whenComplete((views, err) -> {
            if (err != null) {
                plugin.getLogger().log(Level.SEVERE, "Could not write " + type + " entry for " + playerName, err);
                return;
            }
            if (plugin.logConfig().debug()) {
                plugin.getLogger().info("Logged " + type + " for " + playerName + ": " + text);
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                Player online = Bukkit.getPlayer(player);
                if (online != null) {
                    for (LogRepository.ItemView v : views) {
                        if (v != null) {
                            plugin.channel().pushEntry(online, Dto.entry(v));
                        }
                    }
                }
            });
        });
    }

    /** A server-made item with given text (no template): saved quotes, GM notes. */
    public void writeRaw(Player player, String tab, String type, String text, JsonObject meta) {
        writeRaw(player, UUID.randomUUID().toString(), tab, type, text, meta);
    }

    /** As above, with the id the client chose (so it can place the entry on a page straight away). */
    public void writeRaw(Player player, String id, String tab, String type, String text, JsonObject meta) {
        DateProvider.PintlandStamp stamp = plugin.dates().now();
        Location loc = player.getLocation();
        LogRepository.NewItem item = new LogRepository.NewItem(id,
                LogRepository.Owner.player(player.getUniqueId().toString()), tab, type, System.currentTimeMillis(),
                stamp.absoluteDay(), stamp.text(), loc.getWorld() == null ? null : loc.getWorld().getName(),
                round(loc.getX()), round(loc.getY()), round(loc.getZ()), plugin.regionAt(loc),
                plugin.effects() == null ? (meta == null ? null : meta.toString()) : plugin.effects().withFx(player, meta == null ? null : meta.toString()));
        plugin.database().submit(() -> {
            plugin.repository().create(item, text, LogRepository.FORMAT_TEXT, "server", "srv-" + UUID.randomUUID());
            return plugin.repository().get(item.id()).orElseThrow();
        }).whenComplete((v, err) -> {
            if (err != null) {
                plugin.getLogger().log(Level.SEVERE, "Could not write " + type + " for " + player.getName(), err);
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) {
                    plugin.channel().pushEntry(player, Dto.entry(v));
                }
            });
        });
    }

    /** Meta with the tab an inbox entry is meant for. */
    static String suggest(String meta, String tab) {
        JsonObject m;
        try {
            m = meta == null ? new JsonObject() : JsonParser.parseString(meta).getAsJsonObject();
        } catch (RuntimeException e) {
            m = new JsonObject();
        }
        m.addProperty("suggestedTab", tab);
        return m.toString();
    }

    /**
     * A server-made entry that waits in the player's inbox for review (achievements, Field Guide
     * plates, bottles that wash up), headed for {@code suggestedTab}.
     */
    public void writeInbox(Player player, String suggestedTab, String type, String text, JsonObject meta) {
        JsonObject m = meta == null ? new JsonObject() : meta.deepCopy();
        m.addProperty("suggestedTab", suggestedTab);
        writeRaw(player, com.pintland.log.common.Protocol.TAB_INBOX, type, text, m);
    }

    private static double round(double v) {
        return Math.round(v * 10) / 10.0;
    }

    /** Converts database rows to protocol messages. */
    public static final class Dto {
        private Dto() {}

        /** Today's Pintland day, for time capsules sealed until a Pintland date (kept fresh by the plugin). */
        public static volatile long today = Long.MIN_VALUE;

        public static Messages.Entry entry(LogRepository.ItemView v) {
            JsonObject m = meta(v.meta());
            // A sealed time capsule keeps its words on the server until the day comes.
            String text = sealed(m) ? "" : v.text();
            return new Messages.Entry(v.id(), v.tab(), v.type(), v.createdAt(), v.pintlandText(), v.pintlandDay(),
                    v.world(), v.x(), v.y(), v.z(), v.region(), text, v.headRev(), v.hidden(), v.conflict(),
                    v.author(), m);
        }

        public static boolean sealed(JsonObject m) {
            if (m == null || !m.has("sealed") || !m.get("sealed").getAsBoolean()) {
                return false;
            }
            if (m.has("sealedUntil")) {
                return m.get("sealedUntil").getAsLong() > System.currentTimeMillis();
            }
            if (m.has("sealedUntilDay")) {
                return today == Long.MIN_VALUE || m.get("sealedUntilDay").getAsLong() > today;
            }
            return true;
        }

        private static JsonObject meta(String raw) {
            if (raw == null || raw.isBlank()) {
                return null;
            }
            try {
                return JsonParser.parseString(raw).getAsJsonObject();
            } catch (RuntimeException e) {
                return null; // a bad meta string must never hide the entry itself
            }
        }
    }
}
