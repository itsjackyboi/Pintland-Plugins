package com.pintland.lastorders.map;

import com.pintland.minigameshub.api.MinigameTown;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

/** The saved maps (layouts.yml). */
public final class Layouts {

    public static final String ADMIN = "lastorders.admin";

    private final Plugin plugin;
    private final File file;
    private final List<Layout> layouts = new ArrayList<>();
    /** Maps that turned out not to work when a match wanted to use them. Until they're saved again, or a restart. */
    private final Map<String, String> broken = new HashMap<>();

    public Layouts(Plugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "layouts.yml");
        load();
    }

    private void load() {
        if (!file.exists()) return;
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.load(file);
        } catch (Exception e) {
            // Never written over: the next save would lose every map.
            File aside = new File(file.getParentFile(), "layouts-broken-" + System.currentTimeMillis() + ".yml");
            plugin.getLogger().log(Level.SEVERE, "layouts.yml can't be read, so there are no maps. It's kept as " + aside.getName(), e);
            try {
                Files.copy(file.toPath(), aside.toPath());
            } catch (IOException again) {
                plugin.getLogger().log(Level.SEVERE, "It couldn't be copied either", again);
            }
            return;
        }
        for (Map<?, ?> m : y.getMapList("layouts")) {
            try {
                Map<Layout.Point, Layout.At> points = new EnumMap<>(Layout.Point.class);
                for (Layout.Point p : Layout.Point.values()) {
                    List<?> n = (List<?>) m.get(p.name().toLowerCase(java.util.Locale.ROOT));
                    points.put(p, new Layout.At(number(n, 0), number(n, 1), number(n, 2), (float) number(n, 3)));
                }
                layouts.add(new Layout((String) m.get("town"), String.valueOf(m.get("name")), (String) m.get("world"), points));
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Skipped a map in layouts.yml that isn't complete: " + m);
            }
        }
    }

    private static double number(List<?> n, int i) {
        return ((Number) n.get(i)).doubleValue();
    }

    private boolean save() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("Written by Last Orders. Change maps with /lastorders setup and /lastorders remove."));
        List<Map<String, Object>> list = new ArrayList<>();
        for (Layout l : layouts) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("town", l.town());
            m.put("name", l.name());
            m.put("world", l.world());
            l.points().forEach((p, at) -> m.put(p.name().toLowerCase(java.util.Locale.ROOT), List.of(at.x(), at.y(), at.z(), (double) at.yaw())));
            list.add(m);
        }
        y.set("layouts", list);
        try {
            Files.createDirectories(file.getParentFile().toPath());
            File fresh = new File(file.getParentFile(), "layouts.yml.new");
            y.save(fresh);
            Files.move(fresh.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Couldn't save layouts.yml", e);
            return false;
        }
    }

    /** Adds a map, or replaces the one with that name. False if it couldn't be saved. */
    public boolean put(Layout l) {
        layouts.removeIf(o -> o.key().equals(l.key()));
        layouts.add(l);
        broken.remove(l.key());
        return save();
    }

    public boolean remove(Layout l) {
        layouts.remove(l);
        broken.remove(l.key());
        return save();
    }

    public List<Layout> all() {
        return List.copyOf(layouts);
    }

    public List<Layout> in(String town) {
        return layouts.stream().filter(l -> l.town().equalsIgnoreCase(town)).toList();
    }

    public Layout get(String town, String name) {
        for (Layout l : in(town)) if (l.name().equalsIgnoreCase(name)) return l;
        return null;
    }

    /** The first number that isn't taken. */
    public String freeName(String town) {
        for (int i = 1; ; i++) if (get(town, String.valueOf(i)) == null) return String.valueOf(i);
    }

    /** Null if a match could use it, else why not. */
    public String problem(Layout l, MinigameTown town) {
        if (!l.complete()) return "its world isn't loaded";
        for (Layout.Point p : Layout.Point.values()) if (!town.contains(l.at(p))) return p.label + " is outside the play area";
        return broken.get(l.key());
    }

    /** The maps a match in this town can use. */
    public List<Layout> usable(MinigameTown town) {
        return in(town.id()).stream().filter(l -> problem(l, town) == null).toList();
    }

    /** An admin just looked at it. Null if it's fine, else why no match may use it. */
    void checked(Layout l, String why) {
        if (why == null) broken.remove(l.key());
        else broken.put(l.key(), why);
    }

    /** It didn't work after all: don't use it again, and tell admins. */
    public void broken(Layout l, String why) {
        if (broken.put(l.key(), why) != null) return;
        String line = "Last Orders skips map " + l.name() + " in " + l.town() + ": " + why + ".";
        plugin.getLogger().warning(line);
        for (Player a : Bukkit.getOnlinePlayers()) if (a.hasPermission(ADMIN)) a.sendMessage(SetupCommand.warn(line));
    }
}
