package com.pintland.lastorders;

import com.pintland.lastorders.kit.ClassFile;
import com.pintland.lastorders.map.Layouts;
import com.pintland.lastorders.map.SetupCommand;
import com.pintland.lastorders.voice.SimpleVoiceChatHook;
import com.pintland.lastorders.voice.TeamVoice;
import com.pintland.minigameshub.api.Minigame;
import com.pintland.minigameshub.kit.Texts;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

/** Puts Last Orders in the vote. */
public final class LastOrdersPlugin extends JavaPlugin {

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Settings settings = Settings.load(getConfig());
        Layouts layouts = new Layouts(this);
        LastOrders game = new LastOrders(this, settings, Texts.load(this), layouts, ClassFile.load(this), voice());
        SetupCommand setup = new SetupCommand(this, layouts, settings, game::isPlaying);
        PluginCommand c = getCommand("lastorders");
        if (c != null) {
            c.setExecutor(setup);
            c.setTabCompleter(setup);
        }
        getServer().getServicesManager().register(Minigame.class, game, this, ServicePriority.Normal);
    }

    private TeamVoice voice() {
        if (!getServer().getPluginManager().isPluginEnabled("voicechat")) return TeamVoice.NONE;
        try {
            return SimpleVoiceChatHook.register(this);
        } catch (LinkageError | RuntimeException e) {
            getLogger().warning("Simple Voice Chat can't be used, so the teams have no voice groups: " + e);
            return TeamVoice.NONE;
        }
    }
}
