package com.pintland.titles.server.command;

import com.pintland.titles.server.PintlandTitlesPlugin;
import com.pintland.titles.server.place.Place;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

/** /titles reload | check | preview &lt;place&gt; [return] | reset [player] | status */
public final class TitlesCommand implements TabExecutor {

    private final PintlandTitlesPlugin plugin;

    public TitlesCommand(PintlandTitlesPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "reload" -> {
                List<String> errors = plugin.reloadEverything();
                if (errors.isEmpty()) {
                    sender.sendMessage(ChatColor.GREEN + "Title cards reloaded: " + plugin.cards().places().places().size()
                            + " places. Players with the mod get the new cards now.");
                } else {
                    sender.sendMessage(ChatColor.RED + "Reload failed, the old cards are still live:");
                    errors.forEach(e -> sender.sendMessage(ChatColor.RED + "  " + e));
                }
            }
            case "check" -> {
                List<String> notes = plugin.check();
                if (notes.isEmpty()) {
                    sender.sendMessage(ChatColor.GREEN + "Everything checks out.");
                } else {
                    sender.sendMessage(ChatColor.YELLOW + "" + notes.size() + " thing(s) to look at:");
                    notes.forEach(n -> sender.sendMessage(ChatColor.YELLOW + "  " + n));
                }
            }
            case "preview" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage("Only a player can preview.");
                    return true;
                }
                if (!plugin.channel().isModded(p)) {
                    sender.sendMessage(ChatColor.YELLOW + "You need the Pintland Titles mod to see cards.");
                    return true;
                }
                if (args.length > 1 && args[1].equalsIgnoreCase("day")) {
                    if (!plugin.cards().previewDay(p)) sender.sendMessage(ChatColor.YELLOW + "The day card needs the PintlandSeasons plugin for today's date.");
                    return true;
                }
                Optional<Place> place = args.length > 1 ? Optional.ofNullable(plugin.cards().places().places().get(args[1])) : Optional.empty();
                if (place.isEmpty()) {
                    sender.sendMessage("Usage: /titles preview <place> [return], or /titles preview day. Places: " + String.join(", ", plugin.cards().places().places().keySet()));
                    return true;
                }
                plugin.cards().preview(p, place.get(), args.length > 2 && args[2].equalsIgnoreCase("return"));
            }
            case "reset" -> {
                Player target = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : sender instanceof Player p ? p : null;
                if (target == null) {
                    sender.sendMessage("Usage: /titles reset [online player]");
                    return true;
                }
                plugin.cards().visits().reset(target);
                sender.sendMessage(ChatColor.GREEN + target.getName() + "'s session starts over: every place shows its full card again.");
            }
            default -> {
                sender.sendMessage(ChatColor.GOLD + "Pintland Titles " + plugin.getPluginMeta().getVersion());
                sender.sendMessage("  Places: " + plugin.cards().places().places().size() + ", players with the mod online: " + plugin.channel().moddedCount());
                sender.sendMessage("  Date source: " + plugin.dates().name() + ". Region checks: " + (plugin.arrivals() != null ? "on" : "off (WorldGuard missing)"));
                sender.sendMessage("  /titles reload | check | preview <place> [return] | reset [player]");
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            out.addAll(List.of("reload", "check", "preview", "reset", "status"));
        } else if (args.length == 2 && args[0].equalsIgnoreCase("preview")) {
            out.add("day");
            out.addAll(plugin.cards().places().places().keySet());
        } else if (args.length == 2 && args[0].equalsIgnoreCase("reset")) {
            Bukkit.getOnlinePlayers().forEach(p -> out.add(p.getName()));
        } else if (args.length == 3 && args[0].equalsIgnoreCase("preview")) {
            out.add("return");
        }
        String last = args[args.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(s -> !s.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }
}
