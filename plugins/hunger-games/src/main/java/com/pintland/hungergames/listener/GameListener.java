package com.pintland.hungergames.listener;

import com.pintland.hungergames.HungerGamesPlugin;
import com.pintland.hungergames.game.Game;
import com.pintland.hungergames.game.GameManager;
import org.bukkit.Location;
import org.bukkit.block.Chest;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.ThrownPotion;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.WorldUnloadEvent;

/**
 * Deaths, PvP, the countdown freeze and joins/quits. Every handler checks the round's roster first and
 * does nothing for anyone else. Citizens NPCs (entities with "NPC" metadata) are {@link NpcListener}'s job.
 */
public final class GameListener implements Listener {

    private final HungerGamesPlugin plugin;
    private final GameManager games;

    public GameListener(HungerGamesPlugin plugin, GameManager games) {
        this.plugin = plugin;
        this.games = games;
    }

    /** The active round, but only if the player is a real player on its roster. */
    private Game gameOf(Player p) {
        Game g = games.game();
        return g != null && g.isActive() && g.inRoster(p.getUniqueId()) ? g : null;
    }

    static boolean isNpc(Entity e) {
        return e.hasMetadata("NPC");
    }

    /** The player behind a hit: the attacker itself, or whoever shot or threw the projectile. */
    static Player attacker(Entity damager) {
        if (damager instanceof Player p) return isNpc(p) ? null : p;
        if (damager instanceof Projectile pr && pr.getShooter() instanceof Player p && !isNpc(p)) return p;
        return null;
    }

    // --- deaths and respawns

    // HIGHEST: runs after keep-inventory plugins (EssentialsX uses LOW), so eliminated players still drop items.
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent e) {
        games.onDeath(e);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent e) {
        games.onRespawn(e);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onJoin(PlayerJoinEvent e) {
        games.onJoin(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        games.onQuit(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent e) {
        games.onWorldChange(e.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void onWorldUnload(WorldUnloadEvent e) {
        Game g = games.game();
        if (g != null && e.getWorld().getUID().equals(g.worldId())) {
            plugin.getLogger().warning("Refused to unload '" + e.getWorld().getName()
                    + "' while a Hunger Games round uses it. Run /hg stop first.");
            e.setCancelled(true);
        }
    }

    /** A supply drop opened in a round the minigames hub runs (in our own rounds ProtectionListener sees it). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent e) {
        Game g = games.game();
        if (g != null && g.hosted() && e.getInventory().getHolder(false) instanceof Chest c) games.onChestOpened(g, c.getBlock());
    }

    // --- PvP

    /**
     * Roster players can only hurt each other, only while the round is live, and only while both are
     * alive. HIGHEST so a region plugin's "no PvP" doesn't stop the round (only roster-vs-roster hits
     * are let through; everything else keeps whatever other plugins decided).
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerHit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim) || isNpc(victim)) return;
        Player attacker = attacker(e.getDamager());
        if (attacker == null || attacker.equals(victim)) return;
        Game ga = gameOf(attacker), gv = gameOf(victim);
        if (ga == null && gv == null) return;
        boolean fight = ga != null && ga == gv && ga.state() == Game.State.RUNNING
                && ga.isAlive(attacker.getUniqueId()) && ga.isAlive(victim.getUniqueId());
        e.setCancelled(!fight);
    }

    /** The same rule for splash potions: they only affect roster players from roster players. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSplash(PotionSplashEvent e) {
        ThrownPotion potion = e.getPotion();
        Player thrower = potion.getShooter() instanceof Player p && !isNpc(p) ? p : null;
        Game gt = thrower == null ? null : gameOf(thrower);
        for (LivingEntity hit : e.getAffectedEntities()) {
            if (!(hit instanceof Player victim) || isNpc(victim) || victim.equals(thrower)) continue;
            Game gv = gameOf(victim);
            if (gt == null && gv == null) continue;
            boolean ok = gt != null && gt == gv && gt.state() == Game.State.RUNNING
                    && gt.isAlive(thrower.getUniqueId()) && gt.isAlive(victim.getUniqueId());
            if (!ok) e.setIntensity(victim, 0);
        }
    }

    /** No damage of any kind during the countdown or once the winner is shown. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p) || isNpc(p)) return;
        Game g = gameOf(p);
        if (g != null && g.state() != Game.State.RUNNING) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent e) {
        if (!(e.getEntity() instanceof Player p) || isNpc(p)) return;
        Game g = gameOf(p);
        if (g != null && g.state() != Game.State.RUNNING && e.getFoodLevel() < p.getFoodLevel()) e.setCancelled(true);
    }

    // --- countdown freeze and teleports

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Game g = gameOf(e.getPlayer());
        if (g == null || g.state() != Game.State.COUNTDOWN || !g.isAlive(e.getPlayer().getUniqueId())) return;
        Location from = e.getFrom(), to = e.getTo();
        // Falling is fine: someone placed above a slab or path would otherwise hang in the air and get kicked.
        if (from.getX() == to.getX() && from.getZ() == to.getZ() && to.getY() <= from.getY()) return;
        Location back = from.clone();
        back.setY(Math.min(from.getY(), to.getY()));
        back.setYaw(to.getYaw());
        back.setPitch(to.getPitch());
        e.setTo(back); // can look around, can't walk
    }

    /** How far another plugin may move a player: enough to push someone back a step, not to send them away. */
    private static final double NUDGE = 16;

    /** Living players can't be warped out mid-round, by a command or another plugin. Ender pearls still work. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        Game g = gameOf(e.getPlayer());
        if (g == null || g.hosted() || !g.isAlive(e.getPlayer().getUniqueId()) || g.state() == Game.State.ENDING) return;
        boolean away = !e.getFrom().getWorld().equals(e.getTo().getWorld())
                || e.getFrom().distanceSquared(e.getTo()) > NUDGE * NUDGE;
        if (e.getCause() == PlayerTeleportEvent.TeleportCause.COMMAND
                || e.getCause() == PlayerTeleportEvent.TeleportCause.PLUGIN && away) {
            e.setCancelled(true);
            games.warn(e.getPlayer(), "teleport-blocked");
        }
    }
}
