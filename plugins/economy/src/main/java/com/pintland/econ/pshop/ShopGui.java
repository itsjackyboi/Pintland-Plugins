package com.pintland.econ.pshop;

import com.pintland.econ.PintEconPlugin;
import com.pintland.econ.money.Money;
import com.pintland.econ.pshop.PlayerShopStore.Listing;
import com.pintland.econ.pshop.PlayerShopStore.Shop;
import com.pintland.econ.treasury.TreasuryStore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/**
 * The customer's view of a player shop: a read-only chest GUI. Every click is cancelled; a click on a
 * listing asks {@link PlayerShopService#purchase} to sell by listing id, which recounts the real chest
 * stock - the icons are only pictures, so nothing can be taken out of the GUI itself.
 */
public final class ShopGui implements Listener {

    private static final int PER_PAGE = 45;

    /** Marks our inventories; holds which listing is in which slot. */
    static final class Holder implements InventoryHolder {
        final String shop;
        final int page;
        final long[] slots = new long[PER_PAGE];
        Inventory inventory;

        Holder(String shop, int page) {
            this.shop = shop;
            this.page = page;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final PintEconPlugin plugin;

    public ShopGui(PintEconPlugin plugin) {
        this.plugin = plugin;
    }

    /** Opens a shop for a customer (or its owner, to preview). */
    public void open(Player p, Shop shop, int page) {
        boolean owner = shop.owner().equals(p.getUniqueId().toString());
        String closed = plugin.playerShops().closedReason(shop);
        if (closed != null && !owner) {
            p.sendMessage(Component.text(closed, NamedTextColor.RED));
            return;
        }
        List<Listing> listings;
        try {
            listings = plugin.playerShops().store().listings(shop.id());
        } catch (TreasuryStore.StorageException e) {
            p.sendMessage(Component.text("This shop can't open right now.", NamedTextColor.RED));
            return;
        }
        int pages = Math.max(1, (listings.size() + PER_PAGE - 1) / PER_PAGE);
        page = Math.max(0, Math.min(page, pages - 1));
        Holder h = new Holder(shop.id(), page);
        Inventory inv = Bukkit.createInventory(h, 54, Component.text(shop.name() + (closed != null ? " (closed)" : "")));
        h.inventory = inv;
        PlayerShopService.Stock stock = plugin.shopItems().stock(plugin.shopContainers().inventories(shop.id(), false));
        for (int i = 0; i < PER_PAGE; i++) {
            int idx = page * PER_PAGE + i;
            if (idx >= listings.size()) {
                break;
            }
            Listing l = listings.get(idx);
            h.slots[i] = l.id();
            inv.setItem(i, icon(l, stock.count(l)));
        }
        if (page > 0) {
            inv.setItem(45, button(Material.ARROW, "Previous page"));
        }
        inv.setItem(49, button(Material.PAPER, shop.name() + " - " + listings.size() + " item(s), page " + (page + 1) + "/" + pages));
        if (page < pages - 1) {
            inv.setItem(53, button(Material.ARROW, "Next page"));
        }
        p.openInventory(inv);
    }

    private ItemStack icon(Listing l, int inStock) {
        ItemStack it = plugin.shopItems().template(l);
        it.setAmount(Math.max(1, Math.min(l.unit(), it.getMaxStackSize())));
        ItemMeta m = it.getItemMeta();
        List<Component> lore = m.hasLore() && m.lore() != null ? new ArrayList<>(m.lore()) : new ArrayList<>();
        lore.add(Component.empty());
        lore.add(plain(Money.format(l.price()) + " " + plugin.config().currencyPlural() + " for " + l.unit(), NamedTextColor.YELLOW));
        lore.add(plain(inStock >= l.unit() ? "In stock: " + (inStock / l.unit()) + " (" + inStock + " items)" : "Out of stock",
                inStock >= l.unit() ? NamedTextColor.GRAY : NamedTextColor.RED));
        lore.add(plain("Click: buy 1  ·  Shift-click: buy 10", NamedTextColor.GREEN));
        m.lore(lore);
        it.setItemMeta(m);
        return it;
    }

    private static ItemStack button(Material mat, String name) {
        ItemStack b = new ItemStack(mat);
        ItemMeta m = b.getItemMeta();
        m.displayName(plain(name, NamedTextColor.GOLD));
        b.setItemMeta(m);
        return b;
    }

    private static Component plain(String s, NamedTextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Holder h)) {
            return;
        }
        e.setCancelled(true); // nothing ever moves in or out of a shop GUI
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getView().getTopInventory()) {
            return;
        }
        int slot = e.getRawSlot();
        try {
            Shop shop = plugin.playerShops().store().shop(h.shop);
            if (shop == null) {
                p.closeInventory();
                return;
            }
            if (slot == 45 && h.page > 0) {
                reopen(p, shop, h.page - 1);
                return;
            }
            if (slot == 53) {
                reopen(p, shop, h.page + 1);
                return;
            }
            if (slot < 0 || slot >= PER_PAGE || h.slots[slot] == 0) {
                return;
            }
            int units = e.isShiftClick() ? 10 : 1;
            var sale = plugin.playerShops().purchase(p, p.getName(), shop.id(), h.slots[slot], units,
                    plugin.shopItems().stock(plugin.shopContainers().inventories(shop.id(), false)), plugin.shopItems().hands(p));
            p.sendMessage(Component.text(sale.message(), sale.ok() ? NamedTextColor.GREEN : NamedTextColor.RED));
            if (sale.ok()) {
                reopen(p, shop, h.page); // refresh stock counts
            }
        } catch (TreasuryStore.StorageException ex) {
            p.closeInventory();
        }
    }

    /** Opening an inventory inside a click event can desync the cursor; do it on the next tick. */
    private void reopen(Player p, Shop shop, int page) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) {
                open(p, shop, page);
            }
        });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Holder) {
            e.setCancelled(true);
        }
    }
}
