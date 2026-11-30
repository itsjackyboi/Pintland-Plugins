package com.pintland.econ.command;

import com.pintland.econ.PintEconPlugin;
import com.pintland.econ.modifier.Modifier;
import com.pintland.econ.prosperity.Prosperity;
import com.pintland.econ.treasury.TreasuryStore;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * /pintecon modifier add <town|*> <all|MATERIAL|#category> <x0.85|+20%|-15%> <duration|forever> <reason...>
 * /pintecon modifier remove <id>
 * /pintecon modifier list [town]
 *
 * Effects reach the shops at the next price cycle (hourly by default) or right away with
 * /pintecon roster push all.
 */
final class ModifierCommands {

    private final PintEconPlugin plugin;

    ModifierCommands(PintEconPlugin plugin) {
        this.plugin = plugin;
    }

    void handle(CommandSender sender, String label, String[] args) {
        String sub = args.length == 0 ? "list" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "add" -> add(sender, label, args);
            case "remove" -> remove(sender, label, args);
            case "list" -> list(sender, args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : null);
            default -> usage(sender, label);
        }
    }

    private static void usage(CommandSender sender, String label) {
        Msg.error(sender, "Usage: /" + label + " modifier add <town|*> <all|MATERIAL|#category|fx:medium> <x0.85|+20%|-15%> "
                + "<duration|forever> <reason...>");
        Msg.info(sender, " e.g. /" + label + " modifier add providence #armor x0.85 forever Patmos smithies");
        Msg.info(sender, "      /" + label + " modifier add shanty_town WHEAT +40% 3d Blight embargo");
        Msg.info(sender, "      /" + label + " modifier add * fx:shanty_shell -20% 2d Shell glut   (exchange rates)");
        Msg.info(sender, " /" + label + " modifier remove <id>   /" + label + " modifier list [town]");
    }

    private void add(CommandSender sender, String label, String[] args) {
        if (args.length < 6) {
            usage(sender, label);
            return;
        }
        String town = args[1].toLowerCase(Locale.ROOT);
        if (!town.equals("*") && !plugin.treasury().isTown(town)) {
            Msg.error(sender, "Unknown town '" + town + "'. Use a town id or * for every town.");
            return;
        }
        Modifier.Scope scope;
        String target;
        String what = args[2];
        if (what.equalsIgnoreCase("all")) {
            scope = Modifier.Scope.ALL;
            target = "";
        } else if (what.toLowerCase(Locale.ROOT).startsWith("fx:")) {
            String medium = what.substring(3).toLowerCase(Locale.ROOT);
            if (plugin.config().exchange().medium(medium) == null) {
                Msg.error(sender, "Unknown exchange medium '" + medium + "'. Known: " + plugin.config().exchange().media().keySet());
                return;
            }
            scope = Modifier.Scope.MATERIAL;
            target = "fx:" + medium;
        } else if (what.startsWith("#")) {
            scope = Modifier.Scope.CATEGORY;
            target = what.substring(1).toLowerCase(Locale.ROOT);
        } else {
            Material m = Material.matchMaterial(what);
            if (m == null) {
                Msg.error(sender, "'" + what + "' isn't a material. Use all, a material, or #category ("
                        + plugin.modifiers().categories().names() + ").");
                return;
            }
            scope = Modifier.Scope.MATERIAL;
            target = m.name();
        }
        double factor = parseFactor(args[3]);
        if (factor <= 0) {
            Msg.error(sender, "'" + args[3] + "' should look like x0.85, +20% or -15%.");
            return;
        }
        long now = plugin.clock().now();
        long expires = 0;
        if (!args[4].equalsIgnoreCase("forever")) {
            long sec = Prosperity.seconds(args[4]);
            if (sec <= 0) {
                Msg.error(sender, "'" + args[4] + "' should be a duration like 12h, 3d, 1w, or forever.");
                return;
            }
            expires = now + sec * 1000;
        }
        String reason = String.join(" ", Arrays.copyOfRange(args, 5, args.length));
        Modifier m = new Modifier(0, town, scope, target, Modifier.Op.MUL, factor, sender.getName(), reason, now, expires);
        try {
            long id = plugin.modifiers().add(m, sender.getName());
            Msg.ok(sender, "Modifier #" + id + ": " + m.label() + (expires == 0 ? "" : " until "
                    + plugin.clock().format(expires)) + ". Shops update at the next price cycle, or now with /"
                    + label + " roster push all.");
        } catch (IllegalArgumentException e) {
            Msg.error(sender, "Not added: " + e.getMessage() + ".");
        } catch (TreasuryStore.StorageException e) {
            Msg.error(sender, "Database error; see console.");
        }
    }

    /** "x0.85" -> 0.85, "+20%" -> 1.2, "-15%" -> 0.85, "0.9" -> 0.9; -1 if invalid. */
    static double parseFactor(String s) {
        try {
            String t = s.trim().toLowerCase(Locale.ROOT);
            if (t.endsWith("%")) {
                double pct = Double.parseDouble(t.substring(0, t.length() - 1));
                return 1 + pct / 100.0;
            }
            return Double.parseDouble(t.startsWith("x") ? t.substring(1) : t);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void remove(CommandSender sender, String label, String[] args) {
        if (args.length != 2) {
            Msg.error(sender, "Usage: /" + label + " modifier remove <id>");
            return;
        }
        try {
            if (plugin.modifiers().remove(Long.parseLong(args[1].replace("#", "")), sender.getName())) {
                Msg.ok(sender, "Removed modifier " + args[1] + ". Shops update at the next price cycle.");
            } else {
                Msg.error(sender, "No live modifier " + args[1] + " (standing ones live in config.yml).");
            }
        } catch (NumberFormatException e) {
            Msg.error(sender, "'" + args[1] + "' isn't a modifier id.");
        } catch (TreasuryStore.StorageException e) {
            Msg.error(sender, "Database error; see console.");
        }
    }

    private void list(CommandSender sender, String town) {
        List<Modifier> all = plugin.modifiers().all().stream()
                .filter(m -> town == null || m.appliesToTown(town)).toList();
        if (all.isEmpty()) {
            Msg.info(sender, "No price modifiers" + (town == null ? "" : " for " + town) + ".");
            return;
        }
        long now = plugin.clock().now();
        Msg.header(sender, "Price modifiers (" + all.size() + "):");
        for (Modifier m : all) {
            String when = m.source().equals("config") ? "standing (config.yml)"
                    : !m.activeAt(now) ? "starts " + plugin.clock().format(m.startsAt())
                    : m.expiresAt() == 0 ? "no end" : "until " + plugin.clock().format(m.expiresAt());
            Msg.line(sender, (m.id() == 0 ? "-" : "#" + m.id()) + " " + m.label() + ":", m.reason() + "  [" + when
                    + ", by " + m.source() + "]");
        }
    }

    List<String> complete(String[] args) {
        if (args.length == 1) {
            return Msg.filter(Stream.of("add", "remove", "list"), args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("add")) {
            return switch (args.length) {
                case 2 -> Msg.filter(Stream.concat(Stream.of("*"), plugin.config().towns().keySet().stream()), args[1]);
                case 3 -> Msg.filter(Stream.concat(Stream.of("all"),
                        plugin.modifiers().categories().names().stream().map(c -> "#" + c)), args[2]);
                case 4 -> Msg.filter(Stream.of("x0.85", "+20%", "-15%"), args[3]);
                case 5 -> Msg.filter(Stream.of("12h", "3d", "1w", "forever"), args[4]);
                default -> List.of();
            };
        }
        if (sub.equals("list") && args.length == 2) {
            return Msg.filter(plugin.config().towns().keySet().stream(), args[1]);
        }
        return List.of();
    }
}
