package com.pintland.minigames;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** /minigame create|remove|list|setradius|reload. Permission is enforced via plugin.yml (minigame.admin). */
public final class MinigameCommand implements TabExecutor {

    private static final List<String> SUBCOMMANDS = List.of("create", "remove", "list", "setradius", "reload");

    private final PintlandMinigamesPlugin plugin;

    public MinigameCommand(PintlandMinigamesPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sendHelp(sender, label);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "create" -> create(sender, label, args);
            case "remove" -> remove(sender, label, args);
            case "list" -> list(sender);
            case "setradius" -> setRadius(sender, label, args);
            case "reload" -> {
                plugin.reload();
                ok(sender, "Reloaded config.yml and games.yml (" + plugin.games().all().size() + " trigger point(s)).");
            }
            default -> sendHelp(sender, label);
        }
        return true;
    }

    // ---- Subcommands ----------------------------------------------------------

    private void create(CommandSender sender, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            error(sender, "Only a player can create a trigger point (it uses your current location).");
            return;
        }
        if (args.length < 4) {
            error(sender, "Usage: /" + label + " create <id> <url> <display name...>");
            return;
        }
        String id = args[1].toLowerCase(Locale.ROOT);
        if (!GameManager.isValidId(id)) {
            error(sender, "Invalid id '" + args[1] + "'. Use 1-32 characters: a-z, 0-9, - or _ (e.g. whack-a-mole).");
            return;
        }
        if (plugin.games().get(id) != null) {
            error(sender, "A trigger point with id '" + id + "' already exists. Remove it first or pick another id.");
            return;
        }
        String url = args[2];
        String urlError = GameManager.validateUrl(url);
        if (urlError != null) {
            error(sender, urlError);
            return;
        }
        String name = String.join(" ", Arrays.copyOfRange(args, 3, args.length));

        Location loc = player.getLocation();
        Game game = new Game(id, name, url, loc.getWorld().getName(),
                round(loc.getX()), round(loc.getY()), round(loc.getZ()),
                plugin.config().defaultRadius(), false);

        plugin.proximity().forget(id);
        if (!plugin.games().put(game)) {
            error(sender, "Created in memory, but games.yml could not be saved. Check the console.");
            return;
        }
        ok(sender, "Created '" + name + "' (" + id + ") at " + describe(game) + ", radius " + game.radius() + ".");
    }

    private void remove(CommandSender sender, String label, String[] args) {
        if (args.length != 2) {
            error(sender, "Usage: /" + label + " remove <id>");
            return;
        }
        Game game = plugin.games().get(args[1]);
        if (game == null) {
            error(sender, "No trigger point with id '" + args[1] + "'. See /" + label + " list.");
            return;
        }
        plugin.proximity().forget(game.id());
        if (!plugin.games().remove(game.id())) {
            error(sender, "Removed in memory, but games.yml could not be saved. Check the console.");
            return;
        }
        ok(sender, "Removed '" + game.displayName() + "' (" + game.id() + ").");
    }

    private void list(CommandSender sender) {
        var all = plugin.games().all();
        if (all.isEmpty()) {
            sender.sendMessage(Component.text("No trigger points yet. Stand somewhere and use /minigame create.",
                    NamedTextColor.GRAY));
            return;
        }
        sender.sendMessage(Component.text("Minigame trigger points (" + all.size() + "):", NamedTextColor.GOLD));
        for (Game g : all) {
            sender.sendMessage(Component.text()
                    .append(Component.text(" " + g.id(), NamedTextColor.YELLOW))
                    .append(Component.text(" - " + g.displayName(), NamedTextColor.WHITE))
                    .append(Component.text("  " + describe(g) + "  r=" + g.radius()
                            + (g.paid() ? "  [paid]" : ""), NamedTextColor.GRAY))
                    .append(Component.text("  [url]", NamedTextColor.AQUA)
                            .clickEvent(ClickEvent.openUrl(g.url()))
                            .hoverEvent(HoverEvent.showText(Component.text(g.url(), NamedTextColor.GRAY))))
                    .build());
        }
    }

    private void setRadius(CommandSender sender, String label, String[] args) {
        if (args.length != 3) {
            error(sender, "Usage: /" + label + " setradius <id> <blocks>");
            return;
        }
        Game game = plugin.games().get(args[1]);
        if (game == null) {
            error(sender, "No trigger point with id '" + args[1] + "'. See /" + label + " list.");
            return;
        }
        int radius;
        try {
            radius = Integer.parseInt(args[2]);
        } catch (NumberFormatException e) {
            error(sender, "'" + args[2] + "' is not a whole number.");
            return;
        }
        if (radius < PluginConfig.MIN_RADIUS || radius > PluginConfig.MAX_RADIUS) {
            error(sender, "Radius must be between " + PluginConfig.MIN_RADIUS + " and " + PluginConfig.MAX_RADIUS + " blocks.");
            return;
        }
        if (!plugin.games().put(game.withRadius(radius))) {
            error(sender, "Changed in memory, but games.yml could not be saved. Check the console.");
            return;
        }
        ok(sender, "Radius of '" + game.displayName() + "' set to " + radius + " blocks.");
    }

    // ---- Tab completion -------------------------------------------------------

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return filter(SUBCOMMANDS.stream(), args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2 && (sub.equals("remove") || sub.equals("setradius"))) {
            return filter(plugin.games().all().stream().map(Game::id), args[1]);
        }
        if (args.length == 3 && sub.equals("create")) {
            return filter(Stream.of("https://"), args[2]);
        }
        if (args.length == 3 && sub.equals("setradius")) {
            return filter(Stream.of("4", "8", "12", "16", "24", "32"), args[2]);
        }
        return List.of();
    }

    private static List<String> filter(Stream<String> options, String typed) {
        String prefix = typed.toLowerCase(Locale.ROOT);
        return options.filter(o -> o.toLowerCase(Locale.ROOT).startsWith(prefix)).sorted().toList();
    }

    // ---- Helpers --------------------------------------------------------------

    private static void sendHelp(CommandSender sender, String label) {
        sender.sendMessage(Component.text("Pintland Minigames commands:", NamedTextColor.GOLD));
        sender.sendMessage(Component.text(" /" + label + " create <id> <url> <display name...>", NamedTextColor.YELLOW));
        sender.sendMessage(Component.text(" /" + label + " remove <id>", NamedTextColor.YELLOW));
        sender.sendMessage(Component.text(" /" + label + " list", NamedTextColor.YELLOW));
        sender.sendMessage(Component.text(" /" + label + " setradius <id> <blocks>", NamedTextColor.YELLOW));
        sender.sendMessage(Component.text(" /" + label + " reload", NamedTextColor.YELLOW));
    }

    private static void ok(CommandSender sender, String message) {
        sender.sendMessage(Component.text(message, NamedTextColor.GREEN));
    }

    private static void error(CommandSender sender, String message) {
        sender.sendMessage(Component.text(message, NamedTextColor.RED));
    }

    private static String describe(Game g) {
        return g.world() + " " + (long) Math.floor(g.x()) + ", " + (long) Math.floor(g.y()) + ", " + (long) Math.floor(g.z());
    }

    private static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
