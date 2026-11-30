package com.pintland.titles.server.net;

import com.pintland.titles.common.Chunks;
import com.pintland.titles.common.Envelope;
import com.pintland.titles.common.Messages;
import com.pintland.titles.common.Protocol;
import com.pintland.titles.common.ProtocolException;
import com.pintland.titles.server.PintlandTitlesPlugin;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.entity.Player;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.bukkit.scheduler.BukkitRunnable;

/**
 * Server end of {@code pintland:titles}. A player is "modded" once their client says hello. Until
 * then this sends them nothing at all: vanilla players never see or hear a thing.
 */
public final class TitlesChannel implements PluginMessageListener {

    /** What we know about a modded client. */
    public record Session(int proto, String modVersion, List<String> capabilities) {
        public boolean can(String cap) {
            return capabilities != null && capabilities.contains(cap);
        }
    }

    /** Chunks sent to one player per tick: up to 512 KB a tick, so a full preload takes a second or two. */
    private static final int CHUNKS_PER_TICK = 2;

    private final PintlandTitlesPlugin plugin;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<byte[]>> outbox = new ConcurrentHashMap<>();
    private final Map<UUID, Set<String>> queued = new ConcurrentHashMap<>();

    public TitlesChannel(PintlandTitlesPlugin plugin) {
        this.plugin = plugin;
    }

    public Session session(Player p) {
        return sessions.get(p.getUniqueId());
    }

    public boolean isModded(Player p) {
        return sessions.containsKey(p.getUniqueId());
    }

    public int moddedCount() {
        return sessions.size();
    }

    public void forget(Player p) {
        sessions.remove(p.getUniqueId());
        outbox.remove(p.getUniqueId());
        queued.remove(p.getUniqueId());
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        if (!Protocol.CHANNEL.equals(channel) || message.length > Protocol.MAX_C2S_BYTES) {
            return;
        }
        try {
            Envelope env = Envelope.decode(message);
            switch (env.type()) {
                case Protocol.HELLO -> onHello(player, env.read(Messages.Hello.class));
                case Protocol.NEED -> {
                    if (isModded(player)) {
                        onNeed(player, env.read(Messages.Need.class));
                    }
                }
                default -> debug("Ignoring unknown message '" + env.type() + "' from " + player.getName());
            }
        } catch (ProtocolException e) {
            plugin.getLogger().warning("Bad message from " + player.getName() + ": " + e.getMessage());
        }
    }

    private void onHello(Player player, Messages.Hello hello) {
        sessions.put(player.getUniqueId(), new Session(hello.proto(), hello.modVersion(), hello.capabilities()));
        plugin.getLogger().info(player.getName() + " has the Pintland Titles mod " + hello.modVersion() + " (protocol " + hello.proto() + ")");
        // Paper drops plugin messages on channels the client has not registered yet, and the hello can
        // arrive before the registration. Wait (up to 10 s) until the client is listening.
        new BukkitRunnable() {
            int tries;

            @Override
            public void run() {
                if (!player.isOnline() || !isModded(player)) {
                    cancel();
                } else if (player.getListeningPluginChannels().contains(Protocol.CHANNEL)) {
                    send(player, Envelope.json(Protocol.WELCOME, new Messages.Welcome(Protocol.VERSION, Protocol.MIN_SUPPORTED)));
                    plugin.cards().onModdedJoin(player);
                    cancel();
                } else if (++tries > 200) {
                    plugin.getLogger().warning(player.getName() + " said hello but never registered " + Protocol.CHANNEL);
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private void onNeed(Player player, Messages.Need need) {
        if (need.sha1s() == null) {
            return;
        }
        int asked = 0;
        for (String sha1 : need.sha1s()) {
            if (++asked > Protocol.MAX_NEED) {
                break;
            }
            byte[] png = plugin.cards().png(sha1);
            if (png == null) {
                debug(player.getName() + " asked for an image this server no longer has: " + sha1);
                continue;
            }
            Set<String> q = queued.computeIfAbsent(player.getUniqueId(), u -> ConcurrentHashMap.newKeySet());
            if (q.add(sha1)) {
                for (byte[] chunk : Chunks.encode(png, Protocol.CHUNK_S2C_BYTES)) {
                    enqueue(player, Envelope.binary(Protocol.ASSET, chunk).encode());
                }
            }
        }
    }

    /** Puts a message at the back of this player's queue, behind any images already going out. */
    private void enqueue(Player player, byte[] bytes) {
        Deque<byte[]> q = outbox.computeIfAbsent(player.getUniqueId(), u -> new ArrayDeque<>());
        boolean start;
        synchronized (q) {
            start = q.isEmpty();
            q.add(bytes);
        }
        if (start) {
            new BukkitRunnable() {
                @Override
                public void run() {
                    Deque<byte[]> box = outbox.get(player.getUniqueId());
                    if (!player.isOnline() || box == null) {
                        cancel();
                        return;
                    }
                    synchronized (box) {
                        for (int i = 0; i < CHUNKS_PER_TICK && !box.isEmpty(); i++) {
                            player.sendPluginMessage(plugin, Protocol.CHANNEL, box.poll());
                        }
                        if (box.isEmpty()) {
                            Set<String> q2 = queued.get(player.getUniqueId());
                            if (q2 != null) q2.clear();
                            cancel();
                        }
                    }
                }
            }.runTaskTimer(plugin, 1L, 1L);
        }
    }

    /** Sends one message now, unless the player has no mod (then nothing is ever sent). */
    public void send(Player player, Envelope env) {
        if (!isModded(player)) {
            return;
        }
        byte[] bytes = env.encode();
        if (bytes.length > Protocol.MAX_S2C_BYTES) {
            plugin.getLogger().warning("Not sending " + env.type() + " to " + player.getName() + ": " + bytes.length + " bytes is over the limit");
            return;
        }
        player.sendPluginMessage(plugin, Protocol.CHANNEL, bytes);
    }

    /** Asks the client to fetch these images in the background. */
    public void preload(Player player, Set<String> sha1s) {
        if (!sha1s.isEmpty()) {
            send(player, Envelope.json(Protocol.PRELOAD, new Messages.Preload(List.copyOf(new LinkedHashSet<>(sha1s)))));
        }
    }

    private void debug(String msg) {
        if (plugin.titlesConfig().debug()) {
            plugin.getLogger().info(msg);
        }
    }
}
