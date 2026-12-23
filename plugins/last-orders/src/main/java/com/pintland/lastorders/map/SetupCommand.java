package com.pintland.lastorders.map;

import com.pintland.lastorders.Settings;
import com.pintland.lastorders.map.Layout.Point;
import com.pintland.minigameshub.api.MinigameTown;
import com.pintland.minigameshub.api.MinigameTowns;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/** /lastorders: setting up maps. Admins only. */
public final class SetupCommand implements TabExecutor {

    private record Session(String town, String name, Map<Point, Layout.At> points) {
        Point next() {
            for (Point p : Point.values()) if (!points.containsKey(p)) return p;
            return null;
        }
    }

    private static final int LONGEST_NAME = 24;

    private final Plugin plugin;
    private final Layouts layouts;
    private final Settings settings;
    private final Predicate<Player> playing;
    private final Map<UUID, Session> sessions = new HashMap<>();

    public SetupCommand(Plugin plugin, Layouts layouts, Settings settings, Predicate<Player> playing) {
        this.plugin = plugin;
        this.layouts = layouts;
        this.settings = settings;
        this.playing = playing;
    }

    static Component warn(String line) {
        return Component.text(line, NamedTextColor.RED);
    }

    private static Component ok(String line) {
        return Component.text(line, NamedTextColor.GREEN);
    }

    private static Component info(String line) {
        return Component.text(line, NamedTextColor.GRAY);
    }

    private static Component button(String text, String command) {
        return Component.text("[" + text + "]", NamedTextColor.GREEN, TextDecoration.BOLD).clickEvent(ClickEvent.runCommand(command));
    }

    @Override
    public boolean onCommand(CommandSender to, Command command, String label, String[] args) {
        String what = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        String name = args.length < 3 ? null : String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length)).trim();
        switch (what) {
            case "setup" -> setup(to, args.length > 1 ? args[1] : null, name);
            case "here" -> here(to);
            case "back" -> back(to);
            case "cancel" -> to.sendMessage(to instanceof Player p && sessions.remove(p.getUniqueId()) != null
                    ? ok("Stopped. Nothing was saved.") : warn("You're not setting anything up."));
            case "check" -> check(to, args.length > 1 ? args[1] : null, name);
            case "list" -> list(to, args.length > 1 ? args[1] : null);
            case "remove" -> {
                Layout l = name == null ? null : layouts.get(args[1], name);
                if (l == null) to.sendMessage(warn(name == null ? "/lastorders remove <town> <map>" : "There's no map " + name + " in " + args[1] + ". See /lastorders list."));
                else to.sendMessage(layouts.remove(l) ? ok("Removed map " + l.name() + " in " + l.town() + ".")
                        : warn("Removed for now, but layouts.yml couldn't be saved. See the console."));
            }
            default -> {
                to.sendMessage(info("/lastorders setup <town> [map name]: I'll tell you where to stand"));
                to.sendMessage(info("/lastorders check <town> [map]: running times, and whether they're fair"));
                to.sendMessage(info("/lastorders list [town], /lastorders remove <town> <map>"));
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ the guided setup

    private void setup(CommandSender to, String townId, String name) {
        if (!(to instanceof Player p)) {
            to.sendMessage(warn("Only for players: you have to stand on the spots."));
            return;
        }
        if (playing.test(p)) {
            p.sendMessage(warn("Not during a match."));
            return;
        }
        MinigameTown town = townId == null ? null : town(townId);
        if (town == null) {
            noTown(to, townId);
            return;
        }
        if (name != null && name.length() > LONGEST_NAME) {
            to.sendMessage(warn("That name is too long (" + LONGEST_NAME + " letters at most)."));
            return;
        }
        Session s = new Session(town.id(), name == null ? layouts.freeName(town.id()) : name, new EnumMap<>(Point.class));
        sessions.put(p.getUniqueId(), s);
        p.sendMessage(Component.text("Map " + s.name + " in " + town.displayName(), NamedTextColor.GOLD));
        p.sendMessage(info("Two small teams play here: sites " + Fairness.number(settings.limits.betweenLeast()) + " to "
                + Fairness.number(settings.limits.betweenMost()) + " seconds apart, and " + Fairness.number(settings.limits.attackersLeast()) + " to "
                + Fairness.number(settings.limits.attackersMost()) + " seconds from the attackers. Closed doors stay closed."));
        ask(p, s);
    }

    private void ask(Player p, Session s) {
        Point next = s.next();
        String where = switch (next) {
            case ATTACKERS -> "Stand where the attackers start, and look the way they should look.";
            case DEFENDERS -> "Stand where the defenders start, between the two sites.";
            case A -> "Stand in the middle of site A.";
            case B -> "Stand in the middle of site B.";
        };
        p.sendMessage(Component.text((next.ordinal() + 1) + "/4  ", NamedTextColor.YELLOW).append(Component.text(where + " ", NamedTextColor.WHITE))
                .append(button("Save this spot", "/lastorders here")).append(Component.text(" "))
                .append(Component.text(s.points.isEmpty() ? "" : "[Back]", NamedTextColor.GRAY).clickEvent(ClickEvent.runCommand("/lastorders back")))
                .append(Component.text(" [Stop]", NamedTextColor.GRAY).clickEvent(ClickEvent.runCommand("/lastorders cancel"))));
    }

    private Session session(CommandSender to) {
        Session s = to instanceof Player p ? sessions.get(p.getUniqueId()) : null;
        if (s == null) to.sendMessage(warn("Start with /lastorders setup <town>."));
        return s;
    }

    private void back(CommandSender to) {
        Session s = session(to);
        if (s == null) return;
        Point last = null;
        for (Point p : Point.values()) if (s.points.containsKey(p)) last = p;
        if (last != null) s.points.remove(last);
        ask((Player) to, s);
    }

    private void here(CommandSender to) {
        Session s = session(to);
        if (s == null) return;
        Player p = (Player) to;
        MinigameTown town = town(s.town);
        if (town == null) {
            noTown(to, s.town);
            return;
        }
        Location at = p.getLocation();
        if (!town.contains(at)) {
            to.sendMessage(warn("You're outside " + town.displayName() + "'s play area."));
            return;
        }
        String why = Floor.problem(at);
        if (why != null) {
            to.sendMessage(warn("Not here: " + why + "."));
            return;
        }
        Point point = s.next();
        Layout.At a = s.points.get(Point.A);
        double apart = settings.siteRadius * 2 + 2;
        if (point == Point.B && Math.hypot(a.x() - at.getX(), a.z() - at.getZ()) < apart && Math.abs(a.y() - at.getY()) < 4) {
            to.sendMessage(warn("That's too close to site A: their circles would touch."));
            return;
        }
        s.points.put(point, Layout.At.of(at));
        if (s.next() != null) {
            to.sendMessage(ok("Saved " + point.label + "."));
            ask(p, s);
            return;
        }
        sessions.remove(p.getUniqueId());
        Layout l = new Layout(s.town, s.name, at.getWorld().getName(), s.points);
        to.sendMessage(layouts.put(l) ? ok("Map " + l.name() + " is saved.") : warn("It works for now, but layouts.yml couldn't be saved. See the console."));
        check(to, l, town);
    }

    // ------------------------------------------------------------------ checking and listing

    private void check(CommandSender to, String townId, String name) {
        MinigameTown town = townId == null ? null : town(townId);
        if (town == null) {
            noTown(to, townId);
            return;
        }
        List<Layout> all = name == null ? layouts.in(town.id()) : layouts.in(town.id()).stream().filter(l -> l.name().equalsIgnoreCase(name)).toList();
        if (all.isEmpty()) to.sendMessage(warn(name == null ? "No maps there yet. /lastorders setup " + town.id() : "There's no map " + name + " there."));
        for (Layout l : all) check(to, l, town);
    }

    private void check(CommandSender to, Layout l, MinigameTown town) {
        to.sendMessage(Component.text("Map " + l.name() + " in " + town.displayName(), NamedTextColor.GOLD));
        String why = layouts.problem(l, town);
        if (why != null) to.sendMessage(warn("  Not used: " + why + "."));
        if (!l.complete()) return;
        for (Point p : Point.values()) {
            String here = Floor.problem(l.at(p));
            if (here != null) to.sendMessage(warn("  " + p.label + ": " + here + "."));
        }
        Location start = l.at(Point.ATTACKERS);
        WalkMap map = l.walk((x, y, z) -> town.contains(new Location(start.getWorld(), x + 0.5, y, z + 0.5)) && Floor.stand(start.getWorld(), x, y, z));
        Point cutOff = l.cutOff(map);
        layouts.checked(l, cutOff == null ? null : "nobody can walk from the attackers' start to " + cutOff.label);
        if (cutOff != null) {
            to.sendMessage(warn("  The attackers can't walk to " + cutOff.label + " without opening a door, climbing or swimming. This map won't be used until that's fixed."));
            return;
        }
        Fairness f = new Fairness(seconds(map, l, Point.ATTACKERS, Point.A), seconds(map, l, Point.ATTACKERS, Point.B),
                seconds(map, l, Point.DEFENDERS, Point.A), seconds(map, l, Point.DEFENDERS, Point.B),
                seconds(map, l, Point.A, Point.B), seconds(map, l, Point.ATTACKERS, Point.DEFENDERS));
        to.sendMessage(info("  Attackers to A " + time(f.attackersA()) + ", to B " + time(f.attackersB())));
        to.sendMessage(info("  Defenders to A " + time(f.defendersA()) + ", to B " + time(f.defendersB())));
        to.sendMessage(info("  A to B " + time(f.between()) + ", start to start " + time(f.starts())));
        List<String> warnings = f.warnings(settings.limits);
        if (warnings.isEmpty()) to.sendMessage(ok("  Fair for 2 or 3 a side."));
        else warnings.forEach(w -> to.sendMessage(Component.text("  " + w, NamedTextColor.YELLOW)));
    }

    private double seconds(WalkMap map, Layout l, Point from, Point to) {
        return map.distance(Layout.on(map, l.at(from)), Layout.on(map, l.at(to))) / settings.runSpeed;
    }

    private static String time(double seconds) {
        return String.format(Locale.ROOT, "%.1f s", seconds);
    }

    private void list(CommandSender to, String only) {
        List<Layout> all = only == null ? layouts.all() : layouts.in(only);
        if (all.isEmpty()) {
            to.sendMessage(info("No maps yet. /lastorders setup <town>"));
            return;
        }
        for (String id : all.stream().map(Layout::town).distinct().sorted().toList()) {
            MinigameTown town = town(id);
            to.sendMessage(Component.text(town == null ? id + " (not a play area any more)" : town.displayName() + " (" + id + ")", NamedTextColor.GOLD));
            for (Layout l : layouts.in(id)) {
                String why = town == null ? null : layouts.problem(l, town);
                Component line = Component.text("  Map " + l.name(), NamedTextColor.WHITE);
                to.sendMessage(why == null ? line : line.append(warn("  not used: " + why)));
            }
        }
    }

    private void noTown(CommandSender to, String id) {
        to.sendMessage(warn((id == null ? "Which town?" : "There's no town '" + id + "'.") + " Towns: "
                + String.join(", ", towns().stream().map(MinigameTown::id).toList())));
    }

    private List<MinigameTown> towns() {
        MinigameTowns towns = plugin.getServer().getServicesManager().load(MinigameTowns.class);
        return towns == null ? List.of() : towns.all();
    }

    private MinigameTown town(String id) {
        for (MinigameTown t : towns()) if (t.id().equalsIgnoreCase(id)) return t;
        return null;
    }

    @Override
    public List<String> onTabComplete(CommandSender to, Command command, String label, String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) options.addAll(List.of("setup", "check", "list", "remove"));
        else if (args.length == 2) towns().forEach(t -> options.add(t.id()));
        else if (args.length == 3 && !args[0].equalsIgnoreCase("list")) layouts.in(args[1]).forEach(l -> options.add(l.name()));
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(typed)).toList();
    }
}
