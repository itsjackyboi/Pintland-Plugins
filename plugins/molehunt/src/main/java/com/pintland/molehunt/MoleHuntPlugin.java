package com.pintland.molehunt;

import com.pintland.molehunt.command.MoleHuntCommand;
import com.pintland.molehunt.config.Settings;
import com.pintland.molehunt.game.GameManager;
import com.pintland.molehunt.gui.RecipeEditor;
import com.pintland.molehunt.listener.GameListener;
import com.pintland.molehunt.voice.SimpleVoiceChatHook;
import com.pintland.molehunt.voice.SpectatorVoice;
import com.pintland.molehunt.world.RecipeKind;
import org.bukkit.configuration.file.FileConfiguration;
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
        if (getServer().getPluginManager().isPluginEnabled("PintlandMinigamesHub")) {
            try {
                com.pintland.molehunt.minigame.MoleHuntMinigame.register(this, games);
            } catch (LinkageError e) {
                getLogger().warning("Not registered with the minigames hub: it needs to be version 2 or newer.");
            }
        }
        getServer().getPluginManager().registerEvents(new GameListener(this, games), this);
        getServer().getPluginManager().registerEvents(new com.pintland.molehunt.listener.ApartListener(games), this);
        RecipeEditor editor = new RecipeEditor(this, games);
        getServer().getPluginManager().registerEvents(editor, this);
        MoleHuntCommand command = new MoleHuntCommand(this, games, editor);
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

    /** /mh recipe: saves an edited blaze rod / ender pearl recipe. Other config lines and comments are kept. */
    public void saveRecipe(RecipeKind kind, Settings.Recipe recipe) {
        reloadConfig();
        FileConfiguration c = getConfig();
        String path = kind.configPath;
        c.set(path + ".ingredients", null); // drop old letters (or the 1.3-1.4 list format)
        c.set(path + ".shapeless", recipe.shapeless());
        c.set(path + ".shape", recipe.shape());
        recipe.key().forEach((letter, item) -> c.set(path + ".ingredients." + letter, item.name()));
        c.set(path + ".amount", recipe.amount());
        saveConfig();
        settings = Settings.load(c, getLogger());
    }
}
