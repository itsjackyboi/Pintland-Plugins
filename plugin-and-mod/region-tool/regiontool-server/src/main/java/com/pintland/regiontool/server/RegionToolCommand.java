package com.pintland.regiontool.server;

import com.pintland.regiontool.common.geom.Col;
import com.pintland.regiontool.common.geom.Neighbours;
import com.pintland.regiontool.common.geom.WgChunkCache;
import com.pintland.regiontool.common.geom.PolygonMath;
import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.server.bridge.RegionBridge;
import com.pintland.regiontool.server.bridge.WorldEditBridge;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.RegionType;
import java.util.ArrayList;
import java.util.Set;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

/**
 * {@code /regiontool status | selection <player> | reload}. Mostly for checking things by hand, and
 * for the end-to-end test, which reads a player's WorldEdit selection with it over RCON.
 */
final class RegionToolCommand implements TabExecutor {

    private final PintlandRegionToolPlugin plugin;

    RegionToolCommand(PintlandRegionToolPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "status" : args[0].toLowerCase();
        switch (sub) {
            case "status" -> {
                sender.sendMessage("Pintland Region Tool " + plugin.getPluginMeta().getVersion() + ": "
                        + plugin.channel().moddedCount() + " player(s) online with the mod, "
                        + plugin.borders().count() + " neighbour toggle(s).");
                for (Player p : Bukkit.getOnlinePlayers()) {
                    String v = plugin.channel().modVersion(p);
                    if (v != null) sender.sendMessage("  " + p.getName() + ": mod " + v
                            + (p.hasPermission(PintlandRegionToolPlugin.PERM_USE) ? "" : " (no permission)"));
                }
            }
            case "selection" -> {
                Player p = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : sender instanceof Player self ? self : null;
                if (p == null) {
                    sender.sendMessage("Usage: /regiontool selection <player>");
                    return true;
                }
                WorldEditBridge.Current cur = plugin.worldEdit().read(p);
                Shape s = cur.shape();
                if (s == null) {
                    sender.sendMessage("selection " + p.getName() + ": none" + (cur.note() == null ? "" : " (" + cur.note() + ")"));
                } else {
                    sender.sendMessage("selection " + p.getName() + ": " + s + " size " + s.width() + "x" + s.height() + "x" + s.depth()
                            + " columns " + PolygonMath.columns(s));
                }
            }
            case "region" -> {
                // WorldGuard's own /rg info answers in the background, which RCON never sees; this answers at once.
                if (args.length < 2) {
                    sender.sendMessage("Usage: /regiontool region <id> [world]");
                    return true;
                }
                World w = args.length > 2 ? Bukkit.getWorld(args[2]) : sender instanceof Player self ? self.getWorld() : Bukkit.getWorlds().get(0);
                ProtectedRegion r = w == null ? null : plugin.regions().get(w, args[1]);
                if (r == null) {
                    sender.sendMessage("region " + args[1] + ": none");
                } else {
                    Shape s = RegionBridge.shapeOf(r);
                    sender.sendMessage("region " + r.getId() + ": " + s + " priority " + r.getPriority()
                            + " neighbour " + plugin.borders().get(w.getName(), r.getId()));
                }
            }
            case "verify" -> {
                World w = args.length > 1 ? Bukkit.getWorld(args[1]) : sender instanceof Player self ? self.getWorld() : Bukkit.getWorlds().get(0);
                if (w == null) {
                    sender.sendMessage("Usage: /regiontool verify [world]");
                    return true;
                }
                sender.sendMessage(verify(w, args.length > 2 && args[2].equalsIgnoreCase("load")));
            }
            case "reload" -> {
                plugin.reload();
                sender.sendMessage("Pintland Region Tool reloaded (config.yml and borders.yml).");
            }
            default -> sender.sendMessage("Usage: /regiontool <status|selection <player>|region <id> [world]|verify [world]|reload>");
        }
        return true;
    }

    /**
     * Checks every region in a world through WorldGuard's own lookup (the one it uses to protect
     * blocks): for each block column of each region, which regions does WorldGuard say cover it? That
     * must match the tool's copy of WorldGuard's rule exactly, and no two neighbours (same priority,
     * or toggled on) may share a column. One line back, so it reads well over RCON and in chat.
     */
    private String verify(World w, boolean loadChunks) {
        RegionManager rm = plugin.regions().manager(w);
        if (rm == null) return "verify " + w.getName() + ": WorldGuard has no regions for this world";
        List<ProtectedRegion> regions = new ArrayList<>();
        for (ProtectedRegion r : rm.getRegions().values()) {
            if (r.getType() != RegionType.GLOBAL) regions.add(r);
        }
        // WorldGuard keeps per-chunk region lists only for loaded chunks, so load them all to test those lists
        if (loadChunks) {
            for (ProtectedRegion r : regions) {
                Shape s = RegionBridge.shapeOf(r);
                for (int cz = (s.minZ() - 1) >> 4; cz <= (s.maxZ() + 1) >> 4; cz++) {
                    for (int cx = (s.minX() - 1) >> 4; cx <= (s.maxX() + 1) >> 4; cx++) w.getChunkAt(cx, cz);
                }
            }
        }
        Set<String> predicted = new java.util.HashSet<>();
        for (ProtectedRegion r : regions) {
            for (Col c : WgChunkCache.missed(RegionBridge.shapeOf(r))) predicted.add(r.getId() + "@" + c.x() + "," + c.z());
        }
        long checked = 0, mismatches = 0, explained = 0, shared = 0;
        String firstProblem = null;
        long budget = 5_000_000; // plenty for a test world; a live world with huge regions stops early
        for (ProtectedRegion r : regions) {
            Shape s = RegionBridge.shapeOf(r);
            int y = Math.max(s.minY(), Math.min(s.maxY(), 64));
            for (int z = s.minZ() - 1; z <= s.maxZ() + 1 && budget > 0; z++) {
                for (int x = s.minX() - 1; x <= s.maxX() + 1 && budget > 0; x++, budget--) {
                    checked++;
                    Set<ProtectedRegion> here = rm.getApplicableRegions(BlockVector3.at(x, y, z)).getRegions();
                    boolean wg = here.contains(r), tool = s.contains(x, y, z);
                    if (wg != tool) {
                        mismatches++;
                        if (!wg && predicted.contains(r.getId() + "@" + x + "," + z)) {
                            explained++;
                            continue;
                        }
                        if (firstProblem == null) firstProblem = r.getId() + " at " + x + "," + z + " (WorldGuard " + wg + ", tool " + tool + ")";
                    }
                    if (wg) {
                        for (ProtectedRegion o : here) {
                            if (o != r && o.getType() != RegionType.GLOBAL && o.getId().compareTo(r.getId()) > 0
                                    && Neighbours.isNeighbour(r.getPriority(), o.getPriority(), plugin.borders().get(w.getName(), o.getId()))) {
                                shared++;
                                if (firstProblem == null) firstProblem = r.getId() + " and " + o.getId() + " share " + x + "," + z;
                            }
                        }
                    }
                }
            }
        }
        return "verify " + w.getName() + ": " + regions.size() + " regions, " + checked + " columns checked, " + mismatches
                + " mismatches (" + explained + " on chunk lines WorldGuard skips, " + (mismatches - explained) + " unexplained), "
                + shared + " shared between neighbours" + (budget <= 0 ? " (stopped early: very large regions)" : "")
                + (firstProblem == null ? "" : ". First: " + firstProblem);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return List.of("status", "selection", "region", "verify", "reload");
        if (args.length == 2 && args[0].equalsIgnoreCase("selection")) return null; // player names
        return List.of();
    }
}
