package com.pintland.zonewars;

import com.pintland.minigameshub.api.Minigame;
import com.pintland.minigameshub.kit.Texts;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;

/** Puts Zone Wars in the vote. */
public final class ZoneWarsPlugin extends JavaPlugin {

    @Override
    public void onEnable() {
        saveDefaultConfig();
        List<Loadout> loadouts = Loadout.load(getConfig().getConfigurationSection("loadouts"), getLogger());
        getServer().getServicesManager().register(Minigame.class,
                new ZoneWars(this, Settings.load(getConfig()), Texts.load(this), loadouts), this, ServicePriority.Normal);
    }
}
