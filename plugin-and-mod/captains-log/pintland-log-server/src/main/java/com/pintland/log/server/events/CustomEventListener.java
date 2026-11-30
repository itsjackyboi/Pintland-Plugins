package com.pintland.log.server.events;

import com.pintland.log.server.PintlandLogPlugin;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Fires the events added in the Defaults Editor. Advancements, kills, crafts and catches come
 * from Bukkit events; biomes and regions are checked every two seconds per online player (cheap,
 * and only when such an event exists). "Once" events are remembered in the {@code seen} table,
 * the same way first visits are, so each player gets them a single time.
 */
public final class CustomEventListener implements Listener {

    private final PintlandLogPlugin plugin;
    private final Map<UUID, String> lastBiome = new ConcurrentHashMap<>();
    private final Map<UUID, String> lastRegion = new ConcurrentHashMap<>();

    public CustomEventListener(PintlandLogPlugin plugin) {
        this.plugin = plugin;
        Bukkit.getScheduler().runTaskTimer(plugin, this::sweep, 100L, 40L);
    }

    private CustomEvents events() {
        return plugin.customEvents();
    }

    private boolean counts(Player p, String key) {
        return plugin.logConfig().eventEnabled(key) && plugin.logConfig().eventAllowsMode(key, p.getGameMode().name());
    }

    /** Fire every custom event matching this trigger for the player. Main thread. */
    public void fire(Player p, String trigger, String id, Map<String, String> vars) {
        CustomEvents ev = events();
        if (ev == null) {
            return;
        }
        for (CustomEvents.Event e : ev.forTrigger(trigger, id)) {
            if (!counts(p, e.key())) {
                continue;
            }
            if (!e.once()) {
                plugin.entries().writeCustom(p, e, vars);
                continue;
            }
            String uuid = p.getUniqueId().toString();
            long now = System.currentTimeMillis();
            plugin.database().submit(() -> plugin.repository().markSeen(uuid, "custom", e.key(), now)).whenComplete((first, err) -> {
                if (err == null && Boolean.TRUE.equals(first)) {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (p.isOnline()) {
                            plugin.entries().writeCustom(p, e, vars);
                        }
                    });
                }
            });
        }
    }

    /** {@code /log trigger <id> <player> [text]}. Returns a message for the sender. */
    public String trigger(String key, Player target, String text) {
        CustomEvents.Event e = events() == null ? null : events().get(key);
        if (e == null) {
            return "No custom event called \"" + key + "\". Add one in the Defaults Editor (custom-events in templates.yml).";
        }
        Map<String, String> vars = new HashMap<>();
        vars.put("text", text == null ? "" : text);
        if (!e.once()) {
            plugin.entries().writeCustom(target, e, vars);
            return "Wrote \"" + e.title() + "\" in " + target.getName() + "'s log.";
        }
        String uuid = target.getUniqueId().toString();
        long now = System.currentTimeMillis();
        plugin.database().submit(() -> plugin.repository().markSeen(uuid, "custom", e.key(), now)).whenComplete((first, err) -> {
            if (err == null && Boolean.TRUE.equals(first)) {
                Bukkit.getScheduler().runTask(plugin, () -> plugin.entries().writeCustom(target, e, vars));
            }
        });
        return "Fired \"" + e.title() + "\" for " + target.getName() + " (once per player, so nothing happens if they already have it).";
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onAdvancement(PlayerAdvancementDoneEvent e) {
        if (events() == null || !events().has("advancement")) {
            return;
        }
        String key = e.getAdvancement().getKey().toString();
        if (key.contains(":recipes/")) {
            return;
        }
        var display = e.getAdvancement().getDisplay();
        String name = display == null ? key : PlainTextComponentSerializer.plainText().serialize(display.title());
        fire(e.getPlayer(), "advancement", key, Map.of("advancement", name));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onKill(EntityDeathEvent e) {
        LivingEntity dead = e.getEntity();
        Player p = dead.getKiller();
        if (p == null || events() == null || !events().has("kill")) {
            return;
        }
        String key = dead.getType().getKey().toString();
        fire(p, "kill", key, Map.of("mob", pretty(dead.getType().getKey().getKey())));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCraft(CraftItemEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || events() == null || !events().has("craft")) {
            return;
        }
        var result = e.getRecipe().getResult();
        fire(p, "craft", result.getType().getKey().toString(), Map.of("item", pretty(result.getType().getKey().getKey())));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        if (e.getState() != PlayerFishEvent.State.CAUGHT_FISH || !(e.getCaught() instanceof Item item)
                || events() == null || !events().has("fish")) {
            return;
        }
        var type = item.getItemStack().getType();
        fire(e.getPlayer(), "fish", type.getKey().toString(), Map.of("item", pretty(type.getKey().getKey())));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        lastBiome.remove(e.getPlayer().getUniqueId());
        lastRegion.remove(e.getPlayer().getUniqueId());
    }

    /** Biomes and regions: only on a change, and only when such an event exists. */
    private void sweep() {
        CustomEvents ev = events();
        if (ev == null) {
            return;
        }
        boolean biomes = ev.has("biome"), regions = ev.has("region");
        if (!biomes && !regions) {
            return;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (biomes) {
                var biome = p.getLocation().getBlock().getBiome();
                String key = biome.getKey().toString();
                if (!key.equals(lastBiome.put(p.getUniqueId(), key))) {
                    fire(p, "biome", key, Map.of("biome", pretty(biome.getKey().getKey())));
                }
            }
            if (regions) {
                String region = plugin.regionAt(p.getLocation());
                if (region != null && !region.equals(lastRegion.put(p.getUniqueId(), region))) {
                    fire(p, "region", region, Map.of("location", plugin.firstVisitNames().apply(region)));
                } else if (region == null) {
                    lastRegion.remove(p.getUniqueId());
                }
            }
        }
    }

    static String pretty(String key) {
        String[] parts = key.toLowerCase(Locale.ROOT).split("_");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            if (!sb.isEmpty()) {
                sb.append(' ');
            }
            sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return sb.toString();
    }
}
