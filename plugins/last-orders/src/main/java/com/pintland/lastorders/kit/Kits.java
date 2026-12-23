package com.pintland.lastorders.kit;

import com.pintland.lastorders.Settings;
import com.pintland.lastorders.rules.Side;
import com.pintland.minigameshub.kit.Texts;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Consumable;
import io.papermc.paper.datacomponent.item.ItemAttributeModifiers;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import io.papermc.paper.datacomponent.item.consumable.ItemUseAnimation;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.List;

import static com.pintland.minigameshub.kit.Texts.tag;

/** Makes the items, and puts them on players. */
public final class Kits {

    public static final int GADGET = 5, MENU = 6, ANTIDOTE = 7, KEG = 8;
    private static final int ARROWS = 4;
    private static final double BASE_SPEED = 4; // attacks per second without a weapon

    private final Settings settings;
    private final Texts texts;
    private final NamespacedKey what, body;

    public Kits(Plugin plugin, Settings settings, Texts texts) {
        this.settings = settings;
        this.texts = texts;
        this.what = new NamespacedKey(plugin, "what");
        this.body = new NamespacedKey(plugin, "class");
    }

    /** Everything a player carries in a round, except the keg, and full health. */
    public void give(Player p, FightClass cls, Gadget gadget, int uses, Side side, double extraHealth, boolean menu) {
        PlayerInventory inv = p.getInventory();
        inv.clear();
        int slot = 0;
        for (Weapon w : cls.weapons()) {
            ItemStack item = weapon(w);
            if (w.item() == Material.SHIELD) inv.setItemInOffHand(item);
            else inv.setItem(slot++, item);
            if (w.ammo() > 0) inv.setItem(ARROWS, ItemStack.of(Material.ARROW, w.ammo()));
        }
        ItemStack helmet = ItemStack.of(Material.LEATHER_HELMET);
        helmet.editMeta(LeatherArmorMeta.class, m -> m.setColor(side == Side.ATTACKERS ? Color.fromRGB(0xD9402F) : Color.fromRGB(0x37B8D9)));
        inv.setHelmet(plain(helmet));
        for (Material m : cls.armour()) {
            ItemStack a = plain(ItemStack.of(m));
            EquipmentSlot s = m.getEquipmentSlot();
            if (s == EquipmentSlot.CHEST || s == EquipmentSlot.LEGS || s == EquipmentSlot.FEET) inv.setItem(s, a);
        }
        if (gadget != null && uses > 0) inv.setItem(GADGET, gadget(gadget, uses));
        if (menu) inv.setItem(MENU, named(ItemStack.of(Material.CHEST), "kit-item"));
        if (side == Side.DEFENDERS) inv.setItem(ANTIDOTE, held(Material.MILK_BUCKET, "antidote"));
        modify(p, Attribute.MOVEMENT_SPEED, cls.speed() - 1, AttributeModifier.Operation.MULTIPLY_SCALAR_1);
        modify(p, Attribute.MAX_HEALTH, cls.health() - 20 + extraHealth, AttributeModifier.Operation.ADD_NUMBER);
        p.setHealth(p.getAttribute(Attribute.MAX_HEALTH).getValue());
        p.setFoodLevel(20);
        p.setSaturation(5);
        p.setArrowsInBody(0);
    }

    private void modify(Player p, Attribute attribute, double amount, AttributeModifier.Operation operation) {
        AttributeInstance a = p.getAttribute(attribute);
        a.removeModifier(body);
        if (amount != 0) a.addTransientModifier(new AttributeModifier(body, amount, operation, EquipmentSlotGroup.ANY));
    }

    public ItemStack weapon(Weapon w) {
        ItemStack item = ItemStack.of(w.item());
        ItemAttributeModifiers.Builder b = ItemAttributeModifiers.itemAttributes();
        if (w.damage() > 0) {
            b.addModifier(Attribute.ATTACK_DAMAGE, new AttributeModifier(what, w.damage() - 1, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
            b.addModifier(Attribute.ATTACK_SPEED, new AttributeModifier(what, 1 / w.cooldown() - BASE_SPEED, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
        }
        item.setData(DataComponentTypes.ATTRIBUTE_MODIFIERS, b.build());
        w.enchantments().forEach((name, level) -> {
            Enchantment e = RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT).get(NamespacedKey.minecraft(name));
            if (e != null) item.addUnsafeEnchantment(e, level);
        });
        tidy(item);
        return item;
    }

    /** Armour that is only for show: it doesn't protect. */
    private static ItemStack plain(ItemStack item) {
        item.setData(DataComponentTypes.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.itemAttributes().build());
        tidy(item);
        return item;
    }

    private static void tidy(ItemStack item) {
        item.setData(DataComponentTypes.UNBREAKABLE);
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay()
                .addHiddenComponents(DataComponentTypes.UNBREAKABLE, DataComponentTypes.ATTRIBUTE_MODIFIERS));
    }

    public ItemStack gadget(Gadget g, int uses) {
        ItemStack item = ItemStack.of(g.icon, Math.max(1, uses));
        item.editMeta(m -> {
            m.itemName(texts.get("gadget-" + g.key()));
            m.lore(List.of(texts.get("gadget-" + g.key() + "-line")));
            m.getPersistentDataContainer().set(what, PersistentDataType.STRING, "gadget");
        });
        return item;
    }

    public ItemStack keg() {
        // Not a real barrel: the game client would try to place it instead of holding it.
        ItemStack keg = held(Material.PAPER, "keg");
        keg.setData(DataComponentTypes.ITEM_MODEL, Key.key("minecraft:barrel"));
        return keg;
    }

    /** Something to hold right-click with. It never finishes by itself: the match counts the time. */
    private ItemStack held(Material m, String key) {
        ItemStack item = named(ItemStack.of(m), key);
        item.setData(DataComponentTypes.CONSUMABLE, Consumable.consumable().consumeSeconds(3600)
                .animation(ItemUseAnimation.BOW).sound(Key.key("minecraft:intentionally_empty")).hasConsumeParticles(false).build());
        item.setData(DataComponentTypes.MAX_STACK_SIZE, 1);
        return item;
    }

    private ItemStack named(ItemStack item, String key) {
        item.editMeta(m -> {
            m.itemName(texts.get(key));
            Component line = texts.get(key + "-line", tag("plant", number(settings.plant)), tag("defuse", number(settings.defuse)));
            if (!line.equals(Component.empty())) m.lore(List.of(line));
            m.getPersistentDataContainer().set(what, PersistentDataType.STRING, key);
        });
        return item;
    }

    private static String number(int ticks) {
        return com.pintland.lastorders.map.Fairness.number(ticks / 20.0);
    }

    /** "keg", "antidote", "gadget", "kit-item" or null. */
    public String kind(ItemStack item) {
        return item == null || item.isEmpty() ? null : item.getPersistentDataContainer().get(what, PersistentDataType.STRING);
    }

    public void takeKeg(Player p) {
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) if ("keg".equals(kind(inv.getItem(i)))) inv.setItem(i, null);
        if ("keg".equals(kind(p.getItemOnCursor()))) p.setItemOnCursor(null);
    }
}
