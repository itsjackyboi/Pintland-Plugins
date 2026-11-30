package com.pintland.econ.command;

import com.pintland.econ.PintEconPlugin;
import com.pintland.econ.guard.SupplyService;
import com.pintland.econ.money.Money;
import com.pintland.econ.treasury.TreasuryService;
import com.pintland.econ.treasury.TreasuryStore;
import org.bukkit.command.CommandSender;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;
import java.util.stream.Stream;

/**
 * /pintecon supply                                  - money supply status (counts every balance now)
 * /pintecon supply mint <amount> <account> <reason> - deliberately ADD money (pintecon.supply)
 * /pintecon supply burn <amount> <account> <reason> - deliberately REMOVE money (pintecon.supply)
 */
final class SupplyCommands {

    private final PintEconPlugin plugin;

    SupplyCommands(PintEconPlugin plugin) {
        this.plugin = plugin;
    }

    void handle(CommandSender sender, String label, String[] args) {
        if (!plugin.fixedSupply()) {
            Msg.error(sender, "The money supply isn't fixed (money-supply.enabled is off, or genesis failed - see console).");
            return;
        }
        String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "status", "audit" -> status(sender);
            case "mint", "burn" -> change(sender, label, args, sub.equals("mint"));
            default -> Msg.error(sender, "Usage: /" + label + " supply [status|mint|burn]");
        }
    }

    private void status(CommandSender sender) {
        SupplyService.Audit a = plugin.runAudit();
        if (a == null) {
            Msg.error(sender, "Audit failed; see console.");
            return;
        }
        Msg.header(sender, "Isles money supply (recounted just now):");
        Msg.line(sender, "Fixed supply:", plugin.config().money(a.m2()));
        Msg.line(sender, "Held by players:", Money.format(a.players()) + pct(a.players(), a.m2()));
        Msg.line(sender, "Town treasuries:", Money.format(a.towns()) + pct(a.towns(), a.m2()));
        Msg.line(sender, "Shop tills:", Money.format(a.tills()) + pct(a.tills(), a.m2())
                + (a.playerTills() > 0 ? "  (player-owned " + Money.format(a.playerTills()) + ")" : ""));
        if (a.fx() > 0) {
            Msg.line(sender, "Exchange booths:", Money.format(a.fx()) + pct(a.fx(), a.m2()));
        }
        if (a.other() > 0) {
            Msg.line(sender, "Other accounts:", Money.format(a.other()) + pct(a.other(), a.m2()));
        }
        Msg.line(sender, "Isles Reserve:", Money.format(a.reserve()) + pct(a.reserve(), a.m2()));
        Msg.line(sender, "Drift:", a.drift() == 0 ? "0.00 (fixed)" : Money.plain(a.drift()) + " - LEAK, see console");
        try {
            double v = plugin.supply().metrics(a).get("velocity");
            Msg.line(sender, "Velocity (24h):", String.format(Locale.ROOT, "%.2f x supply changed hands", v));
        } catch (TreasuryStore.StorageException ignored) {
            // status still useful without it
        }
        Msg.info(sender, " Vault guard: " + plugin.guardStatus());
    }

    private void change(CommandSender sender, String label, String[] args, boolean mint) {
        if (!sender.hasPermission("pintecon.supply")) {
            Msg.error(sender, "You need pintecon.supply to change the money supply itself.");
            return;
        }
        if (args.length < 4) {
            Msg.error(sender, "Usage: /" + label + " supply " + args[0] + " <amount> <account> <reason...>"
                    + "  (account: a town, reserve, or till:<shop>)");
            return;
        }
        long amount = Money.parse(args[1]);
        if (amount <= 0) {
            Msg.error(sender, "'" + args[1] + "' is not a positive amount.");
            return;
        }
        String account = args[2].toLowerCase(Locale.ROOT);
        if (plugin.treasury().accountBalance(account).isEmpty()) {
            Msg.error(sender, "No account '" + account + "'.");
            return;
        }
        String reason = String.join(" ", Arrays.copyOfRange(args, 3, args.length));
        try {
            OptionalLong after = mint
                    ? plugin.supply().mint(account, amount, reason, sender.getName())
                    : plugin.supply().burn(account, amount, reason, sender.getName());
            if (after.isEmpty()) {
                Msg.error(sender, account + " doesn't have " + Money.format(amount) + " to burn.");
                return;
            }
            Msg.ok(sender, (mint ? "Minted " : "Burned ") + plugin.config().money(amount) + (mint ? " into " : " from ")
                    + account + ". Money supply is now " + plugin.config().money(plugin.supply().m2()) + ".");
        } catch (TreasuryStore.StorageException e) {
            Msg.error(sender, "Database error; nothing changed.");
        }
    }

    private static String pct(long part, long whole) {
        return whole == 0 ? "" : String.format(Locale.ROOT, "  (%.1f%%)", 100.0 * part / whole);
    }

    List<String> complete(String[] args) {
        if (args.length == 1) {
            return Msg.filter(Stream.of("status", "mint", "burn"), args[0]);
        }
        if (args.length == 3) {
            return Msg.filter(Stream.concat(Stream.of(TreasuryService.RESERVE),
                    plugin.config().towns().keySet().stream()), args[2]);
        }
        return List.of();
    }
}
