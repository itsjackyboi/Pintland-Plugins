package com.pintland.arenaprobe;

import com.pintland.minigameshub.api.Minigame;
import com.pintland.regiontool.api.Arena;
import com.pintland.regiontool.api.ArenaService;
import com.pintland.regiontool.api.ArenasChangedEvent;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.BoundingBox;

/** Test server only. */
public final class ArenaProbe extends JavaPlugin implements Listener {

    private record Fake(String id, String displayName) implements Minigame {}

    private ArenaService arenas;
    private final List<String> events = new ArrayList<>();
    private final Map<String, Arena> held = new HashMap<>();
    private final Map<String, String> heldPrints = new HashMap<>();
    private final Map<String, PermissionAttachment> denied = new HashMap<>();

    @Override
    public void onEnable() {
        arenas = getServer().getServicesManager().load(ArenaService.class);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getServicesManager().register(Minigame.class, new Fake("probe_race", "Probe Race"), this, ServicePriority.Normal);
        getServer().getServicesManager().register(Minigame.class, new Fake("probe_hunt", "Probe Hunt"), this, ServicePriority.Normal);
    }

    @EventHandler
    public void onChange(ArenasChangedEvent e) {
        StringBuilder sb = new StringBuilder(Bukkit.isPrimaryThread() ? "main" : "OTHER THREAD");
        for (String id : new TreeSet<>(e.ids())) {
            Arena a = arenas.get(id);
            sb.append(' ').append(id).append(a == null ? "=gone" : a.enabled() ? "=on" : "=off");
        }
        events.add(sb.toString());
    }

    /** Everything about an arena in one short number: name, town, games and every column of its shape. */
    private static String print(Arena a) {
        BoundingBox b = a.bounds();
        long h = java.util.Objects.hash(a.id(), a.name(), a.town(), a.fullTown(), a.enabled(), a.allGames(), new TreeSet<>(a.games()), a.worldName(), b.toString());
        for (int z = (int) b.getMinZ(); z < b.getMaxZ(); z++) {
            for (int x = (int) b.getMinX(); x < b.getMaxX(); x++) h = h * 31 + Arrays.hashCode(a.column(x, z));
        }
        return Long.toHexString(h);
    }

    @Override
    public boolean onCommand(CommandSender to, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "" : args[0];
        switch (sub) {
            case "list" -> {
                to.sendMessage("probe: " + (arenas == null ? "no service" : arenas.all().size() + " arenas, api " + arenas.apiVersion()));
                if (arenas == null) return true;
                for (Arena a : arenas.all()) {
                    BoundingBox b = a.bounds();
                    to.sendMessage("probe " + a.id() + " | " + a.name() + " | " + a.town() + " | " + (a.fullTown() ? "full" : "part") + " | " + (a.enabled() ? "on" : "off") + " | "
                            + (a.allGames() ? "all" : String.join(",", new TreeSet<>(a.games()))) + " | " + (a.world() == null ? "NO WORLD" : "world") + " | "
                            + (int) b.getMinX() + "," + (int) b.getMinY() + "," + (int) b.getMinZ() + ".." + (int) b.getMaxX() + "," + (int) b.getMaxY() + "," + (int) b.getMaxZ()
                            + " | " + print(a));
                }
            }
            case "events" -> {
                to.sendMessage("probe events: " + events.size());
                events.forEach(e -> to.sendMessage("event " + e));
            }
            case "hold" -> {
                for (Arena a : arenas.all()) {
                    held.put(a.id(), a);
                    heldPrints.put(a.id(), print(a));
                }
                to.sendMessage("probe holds " + held.size());
            }
            case "held" -> {
                long same = held.values().stream().filter(a -> print(a).equals(heldPrints.get(a.id()))).count();
                long replaced = held.values().stream().filter(a -> arenas.get(a.id()) != a).count();
                to.sendMessage("probe held: " + same + " of " + held.size() + " unchanged, " + replaced + " replaced or gone");
            }
            case "compare" -> to.sendMessage(compare(arenas.get(args[1]), args[2]));
            case "shrink", "remove" -> {
                Arena any = arenas.all().get(0);
                RegionManager m = WorldGuard.getInstance().getPlatform().getRegionContainer().get(BukkitAdapter.adapt(any.world()));
                if (sub.equals("remove")) m.removeRegion(args[1]);
                else m.addRegion(new ProtectedCuboidRegion(args[1], BlockVector3.at(1020, 0, 20), BlockVector3.at(1030, 10, 30)));
                to.sendMessage("probe " + sub + " " + args[1] + ": " + (m.getRegion(args[1]) == null ? "gone" : "now " + m.getRegion(args[1]).getMinimumPoint()));
            }
            case "deny", "allow" -> {
                Player p = Bukkit.getPlayerExact(args[1]);
                PermissionAttachment old = denied.remove(args[1]);
                if (old != null) p.removeAttachment(old);
                if (sub.equals("deny")) denied.put(args[1], p.addAttachment(this, "pintland.regiontool.arenas", false));
                to.sendMessage("probe: may change play areas: " + p.hasPermission("pintland.regiontool.arenas"));
            }
            default -> to.sendMessage("arenaprobe list|events|hold|held|compare <arena> <region>|shrink <region>|remove <region>|deny <player>|allow <player>");
        }
        return true;
    }

    /** Every block in a wide box round the region: does the arena, asked from four other threads at once, say what WorldGuard says? */
    private String compare(Arena a, String region) {
        ProtectedRegion r = WorldGuard.getInstance().getPlatform().getRegionContainer().get(BukkitAdapter.adapt(a.world())).getRegion(region);
        if (r == null) return "probe compare: no region " + region;
        BlockVector3 lo = r.getMinimumPoint(), hi = r.getMaximumPoint();
        BoundingBox b = a.bounds();
        int x0 = Math.min(lo.x(), (int) b.getMinX()) - 2, x1 = Math.max(hi.x(), (int) b.getMaxX()) + 2, z0 = Math.min(lo.z(), (int) b.getMinZ()) - 2, z1 = Math.max(hi.z(), (int) b.getMaxZ()) + 2;
        int y0 = Math.min(lo.y(), (int) b.getMinY()) - 2, y1 = Math.max(hi.y(), (int) b.getMaxY()) + 2;
        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<long[]>> work = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                Callable<long[]> job = () -> {
                    long blocks = 0, inside = 0, wrong = 0;
                    for (int z = z0; z <= z1; z++) {
                        for (int x = x0; x <= x1; x++) {
                            int[] col = a.column(x, z);
                            for (int y = y0; y <= y1; y++) {
                                boolean in = a.contains(x, y, z), c = false;
                                for (int i = 0; i < col.length; i += 2) c |= y >= col[i] && y <= col[i + 1];
                                blocks++;
                                if (in) inside++;
                                if (in != r.contains(x, y, z) || in != c) wrong++;
                            }
                        }
                    }
                    return new long[] {blocks, inside, wrong};
                };
                work.add(pool.submit(job));
            }
            long blocks = 0, inside = 0, wrong = 0;
            for (Future<long[]> f : work) {
                blocks = f.get()[0];
                inside = f.get()[1];
                wrong += f.get()[2];
            }
            return "probe compare " + a.id() + " " + region + ": " + blocks + " blocks, " + inside + " inside, " + wrong + " wrong, on " + threads + " threads";
        } catch (Exception e) {
            return "probe compare failed: " + e;
        } finally {
            pool.shutdown();
        }
    }
}
