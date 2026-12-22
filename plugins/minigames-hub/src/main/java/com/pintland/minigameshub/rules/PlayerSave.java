package com.pintland.minigameshub.rules;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Everything a match changes on a player, one file each in plugins/PintlandMinigamesHub/players. The file is written
 * before anything is changed and only deleted once the player has it all back, so nobody loses a thing to a
 * crash or a disconnect.
 */
final class PlayerSave {

    private final Path dir;

    PlayerSave(File dataFolder) throws IOException {
        dir = dataFolder.toPath().resolve("players");
        Files.createDirectories(dir);
    }

    private Path file(UUID id) {
        return dir.resolve(id + ".yml");
    }

    boolean has(UUID id) {
        return Files.isRegularFile(file(id));
    }

    /** @param home where the player is sent when they get everything back */
    void save(Player p, Location home) throws IOException {
        YamlConfiguration y = new YamlConfiguration();
        y.set("name", p.getName());
        ItemStack[] items = p.getInventory().getContents();
        for (int i = 0; i < items.length; i++) if (items[i] == null) items[i] = ItemStack.empty();
        y.set("items", Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(items)));
        ItemStack cursor = p.getItemOnCursor();
        if (!cursor.isEmpty()) y.set("cursor", Base64.getEncoder().encodeToString(cursor.serializeAsBytes()));
        location(y, "home", home);
        Location bed = p.getRespawnLocation(false);
        if (bed != null && bed.getWorld() != null) location(y, "respawn", bed);
        y.set("game-mode", p.getGameMode().name());
        y.set("may-fly", p.getAllowFlight());
        y.set("flying", p.isFlying());
        y.set("walk-speed", (double) p.getWalkSpeed());
        y.set("fly-speed", (double) p.getFlySpeed());
        y.set("invulnerable", p.isInvulnerable());
        y.set("glowing", p.isGlowing());
        y.set("god", Essentials.god(p));
        y.set("vanished", Essentials.vanished(p));
        y.set("attributes", attributes(p));
        y.set("health", p.getHealth());
        y.set("absorption", p.getAbsorptionAmount());
        y.set("food", p.getFoodLevel());
        y.set("saturation", (double) p.getSaturation());
        y.set("exhaustion", (double) p.getExhaustion());
        y.set("level", p.getLevel());
        y.set("exp", (double) p.getExp());
        y.set("total-exp", p.getTotalExperience());
        y.set("fire", p.getFireTicks());
        y.set("freeze", p.getFreezeTicks());
        y.set("air", p.getRemainingAir());
        Team team = Bukkit.getScoreboardManager().getMainScoreboard().getEntryTeam(p.getName());
        y.set("team", team == null ? "" : team.getName());
        y.set("effects", List.copyOf(p.getActivePotionEffects()));
        Path tmp = dir.resolve(p.getUniqueId() + ".tmp");
        Files.writeString(tmp, y.saveToString(), StandardCharsets.UTF_8);
        Files.move(tmp, file(p.getUniqueId()), StandardCopyOption.REPLACE_EXISTING);
    }

    /** A clean slate for the match: nothing carried, survival, full health, no powers. */
    static void clear(Player p) {
        p.closeInventory();
        p.leaveVehicle();
        p.eject();
        p.setItemOnCursor(null);
        p.getInventory().clear();
        p.setGameMode(GameMode.SURVIVAL);
        p.setAllowFlight(false);
        p.setFlying(false);
        p.setGliding(false);
        p.setWalkSpeed(0.2f);
        p.setFlySpeed(0.1f);
        p.setInvulnerable(false);
        p.setGlowing(false);
        Essentials.god(p, false);
        Essentials.vanished(p, false);
        p.clearActivePotionEffects();
        AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
        if (max != null) max.setBaseValue(max.getDefaultValue());
        p.setAbsorptionAmount(0);
        p.setHealth(max == null ? 20 : max.getValue());
        p.setFoodLevel(20);
        p.setSaturation(5);
        p.setExhaustion(0);
        p.setLevel(0);
        p.setExp(0);
        p.setTotalExperience(0);
        p.setFireTicks(0);
        p.setFreezeTicks(0);
        p.setFallDistance(0);
        p.setRemainingAir(p.getMaximumAir());
        p.setArrowsInBody(0);
    }

    /** Gives everything back and sends the player home. They must be alive. */
    void restore(Player p) throws IOException {
        Path file = file(p.getUniqueId());
        YamlConfiguration y = YamlConfiguration.loadConfiguration(Files.newBufferedReader(file, StandardCharsets.UTF_8));
        // Read the items first: if the file can't be read, nothing on the player has been touched yet.
        ItemStack[] items = ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(y.getString("items", "")));
        ItemStack cursor = y.isString("cursor")
                ? ItemStack.deserializeBytes(Base64.getDecoder().decode(y.getString("cursor", ""))) : null;

        clear(p);
        Location home = location(y, "home");
        p.teleport(home != null ? home : Bukkit.getWorlds().getFirst().getSpawnLocation());
        Location bed = location(y, "respawn");
        Location bedNow = p.getRespawnLocation(false);
        if (bed == null ? bedNow != null : !bed.equals(bedNow)) p.setRespawnLocation(bed, true);

        p.setGameMode(GameMode.valueOf(y.getString("game-mode", "SURVIVAL")));
        boolean mayFly = y.getBoolean("may-fly");
        p.setAllowFlight(mayFly);
        p.setFlying(mayFly && y.getBoolean("flying"));
        p.setWalkSpeed((float) y.getDouble("walk-speed", 0.2));
        p.setFlySpeed((float) y.getDouble("fly-speed", 0.1));
        p.setInvulnerable(y.getBoolean("invulnerable"));
        p.setGlowing(y.getBoolean("glowing"));
        if (y.getBoolean("god")) Essentials.god(p, true);
        if (y.getBoolean("vanished")) Essentials.vanished(p, true);

        p.getInventory().setContents(items);
        if (cursor != null) p.getInventory().addItem(cursor).values().forEach(left -> p.getWorld().dropItem(p.getLocation(), left));

        for (Object o : y.getList("effects", List.of())) if (o instanceof PotionEffect e) p.addPotionEffect(e);
        AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
        if (y.isList("attributes")) restoreAttributes(p, y.getMapList("attributes"));
        else if (max != null) max.setBaseValue(y.getDouble("max-health", max.getDefaultValue())); // saved before 2.1.0
        p.setHealth(Math.max(1, Math.min(y.getDouble("health", 20), max == null ? 20 : max.getValue())));
        try {
            p.setAbsorptionAmount(y.getDouble("absorption"));
        } catch (IllegalArgumentException ignored) {
            // came from an effect or armour that has since changed
        }
        p.setFoodLevel(y.getInt("food", 20));
        p.setSaturation((float) y.getDouble("saturation", 5));
        p.setExhaustion((float) y.getDouble("exhaustion"));
        p.setTotalExperience(y.getInt("total-exp"));
        p.setLevel(y.getInt("level"));
        p.setExp((float) Math.max(0, Math.min(1, y.getDouble("exp"))));
        p.setFireTicks(y.getInt("fire"));
        p.setFreezeTicks(y.getInt("freeze"));
        p.setRemainingAir(y.getInt("air", 300));
        team(p.getName(), y.getString("team"));
        p.updateInventory();
        // Write the player's own file before letting go of ours: a crash in between must not lose anything.
        p.saveData();
        Files.delete(file);
    }

    /** The base value of every attribute, and the names of the modifiers on it. */
    private static List<Map<String, Object>> attributes(Player p) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Attribute a : Registry.ATTRIBUTE) {
            AttributeInstance now = p.getAttribute(a);
            if (now == null) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", a.getKey().toString());
            m.put("base", now.getBaseValue());
            m.put("modifiers", now.getModifiers().stream().map(x -> x.getKey().toString()).toList());
            out.add(m);
        }
        return out;
    }

    private static void restoreAttributes(Player p, List<Map<?, ?>> saved) {
        Map<String, Map<?, ?>> byId = new HashMap<>();
        for (Map<?, ?> m : saved) byId.put(String.valueOf(m.get("id")), m);
        for (Attribute a : Registry.ATTRIBUTE) {
            AttributeInstance now = p.getAttribute(a);
            Map<?, ?> before = byId.get(a.getKey().toString());
            if (now == null || before == null) continue;
            if (before.get("base") instanceof Number base && base.doubleValue() != now.getBaseValue()) now.setBaseValue(base.doubleValue());
            List<?> had = before.get("modifiers") instanceof List<?> l ? l : List.of();
            for (AttributeModifier m : List.copyOf(now.getModifiers())) {
                if (!had.contains(m.getKey().toString()) && !vanilla(m.getKey())) now.removeModifier(m);
            }
        }
    }

    /**
     * Modifiers Minecraft itself adds and removes: for worn and held items, effects, sprinting, sneaking, powder snow and creative
     * mode. It only does so when something changes, so taking one away here could leave armour that doesn't protect.
     */
    private static boolean vanilla(NamespacedKey key) {
        String k = key.getKey();
        return key.getNamespace().equals(NamespacedKey.MINECRAFT) && (k.equals("sprinting") || k.equals("powder_snow")
                || k.startsWith("armor.") || k.startsWith("base_attack_") || k.startsWith("enchantment.")
                || k.startsWith("effect.") || k.startsWith("creative_mode_") || k.startsWith("waypoint_transmit_range_"));
    }

    /** Back into the scoreboard team they were in, or out of any. {@code name} is null in a save without one. */
    private static void team(String player, String name) {
        if (name == null) return;
        Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
        Team now = board.getEntryTeam(player);
        if (now != null && !now.getName().equals(name)) now.removeEntry(player);
        Team before = name.isEmpty() ? null : board.getTeam(name);
        if (before != null) before.addEntry(player);
    }

    private static void location(YamlConfiguration y, String key, Location l) {
        y.set(key + ".world", l.getWorld().getName());
        y.set(key + ".x", l.getX());
        y.set(key + ".y", l.getY());
        y.set(key + ".z", l.getZ());
        y.set(key + ".yaw", (double) l.getYaw());
        y.set(key + ".pitch", (double) l.getPitch());
    }

    private static Location location(YamlConfiguration y, String key) {
        World w = Bukkit.getWorld(y.getString(key + ".world", ""));
        return w == null ? null : new Location(w, y.getDouble(key + ".x"), y.getDouble(key + ".y"), y.getDouble(key + ".z"),
                (float) y.getDouble(key + ".yaw"), (float) y.getDouble(key + ".pitch"));
    }
}
