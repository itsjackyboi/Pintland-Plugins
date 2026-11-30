package com.pintland.econ.wage;

import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.npc.NPC;

/**
 * The only class that touches the Citizens API. It is constructed only after
 * PintEcon has checked Citizens is enabled, so the server never tries to load
 * Citizens classes when the plugin is absent.
 */
public final class CitizensBridge {

    /** The NPC's name, or null if no NPC has this id. */
    public String npcName(int id) {
        NPC npc = CitizensAPI.getNPCRegistry().getById(id);
        return npc == null ? null : npc.getName();
    }

    public boolean exists(int id) {
        return CitizensAPI.getNPCRegistry().getById(id) != null;
    }

    /** Spawns a player-type NPC (a hired shop clerk, Tier 3b Part 5). Returns its id. */
    public int spawnClerk(String name, org.bukkit.Location where) {
        NPC npc = CitizensAPI.getNPCRegistry().createNPC(org.bukkit.entity.EntityType.PLAYER, name);
        npc.spawn(where);
        return npc.getId();
    }

    /** Removes an NPC for good. Missing ids are ignored. */
    public void destroy(int id) {
        NPC npc = CitizensAPI.getNPCRegistry().getById(id);
        if (npc != null) {
            npc.destroy();
        }
    }
}
