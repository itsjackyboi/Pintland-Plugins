package com.pintland.molehunt;

import com.pintland.molehunt.command.MoleHuntCommand;
import com.pintland.molehunt.config.Settings;
import com.pintland.molehunt.game.GameManager;
import com.pintland.molehunt.listener.GameListener;
import com.pintland.molehunt.voice.SimpleVoiceChatHook;
import com.pintland.molehunt.voice.SpectatorVoice;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class MoleHuntPlugin extends JavaPlugin {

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
        getServer().getPluginManager().registerEvents(new GameListener(this, games), this);
        MoleHuntCommand command = new MoleHuntCommand(this, games);
        PluginCommand cmd = getCommand("molehunt");
        if (cmd != null) {
            cmd.setExecutor(command);
            cmd.setTabCompleter(command);
        }
    }

    @Override
    public void onDisable() {
        if (games != null) games.stop();
    }

    public Settings settings() {
        return settings;
    }

    /** A running game keeps the Settings it started with, so its phase timers are never disturbed. */
    public void reloadSettings() {
        reloadConfig();
        settings = Settings.load(getConfig(), getLogger());
    }

    /** /mh border: saves the starting border size for the next game. */
    public void setBorderSize(double size) {
        reloadConfig();
        getConfig().set("borderSize", size);
        saveConfig();
        settings = Settings.load(getConfig(), getLogger());
    }
}
