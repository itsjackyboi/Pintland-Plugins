package com.pintland.zonewars;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/** What everyone fights with in a round. */
record Loadout(String name, List<ItemStack> items) {

    /** Every loadout in the config that can be read. Mistakes are named in the log, and that loadout is left out. */
    static List<Loadout> load(ConfigurationSection c, Logger log) {
        List<Loadout> out = new ArrayList<>();
        if (c == null) return out;
        for (String id : c.getKeys(false)) {
            List<ItemStack> items = new ArrayList<>();
            try {
                for (String line : c.getStringList(id + ".items")) items.add(item(line));
            } catch (IllegalArgumentException e) {
                log.warning("Loadout '" + id + "' is left out: " + e.getMessage());
                continue;
            }
            if (items.isEmpty()) log.warning("Loadout '" + id + "' is left out: it has no items");
            else out.add(new Loadout(c.getString(id + ".name", id), items));
        }
        return out;
    }

    /** "16 arrow" or "bow[enchantments={power:1}]". */
    private static ItemStack item(String line) {
        String[] parts = line.trim().split(" ", 2);
        boolean amount = parts.length == 2 && parts[0].matches("\\d{1,2}");
        ItemStack item = Bukkit.getItemFactory().createItemStack(amount ? parts[1].trim() : line.trim());
        if (item.isEmpty()) throw new IllegalArgumentException("'" + line + "' isn't an item");
        if (amount) item.setAmount(Math.clamp(Integer.parseInt(parts[0]), 1, 99));
        if (item.getType().getMaxDurability() > 0) item.editMeta(m -> m.setUnbreakable(true));
        return item;
    }

    ItemStack[] copy() {
        return items.stream().map(ItemStack::clone).toArray(ItemStack[]::new);
    }
}
