package com.pintland.econ.command;

import com.pintland.econ.PintEconPlugin;
import com.pintland.econ.money.Money;
import com.pintland.econ.treasury.TreasuryStore;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** /pintecon [status|reload|supply|treasury|till|wage|toll|roster]. Everything except status needs pintecon.admin. */
public final class PintEconCommand implements TabExecutor {

    private static final List<String> ADMIN_SUBS = List.of("status", "reload", "supply", "treasury", "till", "town", "alerts",
            "wage", "toll", "roster", "prices", "modifier", "exchange", "lot", "pshop");

    private final PintEconPlugin plugin;
    private final SupplyCommands supply;
    private final TreasuryCommands treasury;
    private final TillCommands till;
    private final TownCommands town;
    private final WageCommands wage;
    private final TollCommands toll;
    private final RosterCommands roster;
    private final ModifierCommands modifier;
    private final ExchangeCommands exchange;
    private final PlayerShopCommands pshops;

    public PintEconCommand(PintEconPlugin plugin) {
        this.plugin = plugin;
        this.supply = new SupplyCommands(plugin);
        this.treasury = new TreasuryCommands(plugin);
        this.till = new TillCommands(plugin);
        this.town = new TownCommands(plugin);
        this.wage = new WageCommands(plugin);
        this.toll = new TollCommands(plugin);
        this.roster = new RosterCommands(plugin);
        this.modifier = new ModifierCommands(plugin);
        this.exchange = new ExchangeCommands(plugin);
        this.pshops = new PlayerShopCommands(plugin);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("status") || sub.equals("version")) {
            if (!sender.hasPermission("pintecon.status")) {
                Msg.error(sender, "You don't have permission.");
                return true;
            }
            status(sender);
            return true;
        }
        if (!sender.hasPermission("pintecon.admin")) {
            Msg.error(sender, "You need pintecon.admin for that.");
            return true;
        }
        String[] rest = Arrays.copyOfRange(args, 1, args.length);
        switch (sub) {
            case "reload" -> {
                plugin.reload();
                Msg.ok(sender, "PintEcon reloaded: " + plugin.config().towns().size() + " town(s), "
                        + plugin.wages().all().size() + " wage(s), " + plugin.tolls().all().size()
                        + " toll(s), " + plugin.rosters().shops().size() + " roster shop(s). See console for details.");
            }
            case "supply" -> supply.handle(sender, label, rest);
            case "treasury" -> treasury.handle(sender, label, rest);
            case "till" -> till.handle(sender, label, rest);
            case "town" -> town.handle(sender, label, rest);
            case "alerts" -> town.alerts(sender, rest);
            case "wage" -> wage.handle(sender, label, rest);
            case "toll" -> toll.handle(sender, label, rest);
            case "roster" -> roster.handle(sender, label, rest);
            case "prices" -> roster.prices(sender, label, rest);
            case "modifier" -> modifier.handle(sender, label, rest);
            case "exchange" -> exchange.handle(sender, label, rest);
            case "lot" -> pshops.lot(sender, label, rest);
            case "pshop" -> pshops.pshop(sender, label, rest);
            default -> help(sender, label);
        }
        return true;
    }

    private void status(CommandSender sender) {
        Msg.header(sender, "PintEcon " + plugin.getPluginMeta().getVersion());
        Msg.line(sender, "Economy:", plugin.treasury().economy().getName() + " via Vault");
        Msg.line(sender, "Money supply:", plugin.fixedSupply() ? fixedLine() : "not fixed (money-supply.enabled off)");
        Msg.line(sender, "Vault guard:", plugin.guardStatus());
        String db;
        try {
            plugin.store().balances();
            db = "ok (" + plugin.config().sqliteFile() + ")";
        } catch (TreasuryStore.StorageException e) {
            db = "ERROR - " + e.getMessage();
        }
        Msg.line(sender, "Database:", db);
        Msg.line(sender, "Towns:", plugin.config().towns().size() + " " + plugin.config().towns().keySet());
        Msg.line(sender, "Citizens:", plugin.citizensStatus() + ", " + plugin.wages().all().size() + " wage(s)"
                + (plugin.config().wagesEnabled() ? "" : " [off in config]"));
        Msg.line(sender, "WorldGuard:", plugin.worldGuardStatus() + ", " + plugin.tolls().all().size() + " toll(s)"
                + (plugin.config().tollsEnabled() ? "" : " [off in config]"));
        Msg.line(sender, "ShopGUI:", plugin.esguiStatus());
        var tax = plugin.config().tax();
        Msg.line(sender, "Shop tax:", tax.enabled()
                ? String.format(Locale.ROOT, "%.2f%% default", tax.defaultRate() * 100) + (tax.townRates().isEmpty() ? ""
                : ", overrides " + tax.townRates().keySet()) : "off");
        Msg.line(sender, "Exchange:", plugin.config().exchange().enabled() ? plugin.booths().all().size() + " booth(s), "
                + plugin.config().exchange().media().size() + " medium/media" : "off");
        Msg.line(sender, "Rosters:", plugin.config().roster().enabled()
                ? plugin.rosters().shops().size() + " shop(s) " + plugin.rosters().shopCounts()
                + ", " + plugin.rosters().npcSections().size() + " shopkeeper(s)" : "off");
    }

    private String fixedLine() {
        try {
            long reserve = plugin.treasury().accountBalance("reserve").orElse(0);
            return "FIXED at " + Money.format(plugin.supply().m2()) + " (reserve " + Money.format(reserve)
                    + "). /pintecon supply for a full recount.";
        } catch (TreasuryStore.StorageException e) {
            return "fixed (database error reading it)";
        }
    }

    private static void help(CommandSender sender, String label) {
        Msg.header(sender, "PintEcon commands:");
        Msg.info(sender, " /" + label + " status | reload");
        Msg.info(sender, " /" + label + " supply [status] | mint | burn");
        Msg.info(sender, " /" + label + " treasury list | balance | deposit | withdraw | log");
        Msg.info(sender, " /" + label + " till list [town] | sweep");
        Msg.info(sender, " /" + label + " town status [town] | resolve <town> [note]   /" + label + " alerts [n]");
        Msg.info(sender, " /" + label + " wage set | remove | list");
        Msg.info(sender, " /" + label + " toll create | link | remove | list");
        Msg.info(sender, " /" + label + " roster push <town|all> | list [town] | shopkeepers   /" + label + " prices <material> | explain <town> <material>");
        Msg.info(sender, " /" + label + " modifier add | remove | list");
        Msg.info(sender, " /" + label + " exchange status | booth | rates | rate | stock | fund | drain | market | sweep | trade");
        Msg.info(sender, " /" + label + " lot create | set | remove | list   /" + label + " pshop list | inspect | close | tick");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            Stream<String> subs = sender.hasPermission("pintecon.admin") ? ADMIN_SUBS.stream() : Stream.of("status");
            return Msg.filter(subs, args[0]);
        }
        if (!sender.hasPermission("pintecon.admin")) {
            return List.of();
        }
        String[] rest = Arrays.copyOfRange(args, 1, args.length);
        return switch (args[0].toLowerCase(Locale.ROOT)) {
            case "supply" -> supply.complete(rest);
            case "treasury" -> treasury.complete(rest);
            case "till" -> till.complete(rest);
            case "town" -> town.complete(rest);
            case "wage" -> wage.complete(rest);
            case "toll" -> toll.complete(rest);
            case "roster" -> roster.complete(rest);
            case "modifier" -> modifier.complete(rest);
            case "exchange" -> exchange.complete(rest);
            case "lot" -> pshops.completeLot(rest);
            case "pshop" -> pshops.completeShop(rest);
            default -> List.of();
        };
    }
}
