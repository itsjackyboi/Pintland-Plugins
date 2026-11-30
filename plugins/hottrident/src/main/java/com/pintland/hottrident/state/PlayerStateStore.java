package com.pintland.hottrident.state;

import com.pintland.hottrident.HotTridentPlugin;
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
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Saves a player's full state to disk BEFORE they're touched, and restores it afterwards.
 * The file is only deleted after a successful restore, so a crash at any point leaves the
 * snapshot on disk and it is restored the next time the player joins.
 */
public final class PlayerStateStore {

    private final HotTridentPlugin plugin;
    private final File dir;

    public PlayerStateStore(HotTridentPlugin plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "snapshots");
        if (!dir.exists() && !dir.mkdirs()) plugin.getLogger().warning("Could not create " + dir);
    }

    private File file(UUID id) {
        return new File(dir, id + ".yml");
    }

    public boolean has(UUID id) {
        return file(id).isFile();
    }

    /** @return true if the snapshot was written to disk. Never overwrites an existing snapshot. */
    public boolean save(Player p) {
        File f = file(p.getUniqueId());
        if (f.isFile()) {
            // An older snapshot exists (crash before restore). Restore it first so nothing is lost.
            if (!restore(p, null, true)) return false;
        }
        try {
            YamlConfiguration y = new YamlConfiguration();
            y.set("name", p.getName());
            y.set("saved-at", System.currentTimeMillis());
            ItemStack[] contents = p.getInventory().getContents();
            for (int i = 0; i < contents.length; i++) if (contents[i] == null) contents[i] = ItemStack.empty();
            y.set("inventory", Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(contents)));
            y.set("gamemode", p.getGameMode().name());
            y.set("level", p.getLevel());
            y.set("exp", (double) p.getExp());
            y.set("total-exp", p.getTotalExperience());
            y.set("health", p.getHealth());
            y.set("food", p.getFoodLevel());
            y.set("saturation", (double) p.getSaturation());
            y.set("exhaustion", (double) p.getExhaustion());
            y.set("allow-flight", p.getAllowFlight());
            y.set("flying", p.isFlying());
            y.set("effects", new ArrayList<>(p.getActivePotionEffects()));
            Location l = p.getLocation();
            y.set("location.world", l.getWorld().getName());
            y.set("location.x", l.getX());
            y.set("location.y", l.getY());
            y.set("location.z", l.getZ());
            y.set("location.yaw", (double) l.getYaw());
            y.set("location.pitch", (double) l.getPitch());
            y.save(f);
            return true;
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save state of " + p.getName(), e);
            return false;
        }
    }

    /**
     * Restores everything. If {@code teleport} is true the player is sent to {@code override}
     * (or their saved location when override is null).
     */
    public boolean restore(Player p, Location override, boolean teleport) {
        File f = file(p.getUniqueId());
        if (!f.isFile()) return false;
        try {
            YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
            p.closeInventory();
            p.setItemOnCursor(null);

            String inv = y.getString("inventory");
            if (inv != null) {
                ItemStack[] items = ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(inv));
                p.getInventory().setContents(items);
            }

            GameMode gm = GameMode.SURVIVAL;
            try {
                gm = GameMode.valueOf(y.getString("gamemode", "SURVIVAL"));
            } catch (IllegalArgumentException ignored) {}
            p.setGameMode(gm);

            for (PotionEffect e : p.getActivePotionEffects()) p.removePotionEffect(e.getType());
            List<?> effects = y.getList("effects");
            if (effects != null) {
                for (Object o : effects) if (o instanceof PotionEffect pe) p.addPotionEffect(pe);
            }

            p.setLevel(y.getInt("level"));
            p.setExp((float) Math.max(0, Math.min(0.9999, y.getDouble("exp"))));
            p.setTotalExperience(y.getInt("total-exp"));
            AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
            double maxHealth = max == null ? 20.0 : max.getValue();
            p.setHealth(Math.max(0.5, Math.min(maxHealth, y.getDouble("health", 20))));
            p.setFoodLevel(y.getInt("food", 20));
            p.setSaturation((float) y.getDouble("saturation", 5));
            p.setExhaustion((float) y.getDouble("exhaustion", 0));
            p.setFireTicks(0);
            p.setFallDistance(0);
            boolean allowFlight = y.getBoolean("allow-flight") || gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR;
            p.setAllowFlight(allowFlight);
            if (allowFlight) p.setFlying(y.getBoolean("flying"));

            if (teleport) {
                Location target = override != null ? override : savedLocation(y);
                if (target != null) p.teleport(target);
            }
            p.updateInventory();

            if (!f.delete()) plugin.getLogger().warning("Could not delete snapshot " + f.getName());
            return true;
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Could not restore state of " + p.getName()
                    + " (snapshot kept at " + f.getPath() + ")", e);
            return false;
        }
    }

    private static Location savedLocation(YamlConfiguration y) {
        World w = Bukkit.getWorld(y.getString("location.world", ""));
        if (w == null) {
            w = Bukkit.getWorlds().getFirst();
            return w.getSpawnLocation();
        }
        return new Location(w, y.getDouble("location.x"), y.getDouble("location.y"), y.getDouble("location.z"),
                (float) y.getDouble("location.yaw"), (float) y.getDouble("location.pitch"));
    }
}
