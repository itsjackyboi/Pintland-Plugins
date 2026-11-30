package com.pintland.minigames;

import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

public final class PintlandMinigamesPlugin extends JavaPlugin {

    private PluginConfig config;
    private GameManager games;
    private ProximityTask proximity;
    private BukkitTask proximityTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        games = new GameManager(getDataFolder(), getLogger());
        proximity = new ProximityTask(this);
        getServer().getPluginManager().registerEvents(proximity, this);

        MinigameCommand command = new MinigameCommand(this);
        PluginCommand cmd = getCommand("minigame");
        if (cmd != null) {
            cmd.setExecutor(command);
            cmd.setTabCompleter(command);
        }

        reload();
    }

    @Override
    public void onDisable() {
        if (proximityTask != null) {
            proximityTask.cancel();
        }
    }

    /** Re-reads config.yml and games.yml and restarts the proximity task. Main thread only. */
    public void reload() {
        reloadConfig();
        config = PluginConfig.load(getConfig(), getLogger());
        games.load(config.defaultRadius());

        if (proximityTask != null) {
            proximityTask.cancel();
        }
        proximityTask = getServer().getScheduler().runTaskTimer(
                this, proximity, config.checkIntervalTicks(), config.checkIntervalTicks());
    }

    public PluginConfig config() {
        return config;
    }

    public GameManager games() {
        return games;
    }

    public ProximityTask proximity() {
        return proximity;
    }
}
