package com.pintland.krunker.classes;

import java.util.Map;
import java.util.Set;

/**
 * What may appear in classes.yml. Items are an allow-list, so anything new or odd (TNT, crystals, fireworks,
 * fire charges, wind charges, blocks, elytra...) is refused without having to be named.
 */
public final class ItemPolicy {

    private static final Set<String> ITEMS = Set.of("bow", "crossbow", "trident", "mace", "shield", "ender_pearl",
            "snowball", "golden_apple", "turtle_helmet");
    private static final Set<String> TIERS = Set.of("wooden", "stone", "copper", "golden", "iron", "diamond",
            "netherite", "leather", "chainmail");
    private static final Set<String> KINDS = Set.of("sword", "axe", "spear", "helmet", "chestplate", "leggings", "boots");

    private static final Map<String, String> ITEM_REASONS = Map.of(
            "tnt", "it explodes", "tnt_minecart", "it explodes", "end_crystal", "it explodes",
            "creeper_spawn_egg", "it explodes", "firework_rocket", "it explodes",
            "wind_charge", "it counts as an explosion", "fire_charge", "it makes fire",
            "flint_and_steel", "it makes fire", "lava_bucket", "it makes fire", "elytra", "it allows flying");

    private static final Map<String, String> ENCHANT_REASONS = Map.of(
            "flame", "it makes fire", "fire_aspect", "it makes fire", "channeling", "its lightning makes fire",
            "wind_burst", "it counts as an explosion", "frost_walker", "it places blocks",
            "riptide", "it can carry players out of the play area");

    private ItemPolicy() {}

    /** Null if the item is allowed, else why not. Expects a lower-case id without "minecraft:". */
    public static String refuseItem(String id) {
        String reason = ITEM_REASONS.get(id);
        if (reason != null) return reason;
        if (ITEMS.contains(id)) return null;
        int split = id.lastIndexOf('_');
        if (split > 0 && TIERS.contains(id.substring(0, split)) && KINDS.contains(id.substring(split + 1))) return null;
        return "only weapons, armor, shields, ender pearls, snowballs and golden apples are allowed";
    }

    /** Null if the enchantment is allowed at this level, else why not. */
    public static String refuseEnchantment(String id, int level) {
        String reason = ENCHANT_REASONS.get(id);
        if (reason != null) return reason;
        if (level < 1) return "the level must be 1 or more";
        if (id.equals("quick_charge") && level > 5) return "crossbows stop working above level 5";
        return level > 10 ? "the highest level allowed is 10" : null;
    }
}
