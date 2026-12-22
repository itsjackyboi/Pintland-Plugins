package com.pintland.minigameshub.rules;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/** EssentialsX's god mode and vanish, by reflection. Does nothing on servers without it. */
final class Essentials {

    private Essentials() {}

    private static Object user(Player p) throws ReflectiveOperationException {
        Plugin ess = Bukkit.getPluginManager().getPlugin("Essentials");
        if (ess == null || !ess.isEnabled()) return null;
        return ess.getClass().getMethod("getUser", Player.class).invoke(ess, p);
    }

    private static boolean read(Player p, String getter) {
        try {
            Object user = user(p);
            return user != null && (Boolean) user.getClass().getMethod(getter).invoke(user);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    private static void write(Player p, String getter, String setter, boolean on) {
        if (read(p, getter) == on) return;
        try {
            Object user = user(p);
            if (user != null) user.getClass().getMethod(setter, boolean.class).invoke(user, on);
        } catch (ReflectiveOperationException | RuntimeException e) {
            Bukkit.getLogger().warning("[PintlandMinigamesHub] Couldn't change an Essentials setting: " + e);
        }
    }

    static boolean god(Player p) {
        return read(p, "isGodModeEnabled");
    }

    static void god(Player p, boolean on) {
        write(p, "isGodModeEnabled", "setGodModeEnabled", on);
    }

    static boolean vanished(Player p) {
        return read(p, "isVanished");
    }

    static void vanished(Player p, boolean on) {
        write(p, "isVanished", "setVanished", on);
    }
}
