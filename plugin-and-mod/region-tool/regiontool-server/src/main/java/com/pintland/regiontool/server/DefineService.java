package com.pintland.regiontool.server;

import com.pintland.regiontool.common.geom.Neighbours;
import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.common.geom.WgChunkCache;
import com.pintland.regiontool.common.net.Messages;
import com.pintland.regiontool.common.net.Protocol;
import com.pintland.regiontool.server.bridge.RegionBridge;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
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
 *       neighbours at that priority it would overlap. Any overlap refuses the define. The only way
 *       round it is a different priority, which makes the region sit inside the other instead.</li>
 *   <li>Set the shape as the player's WorldEdit selection and run {@code /rg define} or
 *       {@code /rg redefine} as the player, so WorldGuard's own permissions and messages apply.</li>
 *   <li>Wait for WorldGuard (it saves in the background), then set the priority the same way.</li>
 * </ol>
 */
public final class DefineService {

    /** WorldGuard works in the background; give it this long before calling it a failure. */
    private static final int WAIT_TICKS = 200;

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
        Shape shape = req.shape();
        String problem = shape == null ? "there is no selection" : shape.problem();
        if (problem != null) {
            reply.accept(error(id, "Can't use that selection: " + problem + "."));
            return;
        }
        shape = shape.clampY(world.getMinHeight(), world.getMaxHeight() - 1);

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

        // Snapshot the nearby regions here on the main thread, then do the column scan off it.
        List<Messages.Region> nearby = plugin.regions().near(world, shape.minX(), shape.minZ(), shape.maxX(), shape.maxZ(), 1);
        Shape finalShape = shape;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<Messages.Clash> clashes = Neighbours.clashes(finalShape, Neighbours.of(nearby, id, priority, finalShape), Protocol.MAX_OVERLAP_SAMPLES);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) return;
                if (!clashes.isEmpty()) {
                    reply.accept(new Messages.Result("overlap", id, Neighbours.overlapMessage(clashes, priority), priority, clashes));
                    return;
                }
                run(player, id, redefine, priority, finalShape, reply);
            });
        });
    }

    private void run(Player player, String id, boolean redefine, int priority, Shape shape, Consumer<Messages.Result> reply) {
        World world = player.getWorld();
        plugin.worldEdit().write(player, shape);
        plugin.channel().noteToolSelection(player, shape);
        String cmd = (redefine ? "rg redefine " : "rg define ") + id;
        plugin.getLogger().info(player.getName() + " is running /" + cmd + " from the region tool");
        player.performCommand(cmd);

        new BukkitRunnable() {
            int waited;
            boolean prioritySent;

            @Override
            public void run() {
                if (!player.isOnline()) {
                    cancel();
                    return;
                }
                ProtectedRegion r = plugin.regions().get(world, id);
                boolean shaped = r != null && shape.equals(RegionBridge.shapeOf(r));
                if (shaped && r.getPriority() == priority) {
                    int skipped = WgChunkCache.missed(shape).size();
                    String warn = skipped == 0 ? "" : " Warning: " + skipped + (skipped == 1 ? " block sits" : " blocks sit")
                            + " on a chunk line WorldGuard skips, so " + (skipped == 1 ? "it isn't" : "they aren't") + " protected. Use Fix in the editor.";
                    reply.accept(new Messages.Result("ok", r.getId(), (redefine ? "Redefined " : "Defined ") + r.getId()
                            + " (" + shape.kind() + ", priority " + priority + ")." + warn, priority, List.of()));
                    cancel();
                } else if (shaped && !prioritySent) {
                    prioritySent = true;
                    player.performCommand("rg setpriority -w " + world.getName() + " " + id + " " + priority);
                } else if ((waited += 5) > WAIT_TICKS) {
                    String why = !shaped
                            ? "WorldGuard didn't " + (redefine ? "redefine" : "define") + " '" + id + "'. Check chat for its message (often a missing permission)."
                            : "The region was saved, but its priority couldn't be set to " + priority + ". Check chat for WorldGuard's message.";
                    reply.accept(new Messages.Result(shaped ? "partial" : "denied", id, why, priority, List.of()));
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 5L, 5L);
    }

    private static Messages.Result error(String id, String msg) {
        return new Messages.Result("error", id.toLowerCase(Locale.ROOT), msg, 0, List.of());
    }
}
