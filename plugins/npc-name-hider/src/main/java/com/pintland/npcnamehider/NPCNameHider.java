package com.pintland.npcnamehider;

import java.io.File;

import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public final class NPCNameHider extends JavaPlugin {
    private static final double DEFAULT_HOVER_DISTANCE = 3.0;
    private static final double DEFAULT_SIGHT_DISTANCE = 24.0;

    private NameplateState state;
    private HoverNames hoverNames;

    @Override
    public void onEnable() {
        Plugin citizens = getServer().getPluginManager().getPlugin("Citizens");
        if (citizens == null || !citizens.isEnabled()) {
            getLogger().severe("Citizens is missing or failed to enable. NPCNameHider requires Citizens "
                    + "(https://citizensnpcs.co). Disabling NPCNameHider.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        state = new NameplateState(new File(getDataFolder(), "data.yml"), getLogger());
        state.load();

        saveDefaultConfig();
        hoverNames = new HoverNames(this, state, readDistance("hover-distance", DEFAULT_HOVER_DISTANCE),
                readDistance("sight-distance", DEFAULT_SIGHT_DISTANCE));
        HideNamesCommand command = new HideNamesCommand(state, hoverNames::sync);
        PluginCommand pluginCommand = getCommand("hidenpcnames");
        if (pluginCommand != null) {
            pluginCommand.setExecutor(command);
            pluginCommand.setTabCompleter(command);
        }
        getServer().getPluginManager().registerEvents(new NpcListener(this, state), this);

        if (state.isHidden()) {
            // After startup, catch any NPC Citizens has already loaded that we haven't tracked yet.
            getServer().getScheduler().runTask(this, state::reapply);
        }
        hoverNames.sync();
    }

    private double readDistance(String key, double fallback) {
        double distance = getConfig().getDouble(key, fallback);
        if (!(distance > 0) || Double.isInfinite(distance)) {
            getLogger().warning(key + " in config.yml must be a number greater than 0; using " + fallback + ".");
            return fallback;
        }
        return distance;
    }

    @Override
    public void onDisable() {
        if (hoverNames != null) {
            hoverNames.stop();
        }
        if (state != null) {
            state.save();
        }
    }
}
