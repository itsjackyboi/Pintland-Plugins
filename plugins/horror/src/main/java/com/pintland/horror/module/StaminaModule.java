package com.pintland.horror.module;

import com.pintland.horror.HorrorPlugin;
import com.pintland.horror.roster.RosterEntry;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.entity.FoodLevelChangeEvent;

/**
 * Sprint stamina, tracked by the plugin and shown on the XP bar (sent to the client only, so the
 * player's real experience is untouched). At zero the food bar drops to 6, which is where vanilla
 * stops sprinting, and comes back once stamina recovers past a threshold.
 *
 * <p>Killers only use it when killer.stamina is true; by default they cannot sprint at all.
 */
public final class StaminaModule extends ListenerModule {

    private static final int PERIOD = 2;

    private final Map<UUID, Double> stamina = new HashMap<>();
    /** Real food level of each exhausted player, restored when they recover. */
    private final Map<UUID, Integer> exhausted = new HashMap<>();

    public StaminaModule(HorrorPlugin plugin) {
        super(plugin);
    }

    @Override
    public String key() {
        return "stamina";
    }

    @Override
    protected void onStart() {
        every(PERIOD, this::tick);
    }

    @Override
    protected void onStop() {
        for (UUID id : stamina.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                release(p);
            }
        }
        stamina.clear();
        exhausted.clear();
    }

    private boolean applies(Player p) {
        RosterEntry e = plugin.roster().get(p.getUniqueId());
        if (e == null || plugin.session().isCaught(p.getUniqueId()) || p.getGameMode() == GameMode.SPECTATOR
                || p.getGameMode() == GameMode.CREATIVE) {
            return false;
        }
        if (!e.isKiller()) {
            return true;
        }
        return plugin.getConfig().getBoolean("killer.stamina", false);
    }

    private void tick() {
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("stamina");
        double max = c.getDouble("max", 100);
        double dt = PERIOD / 20.0;
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            if (!applies(p)) {
                if (stamina.remove(id) != null) {
                    release(p);
                }
                continue;
            }
            double s = stamina.getOrDefault(id, max);
            s = p.isSprinting() ? s - c.getDouble("drain-per-second", 12) * dt : s + c.getDouble("regen-per-second", 8) * dt;
            s = Math.max(0, Math.min(max, s));
            stamina.put(id, s);

            if (s <= 0 && !exhausted.containsKey(id)) {
                exhausted.put(id, p.getFoodLevel());
                p.setFoodLevel(Math.min(p.getFoodLevel(), 6));
                p.setSprinting(false);
            } else if (exhausted.containsKey(id) && s >= c.getDouble("recover-threshold", 30)) {
                p.setFoodLevel(exhausted.remove(id));
            }
            p.sendExperienceChange((float) (s / max), p.getLevel());
        }
    }

    private void release(Player p) {
        Integer food = exhausted.remove(p.getUniqueId());
        if (food != null) {
            p.setFoodLevel(food);
        }
        p.sendExperienceChange(p.getExp(), p.getLevel());
    }

    /** Nothing may refill the food bar of an exhausted player until stamina recovers. */
    @EventHandler(ignoreCancelled = true)
    public void onFood(FoodLevelChangeEvent event) {
        if (exhausted.containsKey(event.getEntity().getUniqueId()) && event.getFoodLevel() > 6) {
            event.setCancelled(true);
        }
    }
}
