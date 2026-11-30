package com.pintland.horror.module;

import com.pintland.horror.HorrorPlugin;
import com.pintland.horror.effects.ScreenImages;
import com.pintland.horror.session.HorrorSession;
import com.pintland.horror.session.SurvivorCaughtEvent;
import com.pintland.horror.util.Sounds;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * Killer hits. Each hit takes a fixed share of max health (a third, by default) with knockback.
 * A survivor is caught when a hit would take their health to zero; there is no hit counter, so
 * health they regain in between (or lose elsewhere) counts.
 *
 * <p>On a catch the hit is cancelled (nobody dies in vanilla terms), the catch scare plays, and
 * then the after-catch action runs: spectator by default, or nothing if the existing game handles
 * eliminations itself.
 */
public final class CatchModule extends ListenerModule {

    private final Sounds sounds;
    private final ScreenImages screen;
    private final Map<UUID, Long> lastHit = new HashMap<>();
    private final Map<UUID, Long> lastCatch = new HashMap<>();
    private final Set<UUID> frozen = new HashSet<>();

    public CatchModule(HorrorPlugin plugin, Sounds sounds, ScreenImages screen) {
        super(plugin);
        this.sounds = sounds;
        this.screen = screen;
    }

    @Override
    public String key() {
        return "catch";
    }

    @Override
    protected void onStop() {
        for (UUID id : frozen) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                unfreeze(p);
            }
        }
        frozen.clear();
        lastHit.clear();
        lastCatch.clear();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim) || !(event.getDamager() instanceof Player killer)) {
            return;
        }
        HorrorSession session = plugin.session();
        if (!plugin.roster().isSurvivor(victim.getUniqueId()) || !plugin.roster().isKiller(killer.getUniqueId())) {
            return;
        }
        if (event.getCause() != DamageCause.ENTITY_ATTACK && event.getCause() != DamageCause.ENTITY_SWEEP_ATTACK) {
            return;
        }
        event.setCancelled(true);
        if (session.isCaught(victim.getUniqueId()) || session.isEnding()) {
            return;
        }
        killerHit(victim, killer);
    }

    private void killerHit(Player victim, Player killer) {
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("killer");
        long now = System.currentTimeMillis();
        Long last = lastHit.get(victim.getUniqueId());
        if (last != null && now - last < c.getLong("hit-cooldown-ms", 600)) {
            return;
        }
        lastHit.put(victim.getUniqueId(), now);

        AttributeInstance max = victim.getAttribute(Attribute.MAX_HEALTH);
        double maxHealth = max == null ? 20 : max.getValue();
        double health = victim.getHealth() - maxHealth * c.getDouble("hit-damage-fraction-of-max", 0.334);
        // Caught at zero. The tiny margin stops rounding (3 x 6.68 of 20) from leaving a sliver of health.
        if (health <= 1e-6) {
            caught(victim, killer);
            return;
        }
        victim.setHealth(health);
        hitFeel(victim, killer.getLocation());
    }

    /** The feel of a killer hit without the damage: hurt flash, knockback away from `from`, hit sound. */
    public void hitFeel(Player victim, Location from) {
        victim.playHurtAnimation(0);
        double strength = plugin.getConfig().getDouble("killer.knockback", 0.6);
        victim.knockback(strength, from.getX() - victim.getX(), from.getZ() - victim.getZ());
        sounds.playAt(victim, victim.getLocation(), "killer-hit", 1.0, 1.0);
    }

    private void caught(Player victim, Player killer) {
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("catch");
        long now = System.currentTimeMillis();
        Long last = lastCatch.get(victim.getUniqueId());
        if (last != null && now - last < c.getLong("cooldown-ms", 5000)) {
            return;
        }
        lastCatch.put(victim.getUniqueId(), now);

        Location at = victim.getLocation();
        plugin.session().markCaught(victim.getUniqueId());
        victim.updateCommands();
        Bukkit.getPluginManager().callEvent(new SurvivorCaughtEvent(victim, killer, at));

        // 1-4. Full-volume scare sound, full-screen frames and a brief freeze for the victim...
        playScare(victim);
        // ...and a quieter scare sound for survivors nearby.
        double radius = c.getDouble("nearby-radius", 16);
        for (Player other : plugin.session().livingSurvivors()) {
            if (other.getWorld().equals(at.getWorld()) && other.getLocation().distanceSquared(at) <= radius * radius) {
                sounds.playAt(other, at, "catch-scare", c.getDouble("nearby-volume", 0.4), 1.0);
            }
        }
        frozen.add(victim.getUniqueId());
        later(c.getInt("sequence-ticks", 40), () -> afterCatch(victim.getUniqueId()));
    }

    /**
     * The victim's side of the catch scare: full-volume scare sound, the full-screen image swapping
     * between frames for motion, and a brief Slowness + Blindness freeze (which wears off by itself).
     */
    public void playScare(Player victim) {
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("catch");
        sounds.playSelf(victim, "catch-scare", 1.0, 1.0);
        List<String> frames = new ArrayList<>();
        for (String hex : c.getStringList("frames")) {
            String g = ScreenImages.glyph(hex);
            if (g != null) {
                frames.add(g);
            }
        }
        screen.animate(victim, frames, c.getInt("frame-interval-ticks", 3), c.getInt("frames-ticks", 30));
        int freeze = c.getInt("freeze-ticks", 40);
        victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, freeze, c.getInt("freeze-slowness-amplifier", 6), false, false, false));
        victim.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, freeze, 0, false, false, false));
    }

    private void afterCatch(UUID id) {
        frozen.remove(id);
        Player victim = Bukkit.getPlayer(id);
        if (victim != null) {
            unfreeze(victim);
            String action = plugin.getConfig().getString("catch.after-catch", "spectator").toLowerCase(Locale.ROOT);
            if (action.equals("spectator")) {
                victim.setGameMode(GameMode.SPECTATOR);
            }
            victim.updateCommands();
        }
        plugin.session().checkLoss();
    }

    private static void unfreeze(Player p) {
        p.removePotionEffect(PotionEffectType.SLOWNESS);
        p.removePotionEffect(PotionEffectType.BLINDNESS);
    }
}
