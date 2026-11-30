package com.pintland.horror.voice;

import de.maxhenkel.voicechat.api.BukkitVoicechatService;
import de.maxhenkel.voicechat.api.Group;
import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.VoicechatServerStartedEvent;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;

/**
 * The only class that touches Simple Voice Chat. It is loaded only when the voicechat plugin is
 * present, so the plugin runs fine without it.
 *
 * <p>Caught survivors are moved into one hidden, ISOLATED voice group: members hear each other and
 * nobody outside, and nobody outside hears them. Everyone else keeps normal proximity voice,
 * killers included, with no special advantage. No audio is ever recorded or stored.
 */
public final class VoiceBridge implements VoicechatPlugin {

    private volatile VoicechatServerApi api;
    private Group dead;
    private final Set<UUID> moved = new HashSet<>();

    /** Registers with Simple Voice Chat. Returns null if its service is not available. */
    public static VoiceBridge register() {
        BukkitVoicechatService service = Bukkit.getServicesManager().load(BukkitVoicechatService.class);
        if (service == null) {
            return null;
        }
        VoiceBridge bridge = new VoiceBridge();
        service.registerPlugin(bridge);
        return bridge;
    }

    @Override
    public String getPluginId() {
        return "pintland_horror";
    }

    @Override
    public void initialize(VoicechatApi voicechat) {
        if (voicechat instanceof VoicechatServerApi server) {
            api = server;
        }
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(VoicechatServerStartedEvent.class, e -> api = e.getVoicechat());
    }

    public boolean ready() {
        return api != null;
    }

    /** Puts exactly these players in the dead group, taking out anyone we moved before who is not listed. */
    public void sync(Collection<UUID> caught, String groupName) {
        VoicechatServerApi a = api;
        if (a == null) {
            return;
        }
        if (dead == null && !caught.isEmpty()) {
            dead = a.groupBuilder().setName(groupName).setType(Group.Type.ISOLATED)
                    .setHidden(true).setPersistent(false).build();
        }
        for (UUID id : caught) {
            VoicechatConnection c = a.getConnectionOf(id);
            if (c != null && (c.getGroup() == null || !c.getGroup().getId().equals(dead.getId()))) {
                c.setGroup(dead);
                moved.add(id);
            }
        }
        for (UUID id : Set.copyOf(moved)) {
            if (!caught.contains(id)) {
                VoicechatConnection c = a.getConnectionOf(id);
                if (c != null) {
                    c.setGroup(null);
                }
                moved.remove(id);
            }
        }
    }

    /** Takes everyone out of the dead group and removes it. */
    public void clear() {
        VoicechatServerApi a = api;
        if (a != null) {
            for (UUID id : moved) {
                VoicechatConnection c = a.getConnectionOf(id);
                if (c != null) {
                    c.setGroup(null);
                }
            }
            if (dead != null) {
                a.removeGroup(dead.getId());
            }
        }
        moved.clear();
        dead = null;
    }
}
