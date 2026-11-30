package com.pintland.horror.module;

import com.pintland.horror.HorrorPlugin;
import com.pintland.horror.roster.Role;
import com.pintland.horror.voice.VoiceBridge;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Voice rules for caught players through Simple Voice Chat (a soft dependency). This class never
 * names an SVC type itself; everything goes through VoiceBridge, which is only loaded when the
 * voicechat plugin is installed.
 */
public final class VoiceModule extends ListenerModule {

    private Object bridge;
    private boolean warned;

    public VoiceModule(HorrorPlugin plugin) {
        super(plugin);
    }

    /** Called once at enable. Safe when Simple Voice Chat is missing. */
    public void hook() {
        if (Bukkit.getPluginManager().getPlugin("voicechat") == null) {
            return;
        }
        try {
            bridge = VoiceBridge.register();
        } catch (LinkageError e) {
            plugin.getLogger().warning("Simple Voice Chat is installed but its API could not be loaded: " + e);
        }
    }

    @Override
    public String key() {
        return "voice-rules";
    }

    @Override
    protected void onStart() {
        if (bridge == null) {
            if (!warned) {
                plugin.getLogger().warning("voice-rules is on but Simple Voice Chat is not installed; skipping.");
                warned = true;
            }
            return;
        }
        every(10, this::sync);
    }

    @Override
    protected void onStop() {
        if (bridge != null) {
            ((VoiceBridge) bridge).clear();
        }
    }

    private void sync() {
        List<UUID> caught = new ArrayList<>();
        for (Player p : plugin.roster().online(Role.PLAYER)) {
            if (plugin.session().isCaught(p.getUniqueId())) {
                caught.add(p.getUniqueId());
            }
        }
        ((VoiceBridge) bridge).sync(caught, plugin.getConfig().getString("voice.dead-group-name", "The Lost"));
    }
}
