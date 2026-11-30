package com.pintland.dashboard;

import com.pintland.econ.api.PintEconAPI;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The GM dashboard: a read-only web page fed by PintEcon's API. A server-thread task rebuilds
 * the data snapshot every refresh-seconds; web requests are answered from that cache on the
 * web server's own threads, so a busy dashboard never slows the game.
 */
public final class DashboardPlugin extends JavaPlugin {

    private WebServer web;
    private TokenAuth auth;
    private BukkitTask refresh;
    private final AtomicReference<String> snapshot = new AtomicReference<>("{\"loading\":true}");

    @Override
    public void onEnable() {
        saveDefaultConfig();
        PintEconAPI api = getServer().getServicesManager().load(PintEconAPI.class);
        if (api == null) {
            getLogger().severe("PintEcon's API isn't available; the dashboard can't start.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        SnapshotBuilder builder = new SnapshotBuilder(api);
        auth = new TokenAuth(getConfig().getInt("token-minutes", 10) * 60_000L,
                getConfig().getInt("session-hours", 12) * 3_600_000L, System::currentTimeMillis);
        web = new WebServer(auth, snapshot::get, builder::ledger, getLogger()).withHistory(builder::history);
        int port = getConfig().getInt("port", 8150);
        String bind = getConfig().getString("bind-address", "0.0.0.0");
        try {
            web.start(bind, port);
        } catch (IOException e) {
            getLogger().severe("Could not open the dashboard on " + bind + ":" + port + " (" + e.getMessage()
                    + "). Is the port free and allocated to this server by your host?");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        long period = Math.max(5, getConfig().getInt("refresh-seconds", 30)) * 20L;
        // Built on the server thread (it reads player balances through Vault); served from cache.
        refresh = getServer().getScheduler().runTaskTimer(this, () -> {
            try {
                snapshot.set(builder.build());
            } catch (RuntimeException e) {
                getLogger().warning("Snapshot failed: " + e);
            }
        }, 40L, period);
        getLogger().info("GM dashboard listening on " + bind + ":" + port + ". Run /dashboard in game for a login link.");
    }

    @Override
    public void onDisable() {
        if (refresh != null) {
            refresh.cancel();
        }
        if (web != null) {
            web.stop();
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (auth == null) {
            sender.sendMessage(Component.text("The dashboard isn't running; see the console.", NamedTextColor.RED));
            return true;
        }
        String url = baseUrl() + "/login?t=" + auth.issue(sender.getName());
        int minutes = getConfig().getInt("token-minutes", 10);
        sender.sendMessage(Component.text()
                .append(Component.text("[PintEcon] ", NamedTextColor.GOLD))
                .append(Component.text("Open the GM dashboard", NamedTextColor.AQUA)
                        .clickEvent(ClickEvent.openUrl(url))
                        .hoverEvent(HoverEvent.showText(Component.text("One-time link, valid " + minutes + " minutes"))))
                .append(Component.text("  (one-time link, " + minutes + " min - don't share it)", NamedTextColor.GRAY))
                .build());
        getLogger().info("Issued a dashboard login link to " + sender.getName() + ".");
        return true;
    }

    private String baseUrl() {
        String configured = getConfig().getString("public-url", "").trim();
        if (!configured.isEmpty()) {
            return configured.endsWith("/") ? configured.substring(0, configured.length() - 1) : configured;
        }
        String ip = getServer().getIp();
        return "http://" + (ip == null || ip.isBlank() ? "<your-server-ip>" : ip) + ":" + web.port();
    }
}
