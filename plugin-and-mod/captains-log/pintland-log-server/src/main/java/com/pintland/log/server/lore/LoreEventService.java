package com.pintland.log.server.lore;

import com.google.gson.JsonObject;
import com.pintland.log.server.PintlandLogPlugin;
import com.pintland.log.server.db.LogRepository;
import com.pintland.log.server.db.ScrapbookRepository;
import com.pintland.log.server.entry.EntryService;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.scheduler.BukkitTask;

/**
 * Route maps for lore events only (decided 2026-11-13: no daily tracking). A GM records a Concept
 * while it runs ({@code /log event start <id> [players...|radius <n>]}, {@code /log event stop}); the
 * finished chart lands in each participant's journal so they can retrace their steps afterwards.
 * For Concepts already played, a GM lays down the stops by hand ({@code /log event route add}) and
 * renders the chart with {@code /log event render}.
 */
public final class LoreEventService implements Listener {

    private record Active(String id, String title, Set<UUID> players, double radius, String gm, BukkitTask sampler) {}

    private final PintlandLogPlugin plugin;
    private final Map<String, Active> active = new ConcurrentHashMap<>();
    private final List<ScrapbookRepository.Point> buffer = new ArrayList<>();

    public LoreEventService(PintlandLogPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isActive(String id) {
        return active.containsKey(id);
    }

    public Set<String> activeIds() {
        return active.keySet();
    }

    /** Start recording. {@code players} empty means "everyone within radius of the GM" (or everyone online if radius is 0). */
    public void start(String id, String title, Set<UUID> players, double radius, Player gm) {
        long every = 20L * Math.max(1, plugin.logConfig().loreSampleSeconds());
        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, () -> sample(id), every, every);
        active.put(id, new Active(id, title, new HashSet<>(players), radius, gm == null ? null : gm.getUniqueId().toString(), task));
        String by = gm == null ? "console" : gm.getUniqueId().toString();
        plugin.database().submit(() -> {
            plugin.scrapbook().startEvent(id, title, by, System.currentTimeMillis());
            return null;
        });
    }

    private void sample(String id) {
        Active a = active.get(id);
        if (a == null) {
            return;
        }
        Player gm = a.gm() == null ? null : Bukkit.getPlayer(UUID.fromString(a.gm()));
        long now = System.currentTimeMillis();
        List<ScrapbookRepository.Point> pts = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            boolean in = a.players().isEmpty()
                    ? a.radius() <= 0 || (gm != null && gm.getWorld() == p.getWorld() && gm.getLocation().distance(p.getLocation()) <= a.radius())
                    : a.players().contains(p.getUniqueId());
            if (in) {
                if (a.players().isEmpty() && a.radius() > 0) {
                    a.players().add(p.getUniqueId()); // once in, stays a participant
                }
                pts.add(new ScrapbookRepository.Point(p.getUniqueId().toString(), now, p.getWorld().getName(),
                        p.getLocation().getBlockX(), p.getLocation().getBlockZ()));
            }
        }
        if (!pts.isEmpty()) {
            plugin.database().submit(() -> {
                plugin.scrapbook().addPoints(id, pts);
                return null;
            });
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        for (Active a : active.values()) {
            if (a.players().contains(p.getUniqueId()) || (a.players().isEmpty() && a.radius() <= 0)) {
                var s = new ScrapbookRepository.Stop("fell here", "death", p.getUniqueId().toString(), p.getWorld().getName(),
                        p.getLocation().getBlockX(), p.getLocation().getBlockZ(), System.currentTimeMillis());
                plugin.database().submit(() -> {
                    plugin.scrapbook().addStop(a.id(), s);
                    return null;
                });
            }
        }
    }

    /** Stop recording and give every participant their chart. */
    public void stop(String id, Consumer<String> report) {
        Active a = active.remove(id);
        if (a != null) {
            a.sampler().cancel();
        }
        plugin.database().submit(() -> {
            plugin.scrapbook().stopEvent(id, System.currentTimeMillis());
            return null;
        });
        render(id, null, report);
    }

    /** A hand-placed stop on an event's route (for Concepts played before recording existed). */
    public void addStop(String id, String label, Player gm) {
        var s = new ScrapbookRepository.Stop(label, "stop", null, gm.getWorld().getName(),
                gm.getLocation().getBlockX(), gm.getLocation().getBlockZ(), System.currentTimeMillis());
        plugin.database().submit(() -> {
            if (plugin.scrapbook().eventTitle(id).isEmpty()) {
                plugin.scrapbook().startEvent(id, id, gm.getUniqueId().toString(), System.currentTimeMillis());
                plugin.scrapbook().stopEvent(id, System.currentTimeMillis());
            }
            plugin.scrapbook().addStop(id, s);
            return null;
        });
    }

    /**
     * Render and hand out the chart. {@code recipients} null means everyone who took part (from the
     * recording), or the six Liquor Kings' accounts if nobody was recorded.
     */
    public void render(String id, Set<UUID> recipients, Consumer<String> report) {
        plugin.database().submit(() -> new Object[] {
                plugin.scrapbook().eventTitle(id).orElse(id), plugin.scrapbook().points(id), plugin.scrapbook().stops(id),
                plugin.scrapbook().participants(id), plugin.repository().kingAccounts()
        }).whenComplete((r, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (err != null) {
                report.accept("Could not read the event: " + err.getMessage());
                return;
            }
            String title = (String) r[0];
            @SuppressWarnings("unchecked") List<ScrapbookRepository.Point> points = (List<ScrapbookRepository.Point>) r[1];
            @SuppressWarnings("unchecked") List<ScrapbookRepository.Stop> stops = (List<ScrapbookRepository.Stop>) r[2];
            @SuppressWarnings("unchecked") Set<String> participants = (Set<String>) r[3];
            if (points.isEmpty() && stops.isEmpty()) {
                report.accept("Nothing recorded for " + id + " yet.");
                return;
            }
            String worldName = !points.isEmpty() ? points.get(0).world() : stops.get(0).world();
            World world = Bukkit.getWorld(worldName);
            if (world == null) {
                report.accept("World " + worldName + " is not loaded.");
                return;
            }
            int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
            for (var p : points) {
                minX = Math.min(minX, p.x()); maxX = Math.max(maxX, p.x()); minZ = Math.min(minZ, p.z()); maxZ = Math.max(maxZ, p.z());
            }
            for (var s : stops) {
                minX = Math.min(minX, s.x()); maxX = Math.max(maxX, s.x()); minZ = Math.min(minZ, s.z()); maxZ = Math.max(maxZ, s.z());
            }
            int pad = 48, maxSpan = plugin.logConfig().loreMaxSpan();
            minX -= pad; minZ -= pad; maxX += pad; maxZ += pad;
            int span = Math.min(maxSpan, Math.max(maxX - minX, maxZ - minZ));
            int stride = Math.max(1, span / 256);
            int gw = Math.min(maxSpan, maxX - minX) / stride + 1, gh = Math.min(maxSpan, maxZ - minZ) / stride + 1;
            @SuppressWarnings("unchecked") Set<String> kings = (Set<String>) r[4];
            Set<UUID> to = recipients != null ? recipients : toUuids(participants.isEmpty() ? kings : participants);
            report.accept("Surveying " + gw + "x" + gh + " for the " + title + " chart...");
            new TerrainSampler(world, minX, minZ, stride, gw, gh, terrain -> {
                for (UUID u : to) {
                    giveChart(u, id, title, terrain, points, stops);
                }
                report.accept("Charts for " + title + " drawn into " + to.size() + " journal(s).");
            }).runTaskTimer(plugin, 1L, 1L);
        }));
    }

    private Set<UUID> toUuids(Set<String> s) {
        Set<UUID> out = new HashSet<>();
        for (String x : s) {
            out.add(UUID.fromString(x));
        }
        return out;
    }

    private void giveChart(UUID player, String id, String title, ChartRenderer.Terrain terrain,
                           List<ScrapbookRepository.Point> points, List<ScrapbookRepository.Stop> stops) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            byte[] png;
            try {
                png = ChartRenderer.render(terrain, points, stops, player.toString(), title, "Drawn from the voyage, " + plugin.dates().now().text());
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "Chart failed", e);
                return;
            }
            JsonObject meta = new JsonObject();
            meta.addProperty("image", true);
            meta.addProperty("fullPage", true);
            meta.addProperty("tape", false);
            meta.addProperty("title", title + ", the chart");
            meta.addProperty("event", id);
            try {
                var img = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png));
                meta.addProperty("w", img.getWidth());
                meta.addProperty("h", img.getHeight());
            } catch (Exception ignored) {
                // sizes default on the client
            }
            var stamp = plugin.dates().now();
            String uuid = player.toString();
            var item = new LogRepository.NewItem(UUID.randomUUID().toString(), LogRepository.Owner.player(uuid), "journal", "route-map",
                    System.currentTimeMillis(), stamp.absoluteDay(), stamp.text(), null, null, null, null, null, meta.toString());
            plugin.database().submit(() -> {
                plugin.repository().createBytes(item, png, "png", "server", "chart-" + id + "-" + uuid + "-" + System.currentTimeMillis());
                return plugin.repository().get(item.id()).orElseThrow();
            }).whenComplete((view, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
                Player online = Bukkit.getPlayer(player);
                if (err == null && online != null) {
                    plugin.channel().pushEntry(online, EntryService.Dto.entry(view));
                    online.sendMessage("§6[Log] §rA chart of " + title + " has been drawn into your journal.");
                }
            }));
        });
    }

    // ---- waypoints for Xaero's Minimap ---------------------------------------------------------

    /** Most waypoints offered at once, so a long Concept doesn't flood chat. */
    private static final int MAX_WAYPOINTS = 20;

    /**
     * Offer {@code target} the stops of a lore event so they can retrace it. Players whose mod
     * reported Xaero's Minimap (or when {@code forceXaero}) get Xaero share lines, which Xaero
     * turns into "[Add]" prompts; everyone else gets a readable list of coordinates.
     * Only participants get their own track and deaths; anyone may get the named stops.
     */
    public void sendWaypoints(Player target, String eventId, boolean forceXaero, Consumer<String> report) {
        String uuid = target.getUniqueId().toString();
        plugin.database().submit(() -> {
            var title = plugin.scrapbook().eventTitle(eventId);
            if (title.isEmpty()) {
                return null;
            }
            List<ScrapbookRepository.Stop> named = new ArrayList<>(), deaths = new ArrayList<>();
            for (var s : plugin.scrapbook().stops(eventId)) {
                if ("death".equals(s.kind())) {
                    if (uuid.equals(s.player())) {
                        deaths.add(s);
                    }
                } else {
                    named.add(s);
                }
            }
            List<ScrapbookRepository.Point> mine = new ArrayList<>();
            for (var pt : plugin.scrapbook().points(eventId)) {
                if (uuid.equals(pt.player())) {
                    mine.add(pt); // already ordered by time
                }
            }
            return new WaypointData(title.get(), named, deaths, mine);
        }).whenComplete((d, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (err != null) {
                plugin.getLogger().log(Level.WARNING, "Could not read waypoints for " + eventId, err);
                report.accept("§cCould not read that event's route.");
                return;
            }
            if (d == null) {
                report.accept("§cNo route has been recorded for \"" + eventId + "\" yet. A GM can lay one down with /log event route add "
                        + eventId + " <label>.");
                return;
            }
            var stops = d.named().stream().map(s -> new XaeroWaypoints.NamedStop(s.label(), s.x(), s.z(), dimensionKey(s.world()))).toList();
            var deaths = d.deaths().stream().map(s -> new XaeroWaypoints.NamedStop(s.label(), s.x(), s.z(), dimensionKey(s.world()))).toList();
            XaeroWaypoints.Track track = null;
            if (!d.track().isEmpty()) {
                var a = d.track().get(0);
                var b = d.track().get(d.track().size() - 1);
                track = new XaeroWaypoints.Track(a.x(), a.z(), dimensionKey(a.world()), b.x(), b.z(), dimensionKey(b.world()));
            }
            var list = XaeroWaypoints.forPlayer(d.title(), stops, track, deaths, MAX_WAYPOINTS);
            if (list.isEmpty()) {
                report.accept("\"" + d.title() + "\" has no stops or route for you yet.");
                return;
            }
            boolean xaero = forceXaero || plugin.channel().has(target, com.pintland.log.common.Protocol.CAP_XAERO);
            if (xaero) {
                // One line each: Xaero swaps every line for its own "[Add]" prompt.
                for (var w : list) {
                    target.sendMessage(XaeroWaypoints.share(w));
                }
                report.accept(list.size() + " waypoint(s) from \"" + d.title() + "\" offered to " + target.getName()
                        + ". Click [Add] on each one in chat.");
            } else {
                target.sendMessage("§6[Log] §rRetrace \"" + d.title() + "\":");
                for (var w : list) {
                    target.sendMessage("§7  " + w.initials() + "  §r" + w.name() + "§7 at " + w.x() + ", " + w.z());
                }
                report.accept("Sent " + list.size() + " stop(s) to " + target.getName()
                        + ". (Xaero's Minimap users: add \"xaero\" to get [Add] buttons.)");
            }
        }));
    }

    private record WaypointData(String title, List<ScrapbookRepository.Stop> named, List<ScrapbookRepository.Stop> deaths,
            List<ScrapbookRepository.Point> track) {}

    /** Bukkit world name to dimension key ({@code minecraft:the_nether}); unknown worlds keep their name. */
    private static String dimensionKey(String worldName) {
        World w = worldName == null ? null : Bukkit.getWorld(worldName);
        return w == null ? worldName : w.getKey().toString();
    }

    /** Samples the world a slice per tick so a big survey never lags the server. */
    private static final class TerrainSampler extends org.bukkit.scheduler.BukkitRunnable {
        private final World world;
        private final int minX, minZ, stride, gw, gh;
        private final ChartRenderer.Cell[][] cells;
        private final Consumer<ChartRenderer.Terrain> done;
        private int next;

        TerrainSampler(World world, int minX, int minZ, int stride, int gw, int gh, Consumer<ChartRenderer.Terrain> done) {
            this.world = world;
            this.minX = minX;
            this.minZ = minZ;
            this.stride = stride;
            this.gw = gw;
            this.gh = gh;
            this.cells = new ChartRenderer.Cell[gh][gw];
            this.done = done;
        }

        @Override
        public void run() {
            int budget = 3000;
            while (budget-- > 0 && next < gw * gh) {
                int gx = next % gw, gz = next / gw;
                next++;
                int x = minX + gx * stride, z = minZ + gz * stride;
                if (!world.isChunkGenerated(x >> 4, z >> 4)) {
                    cells[gz][gx] = new ChartRenderer.Cell(0, 0, false, false);
                    continue;
                }
                Block b = world.getHighestBlockAt(x, z);
                Material m = b.getType();
                boolean water = m == Material.WATER || m == Material.KELP || m == Material.SEAGRASS || m == Material.TALL_SEAGRASS;
                int rgb = b.getBlockData().getMapColor().asRGB();
                cells[gz][gx] = new ChartRenderer.Cell(rgb, b.getY(), water, true);
            }
            if (next >= gw * gh) {
                cancel();
                done.accept(new ChartRenderer.Terrain(minX, minZ, stride, cells));
            }
        }
    }
}
