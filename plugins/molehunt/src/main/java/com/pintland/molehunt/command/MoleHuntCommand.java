package com.pintland.molehunt.command;

import com.pintland.molehunt.MoleHuntPlugin;
import com.pintland.molehunt.game.GameManager;
import com.pintland.molehunt.game.Role;
import com.pintland.molehunt.game.Roster;
import com.pintland.molehunt.gui.RecipeEditor;
import com.pintland.molehunt.world.RecipeKind;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * /molehunt (alias /mh). Players only reach the roster by name, one by one; nothing ever selects
 * "all players" or any entities.
 */
public final class MoleHuntCommand implements TabExecutor {

    private static final List<String> SUBS =
            List.of("add", "remove", "list", "border", "recipe", "start", "test", "stop", "reset", "status", "reload");
    private final MoleHuntPlugin plugin;
    private final GameManager games;
    private final RecipeEditor editor;

    public MoleHuntCommand(MoleHuntPlugin plugin, GameManager games, RecipeEditor editor) {
        this.plugin = plugin;
        this.games = games;
        this.editor = editor;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            reply(sender, "/" + label + " <" + String.join("|", SUBS) + ">", NamedTextColor.GRAY);
            return true;
        }
        String[] rest = Arrays.copyOfRange(args, 1, args.length);
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "add" -> {
                if (rest.length != 1) { reply(sender, "Usage: /" + label + " add <player>", NamedTextColor.RED); break; }
                if (rosterLocked(sender)) break;
                addPlayer(sender, rest[0]);
            }
            case "remove" -> {
                if (rest.length != 1) { reply(sender, "Usage: /" + label + " remove <player>", NamedTextColor.RED); break; }
                if (rosterLocked(sender)) break;
                UUID id = resolve(rest[0]);
                if (id != null && games.roster().remove(id)) reply(sender, "Removed " + rest[0] + ".", NamedTextColor.GRAY);
                else reply(sender, rest[0] + " isn't on the roster.", NamedTextColor.RED);
            }
            case "list" -> {
                List<String> names = games.roster().names();
                reply(sender, "Roster (" + names.size() + "): " + String.join(", ", names), NamedTextColor.GRAY);
            }
            case "start" -> start(sender, label, rest);
            case "test" -> test(sender, label, rest);
            case "stop" -> reply(sender, games.stop() ? "Game stopped and everything restored." : "No game is running.",
                    NamedTextColor.GRAY);
            case "reset" -> {
                games.reset();
                reply(sender, "Game stopped, roster and recipe cleared.", NamedTextColor.GRAY);
            }
            case "border" -> border(sender, label, rest);
            case "recipe" -> recipe(sender, label, rest);
            case "status" -> games.status(sender);
            case "reload" -> {
                plugin.reloadSettings();
                reply(sender, games.game() == null ? "Config reloaded."
                        : "Config reloaded. The running game keeps its settings; messages update now.", NamedTextColor.GRAY);
            }
            default -> reply(sender, "Unknown subcommand. Try: " + String.join(", ", SUBS), NamedTextColor.RED);
        }
        return true;
    }

    /** /mh border [size]: shows or saves the starting border size. It is centred on the starter's block. */
    private void border(CommandSender sender, String label, String[] args) {
        double min = plugin.settings().shrink().minimumSize();
        if (args.length == 0) {
            reply(sender, "Starting border: " + Math.round(plugin.settings().borderSize())
                    + " blocks, centred on the block you stand on at /" + label + " start.", NamedTextColor.GRAY);
            return;
        }
        double size;
        try {
            size = Double.parseDouble(args[0]);
        } catch (NumberFormatException e) {
            reply(sender, "Usage: /" + label + " border <size>", NamedTextColor.RED);
            return;
        }
        if (size < min || size > 59_999_968) {
            reply(sender, "Size must be between " + Math.round(min) + " (shrink.minimumSize) and 59999968.", NamedTextColor.RED);
            return;
        }
        plugin.setBorderSize(size);
        reply(sender, "Starting border set to " + Math.round(size) + " and saved to config."
                + (games.game() != null ? " The running game keeps its current border." : ""), NamedTextColor.GRAY);
    }

    /**
     * /mh recipe: shows both recipes. /mh recipe <blazerod|enderpearl>: opens the crafting-table editor.
     * /mh recipe <blazerod|enderpearl> reset: back to the built-in default.
     */
    private void recipe(CommandSender sender, String label, String[] args) {
        if (args.length == 0) {
            for (RecipeKind kind : RecipeKind.values()) {
                reply(sender, kind.displayName + " (" + kind.id + "): "
                        + RecipeEditor.describe(kind, kind.from(plugin.settings())), NamedTextColor.GRAY);
            }
            reply(sender, "Edit one with /" + label + " recipe <blazerod|enderpearl>.", NamedTextColor.GRAY);
            return;
        }
        RecipeKind kind = RecipeKind.byId(args[0]);
        boolean reset = args.length == 2 && args[1].equalsIgnoreCase("reset");
        if (kind == null || args.length > 2 || (args.length == 2 && !reset)) {
            reply(sender, "Usage: /" + label + " recipe [blazerod|enderpearl] [reset]", NamedTextColor.RED);
            return;
        }
        if (!(sender instanceof Player p)) {
            reply(sender, "Only a player can edit recipes (it opens a crafting table screen).", NamedTextColor.RED);
            return;
        }
        if (reset) editor.save(p, kind, kind.defaults);
        else editor.open(p, kind);
    }

    /** /mh test [mole|runner|random] [fast]: a solo game with only you, to check everything works. */
    private void test(CommandSender sender, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            reply(sender, "Only a player can run a solo test.", NamedTextColor.RED);
            return;
        }
        Role role = null;
        boolean fast = false;
        for (String arg : args) {
            switch (arg.toLowerCase(Locale.ROOT)) {
                case "mole" -> role = Role.MOLE;
                case "runner" -> role = Role.RUNNER;
                case "random" -> role = null;
                case "fast" -> fast = true;
                default -> {
                    reply(sender, "Usage: /" + label + " test [mole|runner|random] [fast]", NamedTextColor.RED);
                    return;
                }
            }
        }
        games.startTest(p, role, fast);
    }

    /** /mh start [players...], or from the console: /mh start <world> <x> <y> <z> [players...] */
    private void start(CommandSender sender, String label, String[] args) {
        Location center;
        String[] names;
        if (sender instanceof Player p) {
            center = p.getLocation();
            names = args;
        } else {
            if (args.length < 4) {
                reply(sender, "From the console: /" + label + " start <world> <x> <y> <z> [players...]", NamedTextColor.RED);
                return;
            }
            World w = Bukkit.getWorld(args[0]);
            if (w == null) { reply(sender, "Unknown world: " + args[0], NamedTextColor.RED); return; }
            try {
                center = new Location(w, Double.parseDouble(args[1]), Double.parseDouble(args[2]), Double.parseDouble(args[3]));
            } catch (NumberFormatException e) {
                reply(sender, "Coordinates must be numbers.", NamedTextColor.RED);
                return;
            }
            names = Arrays.copyOfRange(args, 4, args.length);
        }
        if (names.length > 0) {
            if (rosterLocked(sender)) return;
            for (String name : names) {
                if (!addPlayer(sender, name)) return;
            }
        }
        games.start(sender, center);
    }

    private boolean addPlayer(CommandSender sender, String name) {
        UUID id = resolve(name);
        if (id == null) {
            reply(sender, "No player called " + name + " has played here.", NamedTextColor.RED);
            return false;
        }
        if (games.roster().add(id)) reply(sender, "Added " + Roster.name(id) + ".", NamedTextColor.GRAY);
        return true;
    }

    private boolean rosterLocked(CommandSender sender) {
        if (games.game() == null) return false;
        reply(sender, "The roster can't change during a game. Use /mh stop first.", NamedTextColor.RED);
        return true;
    }

    private static UUID resolve(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) return online.getUniqueId();
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
        return cached != null ? cached.getUniqueId() : null;
    }

    private static void reply(CommandSender to, String text, NamedTextColor color) {
        to.sendMessage(Component.text("[MoleHunt] ", NamedTextColor.GOLD).append(Component.text(text, color)));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return filter(SUBS, args[0]);
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("remove") && args.length == 2) return filter(games.roster().names(), args[1]);
        if (sub.equals("recipe") && args.length == 2) return filter(List.of("blazerod", "enderpearl"), args[1]);
        if (sub.equals("recipe") && args.length == 3) return filter(List.of("reset"), args[2]);
        if (sub.equals("test") && args.length <= 3) return filter(List.of("mole", "runner", "random", "fast"), args[args.length - 1]);
        if (sub.equals("add") && args.length == 2 || sub.equals("start") && sender instanceof Player) {
            return filter(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), args[args.length - 1]);
        }
        return List.of();
    }

    private static List<String> filter(List<String> options, String prefix) {
        String p = prefix.toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(p)).toList();
    }
}
