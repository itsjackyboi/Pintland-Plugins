package com.pintland.econ.command;

import com.pintland.econ.PintEconPlugin;
import com.pintland.econ.money.Money;
import com.pintland.econ.treasury.TreasuryStore;
import com.pintland.econ.wage.Payer;
import com.pintland.econ.wage.WageEntry;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;

import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;
import java.util.stream.Stream;

/**
 * /pintecon wage set <npcId> <payer> <town> <amount> <intervalMinutes>
 * /pintecon wage remove <npcId>
 * /pintecon wage list
 *
 * payer = a player name, or town:<id>. town = the treasury that receives the wage.
 */
final class WageCommands {

    private static final List<String> SUBS = List.of("set", "remove", "list");

    private final PintEconPlugin plugin;

    WageCommands(PintEconPlugin plugin) {
        this.plugin = plugin;
    }

    void handle(CommandSender sender, String label, String[] args) {
        String sub = args.length == 0 ? "list" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "set" -> set(sender, label, args);
            case "remove" -> remove(sender, label, args);
            case "list" -> list(sender);
            default -> Msg.error(sender, "Usage: /" + label + " wage <set|remove|list>");
        }
    }

    private void set(CommandSender sender, String label, String[] args) {
        if (args.length != 6) {
            Msg.error(sender, "Usage: /" + label + " wage set <npcId> <payer|town:id> <town> <amount> <intervalMinutes>");
            return;
        }
        if (plugin.citizens() == null) {
            Msg.error(sender, "Citizens isn't installed/enabled, so NPC wages are unavailable.");
            return;
        }
        int npcId;
        try {
            npcId = Integer.parseInt(args[1]);
        } catch (NumberFormatException e) {
            Msg.error(sender, "'" + args[1] + "' is not an NPC id. Use /npc list to find ids.");
            return;
        }
        String npcName = plugin.citizens().npcName(npcId);
        if (npcName == null) {
            Msg.error(sender, "No Citizens NPC with id " + npcId + ".");
            return;
        }

        Payer payer;
        if (args[2].toLowerCase(Locale.ROOT).startsWith("town:")) {
            String payerTown = args[2].substring(5).toLowerCase(Locale.ROOT);
            if (!plugin.treasury().isTown(payerTown)) {
                Msg.error(sender, "Unknown paying town '" + payerTown + "'. Towns: " + plugin.config().towns().keySet());
                return;
            }
            payer = Payer.town(payerTown);
        } else {
            OfflinePlayer player = Bukkit.getOfflinePlayerIfCached(args[2]);
            if (player == null) {
                Msg.error(sender, "No player named '" + args[2] + "' has joined this server. For a town payer use town:<id>.");
                return;
            }
            payer = Payer.player(player.getUniqueId(), player.getName() != null ? player.getName() : args[2]);
        }

        String town = args[3].toLowerCase(Locale.ROOT);
        if (!plugin.treasury().isTown(town)) {
            Msg.error(sender, "Unknown town '" + town + "'. Towns: " + plugin.config().towns().keySet());
            return;
        }
        if (payer.isTown() && payer.townId().equals(town)) {
            Msg.error(sender, "A town can't pay a wage into its own treasury. Pick a different payer or town.");
            return;
        }
        long amount = Money.parse(args[4]);
        if (amount <= 0) {
            Msg.error(sender, "'" + args[4] + "' is not a positive amount.");
            return;
        }
        int interval;
        try {
            interval = Integer.parseInt(args[5]);
        } catch (NumberFormatException e) {
            interval = -1;
        }
        if (interval < 1) {
            Msg.error(sender, "'" + args[5] + "' must be a whole number of minutes, at least 1.");
            return;
        }

        WageEntry entry = new WageEntry(npcId, payer, town, amount, interval);
        boolean saved = plugin.wages().put(entry);
        try {
            // Start (or restart) the clock now: first payout is one interval from now.
            plugin.store().setWageLastSettled(npcId, System.currentTimeMillis());
        } catch (TreasuryStore.StorageException e) {
            plugin.getLogger().severe("[Wage] Could not start the wage clock for NPC " + npcId + ": " + e.getMessage());
        }
        plugin.getLogger().info("[Wage] SET NPC " + npcId + " (" + npcName + "): " + payer.describe() + " -> "
                + town + " " + Money.plain(amount) + " every " + interval + "m, by " + sender.getName());
        if (!saved) {
            Msg.error(sender, "Set in memory, but wages.yml could not be saved. Check the console.");
            return;
        }
        Msg.ok(sender, npcName + " (#" + npcId + ") now earns " + plugin.config().money(amount) + " every "
                + interval + " min, paid by " + payer.describe() + " into " + town + "'s treasury. First payout in "
                + interval + " min.");
    }

    private void remove(CommandSender sender, String label, String[] args) {
        if (args.length != 2) {
            Msg.error(sender, "Usage: /" + label + " wage remove <npcId>");
            return;
        }
        int npcId;
        try {
            npcId = Integer.parseInt(args[1]);
        } catch (NumberFormatException e) {
            Msg.error(sender, "'" + args[1] + "' is not an NPC id.");
            return;
        }
        if (plugin.wages().get(npcId) == null) {
            Msg.error(sender, "NPC " + npcId + " has no wage.");
            return;
        }
        boolean saved = plugin.wages().remove(npcId);
        try {
            plugin.store().clearWageState(npcId);
        } catch (TreasuryStore.StorageException e) {
            plugin.getLogger().warning("[Wage] Could not clear wage clock for NPC " + npcId + ": " + e.getMessage());
        }
        plugin.getLogger().info("[Wage] REMOVED NPC " + npcId + " by " + sender.getName());
        if (saved) {
            Msg.ok(sender, "Removed the wage for NPC " + npcId + ".");
        } else {
            Msg.error(sender, "Removed in memory, but wages.yml could not be saved. Check the console.");
        }
    }

    private void list(CommandSender sender) {
        var all = plugin.wages().all();
        if (all.isEmpty()) {
            Msg.info(sender, "No NPC wages yet. Use /pintecon wage set.");
            return;
        }
        Msg.header(sender, "NPC wages (" + all.size() + "):");
        long now = System.currentTimeMillis();
        for (WageEntry e : all) {
            String name = plugin.citizens() != null ? plugin.citizens().npcName(e.npcId()) : null;
            String next;
            try {
                OptionalLong last = plugin.store().wageLastSettled(e.npcId());
                long mins = last.isPresent()
                        ? Math.max(0, (last.getAsLong() + e.intervalMillis() - now) / 60_000L) : e.intervalMinutes();
                next = "next in ~" + mins + "m";
            } catch (TreasuryStore.StorageException ex) {
                next = "next: ?";
            }
            Msg.line(sender, "#" + e.npcId() + " " + (name != null ? name : "<missing NPC>") + ":",
                    Money.format(e.amount()) + " every " + e.intervalMinutes() + "m, " + e.payer().describe()
                            + " -> " + e.town() + " (" + next + ")");
        }
    }

    List<String> complete(String[] args) {
        if (args.length == 1) {
            return Msg.filter(SUBS.stream(), args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("remove") && args.length == 2) {
            return Msg.filter(plugin.wages().all().stream().map(e -> String.valueOf(e.npcId())), args[1]);
        }
        if (!sub.equals("set")) {
            return List.of();
        }
        return switch (args.length) {
            case 3 -> Msg.filter(Stream.concat(
                    Bukkit.getOnlinePlayers().stream().map(p -> p.getName()),
                    plugin.config().towns().keySet().stream().map(t -> "town:" + t)), args[2]);
            case 4 -> Msg.filter(plugin.config().towns().keySet().stream(), args[3]);
            case 5 -> Msg.filter(Stream.of("5", "10", "25"), args[4]);
            case 6 -> Msg.filter(Stream.of("1", "30", "60", "1440"), args[5]);
            default -> List.of();
        };
    }
}
