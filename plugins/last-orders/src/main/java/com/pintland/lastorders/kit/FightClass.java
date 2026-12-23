package com.pintland.lastorders.kit;

import org.bukkit.Material;

import java.util.List;

/** A class from classes.yml. */
public record FightClass(String id, String name, List<String> description, Material icon, double health, double speed,
                         List<Weapon> weapons, List<Material> armour) {

    public Weapon weapon(Material item) {
        for (Weapon w : weapons) if (w.item() == item) return w;
        return null;
    }
}
