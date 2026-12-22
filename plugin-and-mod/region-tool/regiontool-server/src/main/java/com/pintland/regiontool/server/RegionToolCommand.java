package com.pintland.regiontool.server;

import com.pintland.regiontool.common.geom.Col;
import com.pintland.regiontool.common.geom.Neighbours;
import com.pintland.regiontool.common.geom.Volume;
import com.pintland.regiontool.common.geom.WgChunkCache;
import com.pintland.regiontool.common.geom.PolygonMath;
import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.server.bridge.RegionBridge;
import com.pintland.regiontool.server.bridge.WorldEditBridge;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.RegionType;
import com.pintland.regiontool.api.Arena;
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
                        + plugin.borders().count() + " neighbour toggle(s), " + plugin.towns().count() + " shaped town(s), "
                        + plugin.arenas().all().size() + " play area(s).");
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
                World w = world(sender, args, 2, args.length);
                ProtectedRegion r = w == null ? null : plugin.regions().get(w, args[1]);
                if (r == null) {
                    sender.sendMessage("region " + args[1] + ": none");
                } else {
                    Towns.Town t = plugin.towns().of(w, r);
                    String s = plugin.towns().partsOf(w, r).stream().map(Shape::toString).collect(java.util.stream.Collectors.joining(" + "))
                            + (t == null || t.around().isEmpty() ? "" : " makes room for " + String.join(", ", t.around()));
                    sender.sendMessage("region " + r.getId() + ": " + s + " priority " + r.getPriority()
                            + " neighbour " + plugin.borders().get(w.getName(), r.getId()));
                }
            }
            case "at" -> {
                // which regions WorldGuard itself says cover one block
                World w = world(sender, args, 4, args.length);
                try {
                    int x = Integer.parseInt(args[1]), y = Integer.parseInt(args[2]), z = Integer.parseInt(args[3]);
                    sender.sendMessage("at " + x + " " + y + " " + z + ": " + String.join(", ", new java.util.TreeSet<>(
                            RegionBridge.manager(w).getApplicableRegionsIDs(BlockVector3.at(x, y, z)))));
                } catch (RuntimeException e) {
                    sender.sendMessage("Usage: /regiontool at <x> <y> <z> [world]");
                }
            }
            case "verify" -> {
                boolean load = args.length > 1 && args[args.length - 1].equalsIgnoreCase("load");
                World w = world(sender, args, 1, load ? args.length - 1 : args.length);
                if (w == null) {
                    sender.sendMessage("Usage: /regiontool verify [world]");
                    return true;
                }
                sender.sendMessage(verify(w, load));
            }
            case "arenas" -> {
                World w = world(sender, args, 1, args.length);
                List<Arena> list = plugin.arenas().all().stream().filter(a -> w != null && a.worldName().equals(w.getName())).toList();
                sender.sendMessage("play areas: " + list.size());
                for (Arena a : list) {
                    sender.sendMessage("  " + a.id() + ": " + a.name() + (a.town() == null ? "" : a.fullTown() ? ", the full town of " + a.town() : ", in " + a.town())
                            + ", " + (a.allGames() ? "every game" : a.games().isEmpty() ? "no games" : "only " + String.join(", ", new java.util.TreeSet<>(a.games())))
                            + (a.enabled() ? "" : ", switched off"));
                }
            }
            case "arena" -> {
                // everything about one play area, or whether a block is in it
                Arena a = args.length < 2 ? null : plugin.arenas().get(args[1]);
                if (a == null) {
                    sender.sendMessage(args.length < 2 ? "Usage: /regiontool arena <id> [x y z]" : "arena " + args[1] + ": none");
                } else if (args.length >= 5) {
                    try {
                        int x = Integer.parseInt(args[2]), y = Integer.parseInt(args[3]), z = Integer.parseInt(args[4]);
                        sender.sendMessage("arena " + a.id() + " at " + x + " " + y + " " + z + ": " + (a.contains(x, y, z) ? "inside" : "outside"));
                    } catch (NumberFormatException e) {
                        sender.sendMessage("Usage: /regiontool arena <id> [x y z]");
                    }
                } else {
                    sender.sendMessage("arena " + plugin.arenas().describe(a.id()));
                }
            }
            case "reload" -> {
                plugin.reload();
                sender.sendMessage("Pintland Region Tool reloaded (config.yml, borders.yml, towns.json and arenas.json).");
            }
            default -> sender.sendMessage("Usage: /regiontool <status|selection <player>|region <id> [world]|at <x> <y> <z> [world]|verify [world]|arenas [world]|arena <id> [x y z]|reload>");
        }
        return true;
    }

    /** The world named by the words from one place to another (names can have spaces), or the sender's own world. */
    private static World world(CommandSender sender, String[] args, int from, int to) {
        if (from < to) return Bukkit.getWorld(String.join(" ", java.util.Arrays.copyOfRange(args, from, to)));
        return sender instanceof Player self ? self.getWorld() : Bukkit.getWorlds().get(0);
    }

    /**
     * Checks every region in a world through WorldGuard's own lookup (the one it uses to protect
     * blocks): for each block column of each region, which regions does WorldGuard say cover it? That
     * must match the tool's copy of WorldGuard's rule exactly, and no two neighbours (same priority,
     * or toggled on) may share a column. One line back, so it reads well over RCON and in chat.
     */
    private String verify(World w, boolean loadChunks) {
        RegionManager rm = RegionBridge.manager(w);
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
            if (r instanceof TownRegion) continue; // a town's outline on file always reaches past its blocks
            for (Col c : WgChunkCache.missed(RegionBridge.shapeOf(r))) predicted.add(r.getId() + "@" + c.x() + "," + c.z());
        }
        long checked = 0, mismatches = 0, explained = 0, shared = 0;
        Set<String> sharedAt = new java.util.HashSet<>();
        String firstProblem = null;
        long budget = 20_000_000; // plenty for a test world; a live world with huge regions stops early
        for (ProtectedRegion r : regions) {
            Shape s = RegionBridge.shapeOf(r);
            Volume v = plugin.towns().volumeOf(w, r);
            for (int z = s.minZ() - 1; z <= s.maxZ() + 1 && budget > 0; z++) {
                for (int x = s.minX() - 1; x <= s.maxX() + 1 && budget > 0; x++) {
                    checked++;
                    // look where it matters: on and just past the floor and ceiling of every run of blocks here
                    int[] runs = v.spans(x, z);
                    Set<Integer> ys = new java.util.TreeSet<>();
                    ys.add((s.minY() + s.maxY()) / 2);
                    for (int i = 0; i < runs.length; i += 2) ys.addAll(List.of(runs[i] - 1, runs[i], runs[i + 1], runs[i + 1] + 1));
                    boolean wrong = false, both = false;
                    for (int y : ys) {
                        budget--;
                        boolean tool = false;
                        for (int i = 0; i < runs.length; i += 2) tool |= y >= runs[i] && y <= runs[i + 1];
                        Set<ProtectedRegion> here = rm.getApplicableRegions(BlockVector3.at(x, y, z)).getRegions();
                        boolean wg = here.contains(r);
                        if (wg != tool) {
                            if (!wrong) mismatches++;
                            if (!wrong && !wg && predicted.contains(r.getId() + "@" + x + "," + z)) explained++;
                            else if (firstProblem == null && !predicted.contains(r.getId() + "@" + x + "," + z)) {
                                firstProblem = r.getId() + " at " + x + "," + y + "," + z + " (WorldGuard " + wg + ", tool " + tool + ")";
                            }
                            wrong = true;
                        }
                        if (!wg || both) continue;
                        for (ProtectedRegion o : here) {
                            if (o != r && o.getType() != RegionType.GLOBAL
                                    && Neighbours.isNeighbour(r.getPriority(), o.getPriority(), plugin.borders().get(w.getName(), o.getId()))) {
                                // looked for from both towns' floors and ceilings, counted once
                                both = true;
                                String pair = r.getId().compareTo(o.getId()) < 0 ? r.getId() + " " + o.getId() : o.getId() + " " + r.getId();
                                if (!sharedAt.add(pair + " " + x + " " + z)) continue;
                                shared++;
                                if (firstProblem == null) firstProblem = r.getId() + " and " + o.getId() + " share " + x + "," + y + "," + z;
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
        if (args.length == 1) return List.of("status", "selection", "region", "at", "verify", "arenas", "arena", "reload");
        if (args.length == 2 && args[0].equalsIgnoreCase("arena")) return plugin.arenas().all().stream().map(Arena::id).toList();
        if (args.length == 2 && args[0].equalsIgnoreCase("selection")) return null; // player names
        return List.of();
    }
}
