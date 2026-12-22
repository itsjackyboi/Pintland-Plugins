package com.pintland.minigameshub.rules;

import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Tameable;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

/** Works out who is behind something. Citizens NPCs can be Player entities, but never count as players. */
final class Who {

    private Who() {}

    static boolean npc(Entity e) {
        return e != null && e.hasMetadata("NPC");
    }

    /** The entity responsible: the shooter of an arrow, the owner of a wolf, whoever lit the TNT. */
    static Entity source(Entity e) {
        if (e instanceof Projectile pr && pr.getShooter() instanceof Entity s) return s;
        if (e instanceof AreaEffectCloud c && c.getSource() instanceof Entity s) return s;
        if (e instanceof TNTPrimed t && t.getSource() != null) return source(t.getSource());
        if (e instanceof Tameable t && t.getOwner() instanceof Player p) return p;
        return e;
    }

    static Entity source(EntityDamageByEntityEvent e) {
        Entity s = source(e.getDamager());
        Entity causing = e.getDamageSource().getCausingEntity(); // e.g. lightning from a trident
        return s instanceof Player || causing == null ? s : source(causing);
    }

    /** The real player behind an entity, or null. */
    static Player player(Entity e) {
        return e != null && source(e) instanceof Player p && !npc(p) ? p : null;
    }
}
