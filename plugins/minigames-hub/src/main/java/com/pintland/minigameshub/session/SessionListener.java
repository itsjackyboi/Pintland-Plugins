package com.pintland.minigameshub.session;

import com.pintland.minigameshub.games.GamesMenu;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.InventoryHolder;

/** Clicks in the pop-ups, plus the joins, quits and respawns the session cares about. */
public final class SessionListener implements Listener {

    private final Session session;

    public SessionListener(Session session) {
        this.session = session;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent e) {
        InventoryHolder holder = e.getView().getTopInventory().getHolder(false);
        if (!(holder instanceof VoteMenu) && !(holder instanceof GamesMenu)) return;
        e.setCancelled(true); // nothing moves in or out of a menu
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getView().getTopInventory()) return;
        if (holder instanceof GamesMenu games) {
            games.click(p, e.getRawSlot());
        } else if (holder instanceof VoteMenu menu) {
            int[] at = menu.at(e.getRawSlot());
            if (at != null) session.castVote(p, menu.vote(), at[0], at[1]);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrag(InventoryDragEvent e) {
        InventoryHolder holder = e.getView().getTopInventory().getHolder(false);
        if (holder instanceof VoteMenu || holder instanceof GamesMenu) e.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (e.getInventory().getHolder(false) instanceof VoteMenu menu && e.getPlayer() instanceof Player p) {
            session.menuClosed(p, menu.vote(), e.getReason() == InventoryCloseEvent.Reason.PLAYER);
        }
    }

    @EventHandler
    public void onScreenClick(PlayerCustomClickEvent e) {
        if (e.getCommonConnection() instanceof PlayerGameConnection c) session.screenClicked(c.getPlayer(), e.getIdentifier());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        session.onJoin(e.getPlayer());
    }

    /** MONITOR: after the game's own quit handling. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        session.onQuit(e.getPlayer());
    }
}
