package com.pintland.minigameshub.rules;

import io.papermc.paper.event.entity.EntityPushedByEntityAttackEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.command.Command;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.AreaEffectCloudApplyEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Keeps match players, bystanders and NPCs apart. Match players can only affect each other; bystanders can't touch
 * the match; NPCs are left out of it altogether. NPC clicks are stopped at LOWEST, before Citizens passes them on
 * to conversations, shops and pickpocketing, so none of those need to know a match is on.
 */
final class PlayerGuard implements Listener {

    private final Rules rules;

    PlayerGuard(Rules rules) {
        this.rules = rules;
    }

    private boolean in(Entity e) {
        return e instanceof Player p && rules.of(p) != null;
    }

    private static boolean realPlayer(Entity e) {
        return e instanceof Player && !Who.npc(e);
    }

    /** May {@code source} do something to {@code target}? Only looks at pairs a match has something to do with. */
    private boolean apart(Entity source, Entity target) {
        RuleSet s = rules.set();
        if (s == null || source == null || source.equals(target)) return false;
        boolean si = in(source), ti = in(target);
        if (si && ti) return false;
        boolean sourceOurs = si || rules.changes().isTracked(source.getUniqueId());
        if (sourceOurs && (realPlayer(target) || Who.npc(target))) return !ti;         // match -> bystander or NPC
        if (ti && (realPlayer(source) || Who.npc(source))) return true;                // bystander or NPC -> match
        if (si && s.town) return !rules.changes().isTracked(target.getUniqueId());     // the town's animals, stands...
        return si && !s.build && !(target instanceof org.bukkit.entity.Mob) && !rules.changes().isTracked(target.getUniqueId());
    }

    // ------------------------------------------------------------------ clicks

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(PlayerInteractEntityEvent e) {
        click(e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClickAt(PlayerInteractAtEntityEvent e) {
        click(e);
    }

    private void click(PlayerInteractEntityEvent e) {
        Player p = e.getPlayer();
        Entity target = e.getRightClicked();
        RuleSet s = rules.of(p);
        if (s == null) {
            // Bystanders: hands off match players and whatever the match put down.
            if (rules.set() != null && (in(target) || rules.changes().isTracked(target.getUniqueId()))) e.setCancelled(true);
            return;
        }
        if (Who.npc(target)) {
            e.setCancelled(true);
            rules.warn(p, "npc-blocked");
        } else if (target instanceof Player) {
            if (!in(target)) e.setCancelled(true);
        } else if (!s.build && !rules.changes().isTracked(target.getUniqueId())) {
            e.setCancelled(true); // frames, stands, boats, horses, storage minecarts
        }
    }

    /** Before any damage exists: Citizens tells other plugins about a hit even if its damage is cancelled. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onAttack(PrePlayerAttackEntityEvent e) {
        if (apart(e.getPlayer(), e.getAttacked())) e.setCancelled(true);
    }

    // ------------------------------------------------------------------ hits, arrows, potions

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamageEarly(EntityDamageByEntityEvent e) {
        if (rules.set() == null) return;
        if (apart(Who.source(e), e.getEntity()) || apart(e.getDamager(), e.getEntity())) e.setCancelled(true);
    }

    /**
     * HIGH, after region plugins: fights inside the match go through even where the region says no PvP. A game
     * that wants fewer fights cancels at HIGHEST.
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onDamage(EntityDamageByEntityEvent e) {
        RuleSet s = rules.set();
        if (s == null) return;
        Entity source = Who.source(e), victim = e.getEntity();
        if (apart(source, victim) || apart(e.getDamager(), victim)) {
            e.setCancelled(true);
        } else if (in(source) && in(victim) && !source.equals(victim)) {
            e.setCancelled(!s.live || !s.pvp);
        } else if (realPlayer(source) && realPlayer(victim) && !source.equals(victim)
                && rules.changes().pvpIsOurs(victim.getWorld())) {
            e.setCancelled(true); // PvP is only on in this world for the match
        }
    }

    /** Nobody is hurt before play has begun, or once it's over. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAnyDamage(EntityDamageEvent e) {
        RuleSet s = rules.set();
        if (s != null && !s.live && in(e.getEntity()) && e.getCause() != EntityDamageEvent.DamageCause.KILL) {
            e.setCancelled(true);
        }
    }

    /** Arrows, pearls and potions fly straight through anyone they have nothing to do with. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onProjectile(ProjectileHitEvent e) {
        if (e.getHitEntity() != null && apart(Who.source(e.getEntity()), e.getHitEntity())) e.setCancelled(true);
    }

    /** Before region plugins look: they'd tell the thrower off for a bystander who isn't touched anyway. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onSplash(PotionSplashEvent e) {
        if (rules.set() == null) return;
        Entity source = Who.source(e.getEntity());
        for (LivingEntity hit : new ArrayList<>(e.getAffectedEntities())) if (apart(source, hit)) e.setIntensity(hit, 0);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCloud(AreaEffectCloudApplyEvent e) {
        if (rules.set() == null) return;
        Entity source = Who.source(e.getEntity());
        e.getAffectedEntities().removeIf(hit -> apart(source, hit) || apart(e.getEntity(), hit));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPush(EntityPushedByEntityAttackEvent e) {
        if (rules.set() != null && apart(Who.source(e.getPushedBy()), e.getEntity())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFish(PlayerFishEvent e) {
        if (e.getCaught() != null) stop(e, e.getPlayer(), e.getCaught());
    }

    private void stop(Cancellable e, Entity source, Entity target) {
        if (apart(source, target)) e.setCancelled(true);
    }

    // ------------------------------------------------------------------ commands and powers

    /** Everything not on the list is refused: shops, kits, warps, selling, and commands other plugins add later. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        RuleSet s = rules.of(e.getPlayer());
        if (s == null) return;
        String label = e.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        Command command = Bukkit.getCommandMap().getCommand(label);
        if (command != null && command == Bukkit.getCommandMap().getCommand("pintlandminigameshub:minigames")) return;
        List<String> allowed = new ArrayList<>(rules.plugin().settings().allowedCommands());
        try {
            allowed.addAll(s.game.commands());
        } catch (Throwable t) {
            rules.plugin().getLogger().warning("Couldn't ask the game for its commands: " + t);
        }
        for (String a : allowed) {
            if (a.equalsIgnoreCase(label) || command != null && command == Bukkit.getCommandMap().getCommand(a)) return;
        }
        e.setCancelled(true);
        rules.plugin().settings().messages().send(e.getPlayer(), "command-blocked");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onGameMode(PlayerGameModeChangeEvent e) {
        RuleSet s = rules.of(e.getPlayer());
        if (s != null && e.getNewGameMode() == GameMode.CREATIVE) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFly(PlayerToggleFlightEvent e) {
        RuleSet s = rules.of(e.getPlayer());
        if (s == null || !e.isFlying() || e.getPlayer().getGameMode() == GameMode.SPECTATOR) return;
        e.setCancelled(true);
        e.getPlayer().setAllowFlight(false);
    }

    // ------------------------------------------------------------------ coming back

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        later(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent e) {
        later(e.getPlayer());
    }

    private void later(Player p) {
        if (!rules.hasSave(p.getUniqueId()) || rules.playing(p.getUniqueId())) return;
        Bukkit.getScheduler().runTask(rules.plugin(), () -> {
            if (p.isOnline() && !p.isDead()) {
                p.setWorldBorder(null);
                rules.giveBack(p);
            }
        });
    }
}
