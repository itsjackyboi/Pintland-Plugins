package com.pintland.horror.pack;

import com.pintland.horror.HorrorPlugin;
import com.pintland.horror.command.HorrorCommand;
import com.pintland.horror.config.Messages;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

/**
 * Sends the resource pack to everyone when they join the server, never when effects start, so the
 * pack prompt gives nothing away. Nobody is removed over it unless resource-pack.required is true;
 * admins are told who declined or failed, and /horror on lists tagged players without it.
 *
 * <p>With resource-pack.url left empty, the plugin hosts the pack itself: the zip bundled in the
 * jar (or plugins/PintlandHorror/pack.zip if you put one there) is served over HTTP, and each
 * player is sent a link built from the address they typed to join, so it works for localhost, LAN
 * and public addresses alike as long as the host port is reachable.
 */
public final class PackService implements Listener {

    private final HorrorPlugin plugin;
    private byte[] pack;
    private String packSha1 = "";
    private PackHost host;
    private boolean warned;
    private final Set<UUID> loaded = new HashSet<>();

    public PackService(HorrorPlugin plugin) {
        this.plugin = plugin;
    }

    private ConfigurationSection cfg() {
        return plugin.getConfig().getConfigurationSection("resource-pack");
    }

    private String externalUrl() {
        return cfg().getString("url", "").trim();
    }

    private boolean selfHosting() {
        return externalUrl().isEmpty() && cfg().getBoolean("self-host.enabled", true);
    }

    /** Re-reads the pack and (re)starts or stops the built-in host to match config.yml. */
    public void reload() {
        warned = false;
        String previous = currentHash();
        pack = readPack();
        packSha1 = pack == null ? "" : sha1(pack);
        if (!currentHash().equals(previous)) {
            loaded.clear(); // a different pack: nobody has this one yet
        }
        int port = cfg().getInt("self-host.port", 8164);
        String bind = cfg().getString("self-host.bind", "");
        if (!selfHosting() || pack == null) {
            stop();
            return;
        }
        if (host != null && host.port() != port) {
            stop();
        }
        if (host == null) {
            try {
                host = new PackHost(bind, port, pack);
                plugin.getLogger().info("Hosting the resource pack on port " + port + " (sha1 " + packSha1 + ").");
            } catch (IOException e) {
                plugin.getLogger().severe("Could not host the resource pack on port " + port + ": " + e.getMessage()
                        + ". Set resource-pack.self-host.port to a free port, or host the pack elsewhere and set resource-pack.url.");
            }
        } else {
            host.update(pack);
        }
    }

    public void stop() {
        if (host != null) {
            host.stop();
            host = null;
        }
    }

    /** plugins/PintlandHorror/pack.zip if present, otherwise the copy bundled in the jar. */
    private byte[] readPack() {
        File override = new File(plugin.getDataFolder(), "pack.zip");
        try {
            if (override.isFile()) {
                return Files.readAllBytes(override.toPath());
            }
            try (InputStream in = plugin.getResource("pack.zip")) {
                return in == null ? null : in.readAllBytes();
            }
        } catch (IOException e) {
            plugin.getLogger().severe("Could not read the resource pack: " + e.getMessage());
            return null;
        }
    }

    private static String sha1(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The link for one player: the configured URL, or the built-in host at the address they joined with. */
    public String urlFor(Player p) {
        if (!selfHosting()) {
            return externalUrl();
        }
        if (host == null) {
            return "";
        }
        String address = cfg().getString("self-host.public-address", "").trim();
        if (address.isEmpty()) {
            InetSocketAddress joined = p.getConnection().getVirtualHost();
            address = joined == null ? "127.0.0.1" : joined.getHostString();
        }
        if (address.contains(":") && !address.startsWith("[")) {
            address = "[" + address + "]"; // IPv6 literal
        }
        return "http://" + address + ":" + host.port() + PackHost.PATH;
    }

    private UUID packId(String hash) {
        return UUID.nameUUIDFromBytes(("pintland-horror:" + hash).getBytes(StandardCharsets.UTF_8));
    }

    /** The hash sent with the pack: the hosted pack's own, or resource-pack.sha1 with an external url. */
    public String currentHash() {
        return selfHosting() ? packSha1 : cfg().getString("sha1", "").trim().toLowerCase();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (plugin.getConfig().getBoolean("modules.resource-pack", true)) {
            send(event.getPlayer());
        }
    }

    /** Sends the pack to one player. Returns false (and logs once) if there is nothing to send. */
    public boolean send(Player p) {
        String url = urlFor(p);
        if (url.isEmpty()) {
            if (!warned) {
                plugin.getLogger().warning("No resource pack to send: set resource-pack.url, or leave it empty and keep self-host enabled.");
                warned = true;
            }
            return false;
        }
        try {
            String hash = currentHash();
            ResourcePackInfo info = ResourcePackInfo.resourcePackInfo(packId(hash), URI.create(url), hash);
            p.sendResourcePacks(ResourcePackRequest.resourcePackRequest()
                    .packs(info)
                    .required(cfg().getBoolean("required", false))
                    .prompt(plugin.messages().get("pack.prompt"))
                    .replace(false)
                    .build());
            return true;
        } catch (IllegalArgumentException e) {
            plugin.getLogger().severe("Resource pack URL is not valid: " + url);
            return false;
        }
    }

    @EventHandler
    public void onStatus(PlayerResourcePackStatusEvent event) {
        if (!event.getID().equals(packId(currentHash()))) {
            return;
        }
        Player player = event.getPlayer();
        if (event.getStatus() == PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED) {
            loaded.add(player.getUniqueId());
            return;
        }
        boolean declined = event.getStatus() == PlayerResourcePackStatusEvent.Status.DECLINED;
        boolean failed = switch (event.getStatus()) {
            case FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD, DISCARDED -> true;
            default -> false;
        };
        if (!declined && !failed) {
            return;
        }
        loaded.remove(player.getUniqueId());
        if (cfg().getBoolean("required", false)) {
            player.kick(plugin.messages().get(declined ? "pack.kick-declined" : "pack.kick-failed"));
            return;
        }
        tellAdmins(player, declined ? "pack.reason-declined" : "pack.reason-failed");
    }

    private void tellAdmins(Player player, String reasonKey) {
        Messages msg = plugin.messages();
        Component line = msg.get("pack.admin-missing", Messages.tag("name", player.getName()),
                Messages.text("reason", msg.raw(reasonKey)));
        Bukkit.getConsoleSender().sendMessage(line);
        for (Player admin : Bukkit.getOnlinePlayers()) {
            if (admin.hasPermission(HorrorCommand.ADMIN)) {
                admin.sendMessage(line);
            }
        }
    }

    /** Online tagged players who have not loaded the pack (declined, failed, or still downloading). */
    public List<String> missing() {
        List<String> names = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (plugin.roster().isTagged(p.getUniqueId()) && !loaded.contains(p.getUniqueId())) {
                names.add(p.getName());
            }
        }
        return names;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        loaded.remove(event.getPlayer().getUniqueId());
    }
}
