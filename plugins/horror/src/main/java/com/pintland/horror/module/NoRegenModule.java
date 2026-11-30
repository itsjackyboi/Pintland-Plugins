package com.pintland.horror.module;

import com.pintland.horror.HorrorPlugin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason;

/** Stops natural (food-based) health regeneration for tagged players, so killer hit damage persists. */
public final class NoRegenModule extends ListenerModule {

    public NoRegenModule(HorrorPlugin plugin) {
        super(plugin);
    }

    @Override
    public String key() {
        return "no-natural-regen";
    }

    @EventHandler(ignoreCancelled = true)
    public void onRegain(EntityRegainHealthEvent event) {
        if (event.getEntity() instanceof Player p && plugin.roster().isTagged(p.getUniqueId())
                && (event.getRegainReason() == RegainReason.SATIATED || event.getRegainReason() == RegainReason.REGEN)) {
            event.setCancelled(true);
        }
    }
}
