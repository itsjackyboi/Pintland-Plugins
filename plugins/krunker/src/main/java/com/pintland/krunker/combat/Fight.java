package com.pintland.krunker.combat;

import com.pintland.krunker.classes.DamageScale;
import com.pintland.krunker.classes.KitBuilder;
import com.pintland.krunker.classes.KrunkerClass;
import com.pintland.krunker.movement.DoubleJump;
import com.pintland.krunker.rules.Kill;
import com.pintland.krunker.rules.KillCredit;
import com.pintland.krunker.rules.Side;
import com.pintland.krunker.rules.Style;
import io.papermc.paper.event.entity.EntityLoadCrossbowEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Trident;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Classes, movement and combat for one match. Only touches players that were {@link #add added}, and
 * {@link #close} takes back everything it changed. Lethal damage never kills: it is reported to the host.
 * Hunger and fall damage are left to the hub's toolkit.
 */
public final class Fight implements Listener {

    /** Numbers shared by both styles. */
    public record Settings(DoubleJump.Settings jump, int protection, int creditWindow) {}

    /** Mace hits count as a slam above this fall distance, like in vanilla. */
    private static final float SMASH_FALL = 1.5f;
    private static final int ARROW_STAYS = 60;
    /** A trident that hits nothing (or can't get back) returns after this long. */
    private static final int TRIDENT_LOST = 160;
    private static final int TRIDENT_LOST_FAST = 30;

    private final Plugin plugin;
    private final Style style;
    private final StyleRules rules;
    private final Settings settings;
    private final FightHost host;
    private final PlayArea area;
    private final KillCredit credit;
    private final NamespacedKey key;
    private final Map<UUID, Fighter> fighters = new LinkedHashMap<>();
    private final Map<UUID, Shot> shots = new LinkedHashMap<>();
    private final BukkitTask task;
    private long now;

    public Fight(Plugin plugin, Style style, StyleRules rules, Settings settings, FightHost host, PlayArea area) {
        this.plugin = plugin;
        this.style = style;
        this.rules = rules;
        this.settings = settings;
        this.host = host;
        this.area = area;
        this.credit = new KillCredit(settings.creditWindow());
        this.key = new NamespacedKey(plugin, "class");
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        this.task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1, 1);
    }

    // ---- players ----

    public void add(Player player, Side.Team team) {
        fighters.put(player.getUniqueId(), new Fighter(player, team));
    }

    /** Full health, fresh kit, spawn protection. Use it for the first spawn, respawns and class changes. */
    public void spawn(Player player, KrunkerClass cls) {
        Fighter f = fighters.get(player.getUniqueId());
        if (f == null) throw new IllegalArgumentException(player.getName() + " isn't in this fight");
        f.cls = cls;
        dropShots(f);
        credit.take(player.getUniqueId(), now);
        f.jump.reset();
        clear(player);
        modify(player, Attribute.MOVEMENT_SPEED, cls.speed() - 1, AttributeModifier.Operation.MULTIPLY_SCALAR_1);
        modify(player, Attribute.MAX_HEALTH, cls.health() - 20, AttributeModifier.Operation.ADD_NUMBER);
        if (!rules.attackCooldown()) modify(player, Attribute.ATTACK_SPEED, 1000, AttributeModifier.Operation.ADD_NUMBER);
        KitBuilder.give(player, cls, rules, f.team, freeAmmo(), host.oneArrow() ? 1 : rules.arrows());
        refresh(player);
        f.protectedUntil = now + settings.protection();
        f.lastFought = Long.MIN_VALUE / 2;
    }

    /** Other weapons in the middle of a fight: health and protection stay as they are. */
    public void rearm(Player player, KrunkerClass cls) {
        Fighter f = fighters.get(player.getUniqueId());
        if (f == null) return;
        f.cls = cls;
        dropShots(f);
        KitBuilder.give(player, cls, rules, f.team, freeAmmo(), host.oneArrow() ? 1 : rules.arrows());
    }

    public void remove(Player player) {
        Fighter f = fighters.remove(player.getUniqueId());
        if (f == null) return;
        dropShots(f);
        credit.forget(player.getUniqueId());
        clear(player);
    }

    public void close() {
        task.cancel();
        HandlerList.unregisterAll(this);
        for (Fighter f : new ArrayList<>(fighters.values())) remove(f.player);
    }

    public Fighter fighter(UUID id) {
        return fighters.get(id);
    }

    public boolean isProtected(UUID id) {
        Fighter f = fighters.get(id);
        return f != null && now < f.protectedUntil;
    }

    private void clear(Player player) {
        for (Attribute a : List.of(Attribute.MOVEMENT_SPEED, Attribute.MAX_HEALTH, Attribute.ATTACK_SPEED)) {
            AttributeInstance instance = player.getAttribute(a);
            if (instance != null) instance.removeModifier(key);
        }
        player.removePotionEffect(PotionEffectType.SPEED);
    }

    private void modify(Player player, Attribute attribute, double amount, AttributeModifier.Operation operation) {
        AttributeInstance instance = player.getAttribute(attribute);
        if (instance != null && amount != 0) {
            instance.addTransientModifier(new AttributeModifier(key, amount, operation, EquipmentSlotGroup.ANY));
        }
    }

    private static double maxHealth(Player player) {
        AttributeInstance max = player.getAttribute(Attribute.MAX_HEALTH);
        return max == null ? 20 : max.getValue();
    }

    private static void refresh(Player player) {
        player.setHealth(maxHealth(player));
        player.setFoodLevel(20);
        player.setSaturation(5);
        player.setFireTicks(0);
        player.setFreezeTicks(0);
        player.setFallDistance(0);
        player.setArrowsInBody(0);
    }

    private static void heal(Player player, double amount) {
        player.setHealth(Math.min(maxHealth(player), player.getHealth() + amount));
    }

    // ---- every tick ----

    private void tick() {
        now++;
        for (Fighter f : fighters.values()) {
            f.jump.tick(f.player);
            if (now % 20 == 0 && f.cls != null && !f.player.isDead() && now - f.lastFought >= rules.regenDelay()) {
                heal(f.player, rules.regenPerSecond());
            }
        }
        for (Iterator<Shot> it = shots.values().iterator(); it.hasNext(); ) {
            Shot shot = it.next();
            // Passing through lava or a campfire must not turn an arrow into a fire starter.
            if (shot.entity.getFireTicks() > 0) shot.entity.setFireTicks(0);
            if (shot.trident != null) {
                if (tridentDone(shot)) {
                    it.remove();
                    returnTrident(shot);
                }
            } else if (!shot.entity.isValid() || shot.hitAt >= 0 && now - shot.hitAt >= ARROW_STAYS) {
                shot.entity.remove();
                it.remove();
            }
        }
    }

    private boolean tridentDone(Shot shot) {
        boolean fast = rules.tridentReturn() > 0;
        if (!shot.entity.isValid()) return true;
        if (fast && shot.hitAt >= 0) return now - shot.hitAt >= rules.tridentReturn();
        return now - shot.firedAt >= (fast ? TRIDENT_LOST_FAST : TRIDENT_LOST);
    }

    /** Gives the trident back unless Loyalty already did. */
    private void returnTrident(Shot shot) {
        shot.entity.remove();
        Player player = shot.shooter.player;
        if (player.getInventory().contains(Material.TRIDENT)) return;
        ItemStack there = player.getInventory().getItem(shot.slot);
        if (there == null || there.isEmpty()) player.getInventory().setItem(shot.slot, shot.trident);
        else player.getInventory().addItem(shot.trident);
    }

    private void dropShots(Fighter f) {
        shots.values().removeIf(shot -> {
            if (shot.shooter != f) return false;
            shot.entity.remove();
            return true;
        });
    }

    // ---- movement ----

    @EventHandler
    public void onInput(PlayerInputEvent e) {
        Fighter f = fighters.get(e.getPlayer().getUniqueId());
        if (f == null || f.cls == null) return;
        f.jump.input(e.getPlayer(), e.getInput().isJump(), now, rules.doubleJumpCooldown(),
                host.slowed(e.getPlayer().getUniqueId()), settings.jump(), area);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPearl(PlayerTeleportEvent e) {
        if (e.getCause() == PlayerTeleportEvent.TeleportCause.ENDER_PEARL
                && fighters.containsKey(e.getPlayer().getUniqueId()) && !area.allows(e.getTo())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEndermite(CreatureSpawnEvent e) {
        if (e.getSpawnReason() != CreatureSpawnEvent.SpawnReason.ENDER_PEARL) return;
        for (Fighter f : fighters.values()) {
            if (f.player.getWorld().equals(e.getEntity().getWorld())
                    && f.player.getLocation().distanceSquared(e.getLocation()) < 64) {
                e.setCancelled(true);
                return;
            }
        }
    }

    /** Only our own healing and golden apples count. */
    @EventHandler(ignoreCancelled = true)
    public void onRegen(EntityRegainHealthEvent e) {
        if (fighters.containsKey(e.getEntity().getUniqueId())
                && (e.getRegainReason() == EntityRegainHealthEvent.RegainReason.SATIATED
                || e.getRegainReason() == EntityRegainHealthEvent.RegainReason.REGEN)) {
            e.setCancelled(true);
        }
    }

    // ---- shooting ----

    @EventHandler(ignoreCancelled = true)
    public void onLoad(EntityLoadCrossbowEvent e) {
        if (fighters.containsKey(e.getEntity().getUniqueId()) && freeAmmo()) e.setConsumeItem(false);
    }

    @EventHandler(ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) {
        Fighter f = fighters.get(e.getEntity().getUniqueId());
        if (f == null) return;
        if (e.getProjectile() instanceof Firework) {
            e.setCancelled(true);
            return;
        }
        if (e.getBow() == null || e.getBow().getType() != Material.BOW) return;
        if (rules.bowDraw() < 1 && e.getForce() > 0) {
            double force = BowMath.quicken(e.getForce(), rules.bowDraw());
            e.getProjectile().setVelocity(e.getProjectile().getVelocity().multiply(force / e.getForce()));
            if (force >= 1 && e.getProjectile() instanceof AbstractArrow arrow) arrow.setCritical(true);
        }
    }

    private boolean freeAmmo() {
        return rules.unlimitedAmmo() && !host.oneArrow();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent e) {
        if (!(e.getEntity().getShooter() instanceof Player player)) return;
        Fighter f = fighters.get(player.getUniqueId());
        if (f == null) return;
        if (e.getEntity() instanceof Firework || e.getEntity() instanceof EnderPearl && host.slowed(player.getUniqueId())) {
            e.setCancelled(true);
            plugin.getServer().getScheduler().runTask(plugin, player::updateInventory);
            return;
        }
        f.protectedUntil = 0;
        ItemStack trident = null;
        if (e.getEntity() instanceof Trident t) {
            trident = t.getItemStack().clone();
        } else if (e.getEntity() instanceof AbstractArrow arrow) {
            arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
        }
        shots.put(e.getEntity().getUniqueId(),
                new Shot(e.getEntity(), f, trident, player.getInventory().getHeldItemSlot(), now));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHit(ProjectileHitEvent e) {
        Shot shot = shots.get(e.getEntity().getUniqueId());
        if (shot == null) return;
        e.getEntity().setFireTicks(0);
        if (shot.hitAt < 0) shot.hitAt = now;
    }

    @EventHandler(ignoreCancelled = true)
    public void onCombust(EntityCombustByEntityEvent e) {
        if (fighters.containsKey(e.getEntity().getUniqueId())) e.setCancelled(true);
    }

    // ---- damage ----

    /** Any swing at a player ends your own protection, even one that does no damage. */
    @EventHandler(ignoreCancelled = true)
    public void onSwing(PrePlayerAttackEntityEvent e) {
        Fighter f = fighters.get(e.getPlayer().getUniqueId());
        if (f != null && fighters.containsKey(e.getAttacked().getUniqueId())) f.protectedUntil = 0;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        Fighter victim = fighters.get(e.getEntity().getUniqueId());
        if (victim == null) return;
        if (now < victim.protectedUntil) {
            e.setCancelled(true);
            return;
        }
        Hit hit = e instanceof EntityDamageByEntityEvent by ? hit(by) : null;
        boolean instant = false;
        if (hit != null) {
            UUID attackerId = hit.attacker.player.getUniqueId();
            boolean self = hit.attacker == victim;
            if (!self) hit.attacker.protectedUntil = 0;
            if (self || !host.canHurt(attackerId, victim.player.getUniqueId())) {
                e.setCancelled(true);
                return;
            }
            e.setDamage(e.getDamage() * hit.scale);
            instant = host.oneArrow() && hit.projectile instanceof AbstractArrow && !(hit.projectile instanceof Trident);
        }
        boolean lethal = instant || e.getFinalDamage() >= victim.player.getHealth();
        if (e.getFinalDamage() > 0 || instant) {
            victim.lastFought = now;
            if (hit != null) {
                hit.attacker.lastFought = now;
                credit.hit(victim.player.getUniqueId(), hit.attacker.player.getUniqueId(), hit.weapon, now);
                if (!lethal) host.hit(hit.attacker.player, victim.player);
            }
        }
        if (!lethal) return;
        e.setCancelled(true);
        defeat(victim, hit);
    }

    private void defeat(Fighter victim, Hit hit) {
        UUID id = victim.player.getUniqueId();
        KillCredit.Hit last = credit.take(id, now);
        UUID killerId = last == null ? null : last.attacker();
        String weapon = last == null ? null : last.weapon();
        dropShots(victim);
        refresh(victim.player);
        // Until the host respawns them, nothing else can hit them.
        victim.protectedUntil = now + settings.protection();
        Fighter killer = killerId == null ? null : fighters.get(killerId);
        if (killer != null && !killer.player.isDead()) {
            heal(killer.player, rules.healOnKill());
            if (rules.killSpeedTicks() > 0) {
                killer.player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, rules.killSpeedTicks(), 0, false, false, true));
            }
        }
        host.defeated(victim.player, new Kill(id, killer == null ? null : killerId, weapon, hit != null && hit.projectile == null));
    }

    private record Hit(Fighter attacker, Projectile projectile, String weapon, double scale) {}

    /** Who hit and how hard it should be, or null if no fighter was behind it. */
    private Hit hit(EntityDamageByEntityEvent e) {
        Entity damager = e.getDamager();
        ProjectileSource source = damager instanceof Projectile p ? p.getShooter() : null;
        Entity by = damager instanceof Player ? damager : source instanceof Player p ? p : null;
        Fighter attacker = by == null ? null : fighters.get(by.getUniqueId());
        if (attacker == null || attacker.cls == null) return null;
        DamageScale scale = attacker.cls.damage(style);
        if (damager instanceof Projectile projectile) {
            double distance = 0;
            if (projectile.getOrigin() != null && projectile.getOrigin().getWorld() == e.getEntity().getWorld()) {
                distance = projectile.getOrigin().distance(e.getEntity().getLocation());
            }
            ItemStack weapon = projectile instanceof AbstractArrow arrow ? arrow.getWeapon() : null;
            String name = projectile instanceof Trident ? "trident"
                    : weapon != null ? weapon.getType().getKey().value() : projectile.getType().getKey().value();
            return new Hit(attacker, projectile, name, scale.ranged() * attacker.cls.falloff().at(distance));
        }
        Material held = attacker.player.getInventory().getItemInMainHand().getType();
        boolean smash = held == Material.MACE && attacker.player.getFallDistance() > SMASH_FALL;
        return new Hit(attacker, null, held.getKey().value(), smash ? scale.smash() : scale.melee());
    }

    /** Takes Lunge off the spear while a player is {@link FightHost#slowed}, and puts it back afterwards. */
    public void updateLunge(Player player) {
        Fighter f = fighters.get(player.getUniqueId());
        if (f == null || f.cls == null) return;
        boolean slowed = host.slowed(player.getUniqueId());
        for (var spec : f.cls.items()) {
            Integer level = spec.enchantments().get("lunge");
            if (level == null) continue;
            for (ItemStack item : player.getInventory().getContents()) {
                if (item == null || !item.getType().getKey().value().equals(spec.item())) continue;
                if (slowed) item.removeEnchantment(Enchantment.LUNGE);
                else item.addUnsafeEnchantment(Enchantment.LUNGE, level);
            }
        }
    }
}
