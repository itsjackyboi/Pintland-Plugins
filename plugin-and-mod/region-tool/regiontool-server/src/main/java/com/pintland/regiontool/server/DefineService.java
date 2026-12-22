package com.pintland.regiontool.server;

import com.pintland.regiontool.common.geom.Neighbours;
import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.common.geom.Volume;
import com.pintland.regiontool.common.geom.WgChunkCache;
import com.pintland.regiontool.common.net.Messages;
import com.pintland.regiontool.common.net.Protocol;
import com.pintland.regiontool.server.bridge.RegionBridge;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.internal.permission.RegionPermissionModel;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

/**
 * Defines or redefines a region from the tool, as the player.
 *
 * <ol>
 *   <li>Check the id and the shape.</li>
 *   <li>Work out the region's priority (the one asked for, else its current one, else 0) and look for
 *       neighbours at that priority it would overlap. Any overlap refuses the define, unless the player
 *       has said which of the two keeps the shared blocks, or picks a different priority.</li>
 *   <li>Set the shape as the player's WorldEdit selection and run {@code /rg define} or
 *       {@code /rg redefine} as the player, so WorldGuard's own permissions and messages apply.</li>
 *   <li>Wait for WorldGuard (it saves in the background), then set the priority the same way.</li>
 *   <li>For anything WorldGuard can't write down (parts, slopes, room for another town), WorldGuard
 *       gets a plain outline and {@link Towns} gives the region its true shape.</li>
 * </ol>
 */
public final class DefineService {

    /** WorldGuard works in the background; give it this long before calling it a failure. */
    private static final int WAIT_TICKS = 200;
    private static final int MAX_PARTS = 16;

    private final PintlandRegionToolPlugin plugin;

    public DefineService(PintlandRegionToolPlugin plugin) {
        this.plugin = plugin;
    }

    public void define(Player player, Messages.Define req, Consumer<Messages.Result> reply) {
        String id = req.id() == null ? "" : req.id().trim();
        boolean redefine = "redefine".equalsIgnoreCase(req.mode());
        World world = player.getWorld();
        if (!ProtectedRegion.isValidId(id) || id.equalsIgnoreCase("__global__")) {
            reply.accept(error(id, "'" + id + "' isn't a valid region id. Use letters, numbers, _ and -."));
            return;
        }
        if (req.world() != null && !req.world().equals(world.getName())) {
            reply.accept(error(id, "That selection is in " + req.world() + ", but you are in " + world.getName() + "."));
            return;
        }
        List<Shape> parts = new ArrayList<>();
        int corners = 0;
        for (Shape p : req.parts()) {
            if (p.problem() != null) {
                reply.accept(error(id, "Can't use that selection: " + p.problem() + "."));
                return;
            }
            corners += p.points().size();
            parts.add(p.clampY(world.getMinHeight(), world.getMaxHeight() - 1));
        }
        if (parts.isEmpty() || parts.size() > MAX_PARTS || corners > Shape.MAX_POINTS) {
            reply.accept(error(id, parts.isEmpty() ? "Can't use that selection: there is no selection."
                    : "That town is too detailed: the most is " + MAX_PARTS + " parts and " + Shape.MAX_POINTS + " corners in all."));
            return;
        }

        ProtectedRegion existing = plugin.regions().get(world, id);
        if (redefine && existing == null) {
            reply.accept(error(id, "There is no region called '" + id + "' to redefine. Use Define."));
            return;
        }
        if (!redefine && existing != null) {
            reply.accept(error(id, "A region called '" + id + "' already exists. Use Redefine to change its shape."));
            return;
        }
        int priority = req.priority() != null ? req.priority() : existing != null ? existing.getPriority() : 0;

        // who gives way where two towns would own the same block
        List<String> take = known(world, id, req.take()), around = known(world, id, req.around());
        around.removeIf(a -> take.stream().anyMatch(a::equalsIgnoreCase));
        var may = new RegionPermissionModel(WorldGuardPlugin.inst().wrapPlayer(player));
        for (String other : take) {
            if (!may.mayRedefine(plugin.regions().get(world, other))) {
                reply.accept(error(id, "You aren't allowed to change " + other + ", so it can't give blocks to " + id + "."));
                return;
            }
        }

        // Snapshot the nearby regions here on the main thread, then do the column scan off it.
        Volume box = new Volume(parts, List.of());
        List<Messages.Region> nearby = plugin.regions().near(world, box.minX, box.minZ, box.maxX, box.maxZ, 1);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<Messages.Clash> clashes = Neighbours.clashes(id, parts, around, take, Neighbours.of(nearby, id, priority, parts), nearby, Protocol.MAX_OVERLAP_SAMPLES);
            boolean nothingLeft = clashes.isEmpty() && !around.isEmpty() && new Volume(parts, Neighbours.room(around, id, nearby)).isEmpty();
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) return;
                if (!clashes.isEmpty()) {
                    reply.accept(new Messages.Result("overlap", id, Neighbours.overlapMessage(clashes, priority), priority, clashes));
                } else if (nothingLeft) {
                    reply.accept(error(id, "Not saved: " + String.join(" and ", around) + " would keep every block, leaving nothing for " + id + "."));
                } else {
                    run(player, id, redefine, priority, parts, around, take, existing, reply);
                }
            });
        });
    }

    /** The ids of other regions that exist in this world, as WorldGuard spells them. */
    private List<String> known(World world, String self, List<String> ids) {
        List<String> out = new ArrayList<>();
        if (ids == null) return out;
        for (String i : ids) {
            ProtectedRegion r = i == null || i.equalsIgnoreCase(self) ? null : plugin.regions().get(world, i);
            if (r != null && RegionBridge.shapeOf(r) != null && !out.contains(r.getId())) out.add(r.getId());
        }
        return out;
    }

    private void run(Player player, String id, boolean redefine, int priority, List<Shape> parts, List<String> around, List<String> take,
                     ProtectedRegion before, Consumer<Messages.Result> reply) {
        World world = player.getWorld();
        Shape first = parts.get(0);
        // one level part that gives way to nobody is something WorldGuard can write down itself
        boolean plain = parts.size() == 1 && !first.isUneven() && around.isEmpty();
        Shape outline = plain ? first : Volume.outline(parts);
        plugin.worldEdit().write(player, outline);
        plugin.channel().noteToolSelection(player, outline);
        String cmd = (redefine ? "rg redefine " : "rg define ") + id;
        plugin.getLogger().info(player.getName() + " is running /" + cmd + " from the region tool");
        plugin.towns().setBusy(world, id, true);
        player.performCommand(cmd);

        new BukkitRunnable() {
            int waited;
            boolean prioritySent;

            @Override
            public void run() {
                if (!player.isOnline()) {
                    done();
                    return;
                }
                ProtectedRegion r = plugin.regions().get(world, id);
                boolean shaped = r != null && r != before && outline.equals(RegionBridge.shapeOf(r));
                if (shaped && r.getPriority() == priority) {
                    reply.accept(new Messages.Result("ok", r.getId(), finish(r), priority, List.of()));
                    done();
                } else if (shaped && !prioritySent) {
                    // without the world's name: WorldGuard can't read one with spaces in it, and uses the player's own world anyway
                    if (player.getWorld().equals(world)) {
                        prioritySent = true;
                        player.performCommand("rg setpriority " + id + " " + priority);
                    }
                } else if ((waited += 5) > WAIT_TICKS) {
                    if (shaped) finish(r); // the blocks are right even if the priority isn't
                    String why = !shaped
                            ? "WorldGuard didn't " + (redefine ? "redefine" : "define") + " '" + id + "'. Check chat for its message (often a missing permission)."
                            : "The region was saved, but its priority couldn't be set to " + priority + ". Check chat for WorldGuard's message.";
                    reply.accept(new Messages.Result(shaped ? "partial" : "denied", id, why, priority, List.of()));
                    done();
                }
            }

            private void done() {
                plugin.towns().setBusy(world, id, false);
                cancel();
            }

            /** WorldGuard has the region: give it its true shape, and have the others make room. */
            private String finish(ProtectedRegion r) {
                Towns towns = plugin.towns();
                RegionManager rm = RegionBridge.manager(world);
                if (plain) towns.forget(world, id);
                else towns.put(world, rm, r, parts, around, outline);
                for (String other : around) {
                    ProtectedRegion o = rm.getRegion(other);
                    if (o != null) towns.stopMakingRoom(world, rm, o, r.getId());
                }
                for (String other : take) {
                    ProtectedRegion o = rm.getRegion(other);
                    if (o != null) towns.makeRoom(world, rm, o, r.getId());
                }
                towns.tend();
                towns.saveWorldGuard(rm);
                StringBuilder sb = new StringBuilder(redefine ? "Redefined " : "Defined ").append(r.getId()).append(" (")
                        .append(parts.size() > 1 ? parts.size() + " parts" : first.kind()).append(", priority ").append(priority).append(").");
                if (!take.isEmpty()) sb.append(' ').append(String.join(" and ", take)).append(take.size() == 1 ? " now makes" : " now make").append(" room for it.");
                if (!around.isEmpty()) sb.append(" It makes room for ").append(String.join(" and ", around)).append('.');
                int skipped = plain ? WgChunkCache.missed(first).size() : 0;
                if (skipped > 0) {
                    sb.append(" Warning: ").append(skipped).append(skipped == 1 ? " block sits" : " blocks sit").append(" on a chunk line WorldGuard skips, so ")
                            .append(skipped == 1 ? "it isn't" : "they aren't").append(" protected. Use Fix in the editor.");
                }
                return sb.toString();
            }
        }.runTaskTimer(plugin, 5L, 5L);
    }

    private static Messages.Result error(String id, String msg) {
        return new Messages.Result("error", id.toLowerCase(Locale.ROOT), msg, 0, List.of());
    }
}
