package com.pintland.econ.pshop;

import com.pintland.econ.PintEconPlugin;
import com.pintland.econ.pshop.PlayerShopStore.Shop;
import com.pintland.econ.treasury.TreasuryStore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerInteractEvent;

import java.util.List;

/**
 * Keeps shop stock where it belongs. Only the owner (or staff with pintecon.pshop.admin) can open a
 * shop's containers; everyone else who clicks one gets the shop GUI instead. Hoppers, droppers and
 * hopper carts can't move items in or out, pistons can't work next to them, explosions skip them,
 * and only the owner can break them or extend a chest into a double chest.
 */
public final class ContainerGuard implements Listener {

    private final PintEconPlugin plugin;

    public ContainerGuard(PintEconPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean mayOpen(HumanEntity p, String shopId) {
        if (p.hasPermission("pintecon.pshop.admin")) {
            return true;
        }
        try {
            Shop s = plugin.playerShops().store().shop(shopId);
            return s != null && s.owner().equals(p.getUniqueId().toString());
        } catch (TreasuryStore.StorageException e) {
            return false;
        }
    }

    /**
     * LOWEST: runs before WorldGuard (NORMAL). Cancelling here makes WorldGuard skip its own block
     * check, so a customer gets the shop window instead of "you can't open that here".
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) {
            return;
        }
        String shopId = plugin.shopContainers().shopAt(e.getClickedBlock());
        if (shopId == null || mayOpen(e.getPlayer(), shopId)) {
            return;
        }
        e.setCancelled(true);
        try {
            Shop s = plugin.playerShops().store().shop(shopId);
            if (s != null && e.getHand() == org.bukkit.inventory.EquipmentSlot.HAND) {
                plugin.shopGui().open(e.getPlayer(), s, 0);
            }
        } catch (TreasuryStore.StorageException ignored) {
            // no GUI this click
        }
    }

    /** Second line: any other way of opening a shop container (plugins, commands) is refused too. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent e) {
        String shopId = plugin.shopContainers().shopOf(e.getInventory());
        if (shopId != null && !mayOpen(e.getPlayer(), shopId)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        String shopId = plugin.shopContainers().shopAt(e.getBlock());
        if (shopId == null) {
            return;
        }
        if (!mayOpen(e.getPlayer(), shopId)) {
            e.setCancelled(true);
            return;
        }
        try {
            plugin.shopContainers().unregister(e.getBlock());
            e.getPlayer().sendMessage(Component.text("That container is no longer part of your shop.", NamedTextColor.YELLOW));
        } catch (TreasuryStore.StorageException ex) {
            e.setCancelled(true);
        }
    }

    /** A chest placed next to a shop chest would merge into a double chest: owner only, and it joins the shop. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        Block b = e.getBlockPlaced();
        if (!ContainerIndex.ALLOWED.contains(b.getType())) {
            return;
        }
        for (BlockFace f : List.of(BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST)) {
            String shopId = plugin.shopContainers().shopAt(b.getRelative(f));
            if (shopId == null) {
                continue;
            }
            if (!mayOpen(e.getPlayer(), shopId)) {
                e.setCancelled(true);
                return;
            }
            Player p = e.getPlayer();
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (plugin.shopContainers().shopAt(b) != null && ContainerIndex.halves(b).size() > 1) {
                    try {
                        plugin.store().addContainer(new PlayerShopStore.Container(shopId, b.getWorld().getName(), b.getX(), b.getY(), b.getZ()));
                        plugin.shopContainers().reload();
                        p.sendMessage(Component.text("The double chest is part of your shop.", NamedTextColor.GREEN));
                    } catch (TreasuryStore.StorageException ignored) {
                        // stays a half-registered double chest; shopAt still guards it
                    }
                }
            });
            return;
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onMove(InventoryMoveItemEvent e) {
        if (plugin.shopContainers().shopOf(e.getSource()) != null
                || plugin.shopContainers().shopOf(e.getDestination()) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        e.blockList().removeIf(b -> plugin.shopContainers().shopAt(b) != null);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        e.blockList().removeIf(b -> plugin.shopContainers().shopAt(b) != null);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPistonOut(BlockPistonExtendEvent e) {
        if (plugin.shopContainers().nearShop(e.getBlock()) || e.getBlocks().stream().anyMatch(plugin.shopContainers()::nearShop)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPistonIn(BlockPistonRetractEvent e) {
        if (plugin.shopContainers().nearShop(e.getBlock()) || e.getBlocks().stream().anyMatch(plugin.shopContainers()::nearShop)) {
            e.setCancelled(true);
        }
    }
}
