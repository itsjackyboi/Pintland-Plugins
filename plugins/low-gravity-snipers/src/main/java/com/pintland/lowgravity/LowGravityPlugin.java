package com.pintland.lowgravity;

import com.pintland.minigameshub.kit.Texts;
import org.bukkit.plugin.java.JavaPlugin;

/** Puts Low Gravity Snipers in the vote. */
public final class LowGravityPlugin extends JavaPlugin {

    @Override
    public void onEnable() {
        saveDefaultConfig();
        new LowGravity(this, Settings.load(getConfig()), Texts.load(this)).register();
    }
}
