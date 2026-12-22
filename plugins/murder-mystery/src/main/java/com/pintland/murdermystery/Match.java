package com.pintland.murdermystery;

import com.pintland.minigameshub.api.MinigameMatch;
import com.pintland.minigameshub.api.Spot;
import com.pintland.minigameshub.kit.Texts;
import com.pintland.minigameshub.kit.Toolkit;
import com.pintland.murdermystery.Story.How;
import com.pintland.murdermystery.voice.SpectatorVoice;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.pintland.minigameshub.kit.Texts.tag;

/**
 * One match. Nothing in here may give a role away before the end: kills never go through Minecraft's own fighting
 * (which has sounds), everybody gets the same things on screen except their own role, and items have no names.
 */
final class Match implements Listener {

    /** Weapons and gold are always in the same place, so what somebody holds says nothing until it's a weapon. */
    private static final int WEAPON_SLOT = 1, GOLD_SLOT = 8, ARROW_SLOT = 9;
    private static final Material KNIFE = Material.IRON_SWORD;

    private final Plugin plugin;
    private final Settings s;
    private final Texts texts;
    private final SpectatorVoice voice;
    private final MinigameMatch match;
    private final Runnable onClose;
    private final Toolkit tools;
    private final Silence silence;
    private final Set<UUID> alive;
    private final Map<UUID, Role> roles;
    private final Map<UUID, String> names = new LinkedHashMap<>();
    private final Story story = new Story();

    private final Map<UUID, Integer> gold = new HashMap<>();
    private final List<ItemDisplay> goldLying = new ArrayList<>();
    private final Set<UUID> arrows = new HashSet<>();
    private final List<Knife> knives = new ArrayList<>();
    /** Whoever has the sheriff's bow now. Null while it lies on the ground. */
    private UUID sheriff;
    private ItemDisplay droppedBow;
    private Location bowWaits;
    private int secondsLeft, spreadLeft;
    private boolean started, weapons, over;

    Match(Plugin plugin, Settings s, Texts texts, SpectatorVoice voice, MinigameMatch match, Map<UUID, Role> roles, Runnable onClose) {
        this.plugin = plugin;
        this.s = s;
        this.texts = texts;
        this.voice = voice;
        this.match = match;
        this.roles = roles;
        this.onClose = onClose;
        this.tools = new Toolkit(plugin, match);
        this.silence = new Silence(texts);
        this.alive = silence.alive;
        this.secondsLeft = s.seconds();
        this.spreadLeft = s.spreadSeconds();
    }

    boolean is(MinigameMatch m) {
        return match == m;
    }

    // ------------------------------------------------------------------ start and end

    void begin() {
        for (Player p : tools.everyone()) {
            names.put(p.getUniqueId(), p.getName());
            alive.add(p.getUniqueId());
            if (role(p) == Role.SHERIFF) sheriff = p.getUniqueId();
            AttributeInstance bar = p.getAttribute(Attribute.WAYPOINT_TRANSMIT_RANGE);
            if (bar != null) { // the locator bar would point at everyone
                NamespacedKey key = new NamespacedKey(plugin, "murder_mystery");
                bar.removeModifier(key);
                bar.addTransientModifier(new AttributeModifier(key, -bar.getBaseValue(), AttributeModifier.Operation.ADD_NUMBER));
            }
        }
        // The dead are grey in the tab list.
        for (Player p : tools.everyone()) for (Player o : tools.everyone()) if (!p.equals(o)) p.unlistPlayer(o);
        tools.noHungerOrFallDamage();
        tools.listen(this);
        tools.listen(silence);
        tools.spread();
        tools.countdown(5, texts.get("name"), this::goal, this::go);
    }

    private Component goal(Player p) {
        return switch (role(p)) {
            case MURDERER -> {
                String partner = names(Role.MURDERER, p.getUniqueId());
                yield partner.isEmpty() ? texts.get("goal-murderer") : texts.get("goal-murderers", tag("partner", partner));
            }
            case SHERIFF -> texts.get("goal-sheriff");
            case INNOCENT -> texts.get("goal-innocent");
        };
    }

    private void go() {
        if (over) return;
        started = true;
        match.started();
        tools.timer(s.seconds(), left -> secondsLeft = left, () -> win(match.isTest() ? null : Role.INNOCENT));
        tools.every(1, this::tick);
        tools.every(10, () -> tools.everyone().forEach(this::bar));
        tools.every(20, () -> spreadLeft--);
        tools.later(s.spreadSeconds() * 20, this::weaponsOut);
        check(); // somebody may have left during the countdown
    }

    private void weaponsOut() {
        if (over) return;
        weapons = true;
        tools.title(tools.everyone(), Component.empty(), texts.get("weapons"), 2);
        tools.sound(tools.everyone(), Sound.BLOCK_BELL_USE, 1f);
        for (Player p : tools.everyone()) {
            if (!isAlive(p)) continue;
            p.getInventory().setHeldItemSlot(0); // for everyone, so nobody is caught holding what just appeared
            switch (role(p)) {
                case MURDERER -> p.getInventory().setItem(WEAPON_SLOT, plain(KNIFE));
                case SHERIFF -> giveBow(p);
                case INNOCENT -> { }
            }
            texts.send(p, "weapons-" + role(p).name().toLowerCase(java.util.Locale.ROOT), tag("price", s.price()));
        }
        if (bowWaits != null) dropBow(bowWaits);
        tools.every(s.goldTicks(), this::spawnGold);
    }

    private void check() {
        if (over) return;
        if (alive.isEmpty()) {
            win(null);
            return;
        }
        if (match.isTest()) return; // alone, it goes on until the time is up
        boolean murderer = alive.stream().anyMatch(id -> roles.get(id) == Role.MURDERER);
        boolean others = alive.stream().anyMatch(id -> roles.get(id) != Role.MURDERER);
        if (!murderer) win(Role.INNOCENT);
        else if (!others) win(Role.MURDERER);
    }

    /** @param side MURDERER, INNOCENT (the sheriff's side too), or null for nobody. The dead win with their side. */
    private void win(Role side) {
        if (over) return;
        over = true;
        silence.over = true;
        voice.clear();
        List<UUID> winners = side == null ? List.of() : tools.everyone().stream().map(Player::getUniqueId)
                .filter(id -> (roles.get(id) == Role.MURDERER) == (side == Role.MURDERER)).toList();
        boolean two = roles.values().stream().filter(r -> r == Role.MURDERER).count() > 1;
        String murderers = names(Role.MURDERER, null);
        tools.title(tools.everyone(), texts.get(side == null ? "nobody-wins" : side == Role.INNOCENT ? "innocents-win"
                        : two ? "murderers-win" : "murderer-wins"),
                murderers.isEmpty() ? Component.empty() : texts.get(two ? "why-found-two" : "why-found", tag("players", murderers)), 4);
        tools.sound(tools.everyone(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f);
        tools.say(texts.get("end-header"));
        for (Role r : Role.values()) {
            String who = names(r, null);
            if (!who.isEmpty()) tools.say(texts.get("end-" + r.name().toLowerCase(java.util.Locale.ROOT), tag("players", who)));
        }
        story.tell(texts).forEach(tools::say);
        tools.later(100, () -> {
            close();
            match.end(winners);
        });
    }

    void close() {
        tools.close();
        voice.clear();
        for (UUID id : match.players()) relist(Bukkit.getPlayer(id));
        onClose.run();
    }

    private void relist(Player p) {
        if (p == null) return;
        for (UUID id : match.players()) {
            Player o = Bukkit.getPlayer(id);
            if (o == null || o.equals(p)) continue;
            p.listPlayer(o);
            if (over || silence.gone.contains(id)) o.listPlayer(p);
        }
    }

    /** Someone is gone for good. True if they were still alive. */
    boolean left(UUID id) {
        Player p = Bukkit.getPlayer(id);
        boolean wasAlive = alive.remove(id) && !over;
        silence.dead.remove(id);
        silence.gone.add(id);
        voice.remove(id);
        if (p != null) {
            tools.forget(p);
            relist(p);
        }
        if (over) return false;
        if (wasAlive) {
            story.add(names.get(id), null, How.LEFT);
            if (id.equals(sheriff)) dropBow(p == null ? match.area().center() : p.getLocation());
        }
        check();
        return wasAlive;
    }

    // ------------------------------------------------------------------ who is what

    private Role role(Player p) {
        return roles.get(p.getUniqueId());
    }

    private boolean isAlive(Player p) {
        return alive.contains(p.getUniqueId());
    }

    private String names(Role role, UUID except) {
        return names.entrySet().stream().filter(e -> roles.get(e.getKey()) == role && !e.getKey().equals(except))
                .map(Map.Entry::getValue).collect(Collectors.joining(", "));
    }

    // ------------------------------------------------------------------ dying

    /** @param killer null if nobody did it */
    private void die(Player victim, UUID killer, How how) {
        UUID id = victim.getUniqueId();
        if (over || !alive.remove(id)) return;
        silence.dead.add(id);
        match.death(id, killer);
        story.add(victim.getName(), killer == null ? null : names.get(killer), how);
        Location at = victim.getLocation();
        layBody(victim, at);
        if (id.equals(sheriff)) dropBow(at);
        tools.spectate(victim);
        voice.add(id);
        // Only the victim and the killer hear or see that something happened.
        victim.playSound(at, Sound.ENTITY_PLAYER_DEATH, 1f, 1f);
        tools.title(List.of(victim), texts.get("died"), texts.get(how == How.MISTAKE ? "died-innocent" : "died-subtitle"), 3);
        Player by = killer == null ? null : Bukkit.getPlayer(killer);
        if (by != null) by.playSound(by.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 0.7f);
    }

    private void layBody(Player victim, Location at) {
        Location ground = ground(at);
        ground.setPitch(0);
        ground.getWorld().spawn(ground, Mannequin.class, m -> {
            match.track(m);
            m.setProfile(ResolvableProfile.resolvableProfile(victim.getPlayerProfile()));
            m.setDescription(null);
            m.setPose(Pose.SLEEPING, true);
            m.setImmovable(true);
            m.setInvulnerable(true);
            m.setCollidable(false);
            m.setSilent(true);
            m.setAI(false);
        });
    }

    private static Location ground(Location at) {
        RayTraceResult hit = at.getWorld().rayTraceBlocks(at.clone().add(0, 0.5, 0), new Vector(0, -1, 0), 30, FluidCollisionMode.NEVER, true);
        Location out = at.clone();
        if (hit != null) out.setY(hit.getHitPosition().getY());
        return out;
    }

    /** Where they fell, or the nearest place people can walk to. */
    private Location reachable(Location at) {
        Location ground = ground(at);
        long best = 0;
        double nearest = Double.MAX_VALUE;
        for (long spot : match.area().spots()) {
            double dx = Spot.x(spot) + 0.5 - ground.getX(), dy = Spot.y(spot) - ground.getY(), dz = Spot.z(spot) + 0.5 - ground.getZ();
            double d = dx * dx + dy * dy + dz * dz;
            if (d < nearest) {
                nearest = d;
                best = spot;
            }
        }
        return nearest < 2 || nearest == Double.MAX_VALUE ? ground : Spot.location(ground.getWorld(), best);
    }

    // ------------------------------------------------------------------ the bow

    private static ItemStack plain(Material m) {
        ItemStack item = new ItemStack(m);
        item.editMeta(meta -> meta.setUnbreakable(true));
        return item;
    }

    /** A bow if they have none, and one arrow. */
    private void giveBow(Player p) {
        if (!p.getInventory().contains(Material.BOW)) {
            if (p.getInventory().getItem(WEAPON_SLOT) == null) p.getInventory().setItem(WEAPON_SLOT, plain(Material.BOW));
            else p.getInventory().addItem(plain(Material.BOW));
        }
        ItemStack there = p.getInventory().getItem(ARROW_SLOT);
        if (there == null) p.getInventory().setItem(ARROW_SLOT, new ItemStack(Material.ARROW));
        else p.getInventory().addItem(new ItemStack(Material.ARROW));
    }

    private void dropBow(Location at) {
        sheriff = null;
        if (!weapons) {
            bowWaits = at; // it appears together with the other weapons
            return;
        }
        Location l = reachable(at).add(0, 0.1, 0);
        l.setPitch(-90);
        droppedBow = l.getWorld().spawn(l, ItemDisplay.class, d -> {
            match.track(d);
            d.setItemStack(new ItemStack(Material.BOW));
        });
    }

    private void lookAfterDroppedBow() {
        if (droppedBow == null) return;
        Location at = droppedBow.getLocation();
        for (Player p : tools.everyone()) {
            if (p.getLocation().distanceSquared(at) > 20 * 20) continue;
            p.spawnParticle(Particle.END_ROD, at.clone().add(0, 0.25, 0), 1, 0.2, 0.1, 0.2, 0.005);
            if (!isAlive(p) || role(p) == Role.MURDERER || p.getLocation().distanceSquared(at) > 1.5 * 1.5) continue;
            droppedBow.remove();
            droppedBow = null;
            sheriff = p.getUniqueId();
            giveBow(p);
            texts.send(p, "found-bow");
            return;
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) {
        if (!(e.getEntity() instanceof Player p) || !isAlive(p) || !(e.getProjectile() instanceof AbstractArrow arrow)) return;
        arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
        arrows.add(arrow.getUniqueId());
        UUID id = p.getUniqueId();
        if (!id.equals(sheriff)) return;
        tools.later(s.arrowTicks(), () -> {
            Player now = Bukkit.getPlayer(id);
            if (now != null && id.equals(sheriff) && !over && !now.getInventory().contains(Material.ARROW)) giveBow(now);
        });
    }

    /** Before the arrow does any damage. It flies through bodies and everyone who isn't in the match. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onArrow(ProjectileHitEvent e) {
        if (!arrows.contains(e.getEntity().getUniqueId())) return;
        e.setCancelled(true);
        if (e.getHitBlock() != null) {
            arrows.remove(e.getEntity().getUniqueId());
            e.getEntity().remove();
            return;
        }
        if (!(e.getHitEntity() instanceof Player victim) || !isAlive(victim) || over
                || !(e.getEntity().getShooter() instanceof Player shooter) || shooter.equals(victim)) return;
        arrows.remove(e.getEntity().getUniqueId());
        e.getEntity().remove();
        die(victim, shooter.getUniqueId(), How.BOW);
        if (role(victim) != Role.MURDERER) die(shooter, null, How.MISTAKE);
        check();
    }

    // ------------------------------------------------------------------ the knife

    /** Before Minecraft makes a hit of it, so there is no sound and no push. Nobody in the match can hit normally. */
    @EventHandler(priority = EventPriority.LOW)
    public void onHit(PrePlayerAttackEntityEvent e) {
        Player p = e.getPlayer();
        if (!match.isPlaying(p.getUniqueId())) return;
        e.setCancelled(true);
        if (!weapons || !isAlive(p) || role(p) != Role.MURDERER || p.getInventory().getItemInMainHand().getType() != KNIFE) return;
        if (!(e.getAttacked() instanceof Player victim) || !isTarget(victim)) return;
        die(victim, p.getUniqueId(), How.KNIFE);
        check();
    }

    private boolean isTarget(Player p) {
        return isAlive(p) && role(p) != Role.MURDERER;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onThrow(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (!weapons || over || e.getHand() != EquipmentSlot.HAND || !e.getAction().isRightClick() || !isAlive(p)
                || role(p) != Role.MURDERER || p.getInventory().getItemInMainHand().getType() != KNIFE || p.hasCooldown(KNIFE)) return;
        // Opening a door with the knife in hand isn't a throw.
        if (e.getAction() == Action.RIGHT_CLICK_BLOCK && opens(e.getClickedBlock().getType()) && !p.isSneaking()) return;
        p.setCooldown(KNIFE, s.throwTicks());
        Location from = p.getEyeLocation();
        ItemDisplay shown = from.getWorld().spawn(from, ItemDisplay.class, d -> {
            match.track(d);
            d.setItemStack(new ItemStack(KNIFE));
            d.setTeleportDuration(1);
        });
        knives.add(new Knife(p.getUniqueId(), shown, from, s.knifeRange()));
        p.playSound(from, Sound.ITEM_TRIDENT_THROW, 0.5f, 1.5f);
    }

    private static boolean opens(Material m) {
        return Tag.DOORS.isTagged(m) || Tag.TRAPDOORS.isTagged(m) || Tag.FENCE_GATES.isTagged(m) || Tag.BUTTONS.isTagged(m)
                || m == Material.LEVER;
    }

    private void flyKnives() {
        for (Iterator<Knife> it = knives.iterator(); it.hasNext(); ) {
            Knife k = it.next();
            double step = Math.min(s.knifeSpeed(), k.left);
            World w = k.at.getWorld();
            RayTraceResult hit = w.rayTrace(k.at, k.direction, step, FluidCollisionMode.NEVER, true, 0.25,
                    e -> e instanceof Player p && isTarget(p));
            k.at.add(k.direction.clone().multiply(step));
            k.left -= step;
            if (hit == null && k.left > 0.01) {
                k.show();
                continue;
            }
            it.remove();
            k.shown.remove();
            if (hit != null && hit.getHitEntity() instanceof Player victim) {
                die(victim, k.by, How.THROW);
                check();
                if (over) return;
            }
        }
    }

    // ------------------------------------------------------------------ gold

    private void spawnGold() {
        goldLying.removeIf(i -> !i.isValid());
        if (over || goldLying.size() >= s.mostGold()) return;
        double apart = s.goldApart() * s.goldApart();
        for (Location l : match.area().pick(1, 0, spot -> goldLying.stream().noneMatch(i -> i.getLocation().distanceSquared(spot) < apart))) {
            goldLying.add(l.getWorld().spawn(l.add(0, 0.35, 0), ItemDisplay.class, d -> {
                match.track(d);
                d.setItemStack(new ItemStack(Material.GOLD_INGOT));
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.GROUND);
                d.setBillboard(Display.Billboard.VERTICAL);
            }));
        }
    }

    /**
     * Everyone can pick it up, the murderer too: walking past it would give them away. It's a picture of gold and not
     * a real item, so hoppers, mobs, bystanders and towns where nothing may be picked up have no say in it.
     */
    private void collectGold() {
        for (Player p : tools.everyone()) {
            if (!isAlive(p)) continue;
            Location at = p.getLocation();
            for (Iterator<ItemDisplay> it = goldLying.iterator(); it.hasNext(); ) {
                ItemDisplay g = it.next();
                Location l = g.getLocation();
                if (Math.abs(l.getX() - at.getX()) > 1.1 || Math.abs(l.getZ() - at.getZ()) > 1.1 || Math.abs(l.getY() - at.getY()) > 1.5) continue;
                it.remove();
                g.remove();
                gotGold(p);
            }
        }
    }

    private void gotGold(Player p) {
        p.playSound(p.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.6f, 1.4f);
        int now = gold.merge(p.getUniqueId(), 1, Integer::sum);
        if (now >= s.price() && role(p) != Role.MURDERER) {
            now -= s.price();
            gold.put(p.getUniqueId(), now);
            giveBow(p);
            texts.send(p, "bought");
        }
        p.getInventory().setItem(GOLD_SLOT, now == 0 ? null : new ItemStack(Material.GOLD_INGOT, Math.min(64, now)));
    }

    // ------------------------------------------------------------------ all the time

    private void tick() {
        if (over) return;
        flyKnives();
        if (over) return;
        if (Bukkit.getCurrentTick() % 2 == 0) collectGold();
        if (Bukkit.getCurrentTick() % 5 == 0) lookAfterDroppedBow();
    }

    private void bar(Player p) {
        if (over) return;
        if (!isAlive(p)) {
            texts.actionBar(p, "bar-dead");
        } else if (!weapons) {
            texts.actionBar(p, "spread", tag("seconds", Math.max(1, spreadLeft)));
        } else if (role(p) == Role.MURDERER) {
            Player nearest = secondsLeft <= s.hintSeconds() ? nearestTarget(p) : null;
            if (nearest == null) {
                texts.actionBar(p, "bar-murderer");
                return;
            }
            Location a = p.getLocation(), b = nearest.getLocation();
            texts.actionBar(p, "bar-hint", tag("arrow", Hint.arrow(b.getX() - a.getX(), b.getZ() - a.getZ(), a.getYaw())));
        } else if (p.getUniqueId().equals(sheriff)) {
            texts.actionBar(p, "bar-sheriff");
        } else {
            texts.actionBar(p, "bar-innocent", tag("have", gold.getOrDefault(p.getUniqueId(), 0)), tag("price", s.price()));
        }
    }

    private Player nearestTarget(Player from) {
        Player best = null;
        double nearest = Double.MAX_VALUE;
        for (Player p : tools.everyone()) {
            if (!isTarget(p) || !p.getWorld().equals(from.getWorld())) continue;
            double d = p.getLocation().distanceSquared(from.getLocation());
            if (d < nearest) {
                nearest = d;
                best = p;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ everything else that could hurt or tell

    /** Lava, drowning and the like. Players themselves never do damage: see onHit and onArrow. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p) || !match.isPlaying(p.getUniqueId())) return;
        if (over || !started || !isAlive(p) || e instanceof EntityDamageByEntityEvent by
                && by.getDamageSource().getCausingEntity() instanceof Player) {
            e.setCancelled(true);
        } else if (e.getFinalDamage() >= p.getHealth()) {
            e.setCancelled(true);
            accident(p);
        }
    }

    /** /kill and the like. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getPlayer();
        if (!match.isPlaying(p.getUniqueId())) return;
        e.setCancelled(true);
        tools.later(1, () -> accident(p));
    }

    private void accident(Player p) {
        die(p, null, How.ACCIDENT);
        check();
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrop(PlayerDropItemEvent e) {
        if (match.isPlaying(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    /** The other hand is always in view. */
    @EventHandler(priority = EventPriority.LOW)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (match.isPlaying(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAdvancement(PlayerAdvancementDoneEvent e) {
        if (match.isPlaying(e.getPlayer().getUniqueId())) e.message(null);
    }
}
