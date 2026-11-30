package com.pintland.npcnamehider;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;

import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.api.util.Messaging;
import net.citizensnpcs.api.util.Placeholders;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

/**
 * Private name labels for HOVER and SIGHT mode. Runs only in those modes; every few ticks it works out which NPCs
 * each online player should see a name for and shows that player alone a floating label above each one.
 * <ul>
 * <li>HOVER: the one NPC the player is looking straight at, within hover-distance.</li>
 * <li>SIGHT: every NPC within sight-distance that the player has a clear line of sight to.</li>
 * </ul>
 */
final class HoverNames implements Runnable {
    private static final int PERIOD_TICKS = 4;
    private static final double LABEL_OFFSET = 0.3; // blocks above the NPC's head

    private final Plugin plugin;
    private final NameplateState state;
    private final double hoverRange; // blocks, from hover-distance in config.yml
    private final double sightRange; // blocks, from sight-distance in config.yml
    private final Map<UUID, Map<NPC, Label>> labels = new HashMap<>(); // viewer UUID -> NPC -> their label
    private BukkitTask task;

    private static final class Label {
        final TextDisplay display;
        String text;

        Label(TextDisplay display, String text) {
            this.display = display;
            this.text = text;
        }
    }

    HoverNames(Plugin plugin, NameplateState state, double hoverRange, double sightRange) {
        this.plugin = plugin;
        this.state = state;
        this.hoverRange = hoverRange;
        this.sightRange = sightRange;
    }

    /** Starts the task in HOVER or SIGHT mode and stops it (removing all labels) otherwise. */
    void sync() {
        NameplateState.Mode mode = state.getMode();
        if (mode == NameplateState.Mode.HOVER || mode == NameplateState.Mode.SIGHT) {
            if (task == null) {
                task = plugin.getServer().getScheduler().runTaskTimer(plugin, this, 1L, PERIOD_TICKS);
            }
        } else {
            stop();
        }
    }

    void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        labels.values().forEach(HoverNames::removeAll);
        labels.clear();
    }

    @Override
    public void run() {
        Set<UUID> online = new HashSet<>();
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            online.add(player.getUniqueId());
            update(player);
        }
        for (Iterator<Map.Entry<UUID, Map<NPC, Label>>> it = labels.entrySet().iterator(); it.hasNext();) {
            Map.Entry<UUID, Map<NPC, Label>> entry = it.next();
            if (!online.contains(entry.getKey())) {
                removeAll(entry.getValue());
                it.remove();
            }
        }
    }

    private void update(Player player) {
        Set<NPC> targets = state.getMode() == NameplateState.Mode.SIGHT ? findVisible(player) : findTarget(player);
        Map<NPC, Label> mine = labels.computeIfAbsent(player.getUniqueId(), k -> new HashMap<>());
        for (Iterator<Map.Entry<NPC, Label>> it = mine.entrySet().iterator(); it.hasNext();) {
            Map.Entry<NPC, Label> entry = it.next();
            TextDisplay display = entry.getValue().display;
            if (!targets.contains(entry.getKey()) || !display.isValid() || display.getWorld() != player.getWorld()) {
                display.remove();
                it.remove();
            }
        }
        for (NPC target : targets) {
            show(player, target, mine);
        }
    }

    /** Spawns this viewer's label above the NPC, or moves/updates the one they already have. */
    private void show(Player player, NPC target, Map<NPC, Label> mine) {
        Entity entity = target.getEntity();
        Location at = entity.getLocation().add(0, entity.getHeight() + LABEL_OFFSET, 0);
        String text = Placeholders.replaceName(Messaging.parseComponents(target.getRawName()), player, target);
        Label label = mine.get(target);
        if (label == null) {
            TextDisplay display = player.getWorld().spawn(at, TextDisplay.class, d -> {
                d.setVisibleByDefault(false); // only the viewer gets to see it
                d.setPersistent(false); // never saved with the chunk
                d.setBillboard(Display.Billboard.CENTER);
                d.setSeeThrough(false); // blocks in front of the label hide it, unlike vanilla nametags
                d.setTeleportDuration(PERIOD_TICKS); // smooth movement for walking NPCs
                d.text(LegacyComponentSerializer.legacySection().deserialize(text));
            });
            player.showEntity(plugin, display);
            mine.put(target, new Label(display, text));
            return;
        }
        if (label.display.getLocation().distanceSquared(at) > 0.0001) {
            label.display.teleport(at);
        }
        if (!text.equals(label.text)) {
            label.display.text(LegacyComponentSerializer.legacySection().deserialize(text));
            label.text = text;
        }
    }

    /** HOVER: the main-registry NPC the player is looking straight at within range, if its name may be shown. */
    private Set<NPC> findTarget(Player player) {
        Location eye = player.getEyeLocation();
        RayTraceResult hit = player.getWorld().rayTrace(eye, eye.getDirection(), hoverRange,
                FluidCollisionMode.NEVER, true, 0.0, e -> e != player && eligible(e, player) != null);
        NPC npc = hit == null || hit.getHitEntity() == null ? null : eligible(hit.getHitEntity(), player);
        return npc == null ? Set.of() : Set.of(npc);
    }

    /** SIGHT: every main-registry NPC within range that the player can see and whose name may be shown. */
    private Set<NPC> findVisible(Player player) {
        Set<NPC> visible = new HashSet<>();
        double rangeSquared = sightRange * sightRange;
        for (Entity entity : player.getNearbyEntities(sightRange, sightRange, sightRange)) {
            NPC npc = eligible(entity, player);
            if (npc != null && entity.getLocation().distanceSquared(player.getLocation()) <= rangeSquared
                    && hasLineOfSight(player, entity)) {
                visible.add(npc);
            }
        }
        return visible;
    }

    /** True if nothing solid blocks the view between the player's eyes and the NPC. */
    private static boolean hasLineOfSight(Player player, Entity npc) {
        // TODO(human): decide what "can see" means — see the request in chat.
        return false;
    }

    private NPC eligible(Entity entity, Player viewer) {
        NPC npc = CitizensAPI.getNPCRegistry().getNPC(entity);
        if (npc == null || npc.getOwningRegistry() != CitizensAPI.getNPCRegistry() || !viewer.canSee(entity)
                || !state.allowsHoverName(npc)) {
            return null;
        }
        return npc;
    }

    private static void removeAll(Map<NPC, Label> viewerLabels) {
        viewerLabels.values().forEach(label -> label.display.remove());
    }
}
