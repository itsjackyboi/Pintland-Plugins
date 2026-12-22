package com.pintland.hungergames.listener;

import com.pintland.hungergames.game.GameManager;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;

import java.util.List;
import java.util.Locale;

/**
 * Keeps roster players and NPCs apart from the moment a round is starting until everyone is home again.
 * Clicks, hits, arrows and potions never reach an NPC, and an NPC can't hurt a roster player. It all happens
 * at LOWEST, before Citizens passes a click on to the plugins behind it (conversations, shops, pickpocketing),
 * so none of those need to know about the game. The NPCs themselves are never changed, and players who
 * aren't on the roster can use them as always.
 */
public final class NpcListener implements Listener {

    private final GameManager games;

    public NpcListener(GameManager games) {
        this.games = games;
    }

    /** In a round of our own: the minigames hub does all this itself in the rounds it runs. */
    private boolean inRound(Player p) {
        return !GameListener.isNpc(p) && games.inRound(p.getUniqueId()) && !games.game().hosted();
    }

    // --- players to NPCs (and to each other: no pickpocketing or listening in on conversations mid-game)

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(PlayerInteractEntityEvent e) {
        refuse(e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClickAt(PlayerInteractAtEntityEvent e) {
        refuse(e);
    }

    private void refuse(PlayerInteractEntityEvent e) {
        Entity clicked = e.getRightClicked();
        boolean npc = GameListener.isNpc(clicked);
        if (!npc && !(clicked instanceof Player) || !inRound(e.getPlayer())) return;
        e.setCancelled(true);
        if (npc) games.warn(e.getPlayer(), "npc-blocked");
    }

    /** Before any damage exists: Citizens tells other plugins about a hit even if its damage is cancelled. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onAttack(PrePlayerAttackEntityEvent e) {
        if (GameListener.isNpc(e.getAttacked()) && inRound(e.getPlayer())) e.setCancelled(true);
    }

    /** Arrows, pearls and thrown potions fly straight through NPCs. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onProjectileHit(ProjectileHitEvent e) {
        if (e.getHitEntity() == null || !GameListener.isNpc(e.getHitEntity())) return;
        Player p = GameListener.attacker(e.getEntity());
        if (p != null && inRound(p)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSplash(PotionSplashEvent e) {
        Player p = GameListener.attacker(e.getEntity());
        if (p == null || !inRound(p)) return;
        for (LivingEntity hit : List.copyOf(e.getAffectedEntities())) {
            if (GameListener.isNpc(hit) || !(hit instanceof Player)) e.setIntensity(hit, 0);
        }
    }

    // --- NPCs to players (and sweeping swords to NPCs)

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageByEntityEvent e) {
        Entity source = e.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Entity shooter
                ? shooter : e.getDamager();
        boolean fromNpc = GameListener.isNpc(source) && e.getEntity() instanceof Player hurt && inRound(hurt);
        boolean toNpc = GameListener.isNpc(e.getEntity()) && source instanceof Player p && inRound(p);
        if (fromNpc || toNpc) e.setCancelled(true);
    }

    // --- commands

    /**
     * Only the commands in config.yml's allowedCommands work: others reach NPCs, shops, kits and warps. Any
     * alias or plugin: prefix of an allowed command works too.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        if (!inRound(e.getPlayer())) return;
        String label = e.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        Command command = Bukkit.getCommandMap().getCommand(label);
        for (String allowed : games.allowedCommands()) {
            if (allowed.equals(label) || command != null && command == Bukkit.getCommandMap().getCommand(allowed)) return;
        }
        e.setCancelled(true);
        games.warn(e.getPlayer(), "command-blocked");
    }
}
