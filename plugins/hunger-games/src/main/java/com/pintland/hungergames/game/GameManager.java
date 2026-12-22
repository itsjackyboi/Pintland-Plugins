package com.pintland.hungergames.game;

import com.pintland.hungergames.HungerGamesPlugin;
import com.pintland.hungergames.arena.ArenaScan;
import com.pintland.hungergames.arena.BlockRules;
import com.pintland.hungergames.arena.Pos;
import com.pintland.hungergames.arena.SpotPicker;
import com.pintland.hungergames.arena.WorldChanges;
import com.pintland.hungergames.border.GameBorder;
import com.pintland.hungergames.config.Messages;
import com.pintland.hungergames.config.Settings;
import com.pintland.hungergames.loot.LootTier;
import com.pintland.hungergames.loot.LootZones;
import com.pintland.hungergames.player.Snapshot;
import com.pintland.hungergames.player.SnapshotStore;
import com.pintland.hungergames.voice.SpectatorVoice;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Chest;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Runs the round. Every method only ever touches players whose UUID is in the round's roster, plus the
 * blocks and entities the round itself created or a roster player changed (all recorded in
 * {@link WorldChanges}). It never selects "all players" or "all entities", so Citizens NPCs and everyone
 * not on the roster are left alone.
 */
public final class GameManager {

    private static final long END_DELAY_TICKS = 160; // long enough to read the win title
    private static final BlockFace[] FACINGS = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};

    private final HungerGamesPlugin plugin;
    private final SpectatorVoice voice;
    private final Roster roster;
    private final SnapshotStore snapshots;
    private final WorldChanges changes;
    private final BlockRules rules = new BlockRules();
    private final Map<UUID, Long> lastWarning = new ConcurrentHashMap<>();
    private volatile Game game;
    private SpotPicker picker;

    public GameManager(HungerGamesPlugin plugin, SpectatorVoice voice) {
        this.plugin = plugin;
        this.voice = voice;
        this.roster = new Roster(plugin.getDataFolder(), plugin.getLogger());
        this.snapshots = new SnapshotStore(plugin.getDataFolder());
        this.changes = new WorldChanges(plugin.getDataFolder(), plugin.getLogger());
    }

    public Game game() {
        return game;
    }

    public Roster roster() {
        return roster;
    }

    public WorldChanges changes() {
        return changes;
    }

    /** True from the moment a round is being set up until this player has been sent home. */
    public boolean inRound(UUID id) {
        Game g = game;
        return g != null && g.inRoster(id);
    }

    public List<String> allowedCommands() {
        return plugin.settings().allowedCommands();
    }

    private Messages messages() {
        return plugin.settings().messages();
    }

    /** Undoes anything a crash left behind. Snapshots are restored as their players join. */
    public void recover() {
        if (changes.hasRoundChanges()) {
            plugin.getLogger().info("A round didn't finish last time; putting the arena back.");
            changes.restoreAll();
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (snapshots.has(p.getUniqueId())) restoreSnapshot(p, true);
        }
    }

    // ------------------------------------------------------------------ start

    public void start(CommandSender sender, Location center) {
        if (refuseIfBusy(sender)) return;
        List<Player> players = new ArrayList<>();
        List<String> offline = new ArrayList<>();
        for (UUID id : roster.ids()) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || p.isDead()) offline.add(Roster.name(id));
            else players.add(p);
        }
        if (!offline.isEmpty()) {
            error(sender, "These roster players are offline or on the death screen: " + String.join(", ", offline)
                    + ". Wait for them or /hg remove them.");
            return;
        }
        if (players.size() < 2) {
            error(sender, "The roster needs at least 2 players. Add them one at a time with /hg add <player>. "
                    + "To try it alone, use /hg test.");
            return;
        }
        begin(sender, center, players, false, 1);
    }

    /**
     * Starts a round for another plugin with exactly these players, on an arena it already measured. They are saved,
     * emptied and standing in the arena. The /hg roster is left alone.
     *
     * @return null if the round is starting, or why it couldn't
     */
    public String startHosted(List<Player> players, Location center, double borderX, double borderZ, double size,
                              ArenaScan.Result arena, boolean test, RoundHost host) {
        if (game != null) return "a Hunger Games round is already running";
        if (arena.chestSpots().length == 0) return "there's nowhere to put chests";
        Settings s = plugin.settings().forSize(size);
        Game g = new Game(s, center, borderX, borderZ, test, 1);
        g.host = host;
        g.arena = arena;
        for (Player p : players) {
            g.roster.add(p.getUniqueId());
            g.names.put(p.getUniqueId(), p.getName());
        }
        game = g;
        picker = new SpotPicker(rules);
        spawnArena(g, center.getWorld(), Bukkit.getConsoleSender());
        List<Location> ring = ring(g, center.getWorld(), players.size());
        for (int i = 0; i < players.size(); i++) host.teleport(players.get(i), ring.get(i));
        beginCountdown(g, Bukkit.getConsoleSender(), players);
        return null;
    }

    /** Someone left a hosted round for good. What they carried stays behind. True if they were still in it. */
    public boolean leaveHosted(UUID id) {
        Game g = game;
        if (g == null || !g.hosted() || !g.roster.contains(id)) return false;
        Player p = Bukkit.getPlayer(id);
        boolean wasIn = g.alive.remove(id) && g.state != Game.State.ENDING;
        List<ItemStack> items = g.quitItems.remove(id);
        Location at = g.quitSpots.remove(id);
        if (wasIn && at == null && p != null) {
            items = carried(p);
            at = p.getLocation();
        }
        g.roster.remove(id);
        voice.remove(id);
        if (!wasIn) return false;
        if (at != null && items != null && at.isWorldLoaded()) dropTracked(at, items);
        messages().send(Audience.audience(g.online(g.roster)), "quit-out",
                Placeholder.unparsed("player", g.names.getOrDefault(id, "?")),
                Placeholder.unparsed("alive", String.valueOf(g.alive.size())));
        checkForWinner(g);
        return true;
    }

    /** Someone who logged off is back in a hosted round, in time. */
    public void backHosted(Player p) {
        Game g = game;
        if (g == null || !g.hosted() || !g.inRoster(p.getUniqueId())) return;
        g.quitItems.remove(p.getUniqueId());
        g.quitSpots.remove(p.getUniqueId());
        if (!g.isAlive(p.getUniqueId()) && !p.isDead()) p.setGameMode(GameMode.SPECTATOR);
        refreshView(g, p);
    }

    private static List<ItemStack> carried(Player p) {
        List<ItemStack> items = new ArrayList<>();
        for (ItemStack item : p.getInventory().getContents()) {
            if (item != null && !item.isEmpty()) items.add(item.clone());
        }
        return items;
    }

    /** Solo test: a full round with only this player. Nobody else is touched and the roster is left alone. */
    public void startTest(Player p, boolean fast) {
        if (refuseIfBusy(p)) return;
        if (p.isDead()) {
            error(p, "You can't start a test from the death screen.");
            return;
        }
        begin(p, p.getLocation(), new ArrayList<>(List.of(p)), true, fast ? 0.1 : 1);
    }

    private boolean refuseIfBusy(CommandSender sender) {
        if (game == null) return false;
        error(sender, "A round is already " + (game.state == Game.State.PREPARING ? "starting" : "running")
                + ". Use /hg stop first.");
        return true;
    }

    private void begin(CommandSender sender, Location center, List<Player> players, boolean test, double timeScale) {
        Settings s = plugin.settings();
        int half = (int) Math.ceil(s.borderSize() / 2);
        Settings.Arena a = s.arena();
        if (!ArenaScan.fits(half, a.scanBelow(), a.scanAbove())) {
            error(sender, "That border is too big to scan. Use a smaller /hg border or lower arena.scanAbove/scanBelow.");
            return;
        }
        Game g = new Game(s, center, test, timeScale);
        for (Player p : players) {
            g.roster.add(p.getUniqueId());
            g.names.put(p.getUniqueId(), p.getName());
        }
        game = g;
        picker = new SpotPicker(rules);
        info(sender, (test ? "Starting a solo TEST round" + (timeScale < 1 ? " (10x faster)" : "")
                : "Starting the Hunger Games with " + players.size() + " players")
                + ". Scanning the arena for reachable spots...");

        // Out of boats, seats and conversations with NPCs (whose camera is a seat) while the scan runs.
        for (Player p : players) p.leaveVehicle();

        g.scan = new ArenaScan(plugin, center.getWorld(), rules,
                center.getBlockX(), center.getBlockY(), center.getBlockZ(),
                half, a.scanBelow(), a.scanAbove(), a.maxDrop(), a.chunkCache(), s.ringRadius());
        BukkitTask progress = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (game != g || g.scan == null) return;
            Component bar = messages().get("scanning", Placeholder.unparsed("percent", String.valueOf(g.scan.percent())));
            if (sender instanceof Player sp) sp.sendActionBar(bar);
            for (Player p : g.online(g.roster)) if (p != sender) p.sendActionBar(bar);
        }, 10, 10);
        long started = System.currentTimeMillis();
        g.scan.start().whenComplete((result, ex) -> {
            if (!plugin.isEnabled()) return;
            Bukkit.getScheduler().runTask(plugin, () -> {
                progress.cancel();
                long millis = System.currentTimeMillis() - started;
                whenSettled(g, 0, () -> afterScan(g, sender, result, ex, millis));
            });
        });
    }

    /**
     * Waits up to 3 seconds for everyone to be back on their feet. An NPC conversation glides its camera back
     * first, and a snapshot taken before that would remember the camera's place instead of the player's.
     */
    private void whenSettled(Game g, int ticks, Runnable then) {
        if (game != g) return;
        List<Player> seated = g.online(g.roster).stream().filter(Player::isInsideVehicle).toList();
        if (seated.isEmpty() || ticks >= 60) {
            seated.forEach(Player::leaveVehicle);
            then.run();
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> whenSettled(g, ticks + 5, then), 5);
    }

    private void afterScan(Game g, CommandSender sender, ArenaScan.Result result, Throwable ex, long millis) {
        if (game != g) return; // stopped while scanning
        g.scan = null;
        if (ex != null) {
            Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
            error(sender, "Arena scan failed: " + cause.getMessage());
            stop();
            return;
        }
        World world = g.world();
        if (world == null) {
            error(sender, "The arena world was unloaded. Start cancelled.");
            stop();
            return;
        }
        g.arena = result;
        info(sender, "Arena scanned in " + String.format("%.1f", millis / 1000.0) + "s: " + result.reachable()
                + " reachable spots, " + result.chestSpots().length + " good for chests.");
        if (result.chestSpots().length == 0) {
            error(sender, "Nowhere reachable to put chests. Start somewhere more open.");
            stop();
            return;
        }

        // Anyone who quit or died while scanning sits this one out (nothing was changed on them yet).
        List<Player> players = new ArrayList<>();
        List<String> dropped = new ArrayList<>();
        for (UUID id : List.copyOf(g.roster)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && !p.isDead()) {
                players.add(p);
            } else {
                g.roster.remove(id);
                dropped.add(g.names.get(id));
            }
        }
        if (!dropped.isEmpty()) error(sender, "Left out (quit or died): " + String.join(", ", dropped));
        if (players.size() < (g.test ? 1 : 2)) {
            error(sender, "Not enough players left. Start cancelled.");
            stop();
            return;
        }

        // Snapshot everyone before anything changes. Nothing is touched if a save fails.
        for (Player p : players) {
            if (snapshots.has(p.getUniqueId())) restoreSnapshot(p, false); // left over from a crash
            p.closeInventory(); // crafting-grid and cursor items go back into the inventory first
        }
        for (Player p : players) {
            try {
                snapshots.save(p.getUniqueId(), Snapshot.of(p));
            } catch (IOException e) {
                players.forEach(q -> snapshots.delete(q.getUniqueId()));
                error(sender, "Couldn't save " + p.getName() + "'s snapshot (" + e.getMessage() + "). Nothing was changed.");
                stop();
                return;
            }
        }

        spawnArena(g, world, sender);
        List<Location> ring = ring(g, world, players.size());
        List<CompletableFuture<?>> moves = new ArrayList<>();
        List<Player> arrived = java.util.Collections.synchronizedList(new ArrayList<>());
        for (int i = 0; i < players.size(); i++) {
            Player p = players.get(i);
            p.leaveVehicle();
            moves.add(p.teleportAsync(ring.get(i), PlayerTeleportEvent.TeleportCause.PLUGIN)
                    .thenAccept(ok -> {
                        if (ok) arrived.add(p);
                    })
                    .exceptionally(t -> null));
        }
        CompletableFuture.allOf(moves.toArray(CompletableFuture[]::new)).whenComplete((v, t) ->
                Bukkit.getScheduler().runTask(plugin, () -> beginCountdown(g, sender, List.copyOf(arrived))));
    }

    /** Places the starter chests, the scattered chests and the enchanting tables. */
    private void spawnArena(Game g, World w, CommandSender sender) {
        Settings.Chests c = g.settings.chests();
        long[] spots = g.arena.chestSpots();
        int sx = g.center.getBlockX(), sz = g.center.getBlockZ();
        double half = g.settings.borderSize() / 2;
        double ringClear = g.settings.ringRadius() + 3;

        List<Long> center = picker.pick(w, spots, s -> dist(s, sx, sz) <= c.centerRadius(), c.center(), 2, g.rnd);
        if (center.size() < c.center()) {
            center.addAll(picker.pick(w, spots, s -> dist(s, sx, sz) <= Math.max(c.centerRadius() * 2.5, ringClear),
                    c.center() - center.size(), 2, g.rnd));
        }
        for (long s : center) placeChest(g, w, s, LootTier.CENTER, null);

        int middle = 0, outer = 0;
        for (long s : picker.pick(w, spots, s -> dist(s, sx, sz) > ringClear, c.random(), c.minSpacing(), g.rnd)) {
            LootTier tier = LootZones.tierFor(Pos.x(s) + 0.5 - g.border.centerX(), Pos.z(s) + 0.5 - g.border.centerZ(),
                    half, c.middleRing(), g.rnd);
            if (tier == null) tier = LootTier.OUTER;
            placeChest(g, w, s, tier, null);
            if (tier == LootTier.MIDDLE) middle++;
            else if (tier == LootTier.OUTER) outer++;
        }

        int tables = 0;
        for (long s : picker.pick(w, spots, s -> dist(s, sx, sz) > ringClear, c.enchantingTables(),
                Math.max(c.minSpacing() * 2, half * 0.6), g.rnd)) {
            place(g, block(w, s), Material.ENCHANTING_TABLE.createBlockData());
            tables++;
        }
        changes.save();
        info(sender, "Spawned " + center.size() + " starter chests, " + middle + " middle-ring and " + outer
                + " outer chests, and " + tables + " enchanting table(s).");
        if (center.size() < c.center() || middle + outer < c.random() || tables < c.enchantingTables()) {
            error(sender, "Not every chest/table fit (only reachable open spots are used). That's fine to play with.");
        }
    }

    private void place(Game g, Block b, BlockData data) {
        if (g.hosted()) g.host.place(b, data);
        else changes.place(b, data);
    }

    private Block placeChest(Game g, World w, long s, LootTier tier, Component name) {
        Block b = block(w, s);
        Chest data = (Chest) Material.CHEST.createBlockData();
        data.setFacing(FACINGS[g.rnd.nextInt(FACINGS.length)]);
        place(g, b, data);
        picker.take(s);
        g.chests.put(s, tier);
        if (b.getState(false) instanceof org.bukkit.block.Chest chest) {
            if (name != null) chest.customName(name);
            g.settings.loot().get(tier).fill(chest.getBlockInventory(), g.rnd);
        }
        return b;
    }

    /** Evenly spaced standing spots around the start point, each facing the middle. */
    private List<Location> ring(Game g, World w, int count) {
        long[] spots = g.arena.ringSpots();
        double cx = g.center.getBlockX() + 0.5, cz = g.center.getBlockZ() + 0.5;
        int cy = g.center.getBlockY();
        double radius = g.settings.ringRadius();
        double offset = g.rnd.nextDouble() * Math.PI * 2;
        List<Long> used = new ArrayList<>();
        List<Location> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            double angle = offset + Math.PI * 2 * i / count;
            double tx = cx + radius * Math.cos(angle), tz = cz + radius * Math.sin(angle);
            long best = g.arena.start();
            double bestScore = Double.MAX_VALUE;
            for (long s : spots) {
                if (g.isChest(s) || tooClose(s, used) || !standable(w, s)) continue;
                double dx = Pos.x(s) + 0.5 - tx, dz = Pos.z(s) + 0.5 - tz, dy = Pos.y(s) - cy;
                double score = dx * dx + dz * dz + 4 * dy * dy;
                if (score < bestScore) {
                    bestScore = score;
                    best = s;
                }
            }
            used.add(best);
            Location l = new Location(w, Pos.x(best) + 0.5, Pos.y(best), Pos.z(best) + 0.5);
            Vector look = new Vector(cx - l.getX(), 0, cz - l.getZ());
            if (look.lengthSquared() > 0.01) l.setDirection(look);
            out.add(l);
        }
        return out;
    }

    private static boolean tooClose(long s, List<Long> used) {
        for (long o : used) {
            double dx = Pos.x(s) - Pos.x(o), dz = Pos.z(s) - Pos.z(o);
            if (dx * dx + dz * dz < 4 && Math.abs(Pos.y(s) - Pos.y(o)) < 2) return true;
        }
        return false;
    }

    private boolean standable(World w, long s) {
        Block b = block(w, s);
        return rules.passable(b.getType()) && rules.passable(b.getRelative(BlockFace.UP).getType());
    }

    private void beginCountdown(Game g, CommandSender sender, List<Player> arrived) {
        if (game != g) return;
        List<Player> players = new ArrayList<>();
        for (Player p : arrived) {
            // Without a snapshot on disk nobody's things may be touched.
            if (p.isOnline() && !p.isDead() && (g.hosted() || snapshots.has(p.getUniqueId()))) players.add(p);
        }
        for (UUID id : List.copyOf(g.roster)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && players.contains(p)) continue;
            g.roster.remove(id); // couldn't be moved in: they get their things back now or when they rejoin
            if (p != null && !g.hosted()) restoreSnapshot(p, false);
        }
        if (players.size() < (g.test ? 1 : 2)) {
            error(sender, "Not enough players made it into the arena. Start cancelled.");
            stop();
            return;
        }
        for (Player p : players) {
            wipe(p, g.settings.startingLevels());
            g.border.apply(p);
            g.alive.add(p.getUniqueId());
            g.kills.put(p.getUniqueId(), 0);
        }
        g.countdown = g.settings.countdownSeconds();
        g.state = Game.State.COUNTDOWN;
        g.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> tick(g), 0, 20);
        info(sender, "Players are in the ring. Countdown started.");
    }

    private static void wipe(Player p, int levels) {
        p.closeInventory();
        p.setItemOnCursor(null);
        p.getInventory().clear();
        p.setGameMode(GameMode.SURVIVAL);
        p.setAllowFlight(false); // an earlier /fly would still be on
        var max = p.getAttribute(Attribute.MAX_HEALTH);
        p.setHealth(max == null ? 20 : max.getValue());
        p.setFoodLevel(20);
        p.setSaturation(5);
        p.setExhaustion(0);
        p.clearActivePotionEffects();
        p.setFireTicks(0);
        p.setFallDistance(0);
        p.setRemainingAir(p.getMaximumAir());
        p.setTotalExperience(0);
        p.setExp(0);
        p.setLevel(levels);
    }

    // ------------------------------------------------------------------ running

    private void tick(Game g) {
        World world = g.world();
        if (world == null) {
            plugin.getLogger().warning("Arena world is gone; stopping the round.");
            stop();
            return;
        }
        Messages m = messages();
        Audience everyone = Audience.audience(g.online(g.roster));
        if (g.state == Game.State.COUNTDOWN) {
            if (g.countdown > 0) {
                everyone.showTitle(Title.title(
                        m.get("countdown-title", Placeholder.unparsed("seconds", String.valueOf(g.countdown))),
                        m.get("countdown-subtitle"),
                        Title.Times.times(Duration.ZERO, Duration.ofMillis(1100), Duration.ZERO)));
                for (Player p : g.online(g.alive)) {
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1f);
                }
                g.countdown--;
                return;
            }
            g.state = Game.State.RUNNING;
            if (g.hosted()) g.host.started();
            g.nextDropAt = g.scaled(g.settings.chests().supplyDrops().firstAfterSeconds());
            everyone.showTitle(Title.title(m.get("go-title"), m.get("go-subtitle"),
                    Title.Times.times(Duration.ZERO, Duration.ofSeconds(2), Duration.ofMillis(500))));
            m.send(everyone, "go-chat");
            for (Player p : g.online(g.alive)) p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.6f, 1.2f);
            return;
        }
        if (g.state != Game.State.RUNNING) return;

        g.border.tick(g.online(g.roster), world, g.online(g.alive), m);
        int t = g.border.elapsed();
        Settings.Chests c = g.settings.chests();
        if (!g.refilled && c.refillAfterSeconds() > 0 && t >= g.scaled(c.refillAfterSeconds())) {
            g.refilled = true;
            refill(g, world);
            m.send(everyone, "refill");
            for (Player p : g.online(g.roster)) p.playSound(p.getLocation(), Sound.BLOCK_CHEST_OPEN, 1f, 0.8f);
        }
        Settings.SupplyDrops drops = c.supplyDrops();
        if (drops.enabled() && t >= g.nextDropAt) {
            g.nextDropAt = t + Math.max(1, g.scaled(drops.everySeconds()));
            for (int i = 0; i < drops.perDrop(); i++) supplyDrop(g, world, everyone);
        }
        for (long s : g.unopenedDrops) {
            // Forced, or it could only be seen from 32 blocks away.
            world.spawnParticle(Particle.END_ROD, g.online(g.roster), null, Pos.x(s) + 0.5, Pos.y(s) + 20, Pos.z(s) + 0.5,
                    50, 0.05, 10, 0.05, 0, null, true);
        }
        String size = GameBorder.format(g.border.size());
        for (Player p : g.online(g.roster)) {
            p.sendActionBar(m.get("actionbar",
                    Placeholder.unparsed("alive", String.valueOf(g.alive.size())),
                    Placeholder.unparsed("border", size),
                    Placeholder.unparsed("kills", String.valueOf(g.kills.getOrDefault(p.getUniqueId(), 0)))));
        }
        changes.saveIfDirty();
    }

    private void refill(Game g, World w) {
        for (Map.Entry<Long, LootTier> e : g.chests.entrySet()) {
            if (block(w, e.getKey()).getState(false) instanceof org.bukkit.block.Chest chest) {
                g.settings.loot().get(e.getValue()).fill(chest.getBlockInventory(), g.rnd);
            }
        }
    }

    private void supplyDrop(Game g, World w, Audience everyone) {
        double half = g.border.size() / 2 - 3;
        double cx = g.border.centerX(), cz = g.border.centerZ();
        List<Long> spot = picker.pick(w, g.arena.chestSpots(),
                s -> Math.abs(Pos.x(s) + 0.5 - cx) <= half && Math.abs(Pos.z(s) + 0.5 - cz) <= half,
                1, 8, g.rnd);
        if (spot.isEmpty()) return;
        long s = spot.getFirst();
        placeChest(g, w, s, LootTier.CENTER, messages().get("supply-drop-name"));
        g.unopenedDrops.add(s);
        changes.save();
        messages().send(everyone, "supply-drop",
                Placeholder.unparsed("x", String.valueOf(Pos.x(s))),
                Placeholder.unparsed("y", String.valueOf(Pos.y(s))),
                Placeholder.unparsed("z", String.valueOf(Pos.z(s))));
        for (Player p : g.online(g.roster)) p.playSound(p.getLocation(), Sound.BLOCK_BELL_USE, 1f, 1.4f);
    }

    /** A supply drop was opened: its beam turns off. */
    public void onChestOpened(Game g, Block b) {
        g.unopenedDrops.remove(Pos.pack(b.getX(), b.getY(), b.getZ()));
    }

    // ------------------------------------------------------------------ deaths

    public void onDeath(PlayerDeathEvent e) {
        Game g = game;
        Player p = e.getPlayer();
        UUID id = p.getUniqueId();
        if (g == null || !g.inRoster(id) || !g.isActive()) return;
        e.deathMessage(null);
        if (g.state != Game.State.RUNNING && g.state != Game.State.COUNTDOWN || !g.alive.remove(id)) {
            // Not a game death (e.g. /kill after the winner was shown): nothing falls, the snapshot covers it.
            e.getDrops().clear();
            e.setDroppedExp(0);
            return;
        }

        // Game items always fall where they died, even with keepInventory or a keep-inventory plugin.
        // They're spawned here so they can be tracked and removed when the round ends.
        List<ItemStack> items = new ArrayList<>();
        if (e.getKeepInventory()) {
            for (ItemStack item : p.getInventory().getContents()) {
                if (item != null && !item.isEmpty()) items.add(item.clone());
            }
        } else {
            items.addAll(e.getDrops());
        }
        e.getItemsToKeep().clear();
        e.getDrops().clear();
        e.setKeepInventory(false);
        e.setKeepLevel(false);
        e.setDroppedExp(0);
        dropTracked(p.getLocation(), items);

        g.deathSpots.put(id, p.getLocation());
        voice.add(id);
        Player killer = p.getKiller();
        if (g.hosted()) {
            boolean kill = killer != null && !killer.equals(p) && g.isAlive(killer.getUniqueId());
            g.host.death(id, kill ? killer.getUniqueId() : null);
        }
        Messages m = messages();
        Audience everyone = Audience.audience(g.online(g.roster));
        var alive = Placeholder.unparsed("alive", String.valueOf(g.alive.size()));
        var name = Placeholder.unparsed("player", p.getName());
        if (killer != null && !killer.equals(p) && g.isAlive(killer.getUniqueId())) {
            g.kills.merge(killer.getUniqueId(), 1, Integer::sum);
            if (g.settings.levelsPerKill() > 0) killer.giveExpLevels(g.settings.levelsPerKill());
            m.send(everyone, "eliminated-by", name, Placeholder.unparsed("killer", killer.getName()), alive);
        } else {
            m.send(everyone, "eliminated", name, alive);
        }
        m.send(p, "eliminated-self");
        for (Player r : g.online(g.roster)) r.playSound(r.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 0.4f, 0.6f);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline() && p.isDead()) p.spigot().respawn(); // skip the death screen
        });
        checkForWinner(g);
    }

    private void dropTracked(Location at, List<ItemStack> items) {
        World w = at.getWorld();
        for (ItemStack item : items) {
            if (item.containsEnchantment(Enchantment.VANISHING_CURSE)) continue;
            Item dropped = w.dropItemNaturally(at, item);
            Game g = game;
            if (g != null && g.hosted()) g.host.track(dropped);
            else changes.track(dropped);
        }
    }

    /** Last one standing wins. A solo test ends when its only player dies. Offline players still count. */
    private void checkForWinner(Game g) {
        if (g.state != Game.State.RUNNING && g.state != Game.State.COUNTDOWN) return;
        if (g.test ? g.alive.isEmpty() : g.alive.size() <= 1) {
            UUID winner = g.alive.isEmpty() ? null : g.alive.iterator().next();
            Bukkit.getScheduler().runTask(plugin, () -> end(g, winner));
        }
    }

    private void end(Game g, UUID winner) {
        if (game != g || g.state == Game.State.ENDING) return;
        g.state = Game.State.ENDING;
        g.winner = winner;
        g.won = true;
        Messages m = messages();
        String name = winner == null ? "Nobody" : g.names.getOrDefault(winner, "?");
        var tag = Placeholder.unparsed("player", name);
        Title.Times times = Title.Times.times(Duration.ofMillis(500), Duration.ofSeconds(6), Duration.ofSeconds(1));
        for (Player p : g.online(g.roster)) {
            boolean won = p.getUniqueId().equals(winner);
            p.showTitle(Title.title(
                    m.get(winner == null ? "no-winner-title" : "winner-title", tag),
                    m.get(won ? "win-subtitle" : "lose-subtitle", tag), times));
            p.playSound(p.getLocation(), won ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_WITHER_DEATH, 0.8f, 1f);
        }
        m.send(Audience.audience(g.online(g.roster)), winner == null ? "no-winner" : "winner", tag);
        plugin.getLogger().info("Hunger Games won by " + name + ".");
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (game == g) stop();
        }, END_DELAY_TICKS);
    }

    // ------------------------------------------------------------------ joins, quits, respawns

    public void onQuit(Player p) {
        Game g = game;
        UUID id = p.getUniqueId();
        if (g == null || !g.inRoster(id) || !g.isActive() || !g.isAlive(id)) return;
        if (g.state == Game.State.ENDING) return;
        g.quitItems.put(id, carried(p));
        g.quitSpots.put(id, p.getLocation());
        int grace = g.settings.rejoinGraceSeconds();
        messages().send(Audience.audience(g.online(g.roster)), "quit-grace",
                Placeholder.unparsed("player", p.getName()), Placeholder.unparsed("seconds", String.valueOf(grace)));
        if (g.hosted()) return; // the host keeps the time
        g.quitTimers.put(id, Bukkit.getScheduler().runTaskLater(plugin, () -> forfeit(g, id), grace * 20L + 1));
    }

    /** A player stayed offline too long: they're out, and what they carried drops where they left. */
    private void forfeit(Game g, UUID id) {
        g.quitTimers.remove(id);
        if (game != g || Bukkit.getPlayer(id) != null || !g.alive.remove(id)) return;
        Location at = g.quitSpots.get(id);
        List<ItemStack> items = g.quitItems.remove(id);
        if (at != null && items != null && at.isWorldLoaded()) dropTracked(at, items);
        voice.add(id);
        messages().send(Audience.audience(g.online(g.roster)), "quit-out",
                Placeholder.unparsed("player", g.names.getOrDefault(id, "?")),
                Placeholder.unparsed("alive", String.valueOf(g.alive.size())));
        checkForWinner(g);
    }

    public void onJoin(Player p) {
        Game g = game;
        UUID id = p.getUniqueId();
        if (g != null && g.hosted() && g.inRoster(id)) return; // see backHosted
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline()) return;
            if (g != null && game == g && g.inRoster(id) && g.isActive()) {
                BukkitTask timer = g.quitTimers.remove(id);
                if (timer != null) {
                    timer.cancel(); // back in time: carry on
                    g.quitItems.remove(id);
                    g.quitSpots.remove(id);
                } else if (!g.isAlive(id) && !p.isDead()) {
                    if (g.quitItems.remove(id) != null) p.getInventory().clear(); // already dropped for them
                    p.setGameMode(GameMode.SPECTATOR);
                    Location spot = g.quitSpots.getOrDefault(id, g.deathSpots.get(id));
                    if (spot != null) p.teleport(spot);
                }
                refreshView(g, p);
            } else if (snapshots.has(id)) {
                restoreSnapshot(p, true);
            }
        });
    }

    public void onRespawn(PlayerRespawnEvent e) {
        Game g = game;
        Player p = e.getPlayer();
        UUID id = p.getUniqueId();
        if (g != null && g.inRoster(id) && g.isActive()) {
            if (g.isAlive(id)) return;
            Location spot = g.deathSpots.get(id);
            if (spot != null && spot.isWorldLoaded()) e.setRespawnLocation(spot);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!p.isOnline() || game != g) return;
                p.setGameMode(GameMode.SPECTATOR);
                refreshView(g, p);
            });
        } else if (snapshots.has(id)) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (p.isOnline()) restoreSnapshot(p, true);
            });
        }
    }

    public void onWorldChange(Player p) {
        Game g = game;
        if (g != null && g.isActive() && g.inRoster(p.getUniqueId())) refreshView(g, p);
    }

    /** Re-applies what a respawn, relog or world change wipes on the client: the border. */
    private void refreshView(Game g, Player p) {
        if (p.getWorld().getUID().equals(g.worldId)) g.border.apply(p);
        else p.setWorldBorder(null);
    }

    // ------------------------------------------------------------------ stop / restore

    /**
     * Ends the round and puts everything back: every roster player goes home with their own things, then
     * the spawned chests and tables vanish, toggled doors and levers flip back, and the round's dropped
     * items and arrows are removed. Returns false if no round was running.
     */
    public boolean stop() {
        Game g = game;
        if (g == null) return false;
        game = null;
        if (g.scan != null) g.scan.cancel();
        if (g.task != null) g.task.cancel();
        g.quitTimers.values().forEach(BukkitTask::cancel);
        voice.clear();
        if (g.hosted()) {
            picker = null;
            if (g.won) g.host.ended(g.winner);
            else g.host.failed("the round was stopped");
            return true;
        }
        for (UUID id : g.roster) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) continue; // restored when they next join
            if (p.isDead()) p.spigot().respawn();
            p.setWorldBorder(null);
            restoreSnapshot(p, g.isActive());
        }
        changes.restoreAll();
        picker = null;
        return true;
    }

    /** Gives a player back what their snapshot holds. A dead player is finished off when they respawn. */
    private void restoreSnapshot(Player p, boolean notify) {
        Snapshot snap = snapshots.load(p.getUniqueId());
        if (snap == null || p.isDead()) return;
        p.closeInventory();
        snap.apply(p);
        snapshots.delete(p.getUniqueId());
        if (notify) messages().send(p, "game-over");
    }

    // ------------------------------------------------------------------ helpers used by the listeners

    /** A short chat warning, at most once every two seconds per player. */
    public void warn(Player p, String key) {
        long now = System.currentTimeMillis();
        Long last = lastWarning.get(p.getUniqueId());
        if (last != null && now - last < 2000) return;
        lastWarning.put(p.getUniqueId(), now);
        messages().send(p, key);
    }

    // ------------------------------------------------------------------ status

    public void status(CommandSender sender) {
        Game g = game;
        if (g == null) {
            info(sender, "No round running. Roster (" + roster.ids().size() + "): " + String.join(", ", roster.names()));
            return;
        }
        World w = g.world();
        info(sender, "State: " + g.state + (g.test ? " (solo test)" : "") + " in " + (w == null ? "?" : w.getName())
                + " at " + g.center.getBlockX() + ", " + g.center.getBlockY() + ", " + g.center.getBlockZ());
        if (g.state == Game.State.PREPARING && g.scan != null) info(sender, "Scanning: " + g.scan.percent() + "%");
        info(sender, "Players: " + g.alive.size() + " alive of " + g.roster.size());
        info(sender, "Border: " + GameBorder.format(g.border.size()) + " (" + g.border.phaseStatus() + ")");
        info(sender, "Spawned chests: " + g.chests.size() + (g.refilled ? " (refilled)" : ""));
    }

    private static double dist(long s, int x, int z) {
        double dx = Pos.x(s) - x, dz = Pos.z(s) - z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static Block block(World w, long s) {
        return w.getBlockAt(Pos.x(s), Pos.y(s), Pos.z(s));
    }

    public static void info(CommandSender to, String text) {
        to.sendMessage(Component.text("[HungerGames] ", NamedTextColor.GOLD).append(Component.text(text, NamedTextColor.GRAY)));
    }

    public static void error(CommandSender to, String text) {
        to.sendMessage(Component.text("[HungerGames] ", NamedTextColor.GOLD).append(Component.text(text, NamedTextColor.RED)));
    }
}
