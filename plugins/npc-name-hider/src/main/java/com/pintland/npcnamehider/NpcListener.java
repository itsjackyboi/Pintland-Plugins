package com.pintland.npcnamehider;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.event.NPCCloneEvent;
import net.citizensnpcs.api.event.NPCCreateEvent;
import net.citizensnpcs.api.event.NPCSpawnEvent;
import net.citizensnpcs.api.npc.NPC;

/** Hides nameplates of NPCs that are created or spawned while names are hidden. */
final class NpcListener implements Listener {
    private final Plugin plugin;
    private final NameplateState state;

    NpcListener(Plugin plugin, NameplateState state) {
        this.plugin = plugin;
        this.state = state;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpawn(NPCSpawnEvent event) {
        NPC npc = event.getNPC();
        if (state.isHidden() && isMainRegistry(npc)) {
            state.hideAndSave(npc);
            // Citizens gives the entity its custom name after this event; clear it once the NPC is in the world.
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (state.isHidden()) {
                    NameplateState.clearEntityName(npc);
                }
            });
        }
    }

    @EventHandler
    public void onCreate(NPCCreateEvent event) {
        NPC npc = event.getNPC();
        if (!state.isHidden() || !isMainRegistry(npc)) {
            return;
        }
        // Citizens fires this before saved metadata is loaded and before /npc create finishes setting the NPC
        // up, so record the original value a tick later.
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (state.isHidden() && npc.getOwningRegistry().getByUniqueId(npc.getUniqueId()) == npc) {
                state.hideAndSave(npc);
            }
        });
    }

    @EventHandler
    public void onClone(NPCCloneEvent event) {
        // A copy of a hidden NPC inherits its persisted "false"; give it the source's original value instead.
        // Fires before the copy is spawned, so this runs ahead of onSpawn.
        if (state.isHidden() && isMainRegistry(event.getClone())) {
            state.inheritOriginal(event.getNPC(), event.getClone());
        }
    }

    /** Skips Citizens' temporary/anonymous registries (hologram lines, markers, other plugins' NPCs). */
    private static boolean isMainRegistry(NPC npc) {
        return npc.getOwningRegistry() == CitizensAPI.getNPCRegistry();
    }
}
