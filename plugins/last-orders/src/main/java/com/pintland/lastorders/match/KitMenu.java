package com.pintland.lastorders.match;

import com.pintland.lastorders.kit.FightClass;
import com.pintland.lastorders.kit.Gadget;
import com.pintland.lastorders.kit.Kits;
import com.pintland.lastorders.kit.Weapon;
import com.pintland.minigameshub.kit.Texts;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static com.pintland.minigameshub.kit.Texts.tag;

/** Classes in the top row, gadgets in the bottom row. */
final class KitMenu implements InventoryHolder {

    private static final int GADGETS = 18;

    private final Inventory inventory;
    private final Texts texts;
    private final Kits kits;
    private final List<FightClass> classes;

    KitMenu(Texts texts, Kits kits, List<FightClass> classes) {
        this.texts = texts;
        this.kits = kits;
        this.classes = classes;
        this.inventory = Bukkit.createInventory(this, 27, texts.get("menu-title"));
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    FightClass classAt(int slot) {
        return slot >= 0 && slot < classes.size() ? classes.get(slot) : null;
    }

    Gadget gadgetAt(int slot) {
        int i = slot - GADGETS;
        return i >= 0 && i < Gadget.values().length ? Gadget.values()[i] : null;
    }

    /** @param owner who on the team has it, or null */
    void fill(Member me, Function<FightClass, Member> classOwner, Function<Gadget, Member> gadgetOwner, boolean gadgetsOpen) {
        for (int i = 0; i < classes.size(); i++) {
            FightClass c = classes.get(i);
            ItemStack item = ItemStack.of(c.icon());
            item.editMeta(m -> {
                m.itemName(Component.text(c.name()));
                List<Component> lore = new ArrayList<>();
                for (String line : c.description()) lore.add(texts.get("menu-line", tag("line", line)));
                lore.add(texts.get("menu-health", tag("health", number(c.health()))));
                for (Weapon w : c.weapons()) if (w.damage() > 0 || w.shot() > 0) lore.add(weapon(w));
                lore.add(state(me, classOwner.apply(c), true));
                m.lore(lore);
                m.setEnchantmentGlintOverride(classOwner.apply(c) == me);
                m.addItemFlags(org.bukkit.inventory.ItemFlag.HIDE_ATTRIBUTES);
            });
            inventory.setItem(i, item);
        }
        for (Gadget g : Gadget.values()) {
            ItemStack item = kits.gadget(g, 1);
            Member owner = gadgetOwner.apply(g);
            item.editMeta(m -> {
                List<Component> lore = new ArrayList<>(m.lore());
                lore.add(state(me, owner, gadgetsOpen));
                m.lore(lore);
                m.setEnchantmentGlintOverride(owner == me);
            });
            inventory.setItem(GADGETS + g.ordinal(), item);
        }
    }

    /** How many hits it takes against full health. */
    private Component weapon(Weapon w) {
        List<String> parts = new ArrayList<>();
        if (w.damage() > 0) parts.add(hits(w.damage()) + " hits");
        if (w.shot() > 0) parts.add(hits(w.shot()) + (w.ammo() > 0 ? " shots, " + w.ammo() + " arrows" : " throws"));
        String name = w.item().name().toLowerCase(java.util.Locale.ROOT).replaceAll("^(wooden|stone|iron|diamond|golden|netherite)_", "");
        return texts.get("menu-weapon", tag("weapon", Character.toUpperCase(name.charAt(0)) + name.substring(1)), tag("hits", String.join(" or ", parts)));
    }

    private static int hits(double damage) {
        return (int) Math.ceil(20 / damage - 1e-9);
    }

    private static String number(double d) {
        return com.pintland.lastorders.map.Fairness.number(d);
    }

    private Component state(Member me, Member owner, boolean open) {
        if (owner == me) return texts.get("menu-yours");
        if (!open) return texts.get("menu-kept");
        return owner == null ? texts.get("menu-free") : texts.get("menu-taken", tag("player", owner.player.getName()));
    }
}
