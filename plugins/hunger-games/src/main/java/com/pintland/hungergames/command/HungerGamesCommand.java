package com.pintland.hungergames.command;

import com.pintland.hungergames.HungerGamesPlugin;
import com.pintland.hungergames.game.GameManager;
import com.pintland.hungergames.game.Roster;
import com.pintland.hungergames.loot.LootTable;
import com.pintland.hungergames.loot.LootTier;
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
 * /hungergames (alias /hg). Players reach the roster by name, one at a time; nothing ever selects
 * "all players" or any entities.
 */
public final class HungerGamesCommand implements TabExecutor {

    private static final List<String> SUBS =
            List.of("add", "remove", "list", "clear", "border", "loot", "start", "test", "stop", "status", "reload");
    private final HungerGamesPlugin plugin;
    private final GameManager games;

    public HungerGamesCommand(HungerGamesPlugin plugin, GameManager games) {
        this.plugin = plugin;
        this.games = games;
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
                if (rest.length != 1) { reply(sender, "Usage: /" + label + " add <player> (one at a time)", NamedTextColor.RED); break; }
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
            case "clear" -> {
                if (rosterLocked(sender)) break;
                games.roster().clear();
                reply(sender, "Roster cleared.", NamedTextColor.GRAY);
            }
            case "start" -> start(sender, label, rest);
            case "test" -> test(sender, label, rest);
            case "stop" -> reply(sender, games.stop() ? "Round stopped and everything restored." : "No round is running.",
                    NamedTextColor.GRAY);
            case "border" -> border(sender, label, rest);
            case "loot" -> loot(sender, label, rest);
            case "status" -> games.status(sender);
            case "reload" -> {
                plugin.reloadSettings();
                reply(sender, games.game() == null ? "Config reloaded."
                        : "Config reloaded. The running round keeps its settings.", NamedTextColor.GRAY);
            }
            default -> reply(sender, "Unknown subcommand. Try: " + String.join(", ", SUBS), NamedTextColor.RED);
        }
        return true;
    }

    /** /hg border [size]: shows or saves the starting border size. It is centred where /hg start is run. */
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
        if (size < min || size > 3000) {
            reply(sender, "Size must be between " + Math.round(min) + " (shrink.minimumSize) and 3000.", NamedTextColor.RED);
            return;
        }
        plugin.setBorderSize(size);
        reply(sender, "Starting border set to " + Math.round(size) + " and saved to config."
                + (games.game() != null ? " The running round keeps its current border." : ""), NamedTextColor.GRAY);
    }

    /** /hg loot [center|middle|outer]: lists a tier's loot pool with each item's chance per roll. */
    private void loot(CommandSender sender, String label, String[] args) {
        if (args.length != 1) {
            reply(sender, "Usage: /" + label + " loot <center|middle|outer>", NamedTextColor.RED);
            return;
        }
        LootTier tier = null;
        for (LootTier t : LootTier.values()) {
            if (t.configKey().equalsIgnoreCase(args[0])) tier = t;
        }
        if (tier == null) {
            reply(sender, "Tiers: center, middle, outer", NamedTextColor.RED);
            return;
        }
        LootTable table = plugin.settings().loot().get(tier);
        reply(sender, tier.configKey() + " chests: " + table.minRolls() + "-" + table.maxRolls() + " rolls"
                + (table.enchantChance() > 0 ? ", " + Math.round(table.enchantChance() * 100) + "% enchant chance" : ""),
                NamedTextColor.GOLD);
        for (String line : table.describe()) reply(sender, " " + line, NamedTextColor.GRAY);
    }

    /** /hg test [fast]: a solo round with only you, to check everything works. */
    private void test(CommandSender sender, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            reply(sender, "Only a player can run a solo test.", NamedTextColor.RED);
            return;
        }
        boolean fast = args.length == 1 && args[0].equalsIgnoreCase("fast");
        if (args.length > 1 || (args.length == 1 && !fast)) {
            reply(sender, "Usage: /" + label + " test [fast]", NamedTextColor.RED);
            return;
        }
        games.startTest(p, fast);
    }

    /** /hg start, or from the console: /hg start <world> <x> <y> <z> */
    private void start(CommandSender sender, String label, String[] args) {
        Location center;
        if (sender instanceof Player p) {
            if (args.length > 0) {
                reply(sender, "Add players one at a time with /" + label + " add <player>, then run /" + label + " start.",
                        NamedTextColor.RED);
                return;
            }
            center = p.getLocation();
        } else {
            if (args.length != 4) {
                reply(sender, "From the console: /" + label + " start <world> <x> <y> <z>", NamedTextColor.RED);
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
        }
        games.start(sender, center);
    }

    private void addPlayer(CommandSender sender, String name) {
        UUID id = resolve(name);
        if (id == null) {
            reply(sender, "No player called " + name + " has played here.", NamedTextColor.RED);
            return;
        }
        if (games.roster().add(id)) {
            reply(sender, "Added " + Roster.name(id) + ". Roster: " + games.roster().ids().size() + " player(s).", NamedTextColor.GRAY);
        } else {
            reply(sender, Roster.name(id) + " is already on the roster.", NamedTextColor.GRAY);
        }
    }

    private boolean rosterLocked(CommandSender sender) {
        if (games.game() == null) return false;
        reply(sender, "The roster can't change during a round. Use /hg stop first.", NamedTextColor.RED);
        return true;
    }

    /** Real players only: a Citizens NPC can never be added to the roster. */
    private static UUID resolve(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) return online.hasMetadata("NPC") ? null : online.getUniqueId();
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
        return cached != null ? cached.getUniqueId() : null;
    }

    private static void reply(CommandSender to, String text, NamedTextColor color) {
        to.sendMessage(Component.text("[HungerGames] ", NamedTextColor.GOLD).append(Component.text(text, color)));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return filter(SUBS, args[0]);
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length != 2) return List.of();
        return switch (sub) {
            case "remove" -> filter(games.roster().names(), args[1]);
            case "test" -> filter(List.of("fast"), args[1]);
            case "loot" -> filter(List.of("center", "middle", "outer"), args[1]);
            case "add" -> filter(Bukkit.getOnlinePlayers().stream()
                    .filter(p -> !p.hasMetadata("NPC")).map(Player::getName).toList(), args[1]);
            default -> List.of();
        };
    }

    private static List<String> filter(List<String> options, String prefix) {
        String p = prefix.toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(p)).toList();
    }
}
