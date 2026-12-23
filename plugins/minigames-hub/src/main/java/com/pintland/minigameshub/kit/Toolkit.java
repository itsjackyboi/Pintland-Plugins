package com.pintland.minigameshub.kit;

import com.pintland.minigameshub.api.MinigameMatch;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.logging.Level;

/**
 * Ready-made parts for one match. All optional: use what helps, and write the rest yourself. Make one in
 * {@code start} and {@link #close()} it when the match is over or stopped ({@link SimpleGame} does both).
 *
 * <p>Anything run through {@link #later}, {@link #every} or {@link #listen} stops by itself on close, and if it
 * throws, the match is cancelled cleanly instead of hanging.
 */
public final class Toolkit implements Listener {

    /** Something running that can be stopped early. Stopping it again does nothing. */
    public interface Handle {
        void stop();
    }

    private record Hit(UUID by, long at) {}

    private static final long KILL_CREDIT_MILLIS = 10_000;

    private final Plugin plugin;
    private final MinigameMatch match;
    private final List<BukkitTask> tasks = new ArrayList<>();
    private final List<Listener> listeners = new ArrayList<>();
    private final List<BossBar> bars = new ArrayList<>();
    private final Map<UUID, Hit> lastHits = new HashMap<>();
    private final Set<UUID> spectating = new HashSet<>();
    private final Map<UUID, Location> respawnAt = new HashMap<>();
    private BiConsumer<Player, Player> onKnockout;
    private Sidebar sidebar;
    private boolean frozen;
    private boolean noHungerOrFallDamage;
    private boolean closed;

    public Toolkit(Plugin plugin, MinigameMatch match) {
        this.plugin = plugin;
        this.match = match;
        listen(this);
    }

    public MinigameMatch match() {
        return match;
    }

    /** Stops every task, listener and boss bar. */
    public void close() {
        if (closed) return;
        closed = true;
        tasks.forEach(BukkitTask::cancel);
        listeners.forEach(HandlerList::unregisterAll);
        for (BossBar bar : bars) for (Player p : Bukkit.getOnlinePlayers()) p.hideBossBar(bar);
    }

    /** Someone left the match: take the bars off their screen. */
    public void forget(Player p) {
        for (BossBar bar : bars) p.hideBossBar(bar);
        spectating.remove(p.getUniqueId());
        lastHits.remove(p.getUniqueId());
    }

    /** Someone came back after logging off: put the bars and the sidebar on their screen again. */
    public void welcomeBack(Player p) {
        for (BossBar bar : bars) p.showBossBar(bar);
        if (sidebar != null) sidebar.show(p);
    }

    // ------------------------------------------------------------------ tasks and events

    private void safely(Runnable r) {
        if (closed || !match.isActive()) return;
        try {
            r.run();
        } catch (Throwable t) {
            plugin.getLogger().log(Level.SEVERE, match.gameId() + " broke in the middle of a match", t);
            close();
            match.abort("it broke");
        }
    }

    public Handle later(int ticks, Runnable r) {
        if (closed) return () -> {};
        return handle(Bukkit.getScheduler().runTaskLater(plugin, () -> safely(r), Math.max(1, ticks)));
    }

    public Handle every(int ticks, Runnable r) {
        if (closed) return () -> {};
        return handle(Bukkit.getScheduler().runTaskTimer(plugin, () -> safely(r), ticks, Math.max(1, ticks)));
    }

    private Handle handle(BukkitTask task) {
        tasks.removeIf(BukkitTask::isCancelled);
        tasks.add(task);
        return task::cancel;
    }

    /** Registers a listener for as long as the match lasts. */
    public void listen(Listener l) {
        listeners.add(l);
        Bukkit.getPluginManager().registerEvents(l, plugin);
    }

    // ------------------------------------------------------------------ countdown and timer

    /** 5, 4, 3... in the middle of the screen, while everyone stands still. Then {@code go}. */
    public void countdown(int seconds, Runnable go) {
        count(seconds, left -> title(everyone(), Component.text(left, left <= 3 ? NamedTextColor.RED : NamedTextColor.YELLOW),
                Component.empty(), 2), go);
    }

    /**
     * The same, with the game's name in the middle of the screen, each player's own goal under it, and the seconds left
     * above the hotbar. {@code goal} is asked once per player and shown to nobody else, so it may be a secret.
     */
    public void countdown(int seconds, Component name, Function<Player, Component> goal, Runnable go) {
        Map<UUID, Component> goals = new HashMap<>();
        count(seconds, left -> {
            for (Player p : everyone()) {
                Component own = goals.computeIfAbsent(p.getUniqueId(), id -> {
                    Component c = goal.apply(p);
                    return c == null ? Component.empty() : c;
                });
                title(List.of(p), name, own, 2);
                p.sendActionBar(Component.text("Starting in ", NamedTextColor.GRAY)
                        .append(Component.text(left, left <= 3 ? NamedTextColor.RED : NamedTextColor.YELLOW)));
            }
        }, () -> {
            for (Player p : everyone()) p.sendActionBar(Component.empty());
            go.run();
        });
    }

    private void count(int seconds, IntConsumer show, Runnable go) {
        frozen = true;
        int[] left = {seconds};
        Runnable step = new Runnable() {
            @Override
            public void run() {
                if (left[0] <= 0) {
                    frozen = false;
                    title(everyone(), Component.text("GO!", NamedTextColor.GREEN), Component.empty(), 1);
                    sound(everyone(), Sound.BLOCK_NOTE_BLOCK_PLING, 2f);
                    go.run();
                    return;
                }
                show.accept(left[0]);
                sound(everyone(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f);
                left[0]--;
                later(20, this);
            }
        };
        safely(step);
    }

    /**
     * A boss bar that runs down. {@code onEnd} runs at zero; {@code onSecond} (may be null) gets the seconds left. The bar
     * stays at 0:00 until it's stopped or the match is over. Stopping it early takes the bar away and skips {@code onEnd}.
     */
    public Handle timer(int seconds, IntConsumer onSecond, Runnable onEnd) {
        if (closed) return () -> {};
        BossBar bar = BossBar.bossBar(Component.text(clock(seconds)), 1f, BossBar.Color.WHITE, BossBar.Overlay.PROGRESS);
        bars.add(bar);
        everyone().forEach(p -> p.showBossBar(bar));
        int[] left = {seconds};
        boolean[] stopped = {false};
        Handle task = every(20, () -> {
            left[0]--;
            if (left[0] < 0) return;
            bar.name(Component.text(clock(left[0]), left[0] <= 10 ? NamedTextColor.RED : NamedTextColor.WHITE));
            bar.progress(Math.clamp(left[0] / (float) seconds, 0f, 1f));
            if (onSecond != null) onSecond.accept(left[0]);
            if (left[0] == 0 && !stopped[0]) onEnd.run();
        });
        return () -> {
            stopped[0] = true;
            task.stop();
            if (bars.remove(bar)) for (Player p : Bukkit.getOnlinePlayers()) p.hideBossBar(bar);
        };
    }

    private static String clock(int seconds) {
        return seconds / 60 + ":" + String.format("%02d", seconds % 60);
    }

    // ------------------------------------------------------------------ players

    /** Everyone in the match who is online, spectators too. */
    public List<Player> everyone() {
        return match.onlinePlayers();
    }

    /** Heals a player, clears what they carry and gives them these items. Armour goes on by itself. */
    public void kit(Player p, ItemStack... items) {
        p.getInventory().clear();
        for (ItemStack item : items) {
            switch (item.getType().getEquipmentSlot()) {
                case HEAD -> p.getInventory().setHelmet(item);
                case CHEST -> p.getInventory().setChestplate(item);
                case LEGS -> p.getInventory().setLeggings(item);
                case FEET -> p.getInventory().setBoots(item);
                case OFF_HAND -> p.getInventory().setItemInOffHand(item);
                default -> p.getInventory().addItem(item);
            }
        }
        heal(p);
    }

    public void heal(Player p) {
        p.clearActivePotionEffects();
        p.setHealth(p.getAttribute(Attribute.MAX_HEALTH).getValue());
        p.setFoodLevel(20);
        p.setSaturation(5);
        p.setFireTicks(0);
        p.setFreezeTicks(0);
        p.setFallDistance(0);
        p.setArrowsInBody(0);
    }

    /** {@code count} teams of random players, as even as possible. */
    public List<MatchTeam> teams(int count) {
        List<MatchTeam> teams = new ArrayList<>();
        for (int i = 0; i < Math.min(count, MatchTeam.COLOURS.size()); i++) teams.add(new MatchTeam(MatchTeam.COLOURS.get(i)));
        List<Player> all = new ArrayList<>(everyone());
        Collections.shuffle(all);
        for (int i = 0; i < all.size(); i++) teams.get(i % teams.size()).members().add(all.get(i).getUniqueId());
        if (sidebar != null) for (MatchTeam t : teams) sidebar.colour(t.name(), t.colour(), t.online());
        return teams;
    }

    /** Each team gets its own voice group, with Simple Voice Chat. Not for secret teams: others can see who is in a group. */
    public void teamVoice(List<MatchTeam> teams) {
        for (MatchTeam t : teams) for (UUID id : t.members()) match.voiceGroup(id, t.name() + " team");
    }

    /** They watch from now on: flying, unseen, and still inside the play area. */
    public void spectate(Player p) {
        spectating.add(p.getUniqueId());
        p.getInventory().clear();
        heal(p);
        p.setGameMode(GameMode.SPECTATOR);
    }

    public boolean isSpectating(Player p) {
        return spectating.contains(p.getUniqueId());
    }

    /** Back in the game after {@code seconds} of watching, away from the others. No real death involved. */
    public void respawn(Player p, int seconds, Runnable then) {
        respawn(p, seconds * 20, this::safeSpot, left -> Component.text("Back in a moment", NamedTextColor.GRAY), then);
    }

    /**
     * The same, at a spot of your own choice and with your own line under the number.
     *
     * @param ticks    20 is one second
     * @param where    asked at the moment they come back. Null, or a spot outside the play area: {@link #safeSpot}
     * @param subtitle gets the seconds left, rounded up
     * @param then     not called if they left or the match is over by then
     */
    public void respawn(Player p, int ticks, Function<Player, Location> where, IntFunction<Component> subtitle, Runnable then) {
        spectate(p);
        UUID id = p.getUniqueId();
        int[] left = {ticks};
        Runnable step = new Runnable() {
            @Override
            public void run() {
                Player now = Bukkit.getPlayer(id);
                if (now == null || !match.isPlaying(id)) return;
                if (left[0] > 0) {
                    int seconds = (left[0] + 19) / 20, wait = left[0] - (seconds - 1) * 20;
                    Component line = subtitle.apply(seconds);
                    title(List.of(now), Component.text(seconds, NamedTextColor.RED), line == null ? Component.empty() : line, 2);
                    left[0] -= wait;
                    later(wait, this);
                    return;
                }
                Location to = where.apply(now);
                spectating.remove(id);
                now.setGameMode(GameMode.SURVIVAL);
                if (to == null || !match.teleport(now, to)) match.teleport(now, safeSpot(now));
                heal(now);
                then.run();
            }
        };
        safely(step);
    }

    /**
     * For the rest of the match, nobody in it gets hungry or is hurt by falling. Without this call both work as normal.
     */
    public void noHungerOrFallDamage() {
        noHungerOrFallDamage = true;
        for (Player p : everyone()) {
            p.setFoodLevel(20);
            p.setSaturation(5);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent e) {
        if (noHungerOrFallDamage && match.isPlaying(e.getEntity().getUniqueId())
                && e.getFoodLevel() < e.getEntity().getFoodLevel()) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFall(EntityDamageEvent e) {
        if (noHungerOrFallDamage && e.getCause() == EntityDamageEvent.DamageCause.FALL
                && match.isPlaying(e.getEntity().getUniqueId())) e.setCancelled(true);
    }

    // ------------------------------------------------------------------ places

    /** Random starting spots, spread out, facing the middle. Always as many as asked. */
    public List<Location> spots(int count) {
        List<Location> spots = new ArrayList<>(match.area().pick(count, match.area().size() / Math.max(2, Math.sqrt(count) + 1)));
        while (spots.size() < count) spots.add(match.area().center());
        return spots;
    }

    /** Sends everyone to their own starting spot. */
    public void spread() {
        List<Player> all = everyone();
        List<Location> spots = spots(all.size());
        for (int i = 0; i < all.size(); i++) match.teleport(all.get(i), spots.get(i));
    }

    /** A random spot as far from the other players as can be found quickly. */
    public Location safeSpot(Player who) {
        Location best = match.area().center();
        double furthest = -1;
        for (Location l : match.area().pick(12, 0)) {
            double nearest = Double.MAX_VALUE;
            for (Player p : everyone()) {
                if (!p.equals(who) && !isSpectating(p) && p.getWorld().equals(l.getWorld())) {
                    nearest = Math.min(nearest, p.getLocation().distanceSquared(l));
                }
            }
            if (nearest > furthest) {
                furthest = nearest;
                best = l;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ on screen

    /** The score list on the right, on everyone's screen. */
    public Sidebar sidebar(Component title) {
        sidebar = new Sidebar(title);
        everyone().forEach(sidebar::show);
        return sidebar;
    }

    public void title(Iterable<Player> to, Component title, Component subtitle, int seconds) {
        Audience.audience(to).showTitle(Title.title(title, subtitle, Title.Times.times(Duration.ZERO, Duration.ofSeconds(seconds),
                Duration.ofMillis(250))));
    }

    public void sound(Iterable<Player> to, Sound sound, float pitch) {
        for (Player p : to) p.playSound(p.getLocation(), sound, 1f, pitch);
    }

    /** A chat line to everyone in the match. */
    public void say(Component line) {
        for (Player p : everyone()) p.sendMessage(line);
    }

    /**
     * Which way and how far, for example "↗ 42 m": an arrow relative to where the viewer is looking, and the distance
     * over the ground. Empty if the target is in another world. Send it again every few ticks, for example in the action bar.
     */
    public static Component pointer(Player viewer, Location target) {
        Location from = viewer.getLocation();
        if (target == null || !from.getWorld().equals(target.getWorld())) return Component.empty();
        double dx = target.getX() - from.getX(), dz = target.getZ() - from.getZ();
        return Component.text(arrow(dx, dz, from.getYaw()) + " " + Math.round(Math.hypot(dx, dz)) + " m");
    }

    /** @param yaw where the viewer looks: 0 is south (+z), 90 is west (-x), as in the game */
    static char arrow(double dx, double dz, float yaw) {
        if (Math.hypot(dx, dz) < 0.5) return '↑'; // standing on it
        double turn = Math.toDegrees(Math.atan2(-dx, dz)) - yaw; // clockwise
        return "↑↗→↘↓↙←↖".charAt(Math.floorMod(Math.round(turn / 45), 8));
    }

    // ------------------------------------------------------------------ dying without dying

    /**
     * From now on nobody in the match really dies. When someone would, they're healed instead and
     * {@code victim, killer} is passed on (killer may be null, or whoever hit them in the last ten seconds).
     */
    public void onKnockout(BiConsumer<Player, Player> handler) {
        onKnockout = handler;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (onKnockout == null || !(e.getEntity() instanceof Player p) || !match.isPlaying(p.getUniqueId())) return;
        if (isSpectating(p)) {
            e.setCancelled(true);
            return;
        }
        if (e instanceof EntityDamageByEntityEvent hit) {
            Entity by = hit.getDamageSource().getCausingEntity();
            if (by instanceof Player k && !k.equals(p) && match.isPlaying(k.getUniqueId())) {
                lastHits.put(p.getUniqueId(), new Hit(k.getUniqueId(), System.currentTimeMillis()));
            }
        }
        if (e.getFinalDamage() < p.getHealth() || holdsTotem(p)) return;
        e.setCancelled(true);
        knockedOut(p);
    }

    private static boolean holdsTotem(Player p) {
        return p.getInventory().getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING
                || p.getInventory().getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING;
    }

    private void knockedOut(Player p) {
        Hit hit = lastHits.remove(p.getUniqueId());
        Player killer = hit != null && System.currentTimeMillis() - hit.at < KILL_CREDIT_MILLIS ? Bukkit.getPlayer(hit.by) : null;
        if (killer != null && !match.isPlaying(killer.getUniqueId())) killer = null;
        Player by = killer;
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_DEATH, 1f, 1f);
        heal(p);
        safely(() -> onKnockout.accept(p, by));
    }

    /** /kill and the like still really kill. The player is brought back at once and it counts the same. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onRealDeath(PlayerDeathEvent e) {
        Player p = e.getPlayer();
        if (onKnockout == null || !match.isPlaying(p.getUniqueId())) return;
        e.setKeepInventory(true);
        e.getDrops().clear();
        e.setDroppedExp(0);
        e.deathMessage(null);
        respawnAt.put(p.getUniqueId(), p.getLocation());
        later(1, () -> {
            if (!p.isOnline()) return;
            if (p.isDead()) p.spigot().respawn();
            if (!isSpectating(p)) knockedOut(p);
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent e) {
        Location at = respawnAt.remove(e.getPlayer().getUniqueId());
        if (at != null && match.area().contains(at)) e.setRespawnLocation(at);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (!frozen || !match.isPlaying(e.getPlayer().getUniqueId())) return;
        Location from = e.getFrom(), to = e.getTo();
        // Falling is fine: someone placed above a slab would otherwise hang in the air and get kicked.
        if (from.getX() == to.getX() && from.getZ() == to.getZ() && to.getY() <= from.getY()) return;
        Location back = from.clone();
        back.setY(Math.min(from.getY(), to.getY()));
        back.setYaw(to.getYaw());
        back.setPitch(to.getPitch());
        e.setTo(back);
    }
}
