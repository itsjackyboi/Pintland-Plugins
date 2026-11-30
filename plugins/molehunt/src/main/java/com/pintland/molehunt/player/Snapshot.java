package com.pintland.molehunt.player;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * Everything the game start changes on a player, written to disk before anything is changed.
 * The location is only used when a start is cancelled ({@code returnHome}); after a real game,
 * players stay where they are.
 */
public record Snapshot(
        byte[] items,
        String world, double x, double y, double z, float yaw, float pitch,
        GameMode gameMode,
        double health, int food, float saturation, float exhaustion,
        int level, float exp, int totalExp,
        int fireTicks, int air,
        List<PotionEffect> effects,
        String previousTeam,
        boolean returnHome) {

    public static Snapshot of(Player p, String previousTeam) {
        Location l = p.getLocation();
        return new Snapshot(
                ItemStack.serializeItemsAsBytes(p.getInventory().getContents()),
                l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch(),
                p.getGameMode(),
                p.getHealth(), p.getFoodLevel(), p.getSaturation(), p.getExhaustion(),
                p.getLevel(), p.getExp(), p.getTotalExperience(),
                p.getFireTicks(), p.getRemainingAir(),
                List.copyOf(p.getActivePotionEffects()),
                previousTeam,
                false);
    }

    public Snapshot withReturnHome() {
        return new Snapshot(items, world, x, y, z, yaw, pitch, gameMode, health, food, saturation, exhaustion,
                level, exp, totalExp, fireTicks, air, effects, previousTeam, true);
    }

    /** Gives back items, stats and gamemode. The caller makes sure the player is alive. */
    public void apply(Player p) {
        p.setGameMode(gameMode);
        if (returnHome) {
            p.leaveVehicle();
            World w = Bukkit.getWorld(world);
            p.teleport(w != null
                    ? new Location(w, x, y, z, yaw, pitch)
                    : Bukkit.getWorlds().getFirst().getSpawnLocation());
        }
        p.setFallDistance(0);

        p.setItemOnCursor(null);
        p.getInventory().setContents(ItemStack.deserializeItemsFromBytes(items));

        AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
        p.setHealth(Math.max(1, Math.min(health, max == null ? 20 : max.getValue())));
        p.setFoodLevel(food);
        p.setSaturation(saturation);
        p.setExhaustion(exhaustion);
        p.setTotalExperience(totalExp);
        p.setLevel(level);
        p.setExp(exp);
        p.setFireTicks(fireTicks);
        p.setRemainingAir(air);
        p.clearActivePotionEffects();
        p.addPotionEffects(effects);
    }

    void save(File file) throws IOException {
        YamlConfiguration y = new YamlConfiguration();
        y.set("items", Base64.getEncoder().encodeToString(items));
        y.set("world", world);
        y.set("x", x);
        y.set("y", this.y);
        y.set("z", z);
        y.set("yaw", yaw);
        y.set("pitch", pitch);
        y.set("gameMode", gameMode.name());
        y.set("health", health);
        y.set("food", food);
        y.set("saturation", saturation);
        y.set("exhaustion", exhaustion);
        y.set("level", level);
        y.set("exp", exp);
        y.set("totalExp", totalExp);
        y.set("fireTicks", fireTicks);
        y.set("air", air);
        y.set("effects", effects);
        y.set("previousTeam", previousTeam);
        y.set("returnHome", returnHome);
        y.save(file);
    }

    static Snapshot load(File file) {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        List<PotionEffect> effects = new ArrayList<>();
        for (Object o : y.getList("effects", List.of())) {
            if (o instanceof PotionEffect e) effects.add(e);
        }
        return new Snapshot(
                Base64.getDecoder().decode(y.getString("items", "")),
                y.getString("world", ""), y.getDouble("x"), y.getDouble("y"), y.getDouble("z"),
                (float) y.getDouble("yaw"), (float) y.getDouble("pitch"),
                GameMode.valueOf(y.getString("gameMode", "SURVIVAL")),
                y.getDouble("health", 20), y.getInt("food", 20),
                (float) y.getDouble("saturation", 5), (float) y.getDouble("exhaustion"),
                y.getInt("level"), (float) y.getDouble("exp"), y.getInt("totalExp"),
                y.getInt("fireTicks"), y.getInt("air", 300),
                effects,
                y.getString("previousTeam"),
                y.getBoolean("returnHome"));
    }
}
