package com.pintland.seasons;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class PintlandCommand implements CommandExecutor, TabCompleter {

    private final PintlandSeasonsPlugin plugin;

    public PintlandCommand(PintlandSeasonsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        String sub = args.length == 0 ? "date" : args[0].toLowerCase(Locale.ROOT);

        switch (sub) {
            case "date", "info" -> {
                if (!require(sender, "pintland.date")) {
                    return true;
                }
                sendInfo(sender);
            }
            case "reload" -> {
                if (!require(sender, "pintland.admin")) {
                    return true;
                }
                plugin.loadSettings();
                sender.sendMessage("§aPintland config reloaded. §7Season is now " + plugin.currentSeason().displayName() + ".");
            }
            case "override" -> {
                if (!require(sender, "pintland.admin")) {
                    return true;
                }
                if (args.length < 2) {
                    sender.sendMessage("§cUsage: /" + label + " override <stormtide|goldsun|veilfrost|holiday|off>");
                    return true;
                }
                if (args[1].equalsIgnoreCase("off") || args[1].equalsIgnoreCase("clear")) {
                    plugin.setOverride(null);
                    sender.sendMessage("§aOverride cleared. §7Back on the real calendar: "
                            + plugin.currentSeason().displayName() + ".");
                    return true;
                }
                Season season = Season.fromInput(args[1]);
                if (season == null) {
                    sender.sendMessage("§cUnknown season '" + args[1] + "'.");
                    return true;
                }
                plugin.setOverride(season);
                sender.sendMessage("§aSeason forced to " + season.colour() + season.displayName()
                        + "§a. §7Use '/" + label + " override off' to release it.");
            }
            case "title" -> {
                if (!require(sender, "pintland.date")) {
                    return true;
                }
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("§cOnly a player can be shown a title.");
                    return true;
                }
                plugin.joinTitle().show(player);
                sender.sendMessage("§7Title sent. If nothing appeared on screen, the problem is not "
                        + "join timing — check for another plugin sending its own title on join.");
            }
            case "messages" -> {
                if (!require(sender, "pintland.admin")) {
                    return true;
                }
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("§cOnly a player can preview join and quit messages.");
                    return true;
                }
                Component join = plugin.joinQuitMessages().joinMessage(player);
                Component quit = plugin.joinQuitMessages().quitMessage(player);
                sender.sendMessage("§7Preview (only you can see this):");
                sender.sendMessage(join != null ? join : Component.text("(no join lines configured)", NamedTextColor.DARK_GRAY));
                sender.sendMessage(quit != null ? quit : Component.text("(no quit lines configured)", NamedTextColor.DARK_GRAY));
            }
            case "weather" -> {
                if (!require(sender, "pintland.admin")) {
                    return true;
                }
                for (String line : plugin.weather().rollAll(plugin.currentSeason())) {
                    sender.sendMessage("§aRolled §7" + line);
                }
            }
            default -> sender.sendMessage("§cUsage: /" + label + " [date|title|messages|reload|override <season|off>|weather]");
        }
        return true;
    }

    private void sendInfo(CommandSender sender) {
        PintlandDate date = plugin.currentDate();
        Season season = plugin.currentSeason();

        sender.sendMessage("§8§m                                                    ");
        sender.sendMessage("§6§lPintland Calendar");
        sender.sendMessage("§f" + date.format());
        sender.sendMessage("§7Day §f" + date.dayOfYear() + "§7/360  ·  Year §f" + date.year()
                + " §7(year §f" + date.yearOfCycle() + "§7/5 of cycle §f" + date.cycle() + "§7)");
        sender.sendMessage("");
        sender.sendMessage("§7Season: " + season.colour() + "§l" + season.displayName()
                + (plugin.override() != null ? " §c(overridden)" : ""));
        sender.sendMessage("§7" + season.flavour());
        if (plugin.override() == null) {
            sender.sendMessage("§7" + date.daysLeftInSeason() + " day(s) of " + date.season().displayName() + " remain.");
        }
        sender.sendMessage("§8§m                                                    ");
    }

    private boolean require(CommandSender sender, String permission) {
        if (sender.hasPermission(permission)) {
            return true;
        }
        // Name the node. "pintland.admin" defaults to op, so the usual cause of landing here is
        // simply not being opped -- worth saying, rather than leaving them to guess.
        sender.sendMessage("§cYou need the §f" + permission + " §cpermission for that."
                + (permission.equals("pintland.admin") ? " §7(granted to server operators by default.)" : ""));
        return false;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String label, @NotNull String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            for (String option : List.of("date", "title", "messages", "reload", "override", "weather")) {
                if (option.startsWith(args[0].toLowerCase(Locale.ROOT))) {
                    out.add(option);
                }
            }
        } else if (args.length == 2 && args[0].equalsIgnoreCase("override")) {
            for (String option : List.of("stormtide", "goldsun", "veilfrost", "holiday-keg", "off")) {
                if (option.startsWith(args[1].toLowerCase(Locale.ROOT))) {
                    out.add(option);
                }
            }
        }
        return out;
    }
}
