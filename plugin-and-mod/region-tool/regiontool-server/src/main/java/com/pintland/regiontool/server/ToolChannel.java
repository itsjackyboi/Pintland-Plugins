package com.pintland.regiontool.server;

import com.pintland.regiontool.common.geom.Neighbours;
import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.common.geom.Volume;
import com.pintland.regiontool.common.net.Envelope;
import com.pintland.regiontool.common.net.Messages;
import com.pintland.regiontool.common.net.Protocol;
import com.pintland.regiontool.common.net.ProtocolException;
import com.pintland.regiontool.server.bridge.WorldEditBridge;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.RegionType;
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
        /** Whether it was last told that it may change play areas, and the last list of them it asked for. */
        boolean arenas;
        Messages.ArenasReq arenasReq;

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
                case Protocol.ARENAS_REQ, Protocol.ARENA_SAVE, Protocol.ARENA_COPY, Protocol.ARENA_DO -> onArenas(player, s, env);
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
                    welcome(player, s, w);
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

    private static boolean mayChangeArenas(Player p) {
        return p.hasPermission(PintlandRegionToolPlugin.PERM_USE) && p.hasPermission(PintlandRegionToolPlugin.PERM_ARENAS);
    }

    private void welcome(Player player, Session s, World w) {
        s.arenas = s.allowed && mayChangeArenas(player);
        sendNow(player, Envelope.json(Protocol.WELCOME, new Messages.Welcome(Protocol.VERSION, Protocol.MIN_SUPPORTED,
                s.allowed, w.getName(), w.getMinHeight(), w.getMaxHeight() - 1, true, s.arenas)));
    }

    // ---- play areas ---------------------------------------------------------------------------

    /** Everything about play areas comes through here, so none of it gets past the permission. */
    private void onArenas(Player player, Session s, Envelope env) throws ProtocolException {
        World w = player.getWorld();
        boolean asking = env.type().equals(Protocol.ARENAS_REQ);
        if (!mayChangeArenas(player)) {
            if (!asking) refuse(player, env, "You don't have permission to change play areas.");
            return;
        }
        switch (env.type()) {
            case Protocol.ARENAS_REQ -> {
                s.arenasReq = env.read(Messages.ArenasReq.class);
                sendArenas(player, s);
            }
            case Protocol.ARENA_SAVE -> {
                Messages.ArenaSave m = env.read(Messages.ArenaSave.class);
                if (here(player, w, m.world(), env)) answer(player, plugin.arenas().save(w, m));
            }
            case Protocol.ARENA_COPY -> {
                Messages.ArenaCopy m = env.read(Messages.ArenaCopy.class);
                if (!here(player, w, m.world(), env)) return;
                ProtectedRegion r = m.regionId() == null ? null : plugin.regions().get(w, m.regionId());
                Volume v = r == null || r.getType() == RegionType.GLOBAL ? null : plugin.towns().volumeOf(w, r);
                if (v == null || v.parts.length == 0) refuse(player, env, "The region " + m.regionId() + " isn't there, or has no shape to copy.");
                else answer(player, plugin.arenas().copyRegion(w, r.getId(), v, m.into(), m.ref()));
            }
            default -> {
                Messages.ArenaDo m = env.read(Messages.ArenaDo.class);
                if (here(player, w, m.world(), env)) answer(player, plugin.arenas().act(w, m));
            }
        }
    }

    private boolean here(Player player, World w, String world, Envelope env) {
        if (w.getName().equals(world)) return true;
        refuse(player, env, "You are in another world now, so nothing was changed.");
        return false;
    }

    private void refuse(Player player, Envelope env, String why) {
        plugin.debug("Refused " + env.type() + " from " + player.getName() + ": " + why);
        send(player, Envelope.json(Protocol.ARENA_RESULT, new Messages.ArenaResult("error", env.type(), why, null, 0)));
    }

    private void answer(Player player, Messages.ArenaResult r) {
        send(player, Envelope.json(Protocol.ARENA_RESULT, r));
        if (!"ok".equals(r.status())) return;
        plugin.getLogger().info(player.getName() + ", play areas: " + r.message());
        arenasChanged();
    }

    /** A fresh list for everyone who has asked for one. */
    void arenasChanged() {
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            Session s = sessions.get(p.getUniqueId());
            if (s != null && s.arenasReq != null && mayChangeArenas(p)) sendArenas(p, s);
        }
    }

    private void sendArenas(Player player, Session s) {
        Messages.ArenasReq q = s.arenasReq;
        int r = Math.max(16, Math.min(Protocol.MAX_REGION_RADIUS, Math.min(q.radius(), plugin.maxOverlayRadius())));
        send(player, Envelope.json(Protocol.ARENAS, plugin.arenas().near(player.getWorld(), q.x() - r, q.z() - r, q.x() + r, q.z() + r)));
    }

    // ---- regions ------------------------------------------------------------------------------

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
            if (s == null || !s.ready || !s.allowed) continue;
            syncSelection(p, false);
            if (s.arenas != mayChangeArenas(p)) welcome(p, s, p.getWorld()); // the permission was given or taken away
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
            s.arenasReq = null;
            welcome(player, s, player.getWorld());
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
