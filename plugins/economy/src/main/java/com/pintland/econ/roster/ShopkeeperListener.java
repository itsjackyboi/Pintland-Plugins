package com.pintland.econ.roster;

import com.pintland.econ.PintEconPlugin;
import net.citizensnpcs.api.event.NPCRightClickEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Right-clicking a shopkeeper NPC (listed under "npc:" in a roster) opens its town
 * shop. Registered only when Citizens is enabled, so the Citizens event class is
 * never loaded otherwise.
 */
public final class ShopkeeperListener implements Listener {

    private final PintEconPlugin plugin;
    /** Citizens can fire twice for one click (both hands); ignore repeats within 500 ms. */
    private final Map<UUID, Long> lastClick = new HashMap<>();

    public ShopkeeperListener(PintEconPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onRightClick(NPCRightClickEvent event) {
        RosterService rosters = plugin.rosters();
        if (rosters == null) {
            return;
        }
        String section = rosters.sectionForNpc(event.getNPC().getId());
        if (section == null) {
            return;
        }
        Player player = event.getClicker();
        long now = System.currentTimeMillis();
        Long last = lastClick.put(player.getUniqueId(), now);
        if (last != null && now - last < 500) {
            return;
        }
        if (RosterService.esgui() == null) {
            player.sendMessage(Component.text("This shop is closed right now.", NamedTextColor.RED));
            plugin.getLogger().warning("[Roster] Shopkeeper " + event.getNPC().getId() + " clicked but EconomyShopGUI isn't enabled.");
            return;
        }
        rosters.openFromShopkeeper(player, section);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastClick.remove(event.getPlayer().getUniqueId());
        if (plugin.rosters() != null) {
            plugin.rosters().forget(event.getPlayer().getUniqueId());
        }
    }
}
