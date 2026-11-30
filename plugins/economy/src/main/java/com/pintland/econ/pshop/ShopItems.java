package com.pintland.econ.pshop;

import com.pintland.econ.pshop.PlayerShopStore.Listing;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The ItemStack side of player shops: listing templates, chest stock and the customer's inventory.
 * Main thread only. Matching is ItemStack.isSimilar (type + all item data, ignoring amount), so a
 * listing for a named, enchanted sword only sells exactly that kind of sword.
 */
public final class ShopItems {

    private final Map<Long, ItemStack> templates = new HashMap<>();

    public ItemStack template(Listing l) {
        return templates.computeIfAbsent(l.id(), id -> ItemStack.deserializeBytes(l.item())).clone();
    }

    /** A template is stored with amount 1. */
    public static byte[] serialize(ItemStack stack) {
        ItemStack one = stack.clone();
        one.setAmount(1);
        return one.serializeAsBytes();
    }

    /** True if the item carries any data beyond a plain item of its type (name, lore, enchantments...). */
    public static boolean custom(ItemStack stack) {
        return !stack.isSimilar(new ItemStack(stack.getType()));
    }

    /** Stock in a shop's containers. */
    public PlayerShopService.Stock stock(List<Inventory> inventories) {
        return new PlayerShopService.Stock() {
            @Override
            public int count(Listing l) {
                ItemStack t = template(l);
                int n = 0;
                for (Inventory inv : inventories) {
                    for (ItemStack s : inv.getContents()) {
                        if (s != null && s.isSimilar(t)) {
                            n += s.getAmount();
                        }
                    }
                }
                return n;
            }

            @Override
            public boolean take(Listing l, int n) {
                if (count(l) < n) {
                    return false;
                }
                ItemStack t = template(l);
                int left = n;
                for (Inventory inv : inventories) {
                    ItemStack[] contents = inv.getContents();
                    for (int i = 0; i < contents.length && left > 0; i++) {
                        ItemStack s = contents[i];
                        if (s != null && s.isSimilar(t)) {
                            int take = Math.min(left, s.getAmount());
                            s.setAmount(s.getAmount() - take);
                            inv.setItem(i, s.getAmount() <= 0 ? null : s);
                            left -= take;
                        }
                    }
                }
                return true;
            }

            @Override
            public void putBack(Listing l, int n) {
                giveTo(inventories, template(l), n);
            }
        };
    }

    /** The customer's main inventory. */
    public PlayerShopService.Hands hands(Player p) {
        return new PlayerShopService.Hands() {
            @Override
            public boolean canFit(Listing l, int n) {
                ItemStack t = template(l);
                int max = t.getMaxStackSize();
                long room = 0;
                for (ItemStack s : p.getInventory().getStorageContents()) {
                    if (s == null || s.getType().isAir()) {
                        room += max;
                    } else if (s.isSimilar(t)) {
                        room += Math.max(0, max - s.getAmount());
                    }
                }
                return room >= n;
            }

            @Override
            public void give(Listing l, int n) {
                ItemStack t = template(l);
                int left = n;
                while (left > 0) {
                    ItemStack part = t.clone();
                    part.setAmount(Math.min(left, t.getMaxStackSize()));
                    left -= part.getAmount();
                    p.getInventory().addItem(part).values()
                            .forEach(over -> p.getWorld().dropItemNaturally(p.getLocation(), over));
                }
            }
        };
    }

    private static void giveTo(List<Inventory> inventories, ItemStack t, int n) {
        int left = n;
        for (Inventory inv : inventories) {
            while (left > 0) {
                ItemStack part = t.clone();
                part.setAmount(Math.min(left, t.getMaxStackSize()));
                Map<Integer, ItemStack> over = inv.addItem(part);
                int notPlaced = over.values().stream().mapToInt(ItemStack::getAmount).sum();
                left -= part.getAmount() - notPlaced;
                if (notPlaced > 0) {
                    break;
                }
            }
        }
    }

    public void forget(long listingId) {
        templates.remove(listingId);
    }
}
