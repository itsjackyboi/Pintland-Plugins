package com.pintland.econ.exchange;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds and recognises exchange media as ItemStacks.
 *
 * A TOKEN carries the PersistentDataContainer tag pintecon:fx_medium = &lt;id&gt;. Survival players
 * can't write PDC data, so they can't forge one; a plain item of the same material (or a renamed
 * one) is not a token. Staff with /give or creative NBT editing can - booths refuse creative-mode
 * traders, and op abuse is a staff matter.
 */
public final class TokenFactory {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    private final NamespacedKey key;

    public TokenFactory(Plugin plugin) {
        this.key = new NamespacedKey(plugin, "fx_medium");
    }

    public NamespacedKey key() {
        return key;
    }

    /** The medium id of a token, or null for anything else (including plain ITEM media). */
    public String tokenId(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) {
            return null;
        }
        return stack.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    public boolean isToken(ItemStack stack) {
        return tokenId(stack) != null;
    }

    /** One stack's worth (up to its max stack size) of a medium. */
    public ItemStack create(Medium m, int amount) {
        Material mat = material(m);
        ItemStack stack = new ItemStack(mat, amount);
        if (m.kind() == Medium.Kind.TOKEN) {
            ItemMeta meta = stack.getItemMeta();
            meta.displayName(LEGACY.deserialize(m.name()).decoration(TextDecoration.ITALIC, false));
            List<Component> lore = new ArrayList<>();
            for (String line : m.lore()) {
                lore.add(LEGACY.deserialize(line).decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lore);
            meta.setEnchantmentGlintOverride(true);
            meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, m.id());
            stack.setItemMeta(meta);
        }
        return stack;
    }

    /** True if this stack counts as the medium: a token with its tag, or the exact plain vanilla item. */
    public boolean matches(Medium m, ItemStack stack) {
        if (stack == null || stack.getType() != material(m)) {
            return false;
        }
        if (m.kind() == Medium.Kind.TOKEN) {
            return m.id().equals(tokenId(stack));
        }
        return stack.isSimilar(new ItemStack(stack.getType())); // no name, lore, enchantments or tags
    }

    public static Material material(Medium m) {
        Material mat = Material.matchMaterial(m.material());
        return mat != null && mat.isItem() ? mat : Material.PAPER;
    }
}
