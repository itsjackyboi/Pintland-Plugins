package com.pintland.minigameshub.rules;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.lang.reflect.Method;
import java.util.logging.Level;

/**
 * A town is only the scenery of a match, so a region's "no PvP" never counts between two match players. WorldGuard asks
 * other plugins before it stops a fight (DisallowedPVPEvent, by reflection as in WorldGuardRegions); cancelling that
 * lets the fight, arrow or potion through and keeps "you can't PvP here" off the screen. Whether they can really be
 * hurt right now is up to {@link PlayerGuard}, and everyone outside the match keeps the region's own rules.
 */
final class PvpOverride implements Listener {

    static void register(Rules rules) {
        if (!Bukkit.getPluginManager().isPluginEnabled("WorldGuard")) return;
        try {
            Class<? extends Event> type = Class.forName("com.sk89q.worldguard.bukkit.protection.events.DisallowedPVPEvent")
                    .asSubclass(Event.class);
            Method attacker = type.getMethod("getAttacker"), defender = type.getMethod("getDefender");
            Bukkit.getPluginManager().registerEvent(type, new PvpOverride(), EventPriority.HIGHEST, (l, e) -> {
                if (rules.set() == null || !type.isInstance(e)) return;
                try {
                    if (rules.of((Player) attacker.invoke(e)) != null && rules.of((Player) defender.invoke(e)) != null) {
                        ((Cancellable) e).setCancelled(true);
                    }
                } catch (ReflectiveOperationException x) {
                    throw new IllegalStateException(x);
                }
            }, rules.plugin());
        } catch (ReflectiveOperationException | LinkageError e) {
            rules.plugin().getLogger().log(Level.WARNING, "Can't hide WorldGuard's PvP message. Fights in a match still work", e);
        }
    }
}
