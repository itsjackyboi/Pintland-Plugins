package com.pintland.regiontool.server;

import com.pintland.regiontool.api.ArenaService;
import com.pintland.regiontool.common.net.Protocol;
import com.pintland.regiontool.server.arenas.Arenas;
import com.pintland.regiontool.server.bridge.RegionBridge;
import com.pintland.regiontool.server.bridge.WorldEditBridge;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Pintland Region Tool, server side. Turns the selection drawn by the Pintland Region Tool mod into
 * the player's WorldEdit selection (so {@code /rg define} and {@code /rg redefine} work as always),
 * sends WorldEdit selection changes back to the mod, lists nearby regions for the overlay, and refuses
 * a define that would share blocks with a neighbour.
 */
public final class PintlandRegionToolPlugin extends JavaPlugin implements Listener {

    public static final String PERM_USE = "pintland.regiontool.use";
    public static final String PERM_BORDER = "pintland.regiontool.border";
    public static final String PERM_ARENAS = "pintland.regiontool.arenas";

    private ToolChannel channel;
    private WorldEditBridge worldEdit;
    private RegionBridge regions;
    private BorderStore borders;
    private Towns towns;
    private DefineService defines;
    private Arenas arenas;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        borders = new BorderStore(this);
        borders.load();
        worldEdit = new WorldEditBridge();
        towns = new Towns(this);
        towns.load();
        regions = new RegionBridge(borders, towns);
        defines = new DefineService(this);
        channel = new ToolChannel(this);
        arenas = new Arenas(this);
        arenas.load();
        getServer().getServicesManager().register(ArenaService.class, arenas, this, ServicePriority.Normal);

        getServer().getMessenger().registerOutgoingPluginChannel(this, Protocol.CHANNEL);
        getServer().getMessenger().registerIncomingPluginChannel(this, Protocol.CHANNEL, channel);
        getServer().getPluginManager().registerEvents(this, this);
        // WorldGuard has loaded its regions by now: give the towns their true shapes before anyone joins
        towns.tend();
        getServer().getScheduler().runTaskTimer(this, towns::tend, 1L, 20L);
        long every = Math.max(1, getConfig().getInt("selection-check-ticks", 5));
        getServer().getScheduler().runTaskTimer(this, channel::tick, every, every);

        RegionToolCommand cmd = new RegionToolCommand(this);
        var command = getCommand("regiontool");
        if (command != null) {
            command.setExecutor(cmd);
            command.setTabCompleter(cmd);
        }
        getLogger().info("Ready on " + Protocol.CHANNEL + " (protocol " + Protocol.VERSION + "), "
                + borders.count() + " neighbour toggle(s), " + towns.count() + " shaped town(s) and "
                + arenas.all().size() + " play area(s) loaded");
    }

    @Override
    public void onDisable() {
        getServer().getMessenger().unregisterIncomingPluginChannel(this);
        getServer().getMessenger().unregisterOutgoingPluginChannel(this);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        channel.forget(e.getPlayer());
    }

    public void reload() {
        reloadConfig();
        borders.load();
        towns.load();
        towns.tend();
        arenas.load();
        channel.arenasChanged();
    }

    public int maxOverlayRadius() {
        return Math.max(16, getConfig().getInt("overlay-max-radius", 512));
    }

    public void debug(String msg) {
        if (getConfig().getBoolean("debug", false)) getLogger().info(msg);
    }

    public ToolChannel channel() {
        return channel;
    }

    public WorldEditBridge worldEdit() {
        return worldEdit;
    }

    public RegionBridge regions() {
        return regions;
    }

    public Towns towns() {
        return towns;
    }

    public BorderStore borders() {
        return borders;
    }

    public Arenas arenas() {
        return arenas;
    }

    public DefineService defines() {
        return defines;
    }
}
