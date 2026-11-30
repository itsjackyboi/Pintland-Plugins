package com.pintland.hottrident.game;

import com.pintland.hottrident.Keys;
import com.pintland.hottrident.config.Messages;
import com.pintland.hottrident.config.Settings;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.List;

/** Builds the trident and the support items, and recognises them later. */
public final class ItemFactory {

    private ItemFactory() {}

    public static ItemStack weapon(Settings s, String arena) {
        ItemStack item = new ItemStack(Material.TRIDENT);
        item.editMeta(meta -> {
            meta.displayName(noItalic(Messages.mm().deserialize(s.weaponName)));
            List<Component> lore = new ArrayList<>();
            for (String line : s.weaponLore) lore.add(noItalic(Messages.mm().deserialize(line)));
            meta.lore(lore);
            meta.addEnchant(Enchantment.LOYALTY, 3, true);
            meta.setUnbreakable(true);
            // No glowing anywhere: also remove the enchantment glint shimmer.
            meta.setEnchantmentGlintOverride(false);
            meta.addItemFlags(ItemFlag.HIDE_UNBREAKABLE);
            meta.getPersistentDataContainer().set(Keys.WEAPON, PersistentDataType.STRING, arena);
        });
        return item;
    }

    public static ItemStack support(Settings s, SupportItem type) {
        Settings.ItemSettings cfg = s.item(type);
        Material mat = type == SupportItem.WOOL ? cfg.material() : type.defaultMaterial;
        ItemStack item = new ItemStack(mat, cfg.amount());
        item.editMeta(meta -> {
            meta.displayName(displayName(s, type));
            meta.getPersistentDataContainer().set(Keys.SUPPORT, PersistentDataType.STRING, type.id);
            if (meta instanceof PotionMeta pm) {
                PotionEffectType effect = switch (type) {
                    case SPEED_POTION -> PotionEffectType.SPEED;
                    case INVISIBILITY_POTION -> PotionEffectType.INVISIBILITY;
                    case SLOWNESS_SPLASH -> PotionEffectType.SLOWNESS;
                    default -> null;
                };
                if (effect != null) {
                    pm.addCustomEffect(new PotionEffect(effect, cfg.duration() * 20, cfg.amplifier()), true);
                    pm.setColor(cfg.color());
                }
            }
            if (type == SupportItem.FISHING_ROD || type == SupportItem.SHIELD) {
                meta.setUnbreakable(true); // shield breaks via our own one-hit logic
                meta.addItemFlags(ItemFlag.HIDE_UNBREAKABLE);
            }
        });
        return item;
    }

    public static Component displayName(Settings s, SupportItem type) {
        return noItalic(Messages.mm().deserialize(s.item(type).name()));
    }

    public static boolean isWeapon(ItemStack item) {
        if (item == null || item.getType() != Material.TRIDENT || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(Keys.WEAPON, PersistentDataType.STRING);
    }

    public static SupportItem supportType(ItemStack item) {
        if (item == null || item.isEmpty() || !item.hasItemMeta()) return null;
        ItemMeta meta = item.getItemMeta();
        return SupportItem.fromId(meta.getPersistentDataContainer().get(Keys.SUPPORT, PersistentDataType.STRING));
    }

    private static Component noItalic(Component c) {
        return c.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }
}
