package com.pintland.zonewars;

import com.pintland.minigameshub.api.MinigameMatch;
import com.pintland.minigameshub.api.Spot;
import com.pintland.minigameshub.kit.Sidebar;
import com.pintland.minigameshub.kit.Texts;
import com.pintland.minigameshub.kit.Toolkit;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.WorldBorder;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

import static com.pintland.minigameshub.kit.Texts.tag;

/** One match: rounds, the zone, and who has won what. */
final class Match implements Listener {

    /** How far inside the edge you must be before the zone's own border comes back. */
    private static final double BACK_INSIDE = 0.4;
    private static final int WALL_SEEN_FROM = 24;

    private static final class Score {
        final String name;
        int wins, kills;

        Score(String name) {
            this.name = name;
        }
    }

    private final Settings s;
    private final Texts texts;
    private final Deck<Loadout> loadouts;
    private final MinigameMatch match;
    private final Runnable onClose;
    private final Toolkit tools;
    private final Ground ground;

    private final Map<UUID, Score> scores = new LinkedHashMap<>();
    /** Who plays this round: everyone, or only the tied players. */
    private final Set<UUID> inRound = new HashSet<>();
    private final Set<UUID> alive = new HashSet<>();
    private final Set<UUID> outside = new HashSet<>();
    private final Map<UUID, WorldBorder> borders = new HashMap<>();
    private final List<Projectile> flying = new ArrayList<>();

    private Sidebar sidebar;
    private Toolkit.Handle timeBar, deciding;
    private Loadout loadout;
    private ZonePath path;
    private Zone zone;
    private int round, replays, time;
    private boolean started, fighting, tiebreak, over;

    Match(Plugin plugin, Settings s, Texts texts, Deck<Loadout> loadouts, MinigameMatch match, Runnable onClose) {
        this.s = s;
        this.texts = texts;
        this.loadouts = loadouts;
        this.match = match;
        this.onClose = onClose;
        this.tools = new Toolkit(plugin, match);
        long[] spots = match.area().spots();
        int[] x = new int[spots.length], y = new int[spots.length], z = new int[spots.length];
        for (int i = 0; i < spots.length; i++) {
            x[i] = Spot.x(spots[i]);
            y[i] = Spot.y(spots[i]);
            z[i] = Spot.z(spots[i]);
        }
        this.ground = new Ground(x, y, z);
    }

    boolean is(MinigameMatch m) {
        return match == m;
    }

    void begin() {
        for (Player p : tools.everyone()) scores.put(p.getUniqueId(), new Score(p.getName()));
        tools.noHungerOrFallDamage();
        tools.listen(this);
        tools.onKnockout(this::died);
        sidebar = tools.sidebar(texts.get("sidebar-title"));
        inRound.addAll(scores.keySet());
        round = 1;
        loadout = loadouts.draw();
        getReady(5, texts.get("goal"));
        tools.every(1, this::tick);
    }

    void close() {
        tools.close();
        removeProjectiles();
        onClose.run();
    }

    // ------------------------------------------------------------------ rounds

    private void nextRound(boolean again) {
        if (over) return;
        if (!again) {
            replays = 0;
            loadout = loadouts.draw();
        }
        getReady(s.readySeconds(), texts.get("loadout", tag("loadout", loadout.name())));
    }

    /** Works out everything the zone will do, puts everyone on their spot and counts down. */
    private void getReady(int seconds, Component line) {
        BoundingBox b = match.area().bounds();
        double[] sizes = s.sizes(Math.min(b.getWidthX(), b.getWidthZ()));
        Ground.Route route = ground.route(new Ground.Bounds(b.getMinX(), b.getMinZ(), b.getMaxX(), b.getMaxZ()), sizes,
                s.ground(), ThreadLocalRandom.current());
        path = new ZonePath(route.stops(), s.timing());
        time = 0;
        zone = path.at(0);
        outside.clear();
        alive.clear();
        alive.addAll(inRound);

        List<Player> fighters = online(inRound);
        List<Location> spots = startSpots(route.start(), fighters.size());
        for (Player p : tools.everyone()) {
            int i = fighters.indexOf(p);
            if (i < 0) {
                if (!tools.isSpectating(p)) tools.spectate(p);
                continue;
            }
            // Without waiting: the way back from watching.
            if (tools.isSpectating(p)) tools.respawn(p, 0, () -> {});
            p.getInventory().clear();
            tools.heal(p);
            match.teleport(p, spots.get(i));
        }
        showBorders();
        drawSidebar();
        Component title = !started ? texts.get("sidebar-title")
                : tiebreak ? texts.get("tiebreak-title") : texts.get("round-title", tag("round", round));
        tools.countdown(seconds, title, p -> line, this::fight);
    }

    private void fight() {
        if (over) return;
        if (!started) {
            started = true;
            match.started();
        }
        fighting = true;
        match.setPvp(true);
        for (Player p : online(alive)) {
            tools.kit(p, loadout.copy());
            for (ItemStack item : loadout.items()) p.setCooldown(item.getType(), 0);
        }
        tools.title(tools.everyone(), texts.get("go"), texts.get("loadout", tag("loadout", loadout.name())), 2);
        timeBar = tools.timer(path.end() / 20, null, () -> {});
        checkRound(); // somebody may have left during the countdown
    }

    private void died(Player victim, Player killer) {
        if (!fighting || !alive.remove(victim.getUniqueId())) return;
        match.death(victim.getUniqueId(), killer == null ? null : killer.getUniqueId());
        if (killer == null) {
            tools.say(texts.get("died", tag("player", victim.getName())));
        } else {
            tools.say(texts.get("killed", tag("player", victim.getName()), tag("killer", killer.getName())));
            Score score = scores.get(killer.getUniqueId());
            if (score != null) score.kills++;
            tools.sound(List.of(killer), Sound.ENTITY_PLAYER_LEVELUP, 1.6f);
        }
        // A pearl or a returning trident of someone who is out must not do anything any more.
        flying.removeIf(pr -> {
            if (!victim.equals(pr.getShooter())) return false;
            pr.remove();
            return true;
        });
        tools.spectate(victim);
        tools.title(List.of(victim), texts.get("out"), texts.get("out-subtitle"), 2);
        drawSidebar();
        checkRound();
    }

    /** One left: wait a moment, because an arrow or the zone may still get them. Then the round has a result. */
    private void checkRound() {
        if (!fighting || alive.size() > 1 || alive.size() == 1 && match.isTest()) return;
        if (alive.isEmpty()) decide();
        else if (deciding == null) deciding = tools.later(s.togetherTicks(), this::decide);
    }

    private void decide() {
        if (!fighting) return;
        fighting = false;
        if (deciding != null) deciding.stop();
        deciding = null;
        if (timeBar != null) timeBar.stop();
        match.setPvp(false);
        removeProjectiles();

        Set<UUID> winner = new HashSet<>(alive);
        if (match.isTest()) winner.addAll(inRound); // alone, every round is yours
        if (winner.isEmpty()) {
            nobodyLeft();
            return;
        }
        UUID id = winner.iterator().next();
        Score score = scores.get(id);
        score.wins++;
        drawSidebar();
        tools.sound(tools.everyone(), Sound.ENTITY_PLAYER_LEVELUP, 1f);
        if (tiebreak || score.wins >= s.roundsToWin()) {
            win(Set.of(id));
            return;
        }
        tools.title(tools.everyone(), texts.get("round-won", tag("player", score.name)), texts.get("round-won-subtitle"), 2);
        roundDone();
    }

    /** The last ones died together. The same round again, but not for ever. */
    private void nobodyLeft() {
        if (replays < s.mostReplays()) {
            replays++;
            tools.title(tools.everyone(), texts.get("replay"), texts.get("replay-subtitle"), 2);
            pause(() -> nextRound(true));
        } else if (tiebreak) {
            win(Set.copyOf(inRound));
        } else {
            tools.title(tools.everyone(), texts.get("no-winner"), texts.get("no-winner-subtitle"), 2);
            roundDone();
        }
    }

    private void roundDone() {
        if (round < s.mostRounds()) {
            round++;
            pause(() -> nextRound(false));
            return;
        }
        Set<UUID> best = leaders();
        if (best.size() == 1) {
            win(best);
            return;
        }
        tiebreak = true;
        round++;
        inRound.retainAll(best);
        tools.say(texts.get("tie", tag("players", names(best))));
        pause(() -> nextRound(false));
    }

    private void pause(Runnable then) {
        int ticks = (s.breakSeconds() - s.readySeconds()) * 20;
        tools.later(ticks, then);
    }

    private Set<UUID> leaders() {
        int most = scores.values().stream().mapToInt(x -> x.wins).max().orElse(0);
        return scores.entrySet().stream().filter(e -> e.getValue().wins == most).map(Map.Entry::getKey).collect(Collectors.toSet());
    }

    private String names(Collection<UUID> ids) {
        return ids.stream().map(id -> scores.get(id).name).sorted().collect(Collectors.joining(", "));
    }

    private void win(Set<UUID> winners) {
        if (over) return;
        over = true;
        fighting = false;
        match.setPvp(false);
        if (timeBar != null) timeBar.stop();
        removeProjectiles();
        tools.title(tools.everyone(), texts.get("winner", tag("players", names(winners))),
                texts.get(winners.size() == 1 ? "winner-subtitle" : "winners-subtitle"), 3);
        tools.sound(tools.everyone(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f);
        tools.say(texts.get("end-header"));
        List<Score> order = scores.values().stream().sorted((a, b) -> a.wins != b.wins ? b.wins - a.wins : b.kills - a.kills).toList();
        for (int i = 0, rank = 1; i < order.size(); i++) {
            if (i > 0 && order.get(i).wins != order.get(i - 1).wins) rank = i + 1;
            tools.say(texts.get("end-line", tag("rank", rank), tag("player", order.get(i).name),
                    tag("wins", order.get(i).wins), tag("kills", order.get(i).kills)));
        }
        tools.later(70, () -> {
            close();
            match.end(winners);
        });
    }

    /** Someone is gone for good. True if they were still in the round. */
    boolean left(UUID id) {
        Player p = Bukkit.getPlayer(id);
        if (p != null) tools.forget(p);
        borders.remove(id);
        outside.remove(id);
        boolean wasIn = alive.remove(id) && !over;
        inRound.remove(id);
        scores.remove(id);
        if (over) return false;
        drawSidebar();
        if (match.isTest() || inRound.size() > 1) checkRound();
        else if (!inRound.isEmpty()) win(Set.copyOf(inRound)); // nobody to play against any more
        else if (!scores.isEmpty()) win(leaders());
        else win(Set.of());
        return wasIn;
    }

    // ------------------------------------------------------------------ starting spots

    /** Evenly around the edge of the zone, each on the nearest ground from which every later zone can be walked to. */
    private List<Location> startSpots(int[] start, int count) {
        List<Location> out = new ArrayList<>();
        Set<Integer> taken = new HashSet<>();
        for (double[] at : Ground.around(zone, count, Math.min(5, zone.size() / 6), ThreadLocalRandom.current().nextDouble())) {
            int pick = -1;
            for (int spot : ground.nearest(start, at[0], at[1], 40)) {
                if (taken.contains(spot)) continue;
                if (pick < 0) pick = spot;
                if (!underRoof(spot)) {
                    pick = spot;
                    break;
                }
            }
            if (pick < 0) {
                out.add(match.area().center());
                continue;
            }
            taken.add(pick);
            Location l = ground.location(match.area().world(), pick);
            out.add(l.setDirection(new Location(l.getWorld(), zone.x(), l.getY(), zone.z()).subtract(l).toVector()));
        }
        return out;
    }

    private boolean underRoof(int spot) {
        Location l = ground.location(match.area().world(), spot);
        return l.getWorld().getHighestBlockYAt(l, HeightMap.MOTION_BLOCKING_NO_LEAVES) >= l.getBlockY();
    }

    private List<Player> online(Set<UUID> ids) {
        return tools.everyone().stream().filter(p -> ids.contains(p.getUniqueId())).toList();
    }

    // ------------------------------------------------------------------ the zone

    private void tick() {
        if (!fighting) return;
        time++;
        ZonePath.Phase before = path.phase(time - 1), now = path.phase(time);
        zone = path.at(time);
        if (now != before) {
            if (now == ZonePath.Phase.MOVING) tools.sound(tools.everyone(), Sound.BLOCK_BEACON_POWER_SELECT, 1f);
            if (now == ZonePath.Phase.CLOSING) {
                tools.title(tools.everyone(), Component.empty(), texts.get("closing"), 2);
                tools.sound(tools.everyone(), Sound.BLOCK_BEACON_DEACTIVATE, 1f);
            }
        }
        showBorders();
        if (time % 5 == 0) for (Player p : tools.everyone()) drawEdges(p);
        if (time % 10 == 0) for (Player p : tools.everyone()) tell(p);
        if (time % 20 == 0) {
            for (Player p : online(alive)) if (outside.contains(p.getUniqueId())) hurt(p);
        }
    }

    /**
     * The zone as a personal world border, moved a little every tick. The game client refuses clicks on blocks beyond
     * a border: no doors, and no bow or pearl while looking at the ground. So someone outside gets a border around
     * the whole area instead, red all over their screen, and sees the zone's edge as particles.
     */
    private void showBorders() {
        BoundingBox all = match.area().bounds();
        for (Player p : tools.everyone()) {
            UUID id = p.getUniqueId();
            double depth = zone.depth(p.getLocation().getX(), p.getLocation().getZ());
            if (depth < 0) outside.add(id);
            else if (depth >= Math.min(BACK_INSIDE, zone.size() / 4)) outside.remove(id);
            boolean wide = outside.contains(id) && alive.contains(id);
            WorldBorder b = borders.computeIfAbsent(id, k -> {
                WorldBorder made = Bukkit.createWorldBorder();
                made.setDamageAmount(0);
                return made;
            });
            double x = wide ? all.getCenterX() : zone.x(), z = wide ? all.getCenterZ() : zone.z();
            double size = wide ? match.area().size() : Math.max(1, zone.size());
            int warning = wide ? 1000 : 3;
            if (b.getCenter().getX() != x || b.getCenter().getZ() != z) b.setCenter(x, z);
            if (b.getSize() != size) b.setSize(size);
            if (b.getWarningDistance() != warning) b.setWarningDistance(warning);
            if (p.getWorldBorder() != b) p.setWorldBorder(b);
        }
    }

    private void hurt(Player p) {
        double damage = s.damage(path.step(time));
        if (damage <= 0) return;
        // As if it weren't there for the fight: it neither waits for a hit's half second of safety nor gives one.
        int safe = p.getNoDamageTicks();
        double last = p.getLastDamage();
        p.setNoDamageTicks(0);
        p.damage(damage, DamageSource.builder(DamageType.OUTSIDE_BORDER).build());
        p.setNoDamageTicks(safe);
        p.setLastDamage(last);
    }

    private void tell(Player p) {
        Location at = p.getLocation();
        Zone next = path.next(time);
        Component pointer = Toolkit.pointer(p, new Location(at.getWorld(), next.x(), at.getY(), next.z()));
        boolean there = next.contains(at.getX(), at.getZ());
        if (outside.contains(p.getUniqueId()) && alive.contains(p.getUniqueId())) {
            texts.actionBar(p, "outside", tag("pointer", pointer));
            return;
        }
        int seconds = (path.ticksLeft(time) + 19) / 20;
        switch (path.phase(time)) {
            case WAITING -> texts.actionBar(p, there ? "zone-waits-inside" : "zone-waits", tag("seconds", seconds), tag("pointer", pointer));
            case MOVING -> texts.actionBar(p, there ? "zone-moves-inside" : "zone-moves", tag("pointer", pointer));
            case LAST_STAND -> texts.actionBar(p, "last-stand", tag("seconds", seconds));
            default -> texts.actionBar(p, "closing");
        }
    }

    /** Where the zone goes next, and the edge itself for those outside it. Only match players see any of it. */
    private void drawEdges(Player p) {
        ZonePath.Phase phase = path.phase(time);
        if (time % 10 == 0 && (phase == ZonePath.Phase.WAITING || phase == ZonePath.Phase.MOVING)) {
            drawSquare(p, path.next(time), s.next(), 48, 1, 0.2, 1.4);
        }
        if (outside.contains(p.getUniqueId()) && alive.contains(p.getUniqueId())) {
            drawSquare(p, zone, s.edge(), WALL_SEEN_FROM, 1.5, 0.2, 1.4, 2.6);
        }
    }

    private static void drawSquare(Player p, Zone z, Color colour, double seenFrom, double step, double... heights) {
        Particle.DustOptions dust = new Particle.DustOptions(colour, 1.6f);
        Location at = p.getLocation(), dot = at.clone();
        double half = z.size() / 2;
        int n = Math.max(1, (int) Math.ceil(z.size() / step));
        for (int i = 0; i < n; i++) {
            double along = -half + z.size() * i / n;
            double[][] sides = {{z.x() + along, z.z() - half}, {z.x() + half, z.z() + along},
                    {z.x() - along, z.z() + half}, {z.x() - half, z.z() - along}};
            for (double[] c : sides) {
                double dx = c[0] - at.getX(), dz = c[1] - at.getZ();
                if (dx * dx + dz * dz > seenFrom * seenFrom) continue;
                for (double h : heights) {
                    dot.set(c[0], at.getY() + h, c[1]);
                    p.spawnParticle(Particle.DUST, dot, 1, 0, 0, 0, 0, dust, true);
                }
            }
        }
    }

    // ------------------------------------------------------------------ on screen

    private void drawSidebar() {
        List<Component> lines = new ArrayList<>();
        lines.add(tiebreak ? texts.get("tiebreak-title")
                : texts.get("sidebar-round", tag("round", round), tag("wins", s.roundsToWin())));
        scores.entrySet().stream().sorted((a, b) -> b.getValue().wins - a.getValue().wins).forEach(e ->
                lines.add(texts.get(alive.contains(e.getKey()) ? "sidebar-alive" : "sidebar-out",
                        tag("player", e.getValue().name), tag("wins", e.getValue().wins))));
        sidebar.lines(lines);
    }

    // ------------------------------------------------------------------ events

    /** Nothing hurts between rounds. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!fighting && e.getCause() != EntityDamageEvent.DamageCause.KILL && match.isPlaying(e.getEntity().getUniqueId())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onHeal(EntityRegainHealthEvent e) {
        if (!match.isPlaying(e.getEntity().getUniqueId())) return;
        boolean byItself = e.getRegainReason() == EntityRegainHealthEvent.RegainReason.SATIATED
                || e.getRegainReason() == EntityRegainHealthEvent.RegainReason.REGEN; // peaceful difficulty
        if (byItself && (!s.healing() || outside.contains(e.getEntity().getUniqueId()))) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrop(PlayerDropItemEvent e) {
        if (match.isPlaying(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent e) {
        if (e.getEntity().getShooter() instanceof Player p && match.isPlaying(p.getUniqueId())) {
            flying.removeIf(pr -> !pr.isValid());
            flying.add(e.getEntity());
        }
    }

    /** Arrows, pearls and tridents of a round go with it. */
    private void removeProjectiles() {
        flying.forEach(Projectile::remove);
        flying.clear();
    }
}
