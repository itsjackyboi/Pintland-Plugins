package com.pintland.pubcrawl;

import com.pintland.minigameshub.api.Minigame;
import com.pintland.minigameshub.kit.Texts;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

/** Puts Pub Crawl in the vote. */
public final class PubCrawlPlugin extends JavaPlugin {

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Texts texts = Texts.load(this);
        Comfort comfort = new Comfort(this);
        PubList pubs = new PubList(this);
        PubCrawl game = new PubCrawl(this, Settings.load(getConfig()), texts, pubs, comfort);
        PubCommand command = new PubCommand(this, pubs, game, comfort, texts);
        PluginCommand c = getCommand("pubcrawl");
        if (c != null) {
            c.setExecutor(command);
            c.setTabCompleter(command);
        }
        getServer().getServicesManager().register(Minigame.class, game, this, ServicePriority.Normal);
    }
}
