package com.pintland.lastorders.voice;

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

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Simple Voice Chat integration. This class is only loaded when the voicechat plugin is enabled. The groups are NORMAL:
 * nobody outside a group hears it, not even standing next to it. Players can't leave theirs until the match is over.
 */
public final class SimpleVoiceChatHook implements VoicechatPlugin, TeamVoice {

    private final Map<UUID, String> members = new ConcurrentHashMap<>();
    private final Map<String, Group> groups = new ConcurrentHashMap<>();
    private volatile VoicechatServerApi api;

    private SimpleVoiceChatHook() {}

    /** Returns {@link TeamVoice#NONE} if the voice chat service isn't available. */
    public static TeamVoice register(JavaPlugin plugin) {
        BukkitVoicechatService service = plugin.getServer().getServicesManager().load(BukkitVoicechatService.class);
        if (service == null) return TeamVoice.NONE;
        SimpleVoiceChatHook hook = new SimpleVoiceChatHook();
        service.registerPlugin(hook);
        plugin.getLogger().info("Simple Voice Chat found: each team gets its own voice group.");
        return hook;
    }

    @Override
    public String getPluginId() {
        return "pintland_lastorders";
    }

    @Override
    public void registerEvents(EventRegistration events) {
        events.registerEvent(VoicechatServerStartedEvent.class, e -> api = e.getVoicechat());
        events.registerEvent(PlayerConnectedEvent.class, e -> {
            String group = members.get(uuid(e.getConnection()));
            if (group != null) join(e.getConnection(), group);
        });
        // Our own moves change members first, so only a player's own clicks are refused.
        events.registerEvent(LeaveGroupEvent.class, e -> {
            String mine = members.get(uuid(e.getConnection()));
            if (mine != null && is(e.getGroup(), mine)) e.cancel();
        });
        events.registerEvent(JoinGroupEvent.class, e -> {
            String mine = members.get(uuid(e.getConnection()));
            if (mine != null && !is(e.getGroup(), mine)) e.cancel();
        });
    }

    @Override
    public void put(UUID player, String group) {
        if (group.equals(members.put(player, group))) return;
        VoicechatConnection c = connection(player);
        if (c != null) join(c, group);
    }

    @Override
    public void remove(UUID player) {
        String group = members.remove(player);
        if (group != null) leave(player, group);
    }

    @Override
    public void clear() {
        Map<UUID, String> leaving = Map.copyOf(members);
        members.clear(); // first, so the leave events below aren't cancelled
        leaving.forEach(this::leave);
        groups.clear();
    }

    private void leave(UUID player, String group) {
        VoicechatConnection c = connection(player);
        if (c != null && c.isInGroup() && is(c.getGroup(), group)) c.setGroup(null);
    }

    private VoicechatConnection connection(UUID player) {
        VoicechatServerApi a = api;
        return a == null ? null : a.getConnectionOf(player);
    }

    private synchronized void join(VoicechatConnection c, String name) {
        VoicechatServerApi a = api;
        if (a == null) return;
        Group g = groups.get(name);
        if (g == null || a.getGroup(g.getId()) == null) {
            g = a.groupBuilder().setName(name).setPassword(UUID.randomUUID().toString()).setHidden(true)
                    .setPersistent(false).setType(Group.Type.NORMAL).build();
            groups.put(name, g);
        }
        c.setGroup(g);
    }

    private boolean is(Group g, String name) {
        Group ours = groups.get(name);
        return g != null && ours != null && g.getId().equals(ours.getId());
    }

    private static UUID uuid(VoicechatConnection c) {
        return c.getPlayer().getUuid();
    }
}
