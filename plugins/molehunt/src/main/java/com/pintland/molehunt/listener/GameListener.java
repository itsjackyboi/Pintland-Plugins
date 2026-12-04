package com.pintland.molehunt.listener;

import com.pintland.molehunt.MoleHuntPlugin;
import com.pintland.molehunt.game.Game;
import com.pintland.molehunt.game.GameManager;
import io.papermc.paper.chat.ChatRenderer;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Keyed;
import org.bukkit.PortalType;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityPortalEnterEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.world.PortalCreateEvent;
import org.bukkit.event.world.WorldUnloadEvent;

/**
 * Every handler checks the game's roster first and does nothing for anyone or anything else.
 * The only non-player entity looked at is the Ender Dragon, and only to notice that it died.
 */
public final class GameListener implements Listener {

    private final MoleHuntPlugin plugin;
    private final GameManager games;

    public GameListener(MoleHuntPlugin plugin, GameManager games) {
        this.plugin = plugin;
        this.games = games;
    }

    /** The game, but only if the player is on its roster. */
    private Game gameOf(Player p) {
        Game g = games.game();
        return g != null && g.inRoster(p.getUniqueId()) ? g : null;
    }

    // --- deaths, win, respawn

    // HIGHEST: runs after keep-inventory plugins (EssentialsX uses LOW), so eliminated players still drop items.
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent e) {
        games.onDeath(e);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDragonDeath(EntityDeathEvent e) {
        if (e.getEntity() instanceof EnderDragon) games.onDragonDeath();
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent e) {
        games.onRespawn(e);
    }

    // --- join / quit / worlds

    @EventHandler(priority = EventPriority.HIGH)
    public void onJoin(PlayerJoinEvent e) {
        if (gameOf(e.getPlayer()) != null) e.joinMessage(null);
        games.onJoin(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onQuit(PlayerQuitEvent e) {
        if (gameOf(e.getPlayer()) != null) e.quitMessage(null);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent e) {
        games.onWorldChange(e.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void onWorldUnload(WorldUnloadEvent e) {
        Game g = games.game();
        if (g != null && e.getWorld().getUID().equals(g.worldId())) {
            plugin.getLogger().warning("Refused to unload '" + e.getWorld().getName()
                    + "' while a MoleHunt game uses it. Run /mh stop first.");
            e.setCancelled(true);
        }
    }

    // --- anonymity

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        Game g = gameOf(e.getPlayer());
        if (g == null) return;
        var format = plugin.settings().messages();
        e.renderer(ChatRenderer.viewerUnaware((source, name, message) ->
                format.get("chat-format", Placeholder.component("message", message))));
        if (!g.isAlive(e.getPlayer().getUniqueId()) && g.state() != Game.State.STARTING) {
            // Eliminated players know who killed them, so living players don't see their chat.
            e.viewers().removeIf(v -> v instanceof Player p && g.isAlive(p.getUniqueId()));
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onAdvancement(PlayerAdvancementDoneEvent e) {
        if (gameOf(e.getPlayer()) != null) e.message(null);
    }

    // --- nether, ender chests, recipes

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent e) {
        if (e.getCause() == PlayerTeleportEvent.TeleportCause.NETHER_PORTAL && gameOf(e.getPlayer()) != null) {
            e.setCancelled(true);
            plugin.settings().messages().send(e.getPlayer(), "nether-blocked");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPortalEnter(EntityPortalEnterEvent e) {
        if (e.getPortalType() == PortalType.NETHER && e.getEntity() instanceof Player p && gameOf(p) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPortalCreate(PortalCreateEvent e) {
        if (e.getReason() == PortalCreateEvent.CreateReason.FIRE && e.getEntity() instanceof Player p && gameOf(p) != null) {
            e.setCancelled(true);
            plugin.settings().messages().send(p, "nether-blocked");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEnderChest(InventoryOpenEvent e) {
        if (e.getInventory().getType() == InventoryType.ENDER_CHEST
                && e.getPlayer() instanceof Player p && gameOf(p) != null) {
            e.setCancelled(true);
            plugin.settings().messages().send(p, "ender-chest-blocked");
        }
    }

    @EventHandler
    public void onCraft(PrepareItemCraftEvent e) {
        if (!(e.getRecipe() instanceof Keyed k) || !games.recipes().isOurs(k.getKey())) return;
        Game g = games.game();
        boolean allowed = g != null && g.state() == Game.State.RUNNING
                && e.getView().getPlayer() instanceof Player p && g.isAlive(p.getUniqueId());
        if (!allowed) e.getInventory().setResult(null);
    }
}
