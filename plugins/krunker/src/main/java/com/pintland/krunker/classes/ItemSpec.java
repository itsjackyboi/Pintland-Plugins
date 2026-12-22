package com.pintland.krunker.classes;

import java.util.Map;

/** An item in a class: id and enchantments without "minecraft:". */
public record ItemSpec(String item, int amount, Map<String, Integer> enchantments) {

    public ItemSpec {
        enchantments = Map.copyOf(enchantments);
    }

    public static ItemSpec of(String item) {
        return new ItemSpec(item, 1, Map.of());
    }
}
