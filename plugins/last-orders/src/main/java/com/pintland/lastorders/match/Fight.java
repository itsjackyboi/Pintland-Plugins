package com.pintland.lastorders.match;

import com.pintland.lastorders.kit.Weapon;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Trident;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Damage and shots. Everything here runs at HIGH: after the hub, which lets fights in a match through, and before the
 * toolkit, which turns what would kill into a knockout.
 */
final class Fight implements Listener {

    private static final int STAYS = 60;

    private static final class Shot {
        final Projectile entity;
        final Member by;
        final Weapon weapon;
        final double force;
        final Location from;
        final int firedAt;
        int hitAt = -1;
        ItemStack trident;
        int slot;

        Shot(Projectile entity, Member by, Weapon weapon, double force, int now) {
            this.entity = entity;
            this.by = by;
            this.weapon = weapon;
            this.force = force;
            this.from = entity.getLocation();
            this.firedAt = now;
        }
    }

    private final Game game;
    private final Map<UUID, Shot> shots = new HashMap<>();
    private int now;

    Fight(Game game) {
        this.game = game;
    }

    void tick() {
        now++;
        for (Iterator<Shot> it = shots.values().iterator(); it.hasNext(); ) {
            Shot s = it.next();
            if (s.entity.isValid()) {
                s.entity.setFireTicks(0);
                if (s.hitAt < 0 && game.gadgets().stops(s.entity)) s.entity.remove();
            }
            if (s.trident != null) {
                if (now - s.firedAt < s.weapon.back()) continue;
                giveBack(s);
            } else if (s.entity.isValid() && (s.hitAt < 0 || now - s.hitAt < STAYS)) {
                continue;
            }
            s.entity.remove();
            it.remove();
        }
    }

    private void giveBack(Shot s) {
        if (!s.by.alive) return;
        var inv = s.by.player.getInventory();
        ItemStack there = inv.getItem(s.slot);
        if (there == null || there.isEmpty()) inv.setItem(s.slot, s.trident);
        else inv.addItem(s.trident);
        s.by.player.playSound(s.by.player, org.bukkit.Sound.ITEM_TRIDENT_RETURN, 0.8f, 1f);
    }

    /** Nothing in the air or on its way back carries over into the next round. */
    void clear() {
        shots.values().forEach(s -> s.entity.remove());
        shots.clear();
    }

    // ------------------------------------------------------------------ shooting

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) {
        Member m = game.member(e.getEntity());
        if (m == null) return;
        if (!game.live() || !m.alive || !(e.getProjectile() instanceof AbstractArrow arrow) || e.getBow() == null) {
            e.setCancelled(true);
            m.player.updateInventory();
            return;
        }
        Material bow = e.getBow().getType();
        arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
        shots.put(arrow.getUniqueId(), new Shot(arrow, m, m.cls.weapon(bow), bow == Material.BOW ? Math.min(1, e.getForce()) : 1, now));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent e) {
        if (!(e.getEntity().getShooter() instanceof Player p)) return;
        Member m = game.member(p);
        if (m == null) return;
        if (!game.live() || !m.alive) {
            e.setCancelled(true);
            p.updateInventory();
        } else if (e.getEntity() instanceof Trident t) {
            Shot s = new Shot(t, m, m.cls.weapon(Material.TRIDENT), 1, now);
            s.trident = t.getItemStack().clone();
            s.slot = p.getInventory().getHeldItemSlot();
            t.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
            shots.put(t.getUniqueId(), s);
        }
    }

    /** Shots fly through teammates. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHit(ProjectileHitEvent e) {
        Shot s = shots.get(e.getEntity().getUniqueId());
        if (s == null) return;
        Member hit = e.getHitEntity() == null ? null : game.member(e.getHitEntity());
        if (hit != null && hit.team == s.by.team) e.setCancelled(true);
        else if (s.hitAt < 0) s.hitAt = now;
    }

    // ------------------------------------------------------------------ damage

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        Member victim = game.member(e.getEntity());
        if (victim == null || e.getCause() == EntityDamageEvent.DamageCause.KILL) return;
        if (!game.live() || !victim.alive) {
            e.setCancelled(true);
            return;
        }
        if (e instanceof EntityDamageByEntityEvent by) {
            Member attacker = game.member(by.getDamageSource().getCausingEntity());
            double damage = attacker == null || attacker.team == victim.team ? 0 : damage(by, attacker, victim);
            // The usual half second after a hit. The game would otherwise let a stronger hit through, for the difference.
            boolean justHit = victim.player.getNoDamageTicks() > victim.player.getMaximumNoDamageTicks() / 2;
            if (damage <= 0 || justHit) {
                e.setCancelled(true);
                return;
            }
            e.setDamage(damage);
        } else if (e.getCause() == EntityDamageEvent.DamageCause.FALL) {
            double damage = victim.safeFall > game.now() ? 0 : e.getDamage() * game.settings().fallDamage;
            if (damage <= 0) {
                e.setCancelled(true);
                return;
            }
            e.setDamage(damage);
        }
        if (e.getFinalDamage() > 0) game.hurt(victim);
    }

    private double damage(EntityDamageByEntityEvent e, Member attacker, Member victim) {
        Entity by = e.getDamager();
        if (by instanceof Projectile) {
            Shot s = shots.get(by.getUniqueId());
            if (s == null || s.weapon == null) return 0; // a thrown gadget
            if (game.gadgets().between(s.from, victim.player.getLocation())) {
                by.remove();
                return 0;
            }
            return s.weapon.shotFrom(s.from.distance(victim.player.getLocation())) * s.force;
        }
        if (e.getCause() == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK) return 0;
        Weapon w = attacker.cls.weapon(attacker.player.getInventory().getItemInMainHand().getType());
        // The item's own damage is the class's number: a weak swing does less, and a critical hit doesn't do more.
        return Math.min(e.getDamage(), w == null || w.damage() <= 0 ? 1 : w.damage());
    }

    /** Health only comes back with a new round. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onRegen(EntityRegainHealthEvent e) {
        if (game.member(e.getEntity()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCombust(EntityCombustEvent e) {
        if (game.member(e.getEntity()) != null) e.setCancelled(true);
    }
}
