package com.pintland.lastorders.match;

import com.pintland.lastorders.Settings;
import com.pintland.lastorders.kit.Gadget;
import com.pintland.lastorders.map.Floor;
import com.pintland.minigameshub.api.PlayArea;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Snowball;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static com.pintland.minigameshub.kit.Texts.tag;

/** What the gadgets do. Nothing here hurts anybody or changes a block, and all of it is gone with the round. */
final class Gadgets implements Listener {

    /** Something that lasts a while. */
    private interface Effect {
        /** @return false when it's over */
        boolean tick(int age);
    }

    private static final class Running {
        final Effect effect;
        int age;

        Running(Effect effect) {
            this.effect = effect;
        }
    }

    private record Thrown(Projectile entity, Member by, Gadget gadget, Location[] last) {}

    private record Bubble(Location middle, double radius) {
        boolean has(Location l) {
            return l.getWorld().equals(middle.getWorld()) && l.distanceSquared(middle) <= radius * radius;
        }
    }

    private static final int FLIES = 100;
    private static final double CUBE = 1.5;

    private final Game game;
    private final Settings settings;
    private final Props props;
    private final PlayArea area;
    private final List<Running> running = new ArrayList<>();
    private final List<Running> fresh = new ArrayList<>();
    private final Map<UUID, Thrown> thrown = new HashMap<>();
    private final List<Bubble> bubbles = new ArrayList<>();

    Gadgets(Game game, Settings settings, Props props, PlayArea area) {
        this.game = game;
        this.settings = settings;
        this.props = props;
        this.area = area;
    }

    private void run(Effect e) {
        fresh.add(new Running(e));
    }

    void tick() {
        running.addAll(fresh);
        fresh.clear();
        running.removeIf(r -> !r.effect.tick(r.age++));
        for (Thrown t : List.copyOf(thrown.values())) {
            Location at = t.entity.getLocation();
            // Past the edge or for ages in the air: it goes off at the last good place.
            if (t.entity.isValid() && area.contains(at) && t.entity.getTicksLived() < FLIES) t.last[0] = at;
            else land(t, t.last[0]);
        }
    }

    void clear() {
        thrown.values().forEach(t -> t.entity.remove());
        thrown.clear();
        running.clear();
        fresh.clear();
        bubbles.clear();
        for (Member m : game.members()) {
            m.player.removePotionEffect(PotionEffectType.BLINDNESS);
            m.player.removePotionEffect(PotionEffectType.NIGHT_VISION);
        }
    }

    // ------------------------------------------------------------------ using one

    /** @return true if it was used up */
    boolean use(Member m) {
        Player p = m.player;
        return switch (m.gadget) {
            case SMOKE, FLASH, DECOY, LAUNCH_ORB -> {
                Snowball s = p.launchProjectile(Snowball.class, p.getEyeLocation().getDirection().multiply(settings.throwSpeed));
                s.setItem(ItemStack.of(m.gadget.icon));
                yield fly(m, s);
            }
            case SCOUT_ARROW -> {
                Arrow a = p.launchProjectile(Arrow.class, p.getEyeLocation().getDirection().multiply(settings.throwSpeed * 2));
                a.setPickupStatus(org.bukkit.entity.AbstractArrow.PickupStatus.DISALLOWED);
                a.setColor(Color.LIME);
                yield fly(m, a);
            }
            case TRIPWIRE -> wire(m);
            case SHIELD_BUBBLE -> bubble(m);
            case BREWERS_KIT -> false;
        };
    }

    private boolean fly(Member m, Projectile e) {
        if (!e.isValid()) return false;
        props.forRound(e);
        thrown.put(e.getUniqueId(), new Thrown(e, m, m.gadget, new Location[]{m.player.getEyeLocation()}));
        m.player.getWorld().playSound(m.player.getLocation(), Sound.ENTITY_SNOWBALL_THROW, 0.7f, 0.8f);
        return true;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHit(ProjectileHitEvent e) {
        Thrown t = thrown.get(e.getEntity().getUniqueId());
        if (t == null) return;
        Location at = e.getEntity().getLocation();
        if (e.getHitBlock() != null && e.getHitBlockFace() != null) {
            RayTraceResult hit = e.getEntity().getWorld().rayTraceBlocks(at, e.getEntity().getVelocity(), 4, FluidCollisionMode.NEVER, true);
            if (hit != null) at = hit.getHitPosition().toLocation(at.getWorld());
            at.add(e.getHitBlockFace().getDirection().multiply(0.3)); // out of the wall
        }
        e.setCancelled(true);
        land(t, area.contains(at) ? at : t.last[0]);
    }

    private void land(Thrown t, Location at) {
        thrown.remove(t.entity.getUniqueId());
        t.entity.remove();
        if (!game.live()) return;
        switch (t.gadget) {
            case SMOKE -> smoke(at);
            case FLASH -> flash(at);
            case SCOUT_ARROW -> scout(t.by, at);
            case LAUNCH_ORB -> orb(at);
            case DECOY -> decoy(at);
            default -> { }
        }
    }

    // ------------------------------------------------------------------ smoke

    /**
     * Solid cubes rather than particles, so the Minimal particles setting can't see through. Displays have no inside: from
     * within one you'd look straight out, so there are many small ones, and whoever stands in it is blinded.
     */
    private void smoke(Location at) {
        at.getWorld().playSound(at, Sound.BLOCK_FIRE_EXTINGUISH, 1.2f, 0.7f);
        Location middle = at.clone().add(0, 1.2, 0);
        List<Entity> cubes = cloud(middle, settings.smokeRadius, Material.LIGHT_GRAY_CONCRETE_POWDER, Material.GRAY_CONCRETE_POWDER, Material.LIGHT_GRAY_WOOL);
        double reach = settings.smokeRadius + CUBE / 2;
        run(age -> {
            if (age >= settings.smoke) {
                cubes.forEach(Entity::remove);
                return false;
            }
            if (age % 5 == 0) {
                for (Member m : game.members()) {
                    if (m.alive && within(m.player.getEyeLocation(), middle, reach)) blind(m.player, 25);
                }
            }
            if (age % 4 == 0) middle.getWorld().spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, middle, 3, reach / 2, reach / 2, reach / 2, 0.005);
            return true;
        });
    }

    /** Only where there's air with nothing between it and the middle: never in the room behind a wall. */
    private List<Entity> cloud(Location middle, double radius, Material... materials) {
        List<Entity> out = new ArrayList<>();
        World w = middle.getWorld();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int n = (int) Math.ceil(radius / CUBE);
        for (int x = -n; x <= n; x++) {
            for (int y = -n; y <= n; y++) {
                for (int z = -n; z <= n; z++) {
                    Vector v = new Vector(x * CUBE, y * CUBE, z * CUBE);
                    double far = v.length();
                    if (far > radius + 0.3) continue;
                    Location l = middle.clone().add(v);
                    if (l.getBlock().getType().isOccluding()) continue;
                    if (far > 0.1 && w.rayTraceBlocks(middle, v, far, FluidCollisionMode.NEVER, true) != null) continue;
                    float size = (float) (CUBE * r.nextDouble(1.15, 1.35)); // overlapping: no gaps to look through
                    out.add(props.forRound(props.block(l, materials[r.nextInt(materials.length)], size, size, size)));
                }
            }
        }
        return out;
    }

    /** The poison when the keg goes off. */
    void poison(Location at, double radius) {
        List<Entity> cubes = cloud(at.clone().add(0, 1, 0), Math.min(radius, 4.5), Material.LIME_CONCRETE_POWDER, Material.GREEN_CONCRETE_POWDER, Material.LIME_WOOL);
        World w = at.getWorld();
        w.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 2f, 0.6f);
        w.playSound(at, Sound.BLOCK_BREWING_STAND_BREW, 2f, 0.5f);
        run(age -> {
            if (age < 40) w.spawnParticle(Particle.ENTITY_EFFECT, at, 60, radius / 2, 1.5, radius / 2, 1, Color.fromRGB(0x4FB32B));
            if (age < 50) return true;
            cubes.forEach(Entity::remove);
            return false;
        });
    }

    // ------------------------------------------------------------------ flash

    private void flash(Location at) {
        World w = at.getWorld();
        w.spawnParticle(Particle.FLASH, at, 1, Color.WHITE);
        w.playSound(at, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1.5f, 1.4f);
        for (Member m : game.members()) {
            if (!m.alive) continue;
            Location eye = m.player.getEyeLocation();
            Vector to = at.toVector().subtract(eye.toVector());
            double far = to.length();
            if (far > settings.flashRange) continue;
            if (far > 0.3 && (eye.getDirection().dot(to.clone().multiply(1 / far)) < 0.3
                    || w.rayTraceBlocks(eye, to, far, FluidCollisionMode.NEVER, true) != null)) continue;
            blind(m.player, settings.flash);
            m.player.showTitle(Title.title(Component.text("███████", NamedTextColor.WHITE), Component.text("███████", NamedTextColor.WHITE),
                    Title.Times.times(Duration.ZERO, Duration.ofMillis(settings.flash * 25L), Duration.ofMillis(settings.flash * 25L))));
            m.player.playSound(m.player, Sound.BLOCK_BELL_RESONATE, 0.6f, 2f);
        }
    }

    private static void blind(Player p, int ticks) {
        PotionEffect now = p.getPotionEffect(PotionEffectType.BLINDNESS);
        if (now == null || now.getDuration() < ticks) p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, ticks, 0, false, false, false));
    }

    // ------------------------------------------------------------------ reveals

    private void scout(Member by, Location at) {
        at.getWorld().playSound(at, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.5f, 1.2f);
        int found = 0;
        for (Member m : game.members()) {
            if (!m.alive || m.team == by.team || !within(m.player.getLocation(), at, settings.scoutRadius)) continue;
            reveal(m, by.team);
            found++;
        }
        for (Member m : game.members()) {
            if (m.team != by.team) continue;
            if (found == 0) game.texts().send(m.player, "spotted-none");
            else game.texts().send(m.player, "spotted", tag("number", found));
        }
    }

    /** A mark on them that only this team sees, through walls. Glowing would show them to everybody. */
    private void reveal(Member who, int to) {
        TextDisplay mark = props.forRound(props.text(chest(who), Component.text("◆", NamedTextColor.RED), 2.5f, true));
        mark.setTeleportDuration(1);
        props.onlyFor(mark, game.members().stream().filter(m -> m.team == to).toList());
        run(age -> {
            if (age >= settings.reveal || !who.alive) {
                mark.remove();
                return false;
            }
            mark.teleport(chest(who));
            return true;
        });
    }

    private static Location chest(Member m) {
        Location l = m.player.getLocation().add(0, 0.7, 0);
        l.setYaw(0);
        l.setPitch(0);
        return l;
    }

    // ------------------------------------------------------------------ tripwire

    private boolean wire(Member by) {
        Location feet = by.player.getLocation();
        if (!Floor.within(feet, 0.3)) return false;
        double yaw = Math.toRadians(feet.getYaw());
        Vector side = new Vector(Math.cos(yaw), 0, Math.sin(yaw));
        Location middle = feet.clone().add(0, 0.25, 0);
        double left = reach(middle, side.clone().multiply(-1)), right = reach(middle, side);
        Location start = middle.clone().add(side.clone().multiply(-left));
        double length = left + right;
        if (length < 0.6) return false;
        List<Entity> shown = new ArrayList<>();
        for (double d = 0.15; d < length; d += 0.3) { // short pieces, so it needs no turning
            shown.add(props.forRound(props.block(start.clone().add(side.clone().multiply(d)), Material.WHITE_WOOL, 0.05f, 0.03f, 0.05f)));
        }
        feet.getWorld().playSound(feet, Sound.BLOCK_TRIPWIRE_ATTACH, 0.7f, 1f);
        Map<UUID, Vector> before = new HashMap<>();
        run(age -> {
            for (Member m : game.members()) {
                if (!m.alive || m.team == by.team) continue;
                Vector now = m.player.getLocation().toVector(), was = before.put(m.id, now);
                if (!crosses(start, side, length, was == null ? now : was, now)) continue;
                shown.forEach(Entity::remove);
                middle.getWorld().playSound(middle, Sound.BLOCK_BELL_USE, 2f, 1.6f);
                reveal(m, by.team);
                for (Member mate : game.members()) if (mate.team == by.team) game.texts().send(mate.player, "tripped");
                return false;
            }
            return true;
        });
        return true;
    }

    /** Free room to this side: up to a wall, the edge or the end of the floor. */
    private double reach(Location from, Vector way) {
        RayTraceResult wall = from.getWorld().rayTraceBlocks(from, way, settings.wireReach, FluidCollisionMode.NEVER, true);
        double most = wall == null ? settings.wireReach : wall.getHitPosition().distance(from.toVector());
        double d = 0;
        while (d + 0.25 <= most) {
            Location next = from.clone().add(way.clone().multiply(d + 0.25));
            if (!area.contains(next) || !Floor.within(next.subtract(0, 0.25, 0), 0.6)) break;
            d += 0.25;
        }
        return d;
    }

    /** Checked between two ticks too: somebody sprinting is on the other side in a moment. */
    private static boolean crosses(Location start, Vector side, double length, Vector was, Vector now) {
        double steps = Math.max(1, Math.ceil(was.distance(now) / 0.2));
        if (steps > 40) return false; // moved by the match
        for (int i = 0; i <= steps; i++) {
            Vector v = was.clone().add(now.clone().subtract(was).multiply(i / steps)).subtract(start.toVector());
            double along = v.dot(side), off = Math.abs(v.getX() * -side.getZ() + v.getZ() * side.getX());
            if (along > -0.3 && along < length + 0.3 && off < 0.35 && v.getY() < 0.05 && v.getY() > -1.8) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ shield bubble

    private boolean bubble(Member by) {
        Location middle = by.player.getLocation().add(0, 1, 0);
        double radius = settings.bubbleRadius;
        Bubble b = new Bubble(middle, radius);
        bubbles.add(b);
        List<Entity> shell = new ArrayList<>();
        for (int i = 0; i < 90; i++) { // evenly spread over a ball
            double y = 1 - 2 * (i + 0.5) / 90, r = Math.sqrt(1 - y * y), turn = i * Math.PI * (3 - Math.sqrt(5));
            Location l = middle.clone().add(new Vector(Math.cos(turn) * r, y, Math.sin(turn) * r).multiply(radius));
            if (l.getBlock().getType().isOccluding()) continue;
            shell.add(props.forRound(props.block(l, Material.LIGHT_BLUE_STAINED_GLASS, 0.3f, 0.3f, 0.3f)));
        }
        middle.getWorld().playSound(middle, Sound.BLOCK_BEACON_ACTIVATE, 1.2f, 1.6f);
        run(age -> {
            if (age < settings.bubble) return true;
            bubbles.remove(b);
            shell.forEach(Entity::remove);
            middle.getWorld().playSound(middle, Sound.BLOCK_BEACON_DEACTIVATE, 1f, 1.6f);
            return false;
        });
        return true;
    }

    /** Is a bubble's edge between these two? In either direction: it stops shots from the inside too. */
    boolean between(Location a, Location b) {
        for (Bubble x : bubbles) if (x.has(a) != x.has(b.clone().add(0, 1, 0))) return true;
        return false;
    }

    /** Will this shot go through a bubble's edge before the next tick? */
    boolean stops(Projectile p) {
        if (bubbles.isEmpty()) return false;
        Location now = p.getLocation(), next = now.clone().add(p.getVelocity());
        for (Bubble b : bubbles) {
            boolean in = b.has(now);
            boolean crosses = in != b.has(next);
            if (!in && !crosses) { // fast shots go in and out again within a tick
                BoundingBox box = BoundingBox.of(b.middle, b.radius * 0.7, b.radius * 0.7, b.radius * 0.7);
                double speed = p.getVelocity().length();
                crosses = speed > 0.01 && box.rayTrace(now.toVector(), p.getVelocity(), speed) != null;
            }
            if (!crosses) continue;
            now.getWorld().playSound(now, Sound.BLOCK_GLASS_HIT, 1f, 1.5f);
            now.getWorld().spawnParticle(Particle.CRIT, now, 8, 0.1, 0.1, 0.1, 0.1);
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ launch orb, decoy

    private void orb(Location at) {
        at.getWorld().playSound(at, Sound.ENTITY_WIND_CHARGE_WIND_BURST, 1.5f, 0.9f);
        at.getWorld().spawnParticle(Particle.GUST, at, 2);
        for (Member m : game.members()) {
            Location l = m.player.getLocation();
            if (!m.alive || !within(l, at, settings.orbRadius)) continue;
            Vector away = l.toVector().subtract(at.toVector()).setY(0);
            away = away.lengthSquared() < 0.01 ? new Vector() : away.normalize().multiply(settings.orbPush);
            if (Push.up(m.player, away, settings.orbUp, area)) m.safeFall = game.now() + 60;
        }
    }

    private void decoy(Location at) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        World w = at.getWorld();
        Location step = at.clone();
        run(age -> {
            if (age % 4 == 0) {
                step.setX(at.getX() + r.nextDouble(-2, 2));
                step.setZ(at.getZ() + r.nextDouble(-2, 2));
                w.playSound(step, w.getBlockAt(at.clone().subtract(0, 0.6, 0)).getBlockSoundGroup().getStepSound(), 1.2f, 1f);
            }
            if (age % 13 == 5) w.playSound(step, r.nextBoolean() ? Sound.ENTITY_PLAYER_ATTACK_STRONG : Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.2f, 1f);
            if (age % 26 == 18) w.playSound(step, r.nextBoolean() ? Sound.ENTITY_PLAYER_HURT : Sound.ENTITY_ARROW_SHOOT, 1.2f, 1f);
            return age < settings.decoy;
        });
    }

    private static boolean within(Location a, Location b, double r) {
        return a.getWorld().equals(b.getWorld()) && a.distanceSquared(b) <= r * r;
    }
}
