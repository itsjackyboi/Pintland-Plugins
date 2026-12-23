package com.pintland.minigameshub.voice;

import de.maxhenkel.voicechat.api.BukkitVoicechatService;
import de.maxhenkel.voicechat.api.Group;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.events.CreateGroupEvent;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.GroupEvent;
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
 * members hear each other at any distance, and nobody outside a group hears it. Players can't leave theirs until they're
 * out of the match, and then they're back in the group they came from.
 */
public final class SimpleVoiceChatHook implements VoicechatPlugin, MatchVoice {

    private final Map<UUID, String> members = new ConcurrentHashMap<>();
    private final Map<String, Group> groups = new ConcurrentHashMap<>();
    /** The group each member was in before the match. */
    private final Map<UUID, Group> before = new ConcurrentHashMap<>();
    private volatile VoicechatServerApi api;

    private SimpleVoiceChatHook() {}

    /** Returns {@link MatchVoice#NONE} if the voice chat service isn't available. */
    public static MatchVoice register(JavaPlugin plugin) {
        BukkitVoicechatService service = plugin.getServer().getServicesManager().load(BukkitVoicechatService.class);
        if (service == null) return MatchVoice.NONE;
        SimpleVoiceChatHook hook = new SimpleVoiceChatHook();
        service.registerPlugin(hook);
        plugin.getLogger().info("Simple Voice Chat found: teams get their own voice groups.");
        return hook;
    }

    @Override
    public String getPluginId() {
        return "pintland_minigameshub";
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
        events.registerEvent(JoinGroupEvent.class, this::stayInTeam);
        events.registerEvent(CreateGroupEvent.class, this::stayInTeam); // making one puts you in it, without a join
    }

    private void stayInTeam(GroupEvent e) {
        if (e.getConnection() == null) return; // made by a plugin
        String mine = members.get(uuid(e.getConnection()));
        if (mine != null && !is(e.getGroup(), mine)) e.cancel();
    }

    @Override
    public synchronized void put(UUID player, String group) {
        VoicechatConnection c = connection(player);
        if (members.isEmpty()) { // a new match
            groups.clear();
            before.clear();
        }
        String old = members.put(player, group);
        if (group.equals(old)) return;
        if (c == null) return;
        if (old == null && c.isInGroup() && c.getGroup() != null) before.put(player, c.getGroup());
        join(c, group);
    }

    @Override
    public synchronized void remove(UUID player, boolean back) {
        String group = members.remove(player);
        Group home = before.remove(player);
        VoicechatConnection c = connection(player);
        if (group == null || !back || c == null) return;
        // If their old group emptied into the teams and is gone, this makes the same one again, password and all.
        if (home != null) c.setGroup(home);
        else if (c.isInGroup() && is(c.getGroup(), group)) c.setGroup(null);
        // Empty groups are only tidied up when somebody clicks leave. Refused while anybody is still in it.
        Group ours = groups.get(group);
        if (ours != null) api.removeGroup(ours.getId());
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
