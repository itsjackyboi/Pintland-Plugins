package com.pintland.regiontool.server;

import com.pintland.regiontool.common.geom.Neighbours;
import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.common.net.Envelope;
import com.pintland.regiontool.common.net.Messages;
import com.pintland.regiontool.common.net.Protocol;
import com.pintland.regiontool.common.net.ProtocolException;
import com.pintland.regiontool.server.bridge.WorldEditBridge;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.bukkit.scheduler.BukkitRunnable;

/**
 * Server end of {@code pintland:regiontool}. A player is "modded" once their client says hello.
 * Until then this sends them nothing at all, so players without the mod never notice the plugin.
 */
public final class ToolChannel implements PluginMessageListener {

    /** A modded client. {@code lastShape} is the selection it was last told about. */
    static final class Session {
        final String modVersion;
        final boolean allowed;
        boolean ready;
        Shape lastShape;
        String lastNote;
        String lastWorld;

        Session(String modVersion, boolean allowed) {
            this.modVersion = modVersion;
            this.allowed = allowed;
        }
    }

    private final PintlandRegionToolPlugin plugin;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

    public ToolChannel(PintlandRegionToolPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isModded(Player p) {
        return sessions.containsKey(p.getUniqueId());
    }

    public int moddedCount() {
        return sessions.size();
    }

    public String modVersion(Player p) {
        Session s = sessions.get(p.getUniqueId());
        return s == null ? null : s.modVersion;
    }

    public void forget(Player p) {
        sessions.remove(p.getUniqueId());
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        if (!Protocol.CHANNEL.equals(channel) || message.length > Protocol.MAX_C2S_BYTES) return;
        try {
            Envelope env = Envelope.decode(message);
            if (Protocol.HELLO.equals(env.type())) {
                onHello(player, env.read(Messages.Hello.class));
                return;
            }
            Session s = sessions.get(player.getUniqueId());
            if (s == null || !s.allowed || !player.hasPermission(PintlandRegionToolPlugin.PERM_USE)) {
                return; // not modded, or not allowed: ignore quietly
            }
            switch (env.type()) {
                case Protocol.SELECTION -> onSelection(player, s, env.read(Messages.Selection.class));
                case Protocol.REGIONS_REQ -> onRegions(player, env.read(Messages.RegionsReq.class));
                case Protocol.DEFINE -> plugin.defines().define(player, env.read(Messages.Define.class),
                        r -> send(player, Envelope.json(Protocol.RESULT, r)));
                case Protocol.BORDER -> onBorder(player, env.read(Messages.Border.class));
                default -> plugin.debug("Ignoring unknown message '" + env.type() + "' from " + player.getName());
            }
        } catch (ProtocolException e) {
            plugin.getLogger().warning("Bad message from " + player.getName() + ": " + e.getMessage());
        }
    }

    private void onHello(Player player, Messages.Hello hello) {
        boolean allowed = player.hasPermission(PintlandRegionToolPlugin.PERM_USE);
        Session s = new Session(hello.modVersion(), allowed);
        sessions.put(player.getUniqueId(), s);
        plugin.getLogger().info(player.getName() + " has the Pintland Region Tool mod " + hello.modVersion()
                + " (protocol " + hello.proto() + ")" + (allowed ? "" : ", but not the permission " + PintlandRegionToolPlugin.PERM_USE));
        // Paper drops messages on channels the client has not registered yet, and the hello can arrive
        // before the registration. Wait (up to 10 s) until the client is listening.
        new BukkitRunnable() {
            int tries;

            @Override
            public void run() {
                if (!player.isOnline() || sessions.get(player.getUniqueId()) != s) {
                    cancel();
                } else if (player.getListeningPluginChannels().contains(Protocol.CHANNEL)) {
                    World w = player.getWorld();
                    sendNow(player, Envelope.json(Protocol.WELCOME, new Messages.Welcome(Protocol.VERSION, Protocol.MIN_SUPPORTED,
                            allowed, w.getName(), w.getMinHeight(), w.getMaxHeight() - 1, true)));
                    s.ready = true;
                    if (allowed) syncSelection(player, true);
                    cancel();
                } else if (++tries > 200) {
                    plugin.getLogger().warning(player.getName() + " said hello but never registered " + Protocol.CHANNEL);
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private void onSelection(Player player, Session s, Messages.Selection sel) {
        if (sel.shape() == null) return;
        String problem = sel.shape().problem();
        if (problem != null) {
            plugin.debug("Ignoring a bad selection from " + player.getName() + ": " + problem);
            return;
        }
        if (sel.world() != null && !sel.world().equals(player.getWorld().getName())) return;
        Shape shape = sel.shape().clampY(player.getWorld().getMinHeight(), player.getWorld().getMaxHeight() - 1);
        plugin.worldEdit().write(player, shape);
        noteToolSelection(player, shape);
    }

    /** Called after the plugin itself sets a selection, so the echo goes back marked "tool". */
    void noteToolSelection(Player player, Shape shape) {
        Session s = sessions.get(player.getUniqueId());
        if (s == null || !s.ready) return;
        s.lastShape = shape;
        s.lastNote = null;
        s.lastWorld = player.getWorld().getName();
        send(player, Envelope.json(Protocol.SELECTION, new Messages.Selection(s.lastWorld, shape, "tool", null)));
    }

    private void onRegions(Player player, Messages.RegionsReq req) {
        int r = Math.max(16, Math.min(Protocol.MAX_REGION_RADIUS, Math.min(req.radius(), plugin.maxOverlayRadius())));
        World w = player.getWorld();
        List<Messages.Region> list = plugin.regions().near(w, req.x() - r, req.z() - r, req.x() + r, req.z() + r, 0);
        send(player, Envelope.json(Protocol.REGIONS, new Messages.Regions(w.getName(), req.x(), req.z(), r, list)));
    }

    private void onBorder(Player player, Messages.Border b) {
        if (!player.hasPermission(PintlandRegionToolPlugin.PERM_BORDER) || b.regionId() == null) return;
        World w = player.getWorld();
        if (plugin.regions().get(w, b.regionId()) == null) return;
        String value = Neighbours.normalise(b.border());
        plugin.borders().set(w.getName(), b.regionId(), value);
        plugin.getLogger().info(player.getName() + " set the neighbour toggle of " + b.regionId() + " to " + value);
    }

    /** Tells every modded, allowed player about selection changes made with //pos1, //wand and so on. */
    public void tick() {
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            Session s = sessions.get(p.getUniqueId());
            if (s != null && s.ready && s.allowed) syncSelection(p, false);
        }
    }

    private void syncSelection(Player player, boolean force) {
        Session s = sessions.get(player.getUniqueId());
        WorldEditBridge.Current cur = plugin.worldEdit().read(player);
        String world = player.getWorld().getName();
        if (!force && Objects.equals(cur.shape(), s.lastShape) && Objects.equals(cur.note(), s.lastNote) && world.equals(s.lastWorld)) {
            return;
        }
        boolean worldChanged = !world.equals(s.lastWorld);
        s.lastShape = cur.shape();
        s.lastNote = cur.note();
        s.lastWorld = world;
        if (worldChanged && s.ready && !force) {
            World w = player.getWorld();
            send(player, Envelope.json(Protocol.WELCOME, new Messages.Welcome(Protocol.VERSION, Protocol.MIN_SUPPORTED,
                    true, w.getName(), w.getMinHeight(), w.getMaxHeight() - 1, true)));
        }
        send(player, Envelope.json(Protocol.SELECTION, new Messages.Selection(world, cur.shape(), "worldedit", cur.note())));
    }

    /** Sends one message, unless the player has no mod or hasn't been welcomed yet. */
    public void send(Player player, Envelope env) {
        Session s = sessions.get(player.getUniqueId());
        if (s == null || !s.ready) return;
        sendNow(player, env);
    }

    private void sendNow(Player player, Envelope env) {
        byte[] bytes = env.encode();
        if (bytes.length > Protocol.MAX_S2C_BYTES) {
            plugin.getLogger().warning("Not sending " + env.type() + " to " + player.getName() + ": " + bytes.length + " bytes is over the limit");
            return;
        }
        player.sendPluginMessage(plugin, Protocol.CHANNEL, bytes);
    }
}
