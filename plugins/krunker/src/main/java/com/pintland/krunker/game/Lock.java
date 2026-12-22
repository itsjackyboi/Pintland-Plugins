package com.pintland.krunker.game;

import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.PlayerInventory;

import java.util.function.BiConsumer;
import java.util.function.Predicate;

/** Stricter than the hub: kits stay as they are, and doors stay the way the town left them. */
final class Lock implements Listener {

    private final Predicate<Player> playing;
    private final BiConsumer<Player, Integer> menuClick;

    Lock(Predicate<Player> playing, BiConsumer<Player, Integer> menuClick) {
        this.playing = playing;
        this.menuClick = menuClick;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (playing.test(e.getPlayer())) e.setCancelled(true);
    }

    /** Moving things around in the hotbar and bag is fine. Everything else isn't. Spectators' clicks arrive cancelled. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || !playing.test(p)) return;
        if (e.getView().getTopInventory().getHolder(false) instanceof ClassMenu) {
            e.setCancelled(true);
            if (e.getClickedInventory() == e.getView().getTopInventory()) menuClick.accept(p, e.getSlot());
            return;
        }
        boolean own = e.getClickedInventory() instanceof PlayerInventory && e.getSlot() < 36;
        if (!own || e.getClick().isShiftClick() || e.getClick() == ClickType.DROP || e.getClick() == ClickType.CONTROL_DROP
                || e.getAction() == InventoryAction.COLLECT_TO_CURSOR) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || !playing.test(p)) return;
        for (int raw : e.getRawSlots()) {
            if (!(e.getView().getInventory(raw) instanceof PlayerInventory) || e.getView().convertSlot(raw) >= 36) {
                e.setCancelled(true);
                return;
            }
        }
    }

    /** Doors, buttons, plates: nothing reacts. The item in hand still works, so a bow can be drawn facing a door. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent e) {
        if (!playing.test(e.getPlayer())) return;
        if (e.getAction() == Action.PHYSICAL) e.setCancelled(true);
        else if (e.getAction() == Action.RIGHT_CLICK_BLOCK) e.setUseInteractedBlock(Event.Result.DENY);
    }

    /** Nor to arrows landing on a button or plate. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onArrow(EntityInteractEvent e) {
        if (e.getEntity() instanceof Projectile s && s.getShooter() instanceof Player p && playing.test(p)) e.setCancelled(true);
    }
}
