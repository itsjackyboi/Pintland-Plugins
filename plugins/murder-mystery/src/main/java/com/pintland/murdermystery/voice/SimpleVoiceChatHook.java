package com.pintland.murdermystery.voice;

import de.maxhenkel.voicechat.api.BukkitVoicechatService;
import de.maxhenkel.voicechat.api.Group;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.JoinGroupEvent;
import de.maxhenkel.voicechat.api.events.LeaveGroupEvent;
import de.maxhenkel.voicechat.api.events.PlayerConnectedEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStartedEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Simple Voice Chat integration. This class is only loaded when the voicechat plugin is enabled.
 * The group is NORMAL: spectators hear each other and nearby living players, and nobody outside
 * the group hears them. Members can't leave it, or join another group, until the round ends.
 */
public final class SimpleVoiceChatHook implements VoicechatPlugin, SpectatorVoice {

    private final Set<UUID> members = ConcurrentHashMap.newKeySet();
    private volatile VoicechatServerApi api;
    private volatile Group group;

    private SimpleVoiceChatHook() {}

    /** Returns {@link SpectatorVoice#NONE} if the voice chat service isn't available. */
    public static SpectatorVoice register(JavaPlugin plugin) {
        BukkitVoicechatService service = plugin.getServer().getServicesManager().load(BukkitVoicechatService.class);
        if (service == null) return SpectatorVoice.NONE;
        SimpleVoiceChatHook hook = new SimpleVoiceChatHook();
        service.registerPlugin(hook);
        plugin.getLogger().info("Simple Voice Chat found: eliminated players will share a spectator voice group.");
        return hook;
    }

    @Override
    public String getPluginId() {
        return "pintland_murdermystery";
    }

    @Override
    public void registerEvents(EventRegistration events) {
        events.registerEvent(VoicechatServerStartedEvent.class, e -> api = e.getVoicechat());
        events.registerEvent(PlayerConnectedEvent.class, e -> {
            if (members.contains(uuid(e.getConnection()))) join(e.getConnection());
        });
        events.registerEvent(LeaveGroupEvent.class, e -> {
            if (members.contains(uuid(e.getConnection())) && isOurs(e.getGroup())) e.cancel();
        });
        events.registerEvent(JoinGroupEvent.class, e -> {
            if (members.contains(uuid(e.getConnection())) && !isOurs(e.getGroup())) e.cancel();
        });
    }

    @Override
    public void add(UUID player) {
        members.add(player);
        VoicechatServerApi a = api;
        if (a == null) return;
        VoicechatConnection c = a.getConnectionOf(player);
        if (c != null) join(c);
    }

    @Override
    public void remove(UUID player) {
        if (members.remove(player)) leave(player);
    }

    @Override
    public void clear() {
        List<UUID> leaving = List.copyOf(members);
        members.clear(); // first, so the leave events below aren't cancelled
        leaving.forEach(this::leave);
        group = null;
    }

    private void leave(UUID player) {
        VoicechatServerApi a = api;
        VoicechatConnection c = a == null ? null : a.getConnectionOf(player);
        if (c != null && c.isInGroup() && isOurs(c.getGroup())) c.setGroup(null);
    }

    private void join(VoicechatConnection c) {
        VoicechatServerApi a = api;
        if (a == null) return;
        Group g = group;
        if (g == null || a.getGroup(g.getId()) == null) {
            g = a.groupBuilder()
                    .setName("Spectators")
                    .setPassword(UUID.randomUUID().toString())
                    .setHidden(true)
                    .setPersistent(false)
                    .setType(Group.Type.NORMAL)
                    .build();
            group = g;
        }
        c.setGroup(g);
    }

    private boolean isOurs(Group g) {
        Group ours = group;
        return g != null && ours != null && g.getId().equals(ours.getId());
    }

    private static UUID uuid(VoicechatConnection c) {
        return c.getPlayer().getUuid();
    }
}
