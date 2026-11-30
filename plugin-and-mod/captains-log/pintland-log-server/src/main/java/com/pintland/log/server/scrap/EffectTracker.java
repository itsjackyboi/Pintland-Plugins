package com.pintland.log.server.scrap;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pintland.log.server.PintlandLogPlugin;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.potion.PotionEffectType;

/**
 * Remembers recent swimming and heavy damage, so a new page can carry a cosmetic water stain or
 * blood spots ("fx" in the entry's meta). Purely presentation: the text is never changed, the
 * client draws the marks only if both the server and the player have the effect switched on.
 */
public final class EffectTracker implements Listener {

    private final PintlandLogPlugin plugin;
    private final Map<UUID, Long> lastWater = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastHeavyHit = new ConcurrentHashMap<>();

    public EffectTracker(PintlandLogPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (e.getFrom().getBlockY() != e.getTo().getBlockY() || e.getFrom().getBlockX() != e.getTo().getBlockX()
                || e.getFrom().getBlockZ() != e.getTo().getBlockZ()) {
            if (e.getPlayer().isInWater()) {
                lastWater.put(e.getPlayer().getUniqueId(), System.currentTimeMillis());
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && e.getFinalDamage() >= setting("blood-spots", "min-damage", 8)) {
            lastHeavyHit.put(p.getUniqueId(), System.currentTimeMillis());
        }
    }

    private double setting(String effect, String key, double def) {
        var el = plugin.layout().json().getAsJsonObject("effects");
        if (el == null || !el.has(effect) || !el.getAsJsonObject(effect).has(key)) {
            return def;
        }
        return el.getAsJsonObject(effect).get(key).getAsDouble();
    }

    /** The effects that apply to something this player writes right now. */
    public JsonArray fxFor(Player p) {
        JsonArray fx = new JsonArray();
        long now = System.currentTimeMillis();
        Long water = lastWater.get(p.getUniqueId());
        if (water != null && now - water < setting("water-stain", "window-seconds", 120) * 1000) {
            fx.add("water");
        }
        Long hit = lastHeavyHit.get(p.getUniqueId());
        if (hit != null && now - hit < setting("blood-spots", "window-seconds", 30) * 1000) {
            fx.add("blood");
        }
        if (p.hasPotionEffect(PotionEffectType.NAUSEA)) {
            fx.add("ale");
        }
        return fx;
    }

    /** Meta JSON (may be null) with this player's current effects added. */
    public String withFx(Player p, String meta) {
        JsonArray fx = fxFor(p);
        if (fx.isEmpty()) {
            return meta;
        }
        JsonObject o;
        try {
            o = meta == null || meta.isBlank() ? new JsonObject() : JsonParser.parseString(meta).getAsJsonObject();
        } catch (RuntimeException e) {
            o = new JsonObject();
        }
        o.add("fx", fx);
        return o.toString();
    }
}
