package com.pintland.shootordie;

import com.pintland.shootordie.arena.ArenaManager;
import com.pintland.shootordie.blocks.BlockTracker;
import com.pintland.shootordie.command.SodCommand;
import com.pintland.shootordie.config.Messages;
import com.pintland.shootordie.config.Settings;
import com.pintland.shootordie.game.Match;
import com.pintland.shootordie.listener.GameListener;
import com.pintland.shootordie.state.PlayerStateStore;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.logging.Level;

public final class ShootOrDiePlugin extends JavaPlugin {

    private Settings settings;
    private Messages messages;
    private ArenaManager arenas;
    private PlayerStateStore states;
    private BlockTracker blocks;
    private GameListener listener;
    private BukkitTask ticker;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Keys.init(this);
        loadConfigFiles();

        states = new PlayerStateStore(this);
        blocks = new BlockTracker(this);
        blocks.load();
        blocks.restoreAll(); // anything left from a crash

        arenas = new ArenaManager(this);
        arenas.load();

        if (getServer().getPluginManager().isPluginEnabled("PintlandMinigamesHub")) {
            try {
                com.pintland.shootordie.minigame.ShootOrDieMinigame.register(this);
            } catch (LinkageError e) {
                getLogger().warning("Not registered with the minigames hub: it needs to be version 2 or newer.");
            }
        }

        listener = new GameListener(this);
        getServer().getPluginManager().registerEvents(listener, this);
        getServer().getPluginManager().registerEvents(new com.pintland.shootordie.listener.ApartListener(this), this);
        PluginCommand cmd = getCommand("sod");
        if (cmd != null) {
            SodCommand ht = new SodCommand(this);
            cmd.setExecutor(ht);
            cmd.setTabCompleter(ht);
        }

        ticker = Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Match m : arenas.matches()) {
                try {
                    m.tick();
                } catch (Exception e) {
                    getLogger().log(Level.SEVERE, "Error ticking arena " + m.arena().name() + ", stopping it", e);
                    try {
                        m.forceStop(true);
                    } catch (Exception ignored) {}
                }
            }
        }, 1L, 1L);

        // Crash recovery for anyone already online (e.g. plugin reloaded), and stray entities.
        Bukkit.getScheduler().runTask(this, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.setWorldBorder(null);
                if (states.has(p.getUniqueId()) && arenas.matchOf(p) == null) states.restore(p, null, true);
            }
            for (World w : Bukkit.getWorlds()) {
                for (Entity e : w.getEntities()) listener.removeIfOrphan(e);
            }
        });
        getLogger().info("Shoot or Die enabled.");
    }

    @Override
    public void onDisable() {
        if (ticker != null) ticker.cancel();
        if (arenas != null) arenas.stopAll(); // restores every player, removes borders, entities, blocks
        for (Player p : Bukkit.getOnlinePlayers()) {
            // Nobody keeps a leftover border, and anyone with a pending snapshot gets it back.
            p.setWorldBorder(null);
            if (states != null && states.has(p.getUniqueId())) states.restore(p, null, true);
        }
        if (blocks != null) {
            blocks.restoreAll();
            blocks.saveNow();
        }
    }

    private void loadConfigFiles() {
        reloadConfig();
        getConfig().options().copyDefaults(true);
        settings = new Settings(getConfig(), getLogger());
        messages = new Messages(getConfig().getConfigurationSection("messages"));
    }

    public void reloadAll(boolean arenasToo) {
        loadConfigFiles();
        if (arenasToo) arenas.load();
    }

    public Settings settings() { return settings; }
    public Messages messages() { return messages; }
    public ArenaManager arenas() { return arenas; }
    public PlayerStateStore states() { return states; }
    public BlockTracker blocks() { return blocks; }
}
