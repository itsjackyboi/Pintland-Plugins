package com.pintland.lowgravity;

import com.pintland.minigameshub.api.GamePlace;
import com.pintland.minigameshub.kit.SimpleGame;
import com.pintland.minigameshub.kit.Texts;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.pintland.minigameshub.kit.Texts.tag;

/** Everyone jumps eight blocks high and one full-draw arrow kills. */
final class LowGravity extends SimpleGame implements Listener {

    /** An arrow in the air. */
    private static final class Shot {
        final AbstractArrow arrow;
        final Location from;
        final boolean full;
        Location last;

        Shot(AbstractArrow arrow, Location from, boolean full) {
            this.arrow = arrow;
            this.from = from;
            this.full = full;
            this.last = from;
        }
    }

    /** Below the top of the area, so that the hub's own ceiling never has to throw anyone back to the ground. */
    private static final int ROOM_BELOW_TOP = 6;

    private final Settings s;
    private final Texts texts;
    private final double jumpStrength;
    private final NamespacedKey key;

    private final Map<UUID, Shot> shots = new HashMap<>();
    /** Until when nobody can hurt them, in server ticks. */
    private final Map<UUID, Integer> protectedUntil = new HashMap<>();
    private final Map<UUID, CampTimer> camping = new HashMap<>();
    private final Map<UUID, Location> lastSeen = new HashMap<>();
    /** How far away the arrow came from that just hit them. */
    private final Map<UUID, Double> hitFrom = new HashMap<>();
    private double ceiling;
    private boolean suddenDeath, ended;
    private String longestBy;
    private double longest;

    LowGravity(Plugin plugin, Settings settings, Texts texts) {
        super(plugin, "lowgravity", "Low Gravity Snipers", Material.BOW,
                "Huge jumps, one-shot bows.", "First to " + settings.pointsToWin() + " kills wins.");
        this.s = settings;
        this.texts = texts;
        this.jumpStrength = JumpMath.strengthFor(settings.jumpHeight(), settings.gravity());
        this.key = new NamespacedKey(plugin, "low_gravity");
        players(settings.fewest(), settings.most());
        places(GamePlace.TOWN, GamePlace.WILD);
        area(settings.area(), settings.smallestArea());
        respawnAfter(settings.respawnSeconds());
        timeLimit(settings.seconds());
    }

    @Override
    protected Component goal(Player player) {
        return texts.get("goal");
    }

    // ------------------------------------------------------------------ the match

    @Override
    protected void onStart() {
        suddenDeath = false;
        ended = false;
        tools.noHungerOrFallDamage();
        tools.listen(this);
        tools.every(1, this::tick);
        for (Player p : alive()) addScore(p, 0);
    }

    @Override
    protected void onSpawn(Player p) {
        if (ceiling == 0) {
            ceiling = Math.min(match.area().center().getY() + s.heightLimit(), match.area().bounds().getMaxY() - ROOM_BELOW_TOP);
        }
        set(p, Attribute.GRAVITY, s.gravity());
        set(p, Attribute.JUMP_STRENGTH, jumpStrength);
        set(p, Attribute.WAYPOINT_TRANSMIT_RANGE, 0); // the locator bar would point at everyone
        tools.kit(p, bow());
        p.getInventory().setItem(9, new ItemStack(Material.ARROW));
        p.setGlowing(false);
        camping.remove(p.getUniqueId());
        lastSeen.remove(p.getUniqueId());
        int ticks = (int) (s.protectionSeconds() * 20);
        if (ticks > 0) {
            protectedUntil.put(p.getUniqueId(), Bukkit.getCurrentTick() + ticks);
            texts.actionBar(p, "protected");
        }
    }

    private static ItemStack bow() {
        ItemStack bow = new ItemStack(Material.BOW);
        bow.editMeta(m -> {
            m.addEnchant(Enchantment.INFINITY, 1, true);
            m.setUnbreakable(true);
        });
        return bow;
    }

    /** Changes an attribute with a modifier the server never saves. The hub takes it off again. */
    private void set(Player p, Attribute attribute, double value) {
        AttributeInstance a = p.getAttribute(attribute);
        if (a == null) return;
        a.removeModifier(key);
        a.addTransientModifier(new AttributeModifier(key, value - a.getBaseValue(), AttributeModifier.Operation.ADD_NUMBER));
    }

    @Override
    protected void onDeath(Player victim, Player killer) {
        victim.setGlowing(false);
        camping.remove(victim.getUniqueId());
    }

    @Override
    protected void onKill(Player killer, Player victim) {
        Double distance = hitFrom.remove(victim.getUniqueId());
        if (distance != null) {
            texts.actionBar(killer, "kill", tag("player", victim.getName()), tag("distance", Math.round(distance)));
            if (distance > longest) {
                longest = distance;
                longestBy = killer.getName();
            }
        }
        tools.sound(List.of(killer), Sound.ENTITY_PLAYER_LEVELUP, 1.6f);
        addScore(killer, 1);
        if (suddenDeath || score(killer) >= s.pointsToWin()) finish(List.of(killer));
    }

    @Override
    protected void onTimeUp() {
        List<Player> best = leaders();
        if (best.size() < 2) {
            finish(best);
            return;
        }
        suddenDeath = true;
        tools.title(tools.everyone(), texts.get("sudden-death-title"), texts.get("sudden-death-subtitle"), 3);
        tools.sound(tools.everyone(), Sound.ENTITY_WITHER_SPAWN, 1.5f);
        tools.timer(s.suddenDeathSeconds(), null, () -> finish(leaders()));
    }

    private List<Player> leaders() {
        int best = alive().stream().mapToInt(this::score).max().orElse(0);
        return alive().stream().filter(p -> score(p) == best).toList();
    }

    private void finish(Collection<Player> winners) {
        if (ended) return;
        showResults(null);
        win(winners);
    }

    /** The last one left wins without a last shot, so the results are shown from here. */
    @Override
    protected void onLeave(UUID id, Player player) {
        if (alive().stream().filter(p -> !p.getUniqueId().equals(id)).count() <= 1 && !match.isTest()) showResults(id);
        shots.values().removeIf(shot -> {
            if (shot.arrow.getShooter() instanceof Player p && p.getUniqueId().equals(id)) {
                shot.arrow.remove();
                return true;
            }
            return false;
        });
        protectedUntil.remove(id);
        camping.remove(id);
        lastSeen.remove(id);
        hitFrom.remove(id);
    }

    private void showResults(UUID leaving) {
        if (ended) return;
        ended = true;
        tools.say(texts.get("end-header"));
        List<Player> order = alive().stream().filter(p -> !p.getUniqueId().equals(leaving))
                .sorted((a, b) -> score(b) - score(a)).toList();
        int rank = 0;
        for (int i = 0; i < order.size(); i++) {
            if (i == 0 || score(order.get(i)) != score(order.get(i - 1))) rank = i + 1; // equal points, equal place
            tools.say(texts.get("end-line", tag("rank", rank), tag("player", order.get(i).getName()),
                    tag("points", score(order.get(i)))));
        }
        if (longestBy != null) tools.say(texts.get("end-longest", tag("player", longestBy), tag("distance", Math.round(longest))));
    }

    @Override
    protected void onFinish() {
        shots.clear();
        protectedUntil.clear();
        camping.clear();
        lastSeen.clear();
        hitFrom.clear();
        ceiling = 0;
        longest = 0;
        longestBy = null;
    }

    // ------------------------------------------------------------------ shooting

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) {
        if (!(e.getEntity() instanceof Player p) || !isAlive(p) || !(e.getProjectile() instanceof AbstractArrow arrow)) return;
        protectedUntil.remove(p.getUniqueId());
        arrow.setVelocity(arrow.getVelocity().multiply(s.arrowSpeed() / 3)); // a full draw is 3 blocks per tick
        arrow.setGravity(s.arrowDrop());
        arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
        shots.put(arrow.getUniqueId(), new Shot(arrow, arrow.getLocation(), e.getForce() >= s.fullDraw() - 0.001));
    }

    /** Arrows vanish where they land: nothing is left behind, and no button or target block notices them. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onLand(ProjectileHitEvent e) {
        Shot shot = shots.get(e.getEntity().getUniqueId());
        if (shot == null) return;
        if (e.getHitBlock() == null) {
            if (!e.isCancelled()) trail(shot, e.getHitEntity().getLocation().add(0, 1, 0));
            return;
        }
        shots.remove(shot.arrow.getUniqueId());
        trail(shot, shot.arrow.getLocation());
        e.setCancelled(true);
        shot.arrow.remove();
    }

    /** Decides how much a hit does. The hub's toolkit turns a deadly one into a respawn, later in this event. */
    @EventHandler(priority = EventPriority.NORMAL)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim) || !isAlive(victim)) return;
        if (!(e.getDamageSource().getCausingEntity() instanceof Player attacker) || !isAlive(attacker)) return;
        Shot shot = shots.get(e.getDamager().getUniqueId());
        if (shot == null || attacker.equals(victim) || isProtected(victim) || ended) {
            e.setDamage(0);
            return;
        }
        hitFrom.put(victim.getUniqueId(), shot.from.distance(victim.getLocation()));
        e.setDamage(shot.full ? 1000 : s.weakDamage());
    }

    /** What happens besides the damage. HIGHEST, because the hub allows every hit inside the match at HIGH. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void afterHit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim) || !match.isPlaying(victim.getUniqueId())) return;
        if (!(e.getDamageSource().getCausingEntity() instanceof Player attacker) || !isAlive(attacker)) return;
        Shot shot = shots.remove(e.getDamager().getUniqueId());
        if (shot != null) {
            shot.arrow.remove();
            if (attacker.equals(victim)) e.setCancelled(true);
            else tools.sound(List.of(attacker), Sound.ENTITY_ARROW_HIT_PLAYER, 1f);
        }
        if (isProtected(victim) || ended) {
            e.setCancelled(true);
            return;
        }
        if (tools.isSpectating(victim)) return;
        // A second arrow counts straight away, instead of bouncing off for half a second.
        tools.later(1, () -> victim.setNoDamageTicks(0));
        if (shot == null && !attacker.equals(victim)) punch(attacker, victim);
    }

    private void punch(Player attacker, Player victim) {
        Vector away = victim.getLocation().toVector().subtract(attacker.getLocation().toVector()).setY(0);
        if (away.lengthSquared() < 0.01) away = attacker.getLocation().getDirection().setY(0);
        if (away.lengthSquared() < 0.01) return;
        Vector push = away.normalize().multiply(s.push()).setY(s.lift());
        // After the game's own small knock, which would replace it.
        tools.later(1, () -> {
            if (isAlive(victim) && !tools.isSpectating(victim)) victim.setVelocity(push);
        });
    }

    private boolean isProtected(Player p) {
        Integer until = protectedUntil.get(p.getUniqueId());
        return until != null && Bukkit.getCurrentTick() < until;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onHeal(EntityRegainHealthEvent e) {
        boolean byItself = e.getRegainReason() == EntityRegainHealthEvent.RegainReason.SATIATED
                || e.getRegainReason() == EntityRegainHealthEvent.RegainReason.REGEN; // peaceful difficulty
        if (byItself && !s.healing() && match.isPlaying(e.getEntity().getUniqueId())) e.setCancelled(true);
    }

    /** An arrow that flew through lava burns. It must not set anyone on fire. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBurn(EntityCombustByEntityEvent e) {
        if (shots.containsKey(e.getCombuster().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrop(PlayerDropItemEvent e) {
        if (match.isPlaying(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    // ------------------------------------------------------------------ every tick

    private void tick() {
        for (Iterator<Shot> it = shots.values().iterator(); it.hasNext(); ) {
            Shot shot = it.next();
            if (!shot.arrow.isValid() || shot.arrow.getTicksLived() > s.arrowSeconds() * 20) {
                shot.arrow.remove();
                it.remove();
                continue;
            }
            trail(shot, shot.arrow.getLocation());
        }
        for (Player p : alive()) if (!tools.isSpectating(p)) keepBelowCeiling(p);
    }

    /** The line behind an arrow, visible from far away, only to people in the match. */
    private void trail(Shot shot, Location to) {
        Vector step = to.toVector().subtract(shot.last.toVector());
        double length = step.length();
        if (length < 0.01) return;
        Particle.DustOptions dust = new Particle.DustOptions(s.trailColour(), s.trailSize());
        step.multiply(0.5 / length);
        Location at = shot.last.clone();
        List<Player> viewers = tools.everyone();
        for (double d = 0; d < length; d += 0.5, at.add(step)) {
            for (Player p : viewers) p.spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, dust, true);
        }
        shot.last = to.clone();
    }

    /** Someone who rises past the limit starts to fall there, and keeps flying the way they were going. */
    private void keepBelowCeiling(Player p) {
        Location now = p.getLocation(), before = lastSeen.put(p.getUniqueId(), now);
        if (before == null || now.getY() <= ceiling || now.getY() <= before.getY()) return;
        p.setVelocity(new Vector(now.getX() - before.getX(), -0.1, now.getZ() - before.getZ()));
    }

    @Override
    protected void onSecond() {
        int now = Bukkit.getCurrentTick() / 20;
        for (Player p : alive()) {
            if (tools.isSpectating(p)) continue;
            Location l = p.getLocation();
            CampTimer timer = camping.get(p.getUniqueId());
            if (timer == null) {
                camping.put(p.getUniqueId(), new CampTimer(s.campDistance(), l.getX(), l.getY(), l.getZ(), now));
                continue;
            }
            int seconds = timer.update(l.getX(), l.getY(), l.getZ(), standing(p), now);
            if (seconds >= s.campSeconds() + s.campMoveSeconds()) {
                Location spot = tools.safeSpot(p);
                match.teleport(p, spot);
                p.setGlowing(false);
                texts.actionBar(p, "moved");
                camping.remove(p.getUniqueId());
            } else {
                p.setGlowing(seconds >= s.campSeconds());
                if (seconds >= s.campSeconds()) texts.actionBar(p, "camping");
            }
        }
    }

    /** From the blocks below, not from what the player's own game says. */
    private static boolean standing(Player p) {
        return p.wouldCollideUsing(p.getBoundingBox().shift(0, -0.1, 0));
    }
}
