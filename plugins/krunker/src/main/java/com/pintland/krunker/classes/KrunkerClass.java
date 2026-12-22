package com.pintland.krunker.classes;

import com.pintland.krunker.rules.Style;

import java.util.List;
import java.util.Map;

/**
 * A class from classes.yml.
 *
 * @param speed walking speed compared to vanilla: 1.2 = 20% faster
 * @param armor by slot: helmet, chestplate, leggings, boots
 * @param items hotbar from left to right; a shield goes to the other hand
 */
public record KrunkerClass(String id, String name, List<String> description, String icon, double health,
                           double speed, Map<String, ItemSpec> armor, List<ItemSpec> items,
                           DamageScale normal, DamageScale enhanced, Falloff falloff) {

    public DamageScale damage(Style style) {
        return style == Style.ENHANCED ? enhanced : normal;
    }
}
