package com.pintland.krunker.classes;

import com.pintland.krunker.combat.StyleRules;
import com.pintland.krunker.rules.Side;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.trim.ArmorTrim;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;

import java.util.Locale;
import java.util.Map;

/** Turns a class into real items. */
public final class KitBuilder {

    /** Hotbar slot for arrows, so everyone can see how many are left. */
    private static final int ARROW_SLOT = 8;

    private KitBuilder() {}

    public static boolean itemExists(String id) {
        Material material = Material.matchMaterial(id);
        return material != null && material.isItem();
    }

    public static boolean enchantmentExists(String id) {
        return enchantment(id) != null;
    }

    private static Enchantment enchantment(String id) {
        NamespacedKey key = NamespacedKey.fromString(id.toLowerCase(Locale.ROOT));
        return key == null ? null : RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT).get(key);
    }

    /** Replaces everything the player carries. {@code team} colors the armor, or null. */
    public static void give(Player player, KrunkerClass cls, StyleRules style, Side.Team team, boolean freeAmmo, int arrows) {
        PlayerInventory inventory = player.getInventory();
        inventory.clear();
        cls.armor().forEach((slot, spec) -> inventory.setItem(slot(slot), build(spec, style, team)));
        int next = 0;
        boolean shoots = false;
        for (ItemSpec spec : cls.items()) {
            ItemStack item = build(spec, style, team);
            shoots |= item.getType() == Material.BOW || item.getType() == Material.CROSSBOW;
            // Crossbows ignore Infinity; Fight keeps those loaded.
            if (freeAmmo && item.getType() == Material.BOW) item.addUnsafeEnchantment(Enchantment.INFINITY, 1);
            if (item.getType() == Material.SHIELD) inventory.setItemInOffHand(item);
            else inventory.setItem(next++, item);
        }
        if (shoots) inventory.setItem(ARROW_SLOT, new ItemStack(Material.ARROW, freeAmmo ? 1 : arrows));
        inventory.setHeldItemSlot(0);
    }

    private static EquipmentSlot slot(String name) {
        return switch (name) {
            case "helmet" -> EquipmentSlot.HEAD;
            case "chestplate" -> EquipmentSlot.CHEST;
            case "leggings" -> EquipmentSlot.LEGS;
            default -> EquipmentSlot.FEET;
        };
    }

    public static ItemStack build(ItemSpec spec, StyleRules style, Side.Team team) {
        Material material = Material.matchMaterial(spec.item());
        if (material == null) throw new IllegalStateException("Unknown item " + spec.item());
        ItemStack item = new ItemStack(material, spec.amount());
        for (Map.Entry<String, Integer> e : spec.enchantments().entrySet()) {
            item.addUnsafeEnchantment(enchantment(e.getKey()), e.getValue());
        }
        if (material == Material.CROSSBOW && style.crossbowQuickCharge() > item.getEnchantmentLevel(Enchantment.QUICK_CHARGE)) {
            item.addUnsafeEnchantment(Enchantment.QUICK_CHARGE, style.crossbowQuickCharge());
        }
        item.editMeta(meta -> {
            if (material.getMaxDurability() > 0) meta.setUnbreakable(true);
            meta.addItemFlags(ItemFlag.HIDE_UNBREAKABLE);
            if (team == null) return;
            if (meta instanceof LeatherArmorMeta leather) {
                leather.setColor(team == Side.Team.RED ? Color.fromRGB(0xC0302B) : Color.fromRGB(0x2F5FD0));
                leather.addItemFlags(ItemFlag.HIDE_DYE);
            } else if (meta instanceof ArmorMeta armor) {
                armor.setTrim(new ArmorTrim(team == Side.Team.RED ? TrimMaterial.REDSTONE : TrimMaterial.LAPIS, TrimPattern.SENTRY));
                armor.addItemFlags(ItemFlag.HIDE_ARMOR_TRIM);
            }
        });
        return item;
    }
}
