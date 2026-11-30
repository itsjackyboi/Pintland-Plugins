package com.pintland.econ.health;

import com.pintland.econ.PintEconPlugin;
import com.pintland.econ.treasury.EconomyRecords.Alert;
import com.pintland.econ.treasury.EconomyRecords.AlertLevel;
import com.pintland.econ.treasury.TreasuryStore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

/**
 * Delivers health/supply alerts everywhere a GM might look: console, online admins, the
 * alerts table (dashboard), a Discord webhook, Bukkit events, and the configured canon
 * commands on bankruptcy. Discord is sent off the main thread and never blocks the server.
 */
public final class AlertService implements AlertSink {

    private final PintEconPlugin plugin;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private volatile boolean discordWarned;

    public AlertService(PintEconPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void alert(AlertLevel level, String account, String message) {
        String line = "[" + level + "] " + message;
        switch (level) {
            case INFO -> plugin.getLogger().info("[Alert] " + line);
            default -> plugin.getLogger().warning("[Alert] " + line);
        }
        try {
            plugin.store().addAlert(new Alert(0, System.currentTimeMillis(), level, account, message));
        } catch (TreasuryStore.StorageException e) {
            plugin.getLogger().warning("[Alert] Could not store alert: " + e.getMessage());
        }
        HealthSettings s = plugin.config().health();
        if (s.inGame()) {
            NamedTextColor color = switch (level) {
                case INFO -> NamedTextColor.GRAY;
                case WATCH -> NamedTextColor.YELLOW;
                case WARNING -> NamedTextColor.GOLD;
                default -> NamedTextColor.RED;
            };
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.hasPermission("pintecon.admin")) {
                    p.sendMessage(Component.text("[PintEcon] " + line, color));
                }
            }
        }
        discord(level, message);
    }

    @Override
    public void townBankrupt(String town, String reason) {
        Bukkit.getPluginManager().callEvent(new TownBankruptEvent(town, reason));
        var def = plugin.treasury().town(town);
        runCanon(plugin.config().health().onTownBankrupt(), cmd -> cmd
                .replace("{town}", town)
                .replace("{town_name}", def != null ? def.displayName() : town)
                .replace("{reason}", reason));
    }

    @Override
    public void shopBankrupt(String section, String town, boolean revertedFromPlayer) {
        Bukkit.getPluginManager().callEvent(new ShopBankruptEvent(section, town, revertedFromPlayer));
        var def = plugin.treasury().town(town);
        runCanon(plugin.config().health().onShopBankrupt(), cmd -> cmd
                .replace("{shop}", section)
                .replace("{town}", town)
                .replace("{town_name}", def != null ? def.displayName() : town));
    }

    private void runCanon(List<String> commands, java.util.function.UnaryOperator<String> fill) {
        for (String raw : commands) {
            String cmd = fill.apply(raw.startsWith("/") ? raw.substring(1) : raw);
            plugin.getLogger().info("[Canon] Running: " + cmd);
            try {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[Canon] Command failed: " + cmd + " (" + e.getMessage() + ")");
            }
        }
    }

    private void discord(AlertLevel level, String message) {
        String url = plugin.config().health().discordWebhook();
        if (url.isEmpty()) {
            return;
        }
        String icon = switch (level) {
            case INFO -> "ℹ️";
            case WATCH -> "👀";
            case WARNING -> "⚠️";
            case CRITICAL -> "🔥";
            case BANKRUPT -> "💀";
            case LEAK -> "🚰";
        };
        String body = "{\"username\":\"PintEcon\",\"content\":" + json(icon + " **" + level + "** " + message) + "}";
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        http.sendAsync(req, HttpResponse.BodyHandlers.discarding()).whenComplete((res, err) -> {
            boolean failed = err != null || res.statusCode() >= 300;
            if (failed && !discordWarned) {
                discordWarned = true;
                plugin.getLogger().warning("[Alert] Discord webhook failed (" + (err != null ? err.getMessage()
                        : "HTTP " + res.statusCode()) + "); further failures are silent until restart.");
            }
        });
    }

    /** Minimal JSON string escaping for the webhook body. */
    static String json(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }
}
