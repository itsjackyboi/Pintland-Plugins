package com.pintland.lastorders.match;

import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerPickupArrowEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.PlayerInventory;

/** Stricter than the hub: kits stay as they are, nobody gets hungry, and doors stay the way the town left them. */
final class Lock implements Listener {

    private final Game game;

    Lock(Game game) {
        this.game = game;
    }

    private boolean ours(org.bukkit.entity.Entity e) {
        return e instanceof Player p && game.has(p);
    }

    /** Moving things around in the hotbar and bag is fine. Everything else isn't. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || !ours(p)) return;
        if (e.getView().getTopInventory().getHolder(false) instanceof KitMenu menu) {
            e.setCancelled(true);
            if (e.getClickedInventory() == e.getView().getTopInventory()) game.pick(p, menu, e.getSlot());
            return;
        }
        boolean own = e.getClickedInventory() instanceof PlayerInventory && e.getSlot() < 36;
        boolean drop = switch (e.getClick()) {
            case DROP, CONTROL_DROP, SWAP_OFFHAND -> true;
            default -> false;
        };
        if (!own || drop || e.isShiftClick() || e.getAction() == InventoryAction.COLLECT_TO_CURSOR) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent e) {
        if (!ours(e.getWhoClicked())) return;
        for (int raw : e.getRawSlots()) {
            if (!(e.getView().getInventory(raw) instanceof PlayerInventory) || e.getView().convertSlot(raw) >= 36) {
                e.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (ours(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (ours(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onArrowPickup(PlayerPickupArrowEvent e) {
        if (ours(e.getPlayer())) e.setCancelled(true);
    }

    /** Doors, buttons, plates: nothing reacts. The item in hand still works, so a bow can be drawn facing a door. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent e) {
        if (!ours(e.getPlayer())) return;
        if (e.getAction() == Action.PHYSICAL) e.setCancelled(true);
        else if (e.getAction() == Action.RIGHT_CLICK_BLOCK) e.setUseInteractedBlock(Event.Result.DENY);
    }

    /** Nor to arrows landing on a button or plate. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onArrow(EntityInteractEvent e) {
        if (e.getEntity() instanceof Projectile s && s.getShooter() instanceof Player p && ours(p)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent e) {
        if (ours(e.getEntity()) && e.getFoodLevel() < e.getEntity().getFoodLevel()) e.setCancelled(true);
    }
}
