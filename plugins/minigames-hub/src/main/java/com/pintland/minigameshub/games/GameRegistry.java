package com.pintland.minigameshub.games;

import com.pintland.minigameshub.api.Minigame;
import com.pintland.minigameshub.api.GamePlace;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.event.server.ServiceRegisterEvent;
import org.bukkit.event.server.ServiceUnregisterEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * The slot games plug into. A plugin is a game only if it registers itself as a {@link Minigame} service:
 * nothing is ever guessed or scanned for, and the hub knows no game by name. Every registration is checked, and
 * refused with a clear reason if something is wrong. Also remembers (games.yml) which games are switched off.
 */
public final class GameRegistry implements Listener {

    private static final Pattern ID = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final int API_VERSION = 2;
    private static final int FAILURES_ALLOWED = 2;

    /** A game that passed the check. What it says about itself is read once, so it can't change or throw later. */
    public record Installed(Minigame game, String id, String name, List<String> description, Material icon,
                            int minPlayers, int maxPlayers, int apiVersion, Set<GamePlace> places, Plugin plugin) {}

    /** One that didn't. */
    public record Refused(String what, Plugin plugin, String why) {}

    private final Logger log;
    private final File file;
    private final Map<Minigame, Object> seen = new java.util.LinkedHashMap<>(); // Installed or Refused, in order
    private final Set<String> off = new TreeSet<>();
    private final Map<String, String> offReasons = new HashMap<>();
    private final Map<String, Integer> failures = new HashMap<>();
    private boolean serverReady;

    /** @param initiallyOff used when games.yml doesn't exist yet (the disabled-games list of version 1) */
    public GameRegistry(File dataFolder, Logger log, Collection<String> initiallyOff) {
        this.log = log;
        this.file = new File(dataFolder, "games.yml");
        if (file.isFile()) {
            YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
            off.addAll(y.getStringList("off"));
            var reasons = y.getConfigurationSection("reasons");
            if (reasons != null) for (String id : reasons.getKeys(false)) offReasons.put(id, reasons.getString(id));
        } else {
            off.addAll(initiallyOff);
            save();
        }
        for (RegisteredServiceProvider<Minigame> r : Bukkit.getServicesManager().getRegistrations(Minigame.class)) {
            add(r.getProvider(), r.getPlugin());
        }
    }

    // ------------------------------------------------------------------ registering

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRegister(ServiceRegisterEvent e) {
        if (e.getProvider().getProvider() instanceof Minigame g) add(g, e.getProvider().getPlugin());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onUnregister(ServiceUnregisterEvent e) {
        if (e.getProvider().getProvider() instanceof Minigame g) seen.remove(g);
    }

    @EventHandler
    public void onServerLoad(ServerLoadEvent e) {
        serverReady = true;
        List<Installed> games = installed();
        log.info(games.isEmpty() ? "Minigames: none installed."
                : "Minigames: " + String.join(", ", games.stream().map(g -> g.name() + " (" + g.id() + ", from "
                + g.plugin().getName() + " " + g.plugin().getPluginMeta().getVersion() + ")"
                + (isOff(g.id()) ? " [switched off]" : "")).toList()) + ".");
    }

    private void add(Minigame g, Plugin plugin) {
        Object result;
        try {
            result = check(g, plugin);
        } catch (Throwable t) { // also LinkageError, from a game built against something else
            log.log(Level.WARNING, "A game from " + plugin.getName() + " failed its check", t);
            result = new Refused(g.getClass().getSimpleName(), plugin, "it broke while being checked (" + t + ")");
        }
        seen.put(g, result);
        if (result instanceof Refused r) {
            log.warning("Refused a minigame from " + plugin.getName() + " (" + r.what() + "): " + r.why() + ".");
        } else if (serverReady) {
            log.info("Minigame added: " + ((Installed) result).name() + " (from " + plugin.getName() + ").");
        }
    }

    private Object check(Minigame g, Plugin plugin) {
        String id = g.id();
        if (id == null || !ID.matcher(id).matches()) {
            return new Refused(String.valueOf(id), plugin, "its id must be 1-32 characters from a-z, 0-9, - and _");
        }
        Installed twin = get(id);
        if (twin != null) {
            return new Refused(id, plugin, "the id '" + id + "' is already used by the game from " + twin.plugin().getName()
                    + ". Both " + twin.plugin().getName() + " and " + plugin.getName() + " want it; the first one keeps it");
        }
        int api = g.apiVersion();
        if (api < 2) return new Refused(id, plugin, "it was made for API version " + api + ", which is too old. Update " + plugin.getName());
        if (api > API_VERSION) {
            return new Refused(id, plugin, "it needs API version " + api + " and this is version " + API_VERSION
                    + ". Update PintlandMinigamesHub");
        }
        String name = g.displayName();
        if (name == null || name.isBlank()) return new Refused(id, plugin, "it has no name");
        int min = g.minPlayers(), max = g.maxPlayers();
        if (min < 1) return new Refused(id, plugin, "its fewest players is " + min);
        if (max != 0 && max < min) return new Refused(id, plugin, "its most players (" + max + ") is less than its fewest (" + min + ")");
        Set<GamePlace> places = EnumSet.noneOf(GamePlace.class);
        if (g.places() != null) places.addAll(g.places());
        if (places.isEmpty()) return new Refused(id, plugin, "it doesn't say where it can be played");
        List<String> description = g.description() == null ? List.of() : List.copyOf(g.description());
        Material icon = g.icon() == null || !g.icon().isItem() || g.icon().isAir() ? Material.PAPER : g.icon();
        return new Installed(g, id, name, description, icon, min, max, api, places, plugin);
    }

    // ------------------------------------------------------------------ looking up

    /** Every accepted game whose plugin is running, in the order they registered. */
    public List<Installed> installed() {
        List<Installed> out = new ArrayList<>();
        for (Object o : seen.values()) if (o instanceof Installed i && i.plugin().isEnabled()) out.add(i);
        return out;
    }

    public List<Refused> refused() {
        List<Refused> out = new ArrayList<>();
        for (Object o : seen.values()) if (o instanceof Refused r) out.add(r);
        return out;
    }

    public Installed get(String id) {
        for (Installed i : installed()) if (i.id().equalsIgnoreCase(id)) return i;
        return null;
    }

    // ------------------------------------------------------------------ on and off

    public boolean isOff(String id) {
        return off.contains(id);
    }

    /** Why a game is off, if the hub did that itself. */
    public String offReason(String id) {
        return offReasons.get(id);
    }

    public void setOff(String id, boolean value) {
        if (value) off.add(id);
        else off.remove(id);
        offReasons.remove(id);
        failures.remove(id);
        save();
    }

    /** A match that broke. True if that was once too often and the game is now off. */
    public boolean failed(String id, String why) {
        if (failures.merge(id, 1, Integer::sum) < FAILURES_ALLOWED) return false;
        setOff(id, true);
        offReasons.put(id, "switched off after failing " + FAILURES_ALLOWED + " times in a row: " + why);
        save();
        return true;
    }

    public void worked(String id) {
        failures.remove(id);
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("Written by the minigames hub. Switch games on and off with /minigames games."));
        y.set("off", List.copyOf(off));
        offReasons.forEach((id, why) -> y.set("reasons." + id, why));
        try {
            y.save(file);
        } catch (IOException e) {
            log.log(Level.WARNING, "Couldn't save games.yml", e);
        }
    }
}
