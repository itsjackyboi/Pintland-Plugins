package com.pintland.econ.pshop;

import com.pintland.econ.PintEconPlugin;
import com.pintland.econ.pshop.PlayerShopStore.Lot;
import com.pintland.econ.pshop.PlayerShopStore.Shop;
import com.pintland.econ.toll.WorldGuardBridge;
import com.pintland.econ.treasury.TreasuryStore;
import com.pintland.econ.wage.Payer;
import com.pintland.econ.wage.WageEntry;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The real world behind {@link PlayerShopService}: WorldGuard lots, chests, Citizens clerks, players. */
public final class ShopWorld implements PlayerShopService.World {

    private final PintEconPlugin plugin;

    public ShopWorld(PintEconPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void grantLot(Lot lot, UUID owner) {
        member(lot, owner, true);
    }

    @Override
    public void revokeLot(Lot lot, UUID owner) {
        member(lot, owner, false);
    }

    private void member(Lot lot, UUID owner, boolean add) {
        WorldGuardBridge wg = plugin.worldGuard();
        if (wg == null || lot.region() == null) {
            return;
        }
        try {
            wg.setMember(lot.world(), lot.region(), owner, add);
        } catch (WorldGuardBridge.BridgeException e) {
            plugin.getLogger().warning("[PShop] " + e.getMessage());
        }
    }

    @Override
    public List<PlayerShopService.Escrowed> emptyContainers(Shop shop) {
        List<PlayerShopService.Escrowed> out = new ArrayList<>();
        for (Inventory inv : plugin.shopContainers().inventories(shop.id(), true)) {
            ItemStack[] contents = inv.getContents();
            for (int i = 0; i < contents.length; i++) {
                ItemStack s = contents[i];
                if (s != null && !s.getType().isAir()) {
                    out.add(new PlayerShopService.Escrowed(s.serializeAsBytes(), s.getAmount()));
                    inv.setItem(i, null);
                }
            }
        }
        return out;
    }

    @Override
    public void dismissClerk(int npcId) {
        plugin.wages().remove(npcId);
        try {
            plugin.store().clearWageState(npcId);
        } catch (TreasuryStore.StorageException e) {
            plugin.getLogger().warning("[PShop] Could not clear clerk wage state: " + e.getMessage());
        }
        if (plugin.citizens() != null) {
            plugin.citizens().destroy(npcId);
        }
    }

    @Override
    public void reassignClerk(int npcId, UUID newOwner, String newOwnerName) {
        WageEntry w = plugin.wages().get(npcId);
        if (w != null) {
            plugin.wages().put(new WageEntry(npcId, Payer.player(newOwner, newOwnerName), w.town(), w.amount(), w.intervalMinutes()));
        }
    }

    @Override
    public boolean online(UUID player) {
        return Bukkit.getPlayer(player) != null;
    }

    @Override
    public long lastSeen(UUID player) {
        if (online(player)) {
            return plugin.clock().now();
        }
        OfflinePlayer p = Bukkit.getOfflinePlayer(player);
        long seen = p.getLastSeen();
        return seen > 0 ? seen : plugin.clock().now(); // unknown: never treat as abandoned
    }

    @Override
    public void tell(UUID player, String message) {
        Player p = Bukkit.getPlayer(player);
        if (p != null) {
            p.sendMessage(Component.text("[Shop] " + message, NamedTextColor.GOLD));
        }
    }
}
