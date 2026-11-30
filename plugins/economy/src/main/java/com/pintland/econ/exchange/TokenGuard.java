package com.pintland.econ.exchange;

import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.event.inventory.FurnaceBurnEvent;
import org.bukkit.event.inventory.FurnaceSmeltEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.ItemStack;

/**
 * Exchange tokens are currency, not items: they can't be placed, eaten, used, crafted with (by hand
 * or a crafter block), smelted, burned, brewed, smithed, combined on an anvil, sold to villagers, or
 * cloned in creative mode. (Plain ITEM media are ordinary items and are left alone.)
 */
public final class TokenGuard implements Listener {

    private final TokenFactory tokens;

    public TokenGuard(TokenFactory tokens) {
        this.tokens = tokens;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (tokens.isToken(e.getItemInHand())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent e) {
        if (tokens.isToken(e.getItem())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEvent e) {
        if (tokens.isToken(e.getItem())) {
            e.setUseItemInHand(Event.Result.DENY); // doors and chests still open; the token itself does nothing
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCraft(PrepareItemCraftEvent e) {
        if (any(e.getInventory().getMatrix())) {
            e.getInventory().setResult(null);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSmithing(PrepareSmithingEvent e) {
        if (any(e.getInventory().getContents())) {
            e.setResult(null);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onAnvil(PrepareAnvilEvent e) {
        if (any(e.getInventory().getContents())) {
            e.setResult(null);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onSmelt(FurnaceSmeltEvent e) {
        if (tokens.isToken(e.getSource())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBurn(FurnaceBurnEvent e) {
        if (tokens.isToken(e.getFuel())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBrew(BrewEvent e) {
        if (any(e.getContents().getContents())) {
            e.setCancelled(true);
        }
    }

    /** The 1.21 crafter block would turn 9 gold-nugget tokens into an ingot. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCrafter(org.bukkit.event.block.CrafterCraftEvent e) {
        if (e.getBlock().getState(false) instanceof org.bukkit.block.Crafter c && any(c.getInventory().getContents())) {
            e.setCancelled(true);
        }
    }

    /** Villagers buy paper, gold and more: tokens can't be traded away to them. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onVillagerTrade(org.bukkit.event.inventory.InventoryClickEvent e) {
        if (e.getInventory() instanceof org.bukkit.inventory.MerchantInventory m && e.getRawSlot() == 2
                && (tokens.isToken(m.getItem(0)) || tokens.isToken(m.getItem(1)))) {
            e.setCancelled(true);
        }
    }

    /**
     * Creative mode can clone any item (middle-click). Tokens are money, so creative players can't
     * pick them up or place them in the creative inventory at all; staff switch to survival.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCreative(org.bukkit.event.inventory.InventoryCreativeEvent e) {
        if (tokens.isToken(e.getCursor()) || tokens.isToken(e.getCurrentItem())) {
            e.setCancelled(true);
        }
    }

    private boolean any(ItemStack[] items) {
        if (items == null) {
            return false;
        }
        for (ItemStack s : items) {
            if (tokens.isToken(s)) {
                return true;
            }
        }
        return false;
    }
}
