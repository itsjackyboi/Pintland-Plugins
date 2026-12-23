package com.pintland.cspint;

import com.pintland.cspint.kit.ClassFile;
import com.pintland.cspint.map.Layouts;
import com.pintland.cspint.map.SetupCommand;
import com.pintland.cspint.voice.SimpleVoiceChatHook;
import com.pintland.cspint.voice.TeamVoice;
import com.pintland.minigameshub.api.Minigame;
import com.pintland.minigameshub.kit.Texts;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

/** Puts CSPint in the vote. */
public final class CSPintPlugin extends JavaPlugin {

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Settings settings = Settings.load(getConfig());
        Layouts layouts = new Layouts(this);
        CSPint game = new CSPint(this, settings, Texts.load(this), layouts, ClassFile.load(this), voice());
        SetupCommand setup = new SetupCommand(this, layouts, settings, game::isPlaying);
        PluginCommand c = getCommand("cspint");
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
