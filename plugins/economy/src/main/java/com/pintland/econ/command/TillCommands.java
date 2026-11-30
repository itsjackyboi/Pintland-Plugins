package com.pintland.econ.command;

import com.pintland.econ.PintEconPlugin;
import com.pintland.econ.money.Money;
import com.pintland.econ.roster.RosterShop;
import com.pintland.econ.roster.RosterShop.TillSpec;
import com.pintland.econ.till.TillService;
import com.pintland.econ.treasury.TreasuryService;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import org.bukkit.command.CommandSender;

/**
 * /pintecon till list [town]  - every shop till: cash vs target/max
 * /pintecon till sweep        - run the till sweep now (surplus to towns, top-ups from towns)
 */
final class TillCommands {

    private final PintEconPlugin plugin;

    TillCommands(PintEconPlugin plugin) {
        this.plugin = plugin;
    }

    void handle(CommandSender sender, String label, String[] args) {
        if (!plugin.fixedSupply()) {
            Msg.error(sender, "Shop tills need the fixed money supply (money-supply.enabled).");
            return;
        }
        String sub = args.length == 0 ? "list" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "list" -> list(sender, args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : null);
            case "sweep" -> {
                List<TillService.Shortfall> s = plugin.runSweep();
                Msg.ok(sender, "Till sweep done." + (s.isEmpty() ? " Every till is at or above target."
                        : " " + s.size() + " till(s) short because their town can't afford the top-up (see console)."));
            }
            default -> Msg.error(sender, "Usage: /" + label + " till <list [town]|sweep>");
        }
    }

    private void list(CommandSender sender, String town) {
        var shops = town == null ? plugin.rosters().shops() : plugin.rosters().shopsOf(town);
        if (shops.isEmpty()) {
            Msg.info(sender, "No roster shops" + (town == null ? "" : " in " + town) + ".");
            return;
        }
        Msg.header(sender, "Shop tills:");
        for (RosterShop s : shops) {
            long cash = plugin.treasury().accountBalance(TreasuryService.tillId(s.section())).orElse(-1);
            TillSpec spec = plugin.tills().specFor(s);
            String state = cash < 0 ? "not opened" : cash == 0 ? "EMPTY - not buying"
                    : cash < spec.target() ? "below target" : cash > spec.max() ? "over max" : "ok";
            Msg.line(sender, s.section() + ":", (cash < 0 ? "-" : Money.format(cash)) + " / target "
                    + Money.format(spec.target()) + " / max " + Money.format(spec.max()) + "  [" + state + "]");
        }
    }

    List<String> complete(String[] args) {
        if (args.length == 1) {
            return Msg.filter(Stream.of("list", "sweep"), args[0]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("list")) {
            return Msg.filter(plugin.config().towns().keySet().stream(), args[1]);
        }
        return List.of();
    }
}
