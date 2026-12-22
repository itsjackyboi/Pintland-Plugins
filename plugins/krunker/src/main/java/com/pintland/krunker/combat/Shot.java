package com.pintland.krunker.combat;

import org.bukkit.entity.Projectile;
import org.bukkit.inventory.ItemStack;

/** A projectile in the world that a fighter shot. */
final class Shot {

    final Projectile entity;
    final Fighter shooter;
    /** The trident's item and hotbar slot, to hand it back. Null for everything else. */
    final ItemStack trident;
    final int slot;
    final long firedAt;
    long hitAt = -1;

    Shot(Projectile entity, Fighter shooter, ItemStack trident, int slot, long firedAt) {
        this.entity = entity;
        this.shooter = shooter;
        this.trident = trident;
        this.slot = slot;
        this.firedAt = firedAt;
    }
}
