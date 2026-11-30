package com.pintland.econ.command;

import com.pintland.econ.PintEconPlugin;
import com.pintland.econ.config.TownDef;
import com.pintland.econ.money.Money;
import com.pintland.econ.treasury.LedgerEntry;
import com.pintland.econ.treasury.LedgerType;
import com.pintland.econ.treasury.TreasuryStore;
import com.pintland.econ.treasury.TxResult;
import org.bukkit.command.CommandSender;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalLong;
import java.util.stream.Stream;

/** /pintecon treasury list | balance <town> | deposit|withdraw <town> <amount> <reason...> | log <town> [n] */
final class TreasuryCommands {

    private static final List<String> SUBS = List.of("list", "balance", "deposit", "withdraw", "log");

    private final PintEconPlugin plugin;

    TreasuryCommands(PintEconPlugin plugin) {
        this.plugin = plugin;
    }

    void handle(CommandSender sender, String label, String[] args) {
        String sub = args.length == 0 ? "list" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "list" -> list(sender);
            case "balance" -> balance(sender, label, args);
            case "deposit" -> move(sender, label, args, true);
            case "withdraw" -> move(sender, label, args, false);
            case "log" -> log(sender, label, args);
            default -> Msg.error(sender, "Usage: /" + label + " treasury <list|balance|deposit|withdraw|log>");
        }
    }

    private void list(CommandSender sender) {
        Map<String, Long> balances;
        try {
            balances = plugin.treasury().balances();
        } catch (TreasuryStore.StorageException e) {
            Msg.error(sender, "Database error; see console.");
            plugin.getLogger().severe("[Treasury] list failed: " + e.getMessage());
            return;
        }
        Msg.header(sender, "Town treasuries:");
        long total = 0;
        for (TownDef town : plugin.treasury().towns()) {
            long b = balances.getOrDefault(town.id(), 0L);
            total += b;
            Msg.line(sender, town.displayName() + " (" + town.id() + "):", plugin.config().money(b));
        }
        Msg.info(sender, " Total held by treasuries: " + plugin.config().money(total));
        if (plugin.fixedSupply()) {
            Msg.info(sender, " Isles Reserve: " + plugin.config().money(plugin.treasury().accountBalance("reserve").orElse(0))
                    + "   (shop tills: /pintecon till list)");
        }
    }

    private void balance(CommandSender sender, String label, String[] args) {
        if (args.length != 2) {
            Msg.error(sender, "Usage: /" + label + " treasury balance <town>");
            return;
        }
        OptionalLong b = plugin.treasury().getBalance(args[1]);
        if (b.isEmpty()) {
            Msg.error(sender, unknownTown(args[1]));
            return;
        }
        Msg.ok(sender, plugin.treasury().town(args[1]).displayName() + " treasury: " + plugin.config().money(b.getAsLong()));
    }

    private void move(CommandSender sender, String label, String[] args, boolean deposit) {
        String verb = deposit ? "deposit" : "withdraw";
        if (args.length < 4) {
            Msg.error(sender, "Usage: /" + label + " treasury " + verb + " <town> <amount> <reason...>");
            return;
        }
        String town = args[1].toLowerCase(Locale.ROOT);
        if (!plugin.treasury().isTown(town)) {
            Msg.error(sender, unknownTown(town));
            return;
        }
        long amount = Money.parse(args[2]);
        if (amount <= 0) {
            Msg.error(sender, "'" + args[2] + "' is not a positive amount.");
            return;
        }
        String reason = String.join(" ", Arrays.copyOfRange(args, 3, args.length));
        TxResult r = deposit
                ? plugin.treasury().deposit(town, amount, LedgerType.ADMIN, reason, sender.getName())
                : plugin.treasury().withdraw(town, amount, LedgerType.ADMIN, reason, sender.getName());
        switch (r.status()) {
            case OK -> {
                long now = plugin.treasury().getBalance(town).orElse(r.balanceAfter());
                String via = plugin.fixedSupply() ? (deposit ? " (from the Isles Reserve)" : " (back to the Isles Reserve)") : "";
                Msg.ok(sender, (deposit ? "Deposited " : "Withdrew ") + plugin.config().money(amount)
                        + (deposit ? " into " : " from ") + town + via + ". New balance: " + plugin.config().money(now));
                plugin.getLogger().info("[Treasury] ADMIN " + verb + " " + Money.plain(amount) + " " + town + via
                        + " by " + sender.getName() + " (" + reason + ") -> " + Money.plain(now));
            }
            case INSUFFICIENT_FUNDS -> Msg.error(sender, deposit && plugin.fixedSupply()
                    ? "Refused: the Isles Reserve only has " + plugin.config().money(
                    plugin.treasury().accountBalance("reserve").orElse(0)) + ". The money supply is fixed."
                    : "Refused: " + town + " only has " + plugin.config().money(plugin.treasury().getBalance(town).orElse(0))
                    + ". Treasuries can't go negative.");
            default -> Msg.error(sender, "Failed (" + r.status() + "). See console.");
        }
    }

    private void log(CommandSender sender, String label, String[] args) {
        if (args.length < 2 || args.length > 3) {
            Msg.error(sender, "Usage: /" + label + " treasury log <town> [entries]");
            return;
        }
        String town = args[1].toLowerCase(Locale.ROOT);
        if (!plugin.treasury().isTown(town)) {
            Msg.error(sender, unknownTown(town));
            return;
        }
        int n = 10;
        if (args.length == 3) {
            try {
                n = Math.max(1, Math.min(100, Integer.parseInt(args[2])));
            } catch (NumberFormatException e) {
                Msg.error(sender, "'" + args[2] + "' is not a whole number.");
                return;
            }
        }
        List<LedgerEntry> entries;
        try {
            entries = plugin.treasury().recent(town, n);
        } catch (TreasuryStore.StorageException e) {
            Msg.error(sender, "Database error; see console.");
            return;
        }
        Msg.header(sender, "Last " + entries.size() + " ledger entries for " + town + ":");
        for (LedgerEntry e : entries) {
            String sign = e.delta() >= 0 ? "+" : "-";
            Msg.info(sender, " " + plugin.clock().format(e.timestampMillis()) + " " + e.type() + " "
                    + sign + Money.format(Math.abs(e.delta())) + " -> " + Money.format(e.balanceAfter())
                    + "  " + e.reason() + " [" + e.actor() + "]");
        }
    }

    private String unknownTown(String town) {
        return "Unknown town '" + town + "'. Towns: " + plugin.config().towns().keySet();
    }

    List<String> complete(String[] args) {
        if (args.length == 1) {
            return Msg.filter(SUBS.stream(), args[0]);
        }
        if (args.length == 2 && !args[0].equalsIgnoreCase("list")) {
            return Msg.filter(plugin.config().towns().keySet().stream(), args[1]);
        }
        if (args.length == 3 && (args[0].equalsIgnoreCase("deposit") || args[0].equalsIgnoreCase("withdraw"))) {
            return Msg.filter(Stream.of("10", "100", "1000"), args[2]);
        }
        return List.of();
    }
}
