package com.pintland.econ.pshop;

import com.pintland.econ.PintEconPlugin;
import com.pintland.econ.pshop.PlayerShopStore.Shop;
import com.pintland.econ.treasury.TreasuryStore;
import net.citizensnpcs.api.event.NPCRightClickEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Right-clicking a player shop's hired clerk opens the shop. Registered only when Citizens is enabled. */
public final class ClerkListener implements Listener {

    private final PintEconPlugin plugin;
    private final Map<UUID, Long> lastClick = new HashMap<>();

    public ClerkListener(PintEconPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onRightClick(NPCRightClickEvent event) {
        int id = event.getNPC().getId();
        try {
            for (Shop s : plugin.playerShops().store().shops(false)) {
                if (s.npcId() == id) {
                    long now = System.currentTimeMillis();
                    Long last = lastClick.put(event.getClicker().getUniqueId(), now);
                    if (last == null || now - last >= 500) {
                        plugin.shopGui().open(event.getClicker(), s, 0);
                    }
                    return;
                }
            }
        } catch (TreasuryStore.StorageException ignored) {
            // no shop this click
        }
    }
}
