package com.pintland.npcnamehider;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.api.npc.NPCRegistry;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

/**
 * Tracks the current mode and each NPC's original NAMEPLATE_VISIBLE value, persisted to data.yml.
 */
final class NameplateState {
    /**
     * SHOWN = originals in effect; HIDDEN = all names hidden; HOVER = hidden, shown when looked at;
     * SIGHT = hidden, shown while in clear line of sight.
     */
    enum Mode {
        SHOWN, HIDDEN, HOVER, SIGHT
    }

    private static final NPC.Metadata KEY = NPC.Metadata.NAMEPLATE_VISIBLE;
    /** Marks an NPC that had no NAMEPLATE_VISIBLE value of its own (Citizens then defaults to visible). */
    private static final String UNSET = "<unset>";

    private final File file;
    private final Logger logger;
    private final Map<UUID, Object> originals = new HashMap<>();
    private Mode mode = Mode.SHOWN;

    NameplateState(File file, Logger logger) {
        this.file = file;
        this.logger = logger;
    }

    Mode getMode() {
        return mode;
    }

    /** True in HIDDEN, HOVER and SIGHT mode: Citizens' own nameplates are suppressed. */
    boolean isHidden() {
        return mode != Mode.SHOWN;
    }

    /** True if this NPC's name was visible before hiding, i.e. it may get a hover/sight label. */
    boolean allowsHoverName(NPC npc) {
        Object original = originals.get(npc.getUniqueId());
        return original == null || !"false".equals(original.toString());
    }

    /** Hides every NPC in the main registry and switches to the given mode. Returns how many NPCs were processed. */
    int hideAll(Mode newMode) {
        mode = newMode;
        int count = 0;
        for (NPC npc : CitizensAPI.getNPCRegistry()) {
            hide(npc);
            count++;
        }
        save();
        return count;
    }

    /** Restores every saved original value. Returns how many NPCs were restored. */
    int showAll() {
        NPCRegistry registry = CitizensAPI.getNPCRegistry();
        int count = 0;
        for (Map.Entry<UUID, Object> entry : originals.entrySet()) {
            NPC npc = registry.getByUniqueId(entry.getKey());
            if (npc == null) {
                continue; // NPC was deleted while hidden
            }
            // An unset original is restored as true (Citizens' default) rather than removed: Citizens never
            // deletes metadata keys from saves.yml, so a removed key would reload as "false" after a restart.
            Object value = UNSET.equals(entry.getValue()) ? Boolean.TRUE : entry.getValue();
            npc.data().setPersistent(KEY, value);
            npc.scheduleUpdate(NPC.NPCUpdate.PACKET);
            if ("false".equals(value.toString()) && npc.isSpawned() && !(npc.getEntity() instanceof Player)) {
                // Citizens only re-applies the custom name for visible NPCs, so put it back the way Citizens'
                // own fallback does (keeps vanilla "look at it up close" naming for originally-hidden mobs).
                npc.getEntity().customName(LegacyComponentSerializer.legacySection().deserialize(npc.getFullName()));
            }
            count++;
        }
        originals.clear();
        mode = Mode.SHOWN;
        save();
        return count;
    }

    /** Hides one NPC (used for NPCs spawned/created while hidden) and saves if a new original was recorded. */
    void hideAndSave(NPC npc) {
        if (hide(npc)) {
            save();
        }
    }

    /** Gives a copied NPC the same saved original as its source NPC, then hides it. */
    void inheritOriginal(NPC source, NPC copy) {
        Object original = originals.get(source.getUniqueId());
        if (original != null) {
            originals.put(copy.getUniqueId(), original);
        }
        hide(copy);
        save();
    }

    /** Re-applies hiding after startup, catching any NPC not yet tracked. */
    void reapply() {
        if (!isHidden()) {
            return;
        }
        boolean changed = false;
        for (NPC npc : CitizensAPI.getNPCRegistry()) {
            changed |= hide(npc);
        }
        if (changed) {
            save();
        }
    }

    /** Records the original value (first time only) and hides the nameplate. Returns true if newly recorded. */
    private boolean hide(NPC npc) {
        boolean recorded = false;
        if (!originals.containsKey(npc.getUniqueId())) {
            Object current = npc.data().has(KEY) ? npc.data().get(KEY) : UNSET;
            if (!(current instanceof Boolean) && !(current instanceof String)) {
                current = String.valueOf(current); // Citizens only ever reads this value via toString()
            }
            originals.put(npc.getUniqueId(), current);
            recorded = true;
        }
        npc.data().setPersistent(KEY, false);
        clearEntityName(npc);
        // Mob NPCs pick this up on the next tick; player NPCs (scoreboard team nametag rule) only on a
        // packet update, which would otherwise take up to npc.packets.update-delay ticks.
        npc.scheduleUpdate(NPC.NPCUpdate.PACKET);
        return recorded;
    }

    /**
     * Citizens always gives spawned mob NPCs a custom name and only toggles "always visible", so vanilla still
     * shows the name when a player's crosshair is on the mob up close. Clearing it closes that gap; Citizens
     * sets it again by itself once the nameplate is visible. Player NPCs hide via their scoreboard team instead.
     */
    static void clearEntityName(NPC npc) {
        if (!npc.isSpawned()) {
            return;
        }
        Entity entity = npc.getEntity();
        if (!(entity instanceof Player) && entity.customName() != null) {
            entity.customName(null);
        }
    }

    void load() {
        originals.clear();
        mode = Mode.SHOWN;
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        String savedMode = yaml.getString("mode");
        if (savedMode == null) {
            mode = yaml.getBoolean("hidden", false) ? Mode.HIDDEN : Mode.SHOWN; // data.yml from version 1.0.0
        } else {
            try {
                mode = Mode.valueOf(savedMode.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                logger.warning("Unknown mode '" + savedMode + "' in data.yml; treating names as hidden.");
                mode = Mode.HIDDEN;
            }
        }
        ConfigurationSection section = yaml.getConfigurationSection("originals");
        if (section == null) {
            return;
        }
        for (String key : section.getKeys(false)) {
            Object value = section.get(key);
            try {
                if (value instanceof Boolean || value instanceof String) {
                    originals.put(UUID.fromString(key), value);
                } else {
                    logger.warning("Ignoring invalid saved nameplate value for NPC " + key);
                }
            } catch (IllegalArgumentException e) {
                logger.warning("Ignoring invalid NPC UUID in data.yml: " + key);
            }
        }
    }

    void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("mode", mode.name().toLowerCase(Locale.ROOT));
        ConfigurationSection section = yaml.createSection("originals");
        for (Map.Entry<UUID, Object> entry : originals.entrySet()) {
            section.set(entry.getKey().toString(), entry.getValue());
        }
        try {
            yaml.save(file);
        } catch (IOException e) {
            logger.log(Level.SEVERE, "Could not save " + file.getName(), e);
        }
    }
}
