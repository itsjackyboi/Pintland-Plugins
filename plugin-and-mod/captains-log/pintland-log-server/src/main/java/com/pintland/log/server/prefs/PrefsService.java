package com.pintland.log.server.prefs;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pintland.log.common.Protocol;
import com.pintland.log.common.Wording;
import com.pintland.log.server.PintlandLogPlugin;
import com.pintland.log.server.config.Customization;
import com.pintland.log.server.db.LogRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Each player's own choices about what their book records: which events are written, where
 * they go, and in whose words. The choices live in the player's profile documents (items in the
 * hidden {@code _profile} tab, so every change is a revision and can be undone); this keeps the
 * latest of them in memory for online players and answers one question for the entry writer:
 * {@link #decide}. The client's settings screens are a convenience; this is the gate.
 */
public final class PrefsService implements Listener {

    private final PintlandLogPlugin plugin;
    private final Map<UUID, PrefsRules.Prefs> cache = new ConcurrentHashMap<>();

    public PrefsService(PintlandLogPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        reload(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        cache.remove(e.getPlayer().getUniqueId());
    }

    public PrefsRules.Prefs of(UUID player) {
        return cache.getOrDefault(player, PrefsRules.Prefs.EMPTY);
    }

    /** Read the player's documents again (after a change, or on join). Runs on the DB thread. */
    public void reload(UUID player) {
        String uuid = player.toString();
        plugin.database().submit(() -> PrefsRules.load(plugin.repository(), uuid)).whenComplete((p, err) -> {
            if (err != null) {
                plugin.getLogger().log(Level.WARNING, "Could not read log settings for " + player, err);
            } else {
                cache.put(player, p);
            }
        });
    }

    // ---- the decision ------------------------------------------------------------------------

    /**
     * @param type          entry type, e.g. "death", or a custom event key
     * @param vars          the filled-in values ("amount" is read for thresholds)
     * @param defaultTab    where the server would put it
     * @param customTrigger the custom event's trigger, or null for built-in types
     */
    public PrefsRules.Decision decide(UUID player, String type, Map<String, String> vars, String defaultTab, String customTrigger) {
        return PrefsRules.decide(of(player), plugin.logConfig().customization(), plugin.layout().serverTabs(), type, vars, defaultTab, customTrigger);
    }

    /** Where something bound for {@code tab} goes for this player, following deleted tabs. */
    public String route(UUID player, String tab) {
        return PrefsRules.followRemoved(of(player), plugin.layout().serverTabs(), tab);
    }

    /** A tab this player can file things in: a server tab they haven't removed, or one of their own. */
    public boolean hasTab(UUID player, String tab) {
        return PrefsRules.usable(of(player), plugin.layout().serverTabs(), tab);
    }

    /** Whether the player turned off photo field notes or NPC boxes ("photo-note", "npc-portrait-box"). */
    public boolean wants(UUID player, String type) {
        if (plugin.logConfig().customization().locked("events." + type)) {
            return true;
        }
        JsonObject events = of(player).events();
        JsonObject types = events.has("types") && events.get("types").isJsonObject() ? events.getAsJsonObject("types") : new JsonObject();
        JsonObject t = types.has(type) && types.get(type).isJsonObject() ? types.getAsJsonObject(type) : new JsonObject();
        return !t.has("on") || t.get("on").getAsBoolean();
    }

    public static Set<String> profileTypes() {
        return Set.of(Protocol.DOC_STYLE, Protocol.DOC_TABS, Protocol.DOC_EVENTS, Protocol.DOC_WORDING);
    }


}
