package com.pintland.gamenight.session;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

/** Vote menu clicks, plus the joins, quits and respawns the session cares about. */
public final class SessionListener implements Listener {

    private final Session session;

    public SessionListener(Session session) {
        this.session = session;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof VoteMenu menu)) return;
        e.setCancelled(true); // nothing moves in or out of a vote menu
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() != e.getView().getTopInventory()) return;
        int option = menu.optionAt(e.getRawSlot());
        if (option >= 0) session.castVote(p, menu, option);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof VoteMenu) e.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (e.getInventory().getHolder(false) instanceof VoteMenu menu && e.getPlayer() instanceof Player p) {
            session.menuClosed(p, menu, e.getReason() == InventoryCloseEvent.Reason.PLAYER);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        session.onJoin(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        session.onQuit(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent e) {
        session.onRespawn(e.getPlayer());
    }
}
