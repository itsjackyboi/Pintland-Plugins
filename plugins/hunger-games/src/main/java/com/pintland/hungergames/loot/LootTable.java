package com.pintland.hungergames.loot;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.logging.Logger;

/**
 * One tier's loot, read from config.yml. Each chest rolls between minRolls and maxRolls times; every roll
 * picks one entry by weight. Entries with an enchants list get one of those enchantments with
 * enchantChance (enchanted books always get one).
 */
public record LootTable(int minRolls, int maxRolls, double enchantChance, List<Entry> entries) {

    public record Enchant(Enchantment enchantment, int minLevel, int maxLevel) {}

    public record Entry(Material material, int min, int max, int weight, PotionType potion, List<Enchant> enchants) {}

    /** Fills an empty inventory with this table's loot, each item in a random free slot. */
    public void fill(Inventory inv, Random rnd) {
        inv.clear();
        if (entries.isEmpty()) return;
        int total = entries.stream().mapToInt(Entry::weight).sum();
        int rolls = minRolls + rnd.nextInt(maxRolls - minRolls + 1);
        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < inv.getSize(); i++) slots.add(i);
        Collections.shuffle(slots, rnd);
        for (int r = 0; r < rolls && r < slots.size(); r++) {
            inv.setItem(slots.get(r), make(pick(rnd, total), rnd));
        }
    }

    private Entry pick(Random rnd, int total) {
        int n = rnd.nextInt(total);
        for (Entry e : entries) {
            n -= e.weight;
            if (n < 0) return e;
        }
        return entries.getLast();
    }

    private ItemStack make(Entry e, Random rnd) {
        ItemStack item = new ItemStack(e.material, e.min + rnd.nextInt(e.max - e.min + 1));
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof PotionMeta pm && e.potion != null) {
            pm.setBasePotionType(e.potion);
        }
        if (!e.enchants.isEmpty()) {
            Enchant pick = e.enchants.get(rnd.nextInt(e.enchants.size()));
            int level = pick.minLevel + rnd.nextInt(pick.maxLevel - pick.minLevel + 1);
            if (meta instanceof EnchantmentStorageMeta book) {
                book.addStoredEnchant(pick.enchantment, level, true);
            } else if (meta != null && rnd.nextDouble() < enchantChance) {
                meta.addEnchant(pick.enchantment, level, true);
            }
        }
        item.setItemMeta(meta);
        return item;
    }

    /** Lists the table for /hg loot. */
    public List<String> describe() {
        int total = Math.max(1, entries.stream().mapToInt(Entry::weight).sum());
        List<String> lines = new ArrayList<>();
        for (Entry e : entries) {
            StringBuilder b = new StringBuilder(e.material.name().toLowerCase(Locale.ROOT));
            if (e.min != 1 || e.max != 1) b.append(" x").append(e.min).append(e.min == e.max ? "" : "-" + e.max);
            if (e.potion != null) b.append(" (").append(e.potion.name().toLowerCase(Locale.ROOT)).append(")");
            b.append(String.format(Locale.ROOT, "  %.0f%%", 100.0 * e.weight / total));
            if (!e.enchants.isEmpty()) {
                b.append("  enchants: ");
                b.append(String.join(", ", e.enchants.stream().map(x -> x.enchantment.getKey().getKey()
                        + " " + x.minLevel + (x.maxLevel == x.minLevel ? "" : "-" + x.maxLevel)).toList()));
            }
            lines.add(b.toString());
        }
        return lines;
    }

    public static LootTable load(FileConfiguration c, String path, Logger log) {
        int minRolls = Math.max(0, c.getInt(path + ".rolls.min", 3));
        int maxRolls = Math.max(minRolls, Math.min(27, c.getInt(path + ".rolls.max", 5)));
        double chance = Math.max(0, Math.min(1, c.getDouble(path + ".enchantChance", 0)));
        Registry<Enchantment> registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT);
        List<Entry> entries = new ArrayList<>();
        for (Map<?, ?> raw : c.getMapList(path + ".items")) {
            String name = String.valueOf(raw.get("item"));
            Material m = Material.matchMaterial(name);
            if (m == null || !m.isItem() || m.isAir()) {
                log.warning(path + ": unknown item '" + name + "', skipped.");
                continue;
            }
            int min = Math.max(1, toInt(raw.get("min"), 1));
            int max = Math.max(min, Math.min(m.getMaxStackSize(), toInt(raw.get("max"), min)));
            int weight = Math.max(1, toInt(raw.get("weight"), 1));
            PotionType potion = null;
            if (raw.get("potion") != null) {
                try {
                    potion = PotionType.valueOf(String.valueOf(raw.get("potion")).toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ex) {
                    log.warning(path + ": unknown potion '" + raw.get("potion") + "' on " + name + ", left plain.");
                }
            }
            List<Enchant> enchants = new ArrayList<>();
            if (raw.get("enchants") instanceof List<?> list) {
                for (Object o : list) {
                    Enchant ench = parseEnchant(String.valueOf(o), registry);
                    if (ench == null) log.warning(path + ": bad enchant '" + o + "' on " + name + " (use name:level or name:min-max).");
                    else enchants.add(ench);
                }
            }
            entries.add(new Entry(m, min, max, weight, potion, List.copyOf(enchants)));
        }
        if (entries.isEmpty()) log.warning(path + " has no items, so those chests will be empty.");
        return new LootTable(minRolls, maxRolls, chance, List.copyOf(entries));
    }

    /** "sharpness:1-2" or "knockback:1". */
    private static Enchant parseEnchant(String spec, Registry<Enchantment> registry) {
        String[] parts = spec.trim().toLowerCase(Locale.ROOT).split(":");
        if (parts.length != 2) return null;
        Enchantment e = registry.get(NamespacedKey.minecraft(parts[0]));
        if (e == null) return null;
        try {
            String[] range = parts[1].split("-");
            int lo = Integer.parseInt(range[0]);
            int hi = range.length > 1 ? Integer.parseInt(range[1]) : lo;
            if (lo < 1 || hi < lo) return null;
            return new Enchant(e, lo, hi);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static int toInt(Object o, int fallback) {
        return o instanceof Number n ? n.intValue() : fallback;
    }
}
