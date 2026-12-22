package com.pintland.hungergames;

import com.pintland.hungergames.command.HungerGamesCommand;
import com.pintland.hungergames.config.Settings;
import com.pintland.hungergames.game.GameManager;
import com.pintland.hungergames.listener.GameListener;
import com.pintland.hungergames.listener.NpcListener;
import com.pintland.hungergames.listener.ProtectionListener;
import com.pintland.hungergames.voice.SimpleVoiceChatHook;
import com.pintland.hungergames.voice.SpectatorVoice;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class HungerGamesPlugin extends JavaPlugin {

    private volatile Settings settings;
    private GameManager games;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        settings = Settings.load(getConfig(), getLogger());
        SpectatorVoice voice = getServer().getPluginManager().isPluginEnabled("voicechat")
                ? SimpleVoiceChatHook.register(this)
                : SpectatorVoice.NONE;
        games = new GameManager(this, voice);
        games.recover();
        if (getServer().getPluginManager().isPluginEnabled("PintlandMinigamesHub")) {
            try {
                com.pintland.hungergames.minigame.HungerGamesMinigame.register(this, games);
            } catch (LinkageError e) {
                getLogger().warning("Not registered with the minigames hub: it needs to be version 2 or newer.");
            }
        }
        getServer().getPluginManager().registerEvents(new GameListener(this, games), this);
        getServer().getPluginManager().registerEvents(new ProtectionListener(this, games), this);
        getServer().getPluginManager().registerEvents(new NpcListener(games), this);
        HungerGamesCommand command = new HungerGamesCommand(this, games);
        PluginCommand cmd = getCommand("hungergames");
        if (cmd != null) {
            cmd.setExecutor(command);
            cmd.setTabCompleter(command);
        }
    }

    @Override
    public void onDisable() {
        if (games != null) games.stop();
    }

    /** For other plugins: true while this player is in a round, from the scan until they're sent home. */
    public boolean isPlaying(java.util.UUID player) {
        return games != null && games.inRound(player);
    }

    public Settings settings() {
        return settings;
    }

    /** A running round keeps the Settings it started with, so its timers and loot are never disturbed. */
    public void reloadSettings() {
        reloadConfig();
        settings = Settings.load(getConfig(), getLogger());
    }

    /** /hg border: saves the starting border size for the next round. */
    public void setBorderSize(double size) {
        reloadConfig();
        getConfig().set("borderSize", size);
        saveConfig();
        settings = Settings.load(getConfig(), getLogger());
    }
}
