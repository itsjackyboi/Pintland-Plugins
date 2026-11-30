package com.pintland.horror.module;

import com.pintland.horror.HorrorPlugin;
import com.pintland.horror.killer.KillerSpeed;
import com.pintland.horror.roster.Role;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * Killer rules, the same for every killer: slow (walk speed 0.7 on Essentials' /speed scale by
 * default, no potion effect) and unable to sprint, with the food bar locked at 6, the level at
 * which vanilla stops sprinting.
 *
 * <p>Effects are re-applied every reapply-ticks, so they survive deaths, milk and rejoins, and are
 * applied with particles and icons hidden so nobody can spot a killer by their potion swirls.
 *
 * <p>Killers learn their role from one private actionbar when effects go on (or when they join or
 * are tagged mid-run). Tagging before /horror on is completely silent.
 */
public final class KillerModule extends ListenerModule {

    /** Food level each killer had before we started locking it, restored on stop. */
    private final Map<UUID, Integer> savedFood = new HashMap<>();
    /** The old class selector item's tag; leftovers from earlier versions are removed on join. */
    private final NamespacedKey oldSelector;

    public KillerModule(HorrorPlugin plugin) {
        super(plugin);
        this.oldSelector = new NamespacedKey(plugin, "class_selector");
    }

    @Override
    public String key() {
        return "killer-rules";
    }

    @Override
    protected void onStart() {
        every(plugin.getConfig().getInt("killer.reapply-ticks", 20), this::apply);
        apply();
        // Not tellRole: the manager marks this module running only after onStart returns.
        for (Player p : plugin.roster().online(Role.KILLER)) {
            sendRole(p);
        }
    }

    @Override
    protected void onStop() {
        for (UUID id : Map.copyOf(savedFood).keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                release(p);
            }
        }
        savedFood.clear();
    }

    /** The private "you are the killer" actionbar, unless it is turned off or blank. */
    public void tellRole(Player p) {
        if (plugin.modules().isRunning(key())) {
            sendRole(p);
        }
    }

    private void sendRole(Player p) {
        if (plugin.getConfig().getBoolean("roster.killer-role-actionbar", true)) {
            plugin.messages().actionBar(p, "killer.role-actionbar");
        }
    }

    private void apply() {
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("killer");
        int duration = c.getInt("reapply-ticks", 20) * 2 + 10;
        int speed = c.getInt("speed-amplifier", -1);
        int slow = c.getInt("slowness-amplifier", -1);
        int food = c.getInt("food-level", 6);
        double walk = c.getDouble("walk-speed", 0.7);
        for (Player p : plugin.roster().online(Role.KILLER)) {
            savedFood.putIfAbsent(p.getUniqueId(), p.getFoodLevel());
            if (walk >= 0) {
                plugin.killerSpeed().apply(p, KillerSpeed.fromEssentialsScale(walk));
            }
            if (speed >= 0) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, duration, speed, true, false, false));
            }
            if (slow >= 0) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, duration, slow, true, false, false));
            }
            if (food >= 0) {
                p.setFoodLevel(food);
                p.setSaturation(c.getBoolean("unlimited-sprint", false) ? 20f : 0f);
            }
        }
        // Anyone we were changing who is no longer a killer gets their state back.
        for (UUID id : Map.copyOf(savedFood).keySet()) {
            if (!plugin.roster().isKiller(id)) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) {
                    release(p);
                }
                savedFood.remove(id);
            }
        }
    }

    private void release(Player p) {
        PotionEffect speed = p.getPotionEffect(PotionEffectType.SPEED);
        if (speed != null && speed.isAmbient() && !speed.hasParticles()) {
            p.removePotionEffect(PotionEffectType.SPEED);
        }
        PotionEffect slow = p.getPotionEffect(PotionEffectType.SLOWNESS);
        if (slow != null && slow.isAmbient() && !slow.hasParticles()) {
            p.removePotionEffect(PotionEffectType.SLOWNESS);
        }
        Integer food = savedFood.get(p.getUniqueId());
        if (food != null) {
            p.setFoodLevel(food);
        }
        plugin.killerSpeed().release(p);
    }

    /** Vanilla hunger and regen must not move a locked food bar. */
    @EventHandler(ignoreCancelled = true)
    public void onFood(FoodLevelChangeEvent event) {
        if (event.getEntity() instanceof Player p && plugin.roster().isKiller(p.getUniqueId())
                && plugin.getConfig().getInt("killer.food-level", 6) >= 0) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        stripOldSelector(p);
        if (plugin.roster().isKiller(p.getUniqueId())) {
            later(20, () -> {
                if (p.isOnline()) {
                    tellRole(p);
                }
            });
        }
    }

    private void stripOldSelector(Player p) {
        PlayerInventory inv = p.getInventory();
        ItemStack[] contents = inv.getContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (item != null && item.hasItemMeta()
                    && item.getItemMeta().getPersistentDataContainer().has(oldSelector, PersistentDataType.BYTE)) {
                inv.setItem(i, null);
            }
        }
    }
}
