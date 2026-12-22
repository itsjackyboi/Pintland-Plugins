package com.pintland.krunker.game;

import com.pintland.krunker.classes.KrunkerClass;
import com.pintland.minigameshub.kit.Texts;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** The pop-up where a player picks a class. */
final class ClassMenu implements InventoryHolder {

    private final Inventory inventory;
    private final List<KrunkerClass> classes;

    ClassMenu(Texts texts, List<KrunkerClass> all, KrunkerClass mine) {
        classes = all.size() > 45 ? all.subList(0, 45) : all;
        int rows = (classes.size() + 8) / 9;
        inventory = Bukkit.createInventory(this, (rows + 2) * 9, texts.get("class-menu-title"));
        for (int i = 0; i < classes.size(); i++) {
            KrunkerClass c = classes.get(i);
            Material icon = c.icon() == null ? null : Material.matchMaterial(c.icon());
            ItemStack item = new ItemStack(icon == null ? Material.IRON_SWORD : icon);
            boolean chosen = c.equals(mine);
            item.editMeta(m -> {
                m.displayName(line(c.name(), chosen ? NamedTextColor.GREEN : NamedTextColor.GOLD).decorate(TextDecoration.BOLD));
                List<Component> lore = new ArrayList<>();
                for (String d : c.description()) lore.add(line(d, NamedTextColor.GRAY));
                lore.add(Component.empty());
                lore.add(texts.get(chosen ? "class-menu-chosen" : "class-menu-choose"));
                m.lore(lore);
                m.addItemFlags(ItemFlag.values());
                m.setEnchantmentGlintOverride(chosen);
            });
            inventory.setItem(slot(i), item);
        }
    }

    /** Full rows from the left; the last one centred. */
    private int slot(int i) {
        int row = i / 9, inRow = Math.min(9, classes.size() - row * 9);
        return 9 + row * 9 + (9 - inRow) / 2 + i % 9;
    }

    KrunkerClass at(int slot) {
        for (int i = 0; i < classes.size(); i++) if (slot(i) == slot) return classes.get(i);
        return null;
    }

    private static Component line(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
