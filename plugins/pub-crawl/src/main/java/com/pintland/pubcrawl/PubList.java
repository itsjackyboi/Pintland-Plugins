package com.pintland.pubcrawl;

import com.pintland.minigameshub.api.MinigameTown;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

/** The saved pubs (pubs.yml), and which of them can't be used right now. */
final class PubList {

    static final String ADMIN = "pubcrawl.admin";
    private static final long CHECK_AGAIN_MILLIS = 10_000;

    private final Plugin plugin;
    private final File file;
    private final List<Pub> pubs = new ArrayList<>();
    /** What's wrong with a pub, by key. */
    private final Map<String, String> problems = new HashMap<>();
    /** Pubs nobody could walk to in a race. That stays until an admin saves them again, or a restart. */
    private final Map<String, String> unreachable = new HashMap<>();
    private final Map<String, Long> checked = new HashMap<>();

    PubList(Plugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "pubs.yml");
        load();
    }

    // ------------------------------------------------------------------ the file

    private void load() {
        if (!file.exists()) return;
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.load(file);
        } catch (Exception e) {
            // Never written over: the next save would lose every pub.
            File aside = new File(file.getParentFile(), "pubs-broken-" + System.currentTimeMillis() + ".yml");
            plugin.getLogger().log(Level.SEVERE, "pubs.yml can't be read, so there are no pubs. It's kept as " + aside.getName(), e);
            try {
                Files.copy(file.toPath(), aside.toPath());
            } catch (IOException again) {
                plugin.getLogger().log(Level.SEVERE, "It couldn't be copied either", again);
            }
            return;
        }
        for (Map<?, ?> m : y.getMapList("pubs")) {
            try {
                pubs.add(new Pub((String) m.get("town"), String.valueOf(m.get("name")), (String) m.get("world"), number(m, "x"),
                        number(m, "y"), number(m, "z"), (float) number(m, "yaw")));
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Skipped a pub in pubs.yml that isn't complete: " + m);
            }
        }
    }

    private static double number(Map<?, ?> m, String key) {
        return ((Number) m.get(key)).doubleValue();
    }

    private boolean save() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("Written by Pub Crawl. Change pubs with /pubcrawl add and /pubcrawl remove."));
        List<Map<String, Object>> list = new ArrayList<>();
        for (Pub p : pubs) {
            Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("town", p.town());
            m.put("name", p.name());
            m.put("world", p.world());
            m.put("x", p.x());
            m.put("y", p.y());
            m.put("z", p.z());
            m.put("yaw", (double) p.yaw());
            list.add(m);
        }
        y.set("pubs", list);
        try {
            Files.createDirectories(file.getParentFile().toPath());
            File fresh = new File(file.getParentFile(), "pubs.yml.new");
            y.save(fresh);
            Files.move(fresh.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Couldn't save pubs.yml", e);
            return false;
        }
    }

    // ------------------------------------------------------------------ changing it

    /** Adds a pub, or moves the one with that name. False if it couldn't be saved. */
    boolean put(Pub pub) {
        pubs.removeIf(p -> p.key().equals(pub.key()));
        pubs.add(pub);
        forget(pub);
        return save();
    }

    boolean remove(Pub pub) {
        pubs.remove(pub);
        forget(pub);
        return save();
    }

    private void forget(Pub pub) {
        problems.remove(pub.key());
        unreachable.remove(pub.key());
        checked.remove(pub.key());
    }

    // ------------------------------------------------------------------ looking up

    List<Pub> all() {
        return List.copyOf(pubs);
    }

    List<Pub> in(String town) {
        return pubs.stream().filter(p -> p.town().equalsIgnoreCase(town)).toList();
    }

    Pub get(String town, String name) {
        for (Pub p : in(town)) if (p.name().equalsIgnoreCase(name)) return p;
        return null;
    }

    /** What's known to be wrong with it, or null. */
    String problem(Pub p) {
        String why = problems.get(p.key());
        return why != null ? why : unreachable.get(p.key());
    }

    /**
     * The pubs a race in this town can use: nothing is known to be wrong with them, and they're all in the play
     * area. In a town from the hub's config that's a square inside it, a drawn play area is used whole. Looks at them again in the background, so it's quick, and up to date by the time the vote is over.
     */
    List<Pub> usable(MinigameTown town) {
        List<Pub> fine = new ArrayList<>();
        for (Pub p : in(town.id())) {
            refresh(p);
            Location l = p.location();
            if (l == null || !l.getWorld().equals(town.world()) || problem(p) != null) continue;
            // A drawn play area can be redrawn after the pubs were set.
            if (!town.contains(l)) continue;
            fine.add(p);
        }
        if (town.regionId().isEmpty()) return fine;
        return Cluster.largest(fine, Math.min(town.bounds().getWidthX(), town.bounds().getWidthZ()), Pub::x, Pub::z);
    }

    // ------------------------------------------------------------------ blocked or gone

    private void refresh(Pub p) {
        long now = System.currentTimeMillis();
        Long last = checked.get(p.key());
        if (last != null && now - last < CHECK_AGAIN_MILLIS) return;
        checked.put(p.key(), now);
        Location l = p.location();
        if (l == null) return;
        if (l.isChunkLoaded()) check(p);
        else l.getWorld().getChunkAtAsync(l).thenRun(() -> {
            if (pubs.contains(p)) check(p);
        });
    }

    /** Looks at it now, and tells admins if something new is wrong with it. */
    boolean check(Pub p) {
        Location l = p.location();
        String why = l == null ? "its world isn't loaded" : Pub.problem(l);
        String before = why == null ? problems.remove(p.key()) : problems.put(p.key(), why);
        if (why != null && !why.equals(before)) tellAdmins(p, why);
        return why == null;
    }

    void unreachable(Pub p) {
        String why = "nobody can walk there from the rest of the town";
        if (unreachable.put(p.key(), why) == null) tellAdmins(p, why);
    }

    private void tellAdmins(Pub p, String why) {
        String line = "Pub Crawl skips " + p.name() + " in " + p.town() + ": " + why + ".";
        plugin.getLogger().warning(line);
        for (Player a : Bukkit.getOnlinePlayers()) if (a.hasPermission(ADMIN)) a.sendMessage(PubCommand.warn(line));
    }
}
