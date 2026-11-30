package com.pintland.horror.module;

import com.pintland.horror.HorrorPlugin;
import com.pintland.horror.effects.AmbushBudget;
import com.pintland.horror.effects.Figures;
import com.pintland.horror.effects.ScreenImages;
import com.pintland.horror.roster.Traps;
import com.pintland.horror.session.HorrorSession;
import com.pintland.horror.session.Threat;
import com.pintland.horror.util.Sounds;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerMoveEvent;

/**
 * Ambush scares: rare jolts when players least expect them, never during a chase and never with
 * damage, freeze or blindness. Triggered by stepping on a live trap spot or by a long calm stretch
 * with no killer nearby, and kept rare by AmbushBudget.
 */
public final class AmbushModule extends ListenerModule {

    private final Sounds sounds;
    private final Figures figures;
    private final ScreenImages screen;
    private final Set<String> armed = new HashSet<>();
    private final Map<UUID, Record> records = new HashMap<>();
    private final Set<Mannequin> showing = new HashSet<>();
    private AmbushBudget budget;

    private static final class Record {
        int count;
        long last = Long.MIN_VALUE;
        AmbushBudget.Type lastType;
        int calmTicks;
    }

    public AmbushModule(HorrorPlugin plugin, Sounds sounds, Figures figures, ScreenImages screen) {
        super(plugin);
        this.sounds = sounds;
        this.figures = figures;
        this.screen = screen;
    }

    @Override
    public String key() {
        return "ambush-scares";
    }

    @Override
    protected void onStart() {
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("ambush");
        budget = AmbushBudget.from(c);
        // Only some trap spots are live each run, chosen at random when effects start.
        double live = c.getDouble("traps.live-fraction", 0.5);
        for (String trap : plugin.traps().all()) {
            if (ThreadLocalRandom.current().nextDouble() < live) {
                armed.add(trap);
            }
        }
        every(20, this::calm);
    }

    @Override
    protected void onStop() {
        showing.forEach(figures::remove);
        showing.clear();
        armed.clear();
        records.clear();
    }

    /** How many trap spots are live this run. Shown to the admin at /horror on. */
    public int armedCount() {
        return armed.size();
    }

    private void calm() {
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("ambush.calm");
        double distance = c.getDouble("killer-distance", 40);
        int needed = (int) (c.getDouble("seconds", 60) * 20);
        HorrorSession session = plugin.session();
        for (Player p : session.livingSurvivors()) {
            Record r = records.computeIfAbsent(p.getUniqueId(), id -> new Record());
            Threat t = session.state(p.getUniqueId()).threat();
            r.calmTicks = t.distance() > distance ? r.calmTicks + 20 : 0;
            if (r.calmTicks >= needed) {
                r.calmTicks = 0;
                if (ThreadLocalRandom.current().nextDouble() < c.getDouble("chance", 0.5)) {
                    tryAmbush(p);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (armed.isEmpty() || !event.hasChangedBlock()) {
            return;
        }
        Player p = event.getPlayer();
        if (!plugin.roster().isSurvivor(p.getUniqueId()) || plugin.session().isCaught(p.getUniqueId())) {
            return;
        }
        String key = Traps.key(event.getTo().getBlock().getRelative(BlockFace.DOWN));
        if (armed.contains(key) && tryAmbush(p)
                && plugin.getConfig().getBoolean("ambush.traps.once-per-run", true)) {
            armed.remove(key);
        }
    }

    /** Fires an ambush if the budget allows. */
    private boolean tryAmbush(Player p) {
        HorrorSession session = plugin.session();
        Record r = records.computeIfAbsent(p.getUniqueId(), id -> new Record());
        long now = System.currentTimeMillis();
        long sinceLast = r.last == Long.MIN_VALUE ? Long.MAX_VALUE : now - r.last;
        if (!budget.allowed(session.elapsedMillis(), sinceLast, r.count, session.state(p.getUniqueId()).threat().tier())) {
            return false;
        }
        AmbushBudget.Type type = budget.pick(r.lastType, ThreadLocalRandom.current().nextDouble());
        if (!play(p, type)) {
            // No room for the figure (boxed in, say): still jolt them, with a flash instead.
            type = AmbushBudget.Type.FLASH;
            if (!play(p, type)) {
                return false;
            }
        }
        r.count++;
        r.last = now;
        r.lastType = type;
        return true;
    }

    /** Plays one ambush scare of this type, ignoring the budget. Returns false if it could not happen here. */
    public boolean play(Player p, AmbushBudget.Type type) {
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("ambush");
        double volume = c.getDouble("sting-volume", 1.0);
        switch (type) {
            case STING -> sounds.playSelf(p, "ambush-sting", volume, 1.0);
            case FLASH -> {
                List<String> glyphs = new ArrayList<>();
                for (String hex : c.getStringList("flash.images")) {
                    String g = ScreenImages.glyph(hex);
                    if (g != null) {
                        glyphs.add(g);
                    }
                }
                if (glyphs.isEmpty()) {
                    return false;
                }
                screen.flash(p, glyphs.get(ThreadLocalRandom.current().nextInt(glyphs.size())), c.getInt("flash.ticks", 8));
                if (c.getBoolean("flash.with-sting", true)) {
                    sounds.playSelf(p, "ambush-sting", volume, 1.0);
                }
            }
            case FIGURE -> {
                Location at = Figures.spotClose(p, c.getDouble("figure.distance", 2), c.getDouble("figure.view-angle-degrees", 45));
                if (at == null) {
                    return false;
                }
                Mannequin m = figures.spawn(p, at);
                showing.add(m);
                later(c.getInt("figure.ticks", 6), () -> {
                    showing.remove(m);
                    figures.remove(m);
                });
                if (c.getBoolean("figure.with-sting", true)) {
                    sounds.playSelf(p, "ambush-sting", volume, 1.0);
                }
            }
        }
        return true;
    }

    /** The block a player is standing on, as /horror addtrap marks it. */
    public static Block standingOn(Player p) {
        return p.getLocation().getBlock().getRelative(BlockFace.DOWN);
    }
}
