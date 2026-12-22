package com.pintland.krunker.game;

import com.pintland.krunker.classes.DamageScale;
import com.pintland.krunker.classes.Falloff;
import com.pintland.krunker.classes.ItemSpec;
import com.pintland.krunker.classes.KrunkerClass;
import com.pintland.krunker.rules.modes.GunGame;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** Kits for the modes where nobody picks a class. Weapons behave like they do in the class that carries them. */
final class Arsenal {

    private static final double HEALTH = 20, SPEED = 1.2;

    private final Collection<KrunkerClass> classes;

    Arsenal(Collection<KrunkerClass> classes) {
        this.classes = classes;
    }

    KrunkerClass gunGame(int level) {
        return kit(List.of(GunGame.WEAPONS.get(Math.min(level, GunGame.WEAPONS.size() - 1))));
    }

    KrunkerClass chamber() {
        return kit(List.of("bow", "wooden_sword"));
    }

    private KrunkerClass kit(List<String> weapons) {
        List<ItemSpec> items = new ArrayList<>();
        DamageScale normal = DamageScale.NONE, enhanced = normal;
        Falloff falloff = Falloff.NONE;
        for (String weapon : weapons) {
            ItemSpec spec = ItemSpec.of(weapon);
            for (KrunkerClass c : classes) {
                ItemSpec own = c.items().stream().filter(i -> i.item().equals(weapon)).findFirst().orElse(null);
                if (own == null) continue;
                spec = own;
                if (items.isEmpty()) {
                    normal = c.normal();
                    enhanced = c.enhanced();
                    falloff = c.falloff();
                }
                break;
            }
            items.add(spec);
        }
        Map<String, ItemSpec> armor = Map.of("helmet", ItemSpec.of("chainmail_helmet"), "chestplate", ItemSpec.of("chainmail_chestplate"),
                "leggings", ItemSpec.of("chainmail_leggings"), "boots", ItemSpec.of("chainmail_boots"));
        return new KrunkerClass(String.join("+", weapons), "", List.of(), null, HEALTH, SPEED, armor, items, normal, enhanced, falloff);
    }
}
