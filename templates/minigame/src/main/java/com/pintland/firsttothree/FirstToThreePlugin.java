package com.pintland.firsttothree;

import org.bukkit.plugin.java.JavaPlugin;

/** Puts the game in the vote. That's all a minigame plugin has to do. */
public final class FirstToThreePlugin extends JavaPlugin {

    @Override
    public void onEnable() {
        new FirstToThree(this).register();
    }
}
