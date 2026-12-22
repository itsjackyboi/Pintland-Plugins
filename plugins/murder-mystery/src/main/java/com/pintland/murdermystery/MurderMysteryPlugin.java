package com.pintland.murdermystery;

import com.pintland.minigameshub.api.Minigame;
import com.pintland.minigameshub.kit.Texts;
import com.pintland.murdermystery.voice.SimpleVoiceChatHook;
import com.pintland.murdermystery.voice.SpectatorVoice;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

/** Puts Murder Mystery in the vote. */
public final class MurderMysteryPlugin extends JavaPlugin {

    @Override
    public void onEnable() {
        saveDefaultConfig();
        SpectatorVoice voice = SpectatorVoice.NONE;
        if (getServer().getPluginManager().isPluginEnabled("voicechat")) {
            try {
                voice = SimpleVoiceChatHook.register(this);
            } catch (LinkageError | RuntimeException e) {
                getLogger().warning("Simple Voice Chat can't be used, so the dead have no voice group: " + e);
            }
        }
        getServer().getServicesManager().register(Minigame.class,
                new MurderMystery(this, Settings.load(getConfig()), Texts.load(this), voice), this, ServicePriority.Normal);
    }
}
