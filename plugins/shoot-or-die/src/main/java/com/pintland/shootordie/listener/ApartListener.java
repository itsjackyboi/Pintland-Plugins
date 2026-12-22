package com.pintland.shootordie.listener;

import com.pintland.shootordie.ShootOrDiePlugin;
import com.pintland.shootordie.game.Match;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;

import java.util.Locale;

/**
 * In a game of our own, players can't use NPCs or start impersonating one. In games the minigames hub runs, the hub
 * does this. Runs first, so the plugins behind an NPC never hear of the click.
 */
public final class ApartListener implements Listener {

    private final ShootOrDiePlugin plugin;

    public ApartListener(ShootOrDiePlugin plugin) {
        this.plugin = plugin;
    }

    private boolean playing(Player p) {
        Match m = plugin.arenas().matchOf(p);
        return m != null && !m.hosted();
    }

    private static boolean npc(Entity e) {
        return e.hasMetadata("NPC");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(PlayerInteractEntityEvent e) {
        if (npc(e.getRightClicked()) && playing(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClickAt(PlayerInteractAtEntityEvent e) {
        if (npc(e.getRightClicked()) && playing(e.getPlayer())) e.setCancelled(true);
    }

    /** Before any damage exists: Citizens tells other plugins about a hit even if its damage is cancelled. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onAttack(PrePlayerAttackEntityEvent e) {
        if (npc(e.getAttacked()) && playing(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Command impersonate = Bukkit.getCommandMap().getCommand("impersonate");
        if (impersonate == null || !playing(e.getPlayer())) return;
        String label = e.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        if (Bukkit.getCommandMap().getCommand(label) != impersonate) return;
        e.setCancelled(true);
        e.getPlayer().sendMessage(Component.text("You can't do that during a game.", NamedTextColor.RED));
    }
}
