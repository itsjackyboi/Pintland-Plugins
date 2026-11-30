package com.pintland.econ.exchange;

import com.pintland.econ.PintEconPlugin;
import net.citizensnpcs.api.event.NPCRightClickEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Right-clicking a booth's NPC (npc: in exchange.yml) shows its rates and lets the player use
 * /exchange buy|sell there for a few minutes. Registered only when Citizens is enabled.
 */
public final class BoothNpcListener implements Listener {

    private final PintEconPlugin plugin;
    private final Map<UUID, Long> lastClick = new HashMap<>();

    public BoothNpcListener(PintEconPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onRightClick(NPCRightClickEvent event) {
        Booth booth = plugin.booths().byNpc(event.getNPC().getId());
        if (booth == null) {
            return;
        }
        Player player = event.getClicker();
        long now = System.currentTimeMillis();
        Long last = lastClick.put(player.getUniqueId(), now);
        if (last != null && now - last < 500) {
            return; // Citizens can fire once per hand
        }
        plugin.boothLocator().visited(player, booth);
        plugin.exchangeCommand().showBooth(player, booth);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastClick.remove(event.getPlayer().getUniqueId());
        plugin.boothLocator().forget(event.getPlayer().getUniqueId());
    }
}
