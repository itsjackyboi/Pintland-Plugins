package com.pintland.log.server.events;

import com.google.gson.JsonObject;
import com.pintland.log.server.PintlandLogPlugin;
import com.pintland.log.server.SoftEvents;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.Map;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * Deaths, notable item pickups, first NPC meetings, and (through EssentialsX, if installed) big
 * Ducket transactions. Each type can be switched off and limited to game modes in config.yml.
 */
public final class AutoEventListener implements Listener {

    private static final String ESS_BALANCE_EVENT = "net.ess3.api.events.UserBalanceUpdateEvent";

    private final PintlandLogPlugin plugin;

    public AutoEventListener(PintlandLogPlugin plugin) {
        this.plugin = plugin;
    }

    /** Register the EssentialsX balance hook. Returns false if EssentialsX is not installed. */
    public boolean hookEssentials() {
        if (Bukkit.getPluginManager().getPlugin("Essentials") == null) {
            return false;
        }
        return SoftEvents.listen(plugin, ESS_BALANCE_EVENT, EventPriority.MONITOR, this::onBalance);
    }

    private boolean allowed(Player p, String type) {
        return plugin.logConfig().eventEnabled(type) && plugin.logConfig().eventAllowsMode(type, p.getGameMode().name());
    }

    // ---- deaths --------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        if (!allowed(p, "death")) {
            return;
        }
        String key = "default";
        String killer = null;
        EntityDamageEvent last = p.getLastDamageCause();
        if (last != null) {
            key = last.getCause().name().toLowerCase(Locale.ROOT);
            if (last instanceof EntityDamageByEntityEvent byEntity) {
                Entity damager = byEntity.getDamager();
                if (damager instanceof Projectile proj && proj.getShooter() instanceof Entity shooter) {
                    damager = shooter;
                }
                killer = damager.getName();
            }
        }
        if (p.getKiller() != null) {
            key = "player";
            killer = p.getKiller().getName();
        }
        Map<String, String> vars = new java.util.HashMap<>();
        vars.put("killer", killer == null ? "something" : killer);
        String cause = plugin.templates().phrase("death-causes", key, p.getUniqueId().toString(), vars);
        vars.put("cause", cause);
        plugin.entries().writeAuto(p, "death", vars, regionAt(p), null);
    }

    // ---- notable items -------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (!(e.getEntity() instanceof Player p) || !allowed(p, "notable-item")) {
            return;
        }
        ItemStack stack = e.getItem().getItemStack();
        NotableItems.ItemFacts facts = facts(stack);
        if (!plugin.notableItems().isNotable(facts)) {
            return;
        }
        String uuid = p.getUniqueId().toString();
        String onceKey = NotableItems.onceKey(facts);
        long now = System.currentTimeMillis();
        plugin.database().submit(() -> plugin.repository().markSeen(uuid, "item", onceKey, now)).whenComplete((first, err) -> {
            if (err == null && Boolean.TRUE.equals(first)) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (p.isOnline()) {
                        plugin.entries().writeAuto(p, "notable-item", Map.of("item", facts.name()), regionAt(p), null);
                    }
                });
            }
        });
    }

    @SuppressWarnings("deprecation") // custom model data: the old int accessor still reads the first value
    static NotableItems.ItemFacts facts(ItemStack stack) {
        String name = PlainTextComponentSerializer.plainText().serialize(stack.effectiveName());
        ItemMeta meta = stack.getItemMeta();
        Integer cmd = null;
        boolean lore = false, custom = false;
        if (meta != null) {
            cmd = meta.hasCustomModelData() ? meta.getCustomModelData() : null;
            lore = meta.hasLore();
            custom = meta.hasDisplayName() || meta.hasItemName();
        }
        return new NotableItems.ItemFacts(stack.getType().name(), name, cmd, lore, custom);
    }

    // ---- NPCs (Citizens marks its NPCs with "NPC" metadata; no Citizens dependency needed) ----

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onNpcClick(PlayerInteractEntityEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !e.getRightClicked().hasMetadata("NPC")) {
            return;
        }
        Player p = e.getPlayer();
        if (!allowed(p, "npc-met")) {
            return;
        }
        String npc = PlainTextComponentSerializer.plainText().serialize(e.getRightClicked().name()).strip();
        if (npc.isEmpty()) {
            return;
        }
        String uuid = p.getUniqueId().toString();
        long now = System.currentTimeMillis();
        String region = regionAt(p);
        plugin.database().submit(() -> plugin.repository().markSeen(uuid, "npc", npc.toLowerCase(Locale.ROOT), now)).whenComplete((first, err) -> {
            if (err == null && Boolean.TRUE.equals(first)) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (p.isOnline()) {
                        JsonObject card = new JsonObject();
                        card.addProperty("title", npc);
                        card.addProperty("npc", npc);
                        plugin.entries().writeAuto(p, "npc-met", Map.of("npc", npc), region, null,
                                "First met " + (region == null ? "out in the wilds" : "at " + plugin.firstVisitNames().apply(region)) + ".", card);
                    }
                });
            }
        });
    }

    // ---- Duckets, via EssentialsX ----------------------------------------------------------

    private void onBalance(org.bukkit.event.Event e) {
        if (!(SoftEvents.get(e, "getPlayer") instanceof Player p)
                || !(SoftEvents.get(e, "getOldBalance") instanceof BigDecimal before)
                || !(SoftEvents.get(e, "getNewBalance") instanceof BigDecimal after)) {
            return;
        }
        BigDecimal delta = after.subtract(before);
        if (delta.abs().compareTo(BigDecimal.valueOf(plugin.logConfig().ducketThreshold())) < 0) {
            return;
        }
        String type = delta.signum() > 0 ? "duckets-in" : "duckets-out";
        if (!allowed(p, type)) {
            return;
        }
        Object causeObj = SoftEvents.get(e, "getCause");
        String cause = causeObj == null ? "unknown" : causeObj.toString().toLowerCase(Locale.ROOT).replace("command_", "");
        String amount = NumberFormat.getIntegerInstance(Locale.US).format(delta.abs().longValue());
        JsonObject line = new JsonObject();
        line.addProperty("amount", delta.toPlainString());
        line.addProperty("cause", cause);
        line.addProperty("balance", after.toPlainString());
        Runnable write = () -> plugin.entries().writeAuto(p, type, Map.of("amount", amount), regionAt(p), null,
                (delta.signum() > 0 ? "+" : "-") + amount + " Duckets (" + cause + "), balance " +
                        NumberFormat.getIntegerInstance(Locale.US).format(after.longValue()), line);
        if (Bukkit.isPrimaryThread()) {
            write.run();
        } else {
            Bukkit.getScheduler().runTask(plugin, write);
        }
    }

    private String regionAt(Player p) {
        return plugin.regionAt(p.getLocation());
    }
}
