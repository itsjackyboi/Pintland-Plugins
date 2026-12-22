package com.pintland.regiontool.server.arenas;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.pintland.regiontool.common.arena.ArenaRules;
import com.pintland.regiontool.common.geom.Shape;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Everything in {@code arenas.json}, and the rules for changing it. Knows nothing of Bukkit or WorldGuard.
 *
 * <p>A change is written to disk first and only then becomes real, so what games see is always what is on file.
 * A file that can't be read, or has a mistake in it, is never written over: the arenas in it that are fine are
 * used, and changes are refused until it is repaired.
 */
public final class ArenaBook {
    /** Deleted arenas kept for "Recently deleted", over all worlds. */
    public static final int MAX_DELETED = 50;
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();

    /**
     * One arena on file.
     *
     * @param town    the town it is grouped under, or null
     * @param full    true for the whole town; missing means false
     * @param cuts    shapes cut out of the parts, copied when it was made, or null
     * @param games   missing means every game
     * @param enabled missing means yes
     */
    public record Entry(String id, String name, String town, Boolean full, List<Shape> parts, List<Shape> cuts, List<String> games, Boolean enabled) {
        public Entry {
            name = ArenaRules.cleanName(name);
            town = ArenaRules.cleanName(town);
            parts = parts == null ? null : List.copyOf(parts);
            full = town != null && Boolean.TRUE.equals(full) ? true : null;
            cuts = cuts == null || cuts.isEmpty() ? null : List.copyOf(cuts);
            games = games == null ? null : List.copyOf(new TreeSet<>(games));
            enabled = !Boolean.FALSE.equals(enabled);
        }

        public boolean isFull() {
            return Boolean.TRUE.equals(full);
        }

        public Entry withEnabled(boolean on) {
            return new Entry(id, name, town, full, parts, cuts, games, on);
        }
    }

    /** A deleted arena, and when that was (milliseconds). */
    public record Deleted(String world, long at, Entry arena) {}

    /** The shape of the file. {@code usedIds} holds every id ever given out, so none comes back as another arena. */
    private record Book(Integer format, Map<String, List<Entry>> worlds, List<Deleted> deleted, Set<String> usedIds) {}

    /** Why something can't be done, in words for the player. */
    public static final class Refused extends Exception {
        public Refused(String message) {
            super(message);
        }
    }

    private final Path file;
    private Map<String, Map<String, Entry>> worlds = new TreeMap<>();
    private List<Deleted> deleted = List.of();
    private Set<String> usedIds = Set.of();
    private String trouble;

    public ArenaBook(Path file) {
        this.file = file;
    }

    /** What is wrong with the file, or null. While there is something, nothing is saved. */
    public String trouble() {
        return trouble;
    }

    // ---- the file -----------------------------------------------------------------------------

    public void load() {
        Map<String, Map<String, Entry>> found = new TreeMap<>();
        List<Deleted> gone = new ArrayList<>();
        Set<String> used = new TreeSet<>();
        trouble = null;
        if (Files.exists(file)) {
            try {
                Book book = GSON.fromJson(Files.readString(file), Book.class);
                if (book == null) throw new IOException("the file is empty");
                if (book.format() != null && book.format() > 1) throw new IOException("it was written by a newer version of the plugin");
                if (book.usedIds() != null) used.addAll(book.usedIds());
                if (book.deleted() != null) {
                    for (Deleted d : book.deleted()) {
                        String wrong = d == null || d.world() == null ? "it is incomplete" : wrong(d.arena());
                        if (wrong != null) note("a deleted arena: " + wrong);
                        else gone.add(d);
                    }
                }
                Set<String> live = new TreeSet<>();
                if (book.worlds() != null) {
                    for (var w : book.worlds().entrySet()) {
                        Map<String, Entry> here = new TreeMap<>();
                        for (Entry e : w.getValue() == null ? List.<Entry>of() : w.getValue()) {
                            String wrong = wrong(e);
                            if (wrong == null && !live.add(e.id())) wrong = "there are two with this id";
                            if (wrong != null) note("arena " + (e == null ? "?" : e.id()) + ": " + wrong);
                            else here.put(e.id(), e);
                        }
                        found.put(w.getKey(), here);
                    }
                }
                used.addAll(live);
                gone.forEach(d -> used.add(d.arena().id()));
            } catch (IOException | RuntimeException e) {
                note(e.getMessage());
            }
        }
        worlds = found;
        deleted = List.copyOf(gone);
        usedIds = used;
    }

    private void note(String what) {
        trouble = trouble == null ? what : trouble + "; " + what;
    }

    private static String wrong(Entry e) {
        if (e == null) return "it is empty";
        if (!ArenaRules.isId(e.id())) return "its id is not right";
        if (e.name() == null) return "it has no name";
        return ArenaRules.problem(e.parts(), e.cuts());
    }

    /** Writes the new state and, when that worked, makes it the current one. */
    private void commit(Map<String, Map<String, Entry>> next, List<Deleted> gone, Set<String> used) throws Refused {
        if (trouble != null) {
            throw new Refused("Not saved: arenas.json on the server has a problem, so it isn't being changed (" + trouble
                    + "). Repair it, or put arenas.json.bak back, then run /regiontool reload.");
        }
        Map<String, List<Entry>> out = new TreeMap<>();
        next.forEach((w, m) -> {
            if (!m.isEmpty()) out.put(w, List.copyOf(m.values()));
        });
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Files.writeString(tmp, GSON.toJson(new Book(1, out, gone, used)), StandardCharsets.UTF_8);
            if (Files.exists(file)) Files.copy(file, file.resolveSibling(file.getFileName() + ".bak"), StandardCopyOption.REPLACE_EXISTING);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new Refused("Not saved: the server could not write arenas.json (" + e.getMessage() + ").");
        }
        worlds = next;
        deleted = List.copyOf(gone);
        usedIds = used;
    }

    // ---- reading ------------------------------------------------------------------------------

    /** World name to the arenas in it, by id. */
    public Map<String, Map<String, Entry>> worlds() {
        return worlds;
    }

    public List<Entry> in(String world) {
        return List.copyOf(worlds.getOrDefault(world, Map.of()).values());
    }

    public Entry get(String world, String id) {
        return id == null ? null : worlds.getOrDefault(world, Map.of()).get(id);
    }

    /** The latest deleted ones in a world, newest first. */
    public List<Entry> deletedIn(String world) {
        List<Entry> out = new ArrayList<>();
        for (int i = deleted.size() - 1; i >= 0; i--) if (deleted.get(i).world().equals(world)) out.add(deleted.get(i).arena());
        return out;
    }

    /** Every town name used in a world, sorted. */
    public List<String> towns(String world) {
        Set<String> out = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (Entry e : in(world)) if (e.town() != null) out.add(e.town());
        return List.copyOf(out);
    }

    // ---- changing -----------------------------------------------------------------------------

    /**
     * Saves a new arena ({@code want.id()} null) or changes one.
     *
     * @param want its parts may be null to keep the shape and the cut-outs it has
     */
    public Entry save(String world, Entry want) throws Refused {
        Entry old = null;
        if (want.id() != null) {
            old = get(world, want.id());
            if (old == null) throw new Refused("That play area isn't there any more. Somebody may have deleted it.");
        }
        String name = want.name();
        if (name == null) throw new Refused("Give the play area a name first.");
        List<Shape> parts = want.parts(), cuts = want.cuts();
        if (parts == null && old != null) {
            parts = old.parts();
            cuts = old.cuts();
        }
        String problem = ArenaRules.problem(parts, cuts);
        if (problem != null) throw new Refused("Can't save this play area: " + problem + ".");
        List<String> games = want.games();
        if (games != null && (games.size() > ArenaRules.MAX_GAMES || !games.stream().allMatch(ArenaRules::isGameId))) {
            throw new Refused("Can't save this play area: its list of games is not right.");
        }
        String town = want.town();
        for (String t : towns(world)) if (t.equalsIgnoreCase(town)) town = t; // one spelling per town
        for (Entry e : in(world)) {
            if (old != null && e.id().equals(old.id())) continue;
            if (e.name().equalsIgnoreCase(name)) throw new Refused("There is already a play area called " + e.name() + ". Pick another name.");
            if (want.isFull() && e.isFull() && e.town().equalsIgnoreCase(town)) {
                throw new Refused(e.name() + " is already the full town of " + e.town() + ". A town has only one.");
            }
        }
        Set<String> used = new TreeSet<>(usedIds);
        String id = old != null ? old.id() : freeId(name, used);
        used.add(id);
        Entry made = new Entry(id, name, town, want.full(), parts, cuts, games, want.enabled());
        put(world, made, deleted, used);
        return made;
    }

    private static String freeId(String name, Set<String> used) {
        String base = ArenaRules.slug(name), id = base;
        for (int n = 2; used.contains(id); n++) id = base + "_" + n;
        return id;
    }

    private void put(String world, Entry e, List<Deleted> gone, Set<String> used) throws Refused {
        Map<String, Map<String, Entry>> next = copy();
        next.computeIfAbsent(world, k -> new TreeMap<>()).put(e.id(), e);
        commit(next, gone, used);
    }

    private Map<String, Map<String, Entry>> copy() {
        Map<String, Map<String, Entry>> next = new TreeMap<>();
        worlds.forEach((w, m) -> next.put(w, new TreeMap<>(m)));
        return next;
    }

    private Entry need(String world, String id) throws Refused {
        Entry e = get(world, id);
        if (e == null) throw new Refused("That play area isn't there any more. Somebody may have deleted it.");
        return e;
    }

    /** A second one with the same shape, as a smaller area of the same town (a town has one full area). */
    public Entry duplicate(String world, String id) throws Refused {
        Entry e = need(world, id);
        return save(world, new Entry(null, freeName(world, e.name() + " copy"), e.town(), null, e.parts(), e.cuts(), e.games(), e.enabled()));
    }

    private String freeName(String world, String base) {
        Map<String, Entry> names = new HashMap<>();
        for (Entry e : in(world)) names.put(e.name().toLowerCase(java.util.Locale.ROOT), e);
        String name = ArenaRules.cleanName(base);
        for (int n = 2; names.containsKey(name.toLowerCase(java.util.Locale.ROOT)); n++) {
            String tail = " " + n;
            name = (base.length() + tail.length() > ArenaRules.MAX_NAME ? base.substring(0, ArenaRules.MAX_NAME - tail.length()) : base) + tail;
        }
        return name;
    }

    public Entry enable(String world, String id, boolean on) throws Refused {
        Entry e = need(world, id).withEnabled(on);
        put(world, e, deleted, usedIds);
        return e;
    }

    public Entry delete(String world, String id, long now) throws Refused {
        Entry e = need(world, id);
        Map<String, Map<String, Entry>> next = copy();
        next.get(world).remove(id);
        List<Deleted> gone = new ArrayList<>(deleted);
        gone.add(new Deleted(world, now, e));
        while (gone.size() > MAX_DELETED) gone.remove(0);
        commit(next, gone, usedIds);
        return e;
    }

    /** Brings a deleted arena back under its old id. If its name or its place as the full town was taken meanwhile, it gives way. */
    public Entry restore(String world, String id) throws Refused {
        List<Deleted> gone = new ArrayList<>(deleted);
        Deleted found = null;
        for (Deleted d : deleted) if (d.world().equals(world) && d.arena().id().equals(id)) found = d;
        if (found == null) throw new Refused("That play area isn't in the deleted list any more.");
        gone.remove(found);
        Entry e = found.arena();
        boolean fullTaken = e.isFull() && in(world).stream().anyMatch(o -> o.isFull() && o.town().equalsIgnoreCase(e.town()));
        Entry back = new Entry(e.id(), freeName(world, e.name()), e.town(), fullTaken ? null : e.full(), e.parts(), e.cuts(), e.games(), e.enabled());
        put(world, back, gone, usedIds);
        return back;
    }
}
