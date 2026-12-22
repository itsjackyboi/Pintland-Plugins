package com.pintland.minigameshub;

import com.pintland.minigameshub.api.MinigameTown;
import com.pintland.minigameshub.api.MinigameTowns;
import com.pintland.minigameshub.command.MinigamesCommand;
import com.pintland.minigameshub.config.ConfigUpgrade;
import com.pintland.minigameshub.config.Settings;
import com.pintland.minigameshub.games.GameRegistry;
import com.pintland.minigameshub.rules.Rules;
import com.pintland.minigameshub.session.Session;
import com.pintland.minigameshub.session.SessionListener;
import com.pintland.minigameshub.stats.StatsStore;
import com.pintland.minigameshub.world.WorldGuardRegions;
import org.bukkit.Location;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

public final class MinigamesHubPlugin extends JavaPlugin {

    private volatile Settings settings;
    private StatsStore stats;
    private WorldGuardRegions regions;
    private GameRegistry games;
    private Rules rules;
    private Session session;

    @Override
    public void onEnable() {
        List<String> off = ConfigUpgrade.run(this);
        saveDefaultConfig();
        reloadSettings();
        stats = new StatsStore(getDataFolder(), getLogger());
        regions = new WorldGuardRegions(getLogger());
        games = new GameRegistry(getDataFolder(), getLogger(), off);
        try {
            rules = new Rules(this);
        } catch (IOException e) {
            // Without a safe place for players' things no match may ever start.
            getLogger().log(Level.SEVERE, "Can't write to the plugin folder, so the minigames stay off", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        session = new Session(this, stats, rules, games);
        getServer().getServicesManager().register(MinigameTowns.class, new MinigameTowns() {
            @Override
            public List<MinigameTown> all() {
                return List.copyOf(session.towns());
            }

            @Override
            public MinigameTown get(String id) {
                for (MinigameTown t : session.towns()) if (t.id().equalsIgnoreCase(id)) return t;
                return null;
            }
        }, this, ServicePriority.Normal);
        getServer().getPluginManager().registerEvents(games, this);
        getServer().getPluginManager().registerEvents(new SessionListener(session), this);
        MinigamesCommand command = new MinigamesCommand(this);
        PluginCommand cmd = getCommand("minigames");
        if (cmd != null) {
            cmd.setExecutor(command);
            cmd.setTabCompleter(command);
        }
        getServer().getScheduler().runTaskTimer(this, () -> {
            try {
                session.tick();
            } catch (Throwable t) {
                getLogger().log(Level.SEVERE, "The session tick failed", t);
            }
        }, 20, 20);
        getLogger().info("Ready. Round " + stats.round() + ", " + stats.gamesPlayed() + " game(s) played.");
    }

    @Override
    public void onDisable() {
        if (session != null) session.disable();
        if (rules != null) rules.close();
        if (stats != null) stats.save();
    }

    /**
     * Is this player in a match right now? Other Pintland plugins ask this (by reflection) to leave match players
     * alone, so keep the name and meaning.
     */
    public boolean isPlaying(UUID player) {
        return rules != null && rules.playing(player);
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

    public GameRegistry games() {
        return games;
    }

    public Session session() {
        return session;
    }

    public void reloadSettings() {
        reloadConfig();
        settings = Settings.load(getConfig(), getLogger());
    }

    /** /minigames sethub and clearhub. Other lines and comments in config.yml are kept. */
    public void saveHub(Location l) {
        reloadConfig();
        Settings.saveHub(getConfig(), l);
        saveConfig();
        settings = Settings.load(getConfig(), getLogger());
    }
}
