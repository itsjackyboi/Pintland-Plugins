package com.pintland.econ.command;

import com.pintland.econ.PintEconPlugin;
import com.pintland.econ.money.Money;
import com.pintland.econ.roster.RosterItem;
import com.pintland.econ.roster.RosterShop;
import org.bukkit.command.CommandSender;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * /pintecon roster push <town|all>
 * /pintecon roster list [town]
 * /pintecon roster shopkeepers
 */
final class RosterCommands {

    private static final List<String> SUBS = List.of("push", "list", "shopkeepers");

    private final PintEconPlugin plugin;

    RosterCommands(PintEconPlugin plugin) {
        this.plugin = plugin;
    }

    void handle(CommandSender sender, String label, String[] args) {
        if (!plugin.config().roster().enabled()) {
            Msg.error(sender, "Rosters are turned off in config.yml (roster.enabled).");
            return;
        }
        String sub = args.length == 0 ? "list" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "push" -> push(sender, label, args);
            case "list" -> list(sender, args);
            case "shopkeepers" -> shopkeepers(sender);
            default -> Msg.error(sender, "Usage: /" + label + " roster <push|list|shopkeepers>");
        }
    }

    private void push(CommandSender sender, String label, String[] args) {
        if (args.length != 2) {
            Msg.error(sender, "Usage: /" + label + " roster push <town|all>");
            return;
        }
        String target = args[1].toLowerCase(Locale.ROOT);
        if (!target.equals("all") && !plugin.treasury().isTown(target)) {
            Msg.error(sender, "Unknown town '" + target + "'. Use a town id or 'all'.");
            return;
        }
        // Re-read the roster files first, so a push always reflects what's on disk.
        plugin.rosters().load();
        String summary = plugin.rosters().push(target.equals("all") ? null : target);
        Msg.ok(sender, summary);
    }

    private void list(CommandSender sender, String[] args) {
        String town = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : null;
        var shops = town == null ? plugin.rosters().shops() : plugin.rosters().shopsOf(town);
        if (shops.isEmpty()) {
            Msg.info(sender, "No roster shops" + (town == null ? "" : " for " + town)
                    + ". Write plugins/PintEcon/rosters/<town>.yml (see _example.yml), then /pintecon roster push all.");
            return;
        }
        Msg.header(sender, "Roster shops (" + shops.size() + "):");
        for (RosterShop s : shops) {
            long limited = s.items().stream().filter(i -> i.stock() != null).count();
            Msg.line(sender, s.section() + ":", s.town() + ", " + s.items().size() + " item(s)"
                    + (limited > 0 ? " (" + limited + " stock-limited)" : "")
                    + ", shopkeeper " + (s.npcs().isEmpty() ? "none" : s.npcs()));
            if (town != null) {
                for (RosterItem i : s.items()) {
                    Msg.info(sender, "   " + i.material() + "  buy " + price(i.buy()) + "  sell " + price(i.sell())
                            + (i.stock() != null ? "  stock " + i.stock() + (i.restock() != null ? "/" + i.restock() : "") : ""));
                }
            }
        }
    }

    private void shopkeepers(CommandSender sender) {
        Map<Integer, String> map = plugin.rosters().npcSections();
        if (map.isEmpty()) {
            Msg.info(sender, "No shopkeepers. Add 'npc: <id>' to a shop in a roster, then /pintecon reload.");
            return;
        }
        Msg.header(sender, "Shopkeepers (" + map.size() + "):");
        map.forEach((id, section) -> {
            String name = plugin.citizens() != null ? plugin.citizens().npcName(id) : null;
            Msg.line(sender, "#" + id + " " + (name != null ? name : "<missing NPC>") + ":", section);
        });
    }

    /** /pintecon prices <material>: base price, global drift factor and 24h trade flow per town. */
    void prices(CommandSender sender, String label, String[] args) {
        if (args.length >= 1 && args[0].equalsIgnoreCase("explain")) {
            explain(sender, label, args);
            return;
        }
        if (args.length != 1) {
            Msg.error(sender, "Usage: /" + label + " prices <material>  or  /" + label + " prices explain <town> <material>");
            return;
        }
        String material = args[0].toUpperCase(Locale.ROOT);
        Map<String, Map<String, Double>> factors;
        Map<String, Integer> flow = new java.util.HashMap<>();
        try {
            factors = plugin.store().priceFactors();
            for (var f : plugin.store().flowsSince(System.currentTimeMillis() - 86_400_000L)) {
                if (f.material().equals(material)) {
                    flow.merge(f.town(), f.qty(), Integer::sum);
                }
            }
        } catch (com.pintland.econ.treasury.TreasuryStore.StorageException e) {
            Msg.error(sender, "Database error; see console.");
            return;
        }
        Msg.header(sender, material + " across the Isles (base x drift x modifiers; ESGUI's local swing comes on top):");
        boolean any = false;
        for (RosterShop s : plugin.rosters().shops()) {
            for (RosterItem i : s.items()) {
                if (!i.material().equals(material)) {
                    continue;
                }
                any = true;
                double d = factors.getOrDefault(s.town(), Map.of()).getOrDefault(material, 1.0);
                double f = plugin.modifiers().effective(s.town(), material, d);
                int net = flow.getOrDefault(s.town(), 0);
                Msg.line(sender, s.section() + ":", "buy " + price(i.buy() < 0 ? -1 : i.buy() * f) + "  sell "
                        + price(i.sell() < 0 ? -1 : i.sell() * f) + String.format(Locale.ROOT, "  x%.3f (drift x%.3f)", f, d)
                        + "  [" + s.volatility().name() + "]  24h net " + (net >= 0 ? "+" : "") + net);
            }
        }
        if (!any) {
            Msg.info(sender, "No roster shop trades " + material + ".");
        }
    }

    /** /pintecon prices explain <town> <material>: every step from roster base to the shelf price. */
    private void explain(CommandSender sender, String label, String[] args) {
        if (args.length != 3) {
            Msg.error(sender, "Usage: /" + label + " prices explain <town> <material>");
            return;
        }
        String town = args[1].toLowerCase(Locale.ROOT);
        String material = args[2].toUpperCase(Locale.ROOT);
        double drift;
        try {
            drift = plugin.store().priceFactors().getOrDefault(town, Map.of()).getOrDefault(material, 1.0);
        } catch (com.pintland.econ.treasury.TreasuryStore.StorageException e) {
            Msg.error(sender, "Database error; see console.");
            return;
        }
        var x = plugin.modifiers().explain(town, material, drift);
        boolean any = false;
        for (RosterShop s : plugin.rosters().shopsOf(town)) {
            for (RosterItem i : s.items()) {
                if (!i.material().equals(material)) {
                    continue;
                }
                any = true;
                Msg.header(sender, material + " at " + s.section() + " (" + town + "):");
                Msg.line(sender, "Roster base:", "buy " + price(i.buy()) + "  sell " + price(i.sell()));
                Msg.line(sender, "Isles drift:", String.format(Locale.ROOT, "x%.3f", x.drift()));
                for (var a : x.applied()) {
                    var m = a.modifier();
                    Msg.line(sender, "  " + (m.id() == 0 ? "standing" : "#" + m.id()) + ":", m.label() + " - "
                            + m.reason() + (m.scope() == com.pintland.econ.modifier.Modifier.Scope.ROUTE ? " (no effect yet)" : ""));
                }
                if (x.applied().isEmpty()) {
                    Msg.line(sender, "Modifiers:", "none");
                }
                if (Math.abs(x.raw() - x.factor()) > 1e-9) {
                    Msg.line(sender, "Capped:", String.format(Locale.ROOT, "x%.3f -> x%.3f (modifiers.caps)", x.raw(), x.factor()));
                }
                Msg.line(sender, "Effective:", String.format(Locale.ROOT, "x%.3f  ->  buy %s  sell %s", x.factor(),
                        price(i.buy() < 0 ? -1 : i.buy() * x.factor()), price(i.sell() < 0 ? -1 : i.sell() * x.factor())));
                var v = s.volatility();
                Msg.line(sender, "Local swing:", v.dynamic() ? String.format(Locale.ROOT,
                        "ESGUI '%s': buy +-%d%%, sell +-%d%% with this shop's own trading (on top)", v.name(),
                        v.buyScaling(), v.sellScaling()) : "none (volatility: none)");
            }
        }
        if (!any) {
            Msg.info(sender, "No roster shop in " + town + " trades " + material + ".");
        }
    }

    private static String price(double p) {
        return p < 0 ? "-" : Money.format(Money.fromDouble(p));
    }

    List<String> complete(String[] args) {
        if (args.length == 1) {
            return Msg.filter(SUBS.stream(), args[0]);
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("push") || args[0].equalsIgnoreCase("list"))) {
            Stream<String> towns = plugin.config().towns().keySet().stream();
            return Msg.filter(args[0].equalsIgnoreCase("push") ? Stream.concat(Stream.of("all"), towns) : towns, args[1]);
        }
        return List.of();
    }
}
