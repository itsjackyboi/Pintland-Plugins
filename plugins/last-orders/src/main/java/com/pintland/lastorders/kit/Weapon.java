package com.pintland.lastorders.kit;

import org.bukkit.Material;

import java.util.Map;

/**
 * A weapon's numbers. The damage is exact: armour, critical hits and enchantments don't change it.
 *
 * @param damage   health taken by a hit, 0 for bows
 * @param shot     health taken by a full shot or a throw, 0 if it can't
 * @param far      the least a shot does from far away
 * @param near     from this many blocks on a shot gets weaker
 * @param end      from here on it does {@code far}
 * @param cooldown seconds between two full hits
 * @param ammo     shots per round
 * @param back     ticks until a thrown trident is back
 */
public record Weapon(Material item, double damage, double shot, double far, double near, double end, double cooldown,
                     int ammo, int back, Map<String, Integer> enchantments) {

    public double shotFrom(double distance) {
        if (distance <= near || end <= near) return shot;
        return shot - (shot - far) * Math.min(1, (distance - near) / (end - near));
    }
}
