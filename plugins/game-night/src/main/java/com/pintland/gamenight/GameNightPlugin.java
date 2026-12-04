package com.pintland.gamenight;

import com.pintland.gamenight.command.GameNightCommand;
import com.pintland.gamenight.config.Settings;
import com.pintland.gamenight.session.Session;
import com.pintland.gamenight.session.SessionListener;
import com.pintland.gamenight.stats.StatsStore;
import com.pintland.gamenight.world.WorldGuardRegions;
import org.bukkit.Location;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.logging.Level;

public final class GameNightPlugin extends JavaPlugin {

    private volatile Settings settings;
    private StatsStore stats;
    private WorldGuardRegions regions;
    private Session session;
    private BukkitTask ticker;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        settings = Settings.load(getConfig(), getLogger());
        stats = new StatsStore(getDataFolder(), getLogger());
        regions = new WorldGuardRegions(getLogger());
        session = new Session(this, stats);
        getServer().getPluginManager().registerEvents(new SessionListener(session), this);
        GameNightCommand command = new GameNightCommand(this);
        PluginCommand cmd = getCommand("gamenight");
        if (cmd != null) {
            cmd.setExecutor(command);
            cmd.setTabCompleter(command);
        }
        ticker = getServer().getScheduler().runTaskTimer(this, () -> {
            try {
                session.tick();
            } catch (Throwable t) {
                getLogger().log(Level.SEVERE, "Game Night tick failed", t);
            }
        }, 20, 20);
        getLogger().info("Game Night ready. Round " + stats.round() + ", " + stats.gamesPlayed() + " game(s) played.");
    }

    @Override
    public void onDisable() {
        if (ticker != null) ticker.cancel();
        if (session != null) session.disable();
        if (stats != null) stats.save();
    }

    public Settings settings() {
        return settings;
    }

    public StatsStore stats() {
        return stats;
    }

    public WorldGuardRegions regions() {
        return regions;
    }

    public Session session() {
        return session;
    }

    public void reloadSettings() {
        reloadConfig();
        settings = Settings.load(getConfig(), getLogger());
    }

    /** /gn sethub and /gn clearhub. Other lines and comments in config.yml are kept. */
    public void saveHub(Location l) {
        reloadConfig();
        Settings.saveHub(getConfig(), l);
        saveConfig();
        settings = Settings.load(getConfig(), getLogger());
    }
}
