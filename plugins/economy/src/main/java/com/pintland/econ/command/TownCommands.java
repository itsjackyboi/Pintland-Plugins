package com.pintland.econ.command;

import com.pintland.econ.PintEconPlugin;
import com.pintland.econ.config.TownDef;
import com.pintland.econ.health.HealthLevel;
import com.pintland.econ.money.Money;
import com.pintland.econ.roster.RosterShop;
import com.pintland.econ.treasury.EconomyRecords.AccountMeta;
import com.pintland.econ.treasury.EconomyRecords.Alert;
import com.pintland.econ.treasury.EconomyRecords.Status;
import com.pintland.econ.treasury.TreasuryService;
import com.pintland.econ.treasury.TreasuryStore;
import org.bukkit.command.CommandSender;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * /pintecon town status [town]        - health of every town (or one, with its shops)
 * /pintecon town resolve <town> [note] - GM clears a bankruptcy after the canon event
 * /pintecon alerts [n]                - recent economy alerts
 */
final class TownCommands {

    private final PintEconPlugin plugin;

    TownCommands(PintEconPlugin plugin) {
        this.plugin = plugin;
    }

    void handle(CommandSender sender, String label, String[] args) {
        String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "status" -> status(sender, args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : null);
            case "resolve" -> resolve(sender, label, args);
            default -> Msg.error(sender, "Usage: /" + label + " town <status [town]|resolve <town> [note]>");
        }
    }

    private void status(CommandSender sender, String only) {
        plugin.health().checkAll();
        Msg.header(sender, only == null ? "Town health:" : "Health of " + only + ":");
        for (TownDef t : plugin.treasury().towns()) {
            if (only != null && !t.id().equals(only)) {
                continue;
            }
            long bal = plugin.treasury().getBalance(t.id()).orElse(0);
            HealthLevel lvl = plugin.health().level(t.id());
            String note = "";
            try {
                AccountMeta m = plugin.store().meta(t.id());
                if (m != null && m.status() == Status.BANKRUPT) {
                    note = " since " + plugin.clock().format(m.statusSince()) + " - " + m.note();
                }
            } catch (TreasuryStore.StorageException ignored) {
                // still show the balance
            }
            var p = plugin.prosperity().current().get(t.id());
            String prosper = p == null ? "" : String.format(java.util.Locale.ROOT, "  %s (%.2f, restock x%.2f)",
                    p.band().name(), p.index(), p.band().restock());
            Msg.line(sender, t.displayName() + ":", Money.format(bal) + " of healthy " + Money.format(t.healthyBalance())
                    + "  [" + (lvl == null ? "?" : lvl) + "]" + prosper + note);
            if (only != null) {
                for (RosterShop s : plugin.rosters().shopsOf(t.id())) {
                    long cash = plugin.treasury().accountBalance(TreasuryService.tillId(s.section())).orElse(-1);
                    HealthLevel sl = plugin.health().level(TreasuryService.tillId(s.section()));
                    Msg.info(sender, "   " + s.section() + ": till " + (cash < 0 ? "-" : Money.format(cash))
                            + "  [" + (sl == null ? "?" : sl) + "]");
                }
            }
        }
    }

    private void resolve(CommandSender sender, String label, String[] args) {
        if (args.length < 2) {
            Msg.error(sender, "Usage: /" + label + " town resolve <town> [note...]");
            return;
        }
        String town = args[1].toLowerCase(Locale.ROOT);
        if (!plugin.treasury().isTown(town)) {
            Msg.error(sender, "Unknown town '" + town + "'.");
            return;
        }
        String note = args.length > 2 ? String.join(" ", Arrays.copyOfRange(args, 2, args.length)) : "";
        if (plugin.health().resolve(town, note, sender.getName())) {
            Msg.ok(sender, town + " is no longer bankrupt. Its shops buy again as their tills refill.");
        } else {
            Msg.error(sender, town + " isn't bankrupt.");
        }
    }

    void alerts(CommandSender sender, String[] args) {
        int n = 10;
        if (args.length > 0) {
            try {
                n = Math.max(1, Math.min(50, Integer.parseInt(args[0])));
            } catch (NumberFormatException ignored) {
                // default
            }
        }
        try {
            List<Alert> list = plugin.store().recentAlerts(n);
            if (list.isEmpty()) {
                Msg.info(sender, "No economy alerts yet.");
                return;
            }
            Msg.header(sender, "Last " + list.size() + " economy alerts:");
                for (Alert a : list) {
                Msg.info(sender, " " + plugin.clock().format(a.ts()) + " " + a.level() + " " + a.message());
            }
        } catch (TreasuryStore.StorageException e) {
            Msg.error(sender, "Database error; see console.");
        }
    }

    List<String> complete(String[] args) {
        if (args.length == 1) {
            return Msg.filter(Stream.of("status", "resolve"), args[0]);
        }
        if (args.length == 2) {
            return Msg.filter(plugin.config().towns().keySet().stream(), args[1]);
        }
        return List.of();
    }
}
