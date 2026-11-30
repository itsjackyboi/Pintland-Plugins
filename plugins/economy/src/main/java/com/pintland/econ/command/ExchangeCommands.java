package com.pintland.econ.command;

import com.pintland.econ.PintEconPlugin;
import com.pintland.econ.exchange.Booth;
import com.pintland.econ.exchange.ExchangeService;
import com.pintland.econ.exchange.Medium;
import com.pintland.econ.money.Money;
import com.pintland.econ.toll.WorldGuardBridge;
import com.pintland.econ.treasury.TreasuryStore;
import com.pintland.econ.treasury.TxResult;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Staff side of currency exchange:
 * <pre>
 * /pintecon exchange [status [booth]]
 * /pintecon exchange booth create &lt;name&gt; &lt;town&gt; [standard|black]
 * /pintecon exchange booth region &lt;name&gt; [regionId]     (no id: your WorldEdit selection)
 * /pintecon exchange booth npc &lt;name&gt; &lt;npcId|none&gt;
 * /pintecon exchange booth media &lt;name&gt; &lt;all|id,id,...&gt;
 * /pintecon exchange booth spread &lt;name&gt; &lt;0.08|default&gt;
 * /pintecon exchange booth remove &lt;name&gt;
 * /pintecon exchange rates [town]
 * /pintecon exchange rate &lt;town&gt; &lt;medium&gt; &lt;mid&gt; [spread] [reason...]   |  rate reset &lt;town&gt; &lt;medium&gt;
 * /pintecon exchange stock &lt;booth&gt; &lt;medium&gt; &lt;qty&gt;
 * /pintecon exchange fund|drain &lt;booth&gt; &lt;amount&gt; &lt;reason...&gt;
 * /pintecon exchange market open|close &lt;booth&gt; [minutes]
 * /pintecon exchange sweep
 * /pintecon exchange trade &lt;player&gt; &lt;booth&gt; buy|sell &lt;medium&gt; &lt;qty|all&gt;    (console-safe, for Denizen)
 * </pre>
 */
final class ExchangeCommands {

    private final PintEconPlugin plugin;

    ExchangeCommands(PintEconPlugin plugin) {
        this.plugin = plugin;
    }

    void handle(CommandSender sender, String label, String[] args) {
        String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        String[] rest = Arrays.copyOfRange(args, Math.min(1, args.length), args.length);
        switch (sub) {
            case "status", "list" -> status(sender, rest.length > 0 ? rest[0] : null);
            case "booth" -> booth(sender, label, rest);
            case "rates" -> rates(sender, rest.length > 0 ? rest[0].toLowerCase(Locale.ROOT) : null);
            case "rate" -> rate(sender, label, rest);
            case "stock" -> stock(sender, label, rest);
            case "fund", "drain" -> fund(sender, label, rest, sub.equals("fund"));
            case "market" -> market(sender, label, rest);
            case "sweep" -> {
                var shortfalls = plugin.exchange().sweep();
                Msg.ok(sender, "Booth sweep done" + (shortfalls.isEmpty() ? "." : "; " + shortfalls.size()
                        + " booth(s) couldn't be topped up (see console)."));
            }
            case "trade" -> trade(sender, label, rest);
            default -> usage(sender, label);
        }
    }

    private static void usage(CommandSender sender, String label) {
        String p = " /" + label + " exchange ";
        Msg.header(sender, "Exchange commands:");
        Msg.info(sender, p + "status [booth]   " + p.trim() + " rates [town]   " + p.trim() + " sweep");
        Msg.info(sender, p + "booth create <name> <town> [standard|black]");
        Msg.info(sender, p + "booth region <name> [regionId]   (no id = your WorldEdit selection)");
        Msg.info(sender, p + "booth npc <name> <npcId|none>   booth media <name> <all|a,b>   booth spread <name> <0.08|default>");
        Msg.info(sender, p + "booth remove <name>");
        Msg.info(sender, p + "rate <town> <medium> <mid> [spread] [reason...]   rate reset <town> <medium>");
        Msg.info(sender, p + "stock <booth> <medium> <qty>   fund|drain <booth> <amount> <reason...>");
        Msg.info(sender, p + "market open|close <booth> [minutes]");
        Msg.info(sender, p + "trade <player> <booth> buy|sell <medium> <qty|all>");
    }

    // ---- status ---------------------------------------------------------------------------

    private void status(CommandSender sender, String name) {
        ExchangeService fx = plugin.exchange();
        var booths = name == null ? plugin.booths().all() : Stream.ofNullable(plugin.booths().get(name)).toList();
        if (booths.isEmpty()) {
            Msg.info(sender, name == null ? "No exchange booths yet. /pintecon exchange booth create <name> <town>"
                    : "No booth '" + name + "'.");
            return;
        }
        var volume = fx.volumeSince(fx.clock().now() - 86_400_000L);
        Msg.header(sender, "Exchange booths (" + booths.size() + "):");
        for (Booth b : booths) {
            long cash = plugin.treasury().accountBalance(b.account()).orElse(0);
            String open = b.blackMarket() ? (fx.isOpen(b) ? "OPEN until " + fx.clock().format(fx.openUntil(b)) : "closed") : "open";
            Msg.line(sender, b.name() + ":", b.town() + (b.blackMarket() ? ", black market" : "") + ", " + open + ", cash "
                    + Money.format(cash) + ", 24h volume " + Money.format(volume.getOrDefault(b.name(), 0L)));
            Msg.info(sender, "   stock " + fx.stock(b) + ", media " + (b.media().isEmpty() ? "all rated" : b.media())
                    + (b.region() != null ? ", region " + b.region() : "") + (b.npcId() >= 0 ? ", NPC " + b.npcId() : "")
                    + (b.region() == null && b.npcId() < 0 ? " - NO TRIGGER (add a region or NPC)" : ""));
        }
    }

    private void rates(CommandSender sender, String town) {
        List<ExchangeService.RateView> all = plugin.exchange().allRates().stream()
                .filter(r -> town == null || r.town().equals(town)).toList();
        if (all.isEmpty()) {
            Msg.info(sender, "No exchange rates" + (town == null ? "" : " for " + town) + ". Set them under exchange.rates in config.yml.");
            return;
        }
        Msg.header(sender, "Exchange rates (Duckets per unit):");
        for (var r : all) {
            Msg.line(sender, r.town() + " / " + r.medium().id() + ":", "mid " + Money.format(r.mid()) + "  buy "
                    + Money.format(r.buyUnit()) + "  sell " + Money.format(r.sellUnit()) + String.format(Locale.ROOT,
                    "  spread %.1f%%", r.spread() * 100) + (r.modifier() != 1.0 ? String.format(Locale.ROOT,
                    "  (base %s x%.3f)", Money.format(r.baseMid()), r.modifier()) : "") + (r.overridden() ? "  [staff rate]" : ""));
        }
    }

    // ---- booths ---------------------------------------------------------------------------

    private void booth(CommandSender sender, String label, String[] args) {
        if (args.length < 2) {
            usage(sender, label);
            return;
        }
        String op = args[0].toLowerCase(Locale.ROOT);
        String name = args[1].toLowerCase(Locale.ROOT);
        if (op.equals("create")) {
            create(sender, name, args);
            return;
        }
        Booth b = plugin.booths().get(name);
        if (b == null) {
            Msg.error(sender, "No booth '" + name + "'.");
            return;
        }
        switch (op) {
            case "region" -> region(sender, b, args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : null);
            case "npc" -> {
                if (args.length < 3) {
                    Msg.error(sender, "Usage: booth npc <name> <npcId|none>");
                    return;
                }
                int id;
                try {
                    id = args[2].equalsIgnoreCase("none") ? -1 : Integer.parseInt(args[2]);
                } catch (NumberFormatException e) {
                    Msg.error(sender, "'" + args[2] + "' isn't an NPC id (see /npc list).");
                    return;
                }
                Booth other = id >= 0 ? plugin.booths().byNpc(id) : null;
                if (other != null && !other.name().equals(b.name())) {
                    Msg.error(sender, "NPC " + id + " already runs booth " + other.name() + ".");
                    return;
                }
                save(sender, b.withNpc(id), id < 0 ? "no NPC" : "NPC " + id);
            }
            case "media" -> {
                if (args.length < 3) {
                    Msg.error(sender, "Usage: booth media <name> <all|id,id,...>");
                    return;
                }
                List<String> media = new ArrayList<>();
                if (!args[2].equalsIgnoreCase("all")) {
                    for (String m : args[2].toLowerCase(Locale.ROOT).split(",")) {
                        if (plugin.config().exchange().medium(m) == null) {
                            Msg.error(sender, "Unknown medium '" + m + "'. Known: " + plugin.config().exchange().media().keySet());
                            return;
                        }
                        media.add(m);
                    }
                }
                save(sender, b.withMedia(media), media.isEmpty() ? "all rated media" : "media " + media);
            }
            case "spread" -> {
                double s;
                try {
                    s = args.length < 3 || args[2].equalsIgnoreCase("default") ? -1 : Double.parseDouble(args[2]);
                } catch (NumberFormatException e) {
                    s = -2;
                }
                if (s < -1 || s >= 2) {
                    Msg.error(sender, "Spread is a fraction like 0.08 (8%), or 'default'.");
                    return;
                }
                save(sender, b.withSpread(s), s < 0 ? "default spread" : "spread " + s);
            }
            case "remove" -> remove(sender, b);
            default -> usage(sender, label);
        }
    }

    private void create(CommandSender sender, String name, String[] args) {
        if (args.length < 3) {
            Msg.error(sender, "Usage: booth create <name> <town> [standard|black]");
            return;
        }
        if (!name.matches("[a-z0-9_]{1,32}")) {
            Msg.error(sender, "Booth names are 1-32 characters of a-z, 0-9 and _.");
            return;
        }
        if (plugin.booths().get(name) != null) {
            Msg.error(sender, "Booth '" + name + "' already exists.");
            return;
        }
        String town = args[2].toLowerCase(Locale.ROOT);
        if (!plugin.treasury().isTown(town)) {
            Msg.error(sender, "Unknown town '" + town + "'.");
            return;
        }
        boolean black = args.length > 3 && args[3].toLowerCase(Locale.ROOT).startsWith("black");
        Booth b = new Booth(name, town, black ? Booth.Type.BLACK_MARKET : Booth.Type.STANDARD, null, null, false, -1, List.of(), -1);
        if (!plugin.booths().put(b)) {
            Msg.error(sender, "Could not save exchange.yml; see console.");
            return;
        }
        try {
            plugin.exchange().ensure();
        } catch (TreasuryStore.StorageException e) {
            Msg.error(sender, "Database error opening the booth's account; see console.");
            return;
        }
        Msg.ok(sender, "Booth '" + name + "' created in " + town + (black ? " as a BLACK MARKET (fund it with /pintecon "
                + "exchange fund " + name + " <amount> <reason>, stock it, and open it with market open)" : "") + ".");
        Msg.info(sender, "Next: give it a trigger with 'booth region " + name + "' (WorldEdit selection) or 'booth npc "
                + name + " <npcId>', and stock it with 'stock " + name + " <medium> <qty>'.");
    }

    private void region(CommandSender sender, Booth b, String regionId) {
        WorldGuardBridge wg = plugin.worldGuard();
        if (wg == null) {
            Msg.error(sender, "WorldGuard isn't available; use an NPC instead.");
            return;
        }
        if (regionId == null) {
            if (!(sender instanceof Player player)) {
                Msg.error(sender, "From the console, give an existing region id.");
                return;
            }
            String id = "pintecon_fx_" + b.name();
            try {
                String world = wg.createFromSelection(player, id, false);
                save(sender, b.withRegion(world, id, true), "region " + id + " (from your selection)");
            } catch (WorldGuardBridge.BridgeException e) {
                Msg.error(sender, e.getMessage());
            }
            return;
        }
        String world = sender instanceof Player p ? p.getWorld().getName() : Bukkit.getWorlds().get(0).getName();
        if (!wg.regionExists(world, regionId)) {
            Msg.error(sender, "No WorldGuard region '" + regionId + "' in world " + world + ".");
            return;
        }
        save(sender, b.withRegion(world, regionId, false), "region " + regionId + " (linked)");
    }

    private void remove(CommandSender sender, Booth b) {
        try {
            plugin.exchange().close(b);
        } catch (TreasuryStore.StorageException e) {
            Msg.error(sender, "Database error; the booth was not removed.");
            return;
        }
        if (b.managedRegion() && plugin.worldGuard() != null) {
            try {
                plugin.worldGuard().removeRegion(b.world(), b.region());
            } catch (WorldGuardBridge.BridgeException e) {
                Msg.error(sender, e.getMessage());
            }
        }
        plugin.booths().remove(b.name());
        plugin.getLogger().info("[Exchange] REMOVED booth " + b.name() + " by " + sender.getName());
        Msg.ok(sender, "Removed booth '" + b.name() + "'. Its cash went back to " + (b.blackMarket() ? "the reserve" : b.town()) + ".");
    }

    private void save(CommandSender sender, Booth b, String what) {
        if (plugin.booths().put(b)) {
            plugin.getLogger().info("[Exchange] Booth " + b.name() + ": " + what + " (by " + sender.getName() + ")");
            Msg.ok(sender, "Booth '" + b.name() + "': " + what + ".");
        } else {
            Msg.error(sender, "Could not save exchange.yml; see console.");
        }
    }

    // ---- rates, stock, money ------------------------------------------------------------

    private void rate(CommandSender sender, String label, String[] args) {
        if (args.length >= 3 && args[0].equalsIgnoreCase("reset")) {
            Medium m = plugin.config().exchange().medium(args[2]);
            if (m == null) {
                Msg.error(sender, "Unknown medium '" + args[2] + "'.");
                return;
            }
            try {
                boolean had = plugin.exchange().resetRate(args[1].toLowerCase(Locale.ROOT), m, sender.getName());
                Msg.ok(sender, had ? "Rate reset to config." : "There was no staff rate to reset.");
            } catch (TreasuryStore.StorageException e) {
                Msg.error(sender, "Database error; see console.");
            }
            return;
        }
        if (args.length < 3) {
            Msg.error(sender, "Usage: /" + label + " exchange rate <town> <medium> <mid> [spread] [reason...]");
            return;
        }
        String town = args[0].toLowerCase(Locale.ROOT);
        Medium m = plugin.config().exchange().medium(args[1]);
        long mid = Money.parse(args[2]);
        if (!plugin.treasury().isTown(town) || m == null || mid <= 0) {
            Msg.error(sender, "Needs a known town, a known medium " + plugin.config().exchange().media().keySet()
                    + " and a mid rate above 0.");
            return;
        }
        double spread = -1;
        int reasonFrom = 3;
        if (args.length > 3) {
            try {
                spread = Double.parseDouble(args[3]);
                reasonFrom = 4;
            } catch (NumberFormatException ignored) {
                // no spread given; this word starts the reason
            }
        }
        if (spread < 0) {
            var current = plugin.exchange().rate(town, m);
            spread = current != null ? current.spread() : 0.06;
        }
        if (spread >= 2) {
            Msg.error(sender, "Spread is a fraction like 0.06 (6%).");
            return;
        }
        String reason = args.length > reasonFrom ? String.join(" ", Arrays.copyOfRange(args, reasonFrom, args.length)) : "staff";
        try {
            plugin.exchange().setRate(town, m, mid, spread, reason, sender.getName());
            var r = plugin.exchange().rate(town, m);
            Msg.ok(sender, town + " / " + m.id() + " now mid " + Money.format(mid) + " (buy " + Money.format(r.buyUnit())
                    + ", sell " + Money.format(r.sellUnit()) + ").");
        } catch (TreasuryStore.StorageException e) {
            Msg.error(sender, "Database error; see console.");
        }
    }

    private void stock(CommandSender sender, String label, String[] args) {
        if (args.length < 3) {
            Msg.error(sender, "Usage: /" + label + " exchange stock <booth> <medium> <qty>");
            return;
        }
        Booth b = plugin.booths().get(args[0]);
        Medium m = plugin.config().exchange().medium(args[1]);
        long qty;
        try {
            qty = Long.parseLong(args[2]);
        } catch (NumberFormatException e) {
            qty = -1;
        }
        if (b == null || m == null || qty < 0) {
            Msg.error(sender, "Needs a booth, a medium and a quantity of 0 or more.");
            return;
        }
        try {
            plugin.exchange().setStock(b, m, qty);
            Msg.ok(sender, b.name() + " now holds " + qty + " " + m.plainName() + "." + (m.kind() == Medium.Kind.ITEM
                    ? " (Plain items: stocking issues new items into the world.)" : ""));
        } catch (TreasuryStore.StorageException e) {
            Msg.error(sender, "Database error; see console.");
        }
    }

    private void fund(CommandSender sender, String label, String[] args, boolean fund) {
        if (args.length < 3) {
            Msg.error(sender, "Usage: /" + label + " exchange " + (fund ? "fund" : "drain") + " <booth> <amount|all> <reason...>");
            return;
        }
        Booth b = plugin.booths().get(args[0]);
        if (b == null) {
            Msg.error(sender, "No booth '" + args[0] + "'.");
            return;
        }
        long amount = !fund && args[1].equalsIgnoreCase("all")
                ? plugin.treasury().accountBalance(b.account()).orElse(0) : Money.parse(args[1]);
        if (amount <= 0) {
            Msg.error(sender, "'" + args[1] + "' isn't a positive amount.");
            return;
        }
        String reason = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
        TxResult r = fund ? plugin.exchange().fund(b, amount, reason, sender.getName())
                : plugin.exchange().drain(b, amount, reason, sender.getName());
        if (r.success()) {
            Msg.ok(sender, (fund ? "Moved " : "Returned ") + plugin.config().money(amount) + (fund ? " from the Isles Reserve to "
                    : " from " + b.name() + " to the Isles Reserve") + (fund ? b.name() : "") + ".");
        } else {
            Msg.error(sender, (fund ? "The reserve" : b.name()) + " can't cover that (" + r.status() + ").");
        }
    }

    private void market(CommandSender sender, String label, String[] args) {
        if (args.length < 2) {
            Msg.error(sender, "Usage: /" + label + " exchange market open|close <booth> [minutes]");
            return;
        }
        Booth b = plugin.booths().get(args[1]);
        if (b == null || !b.blackMarket()) {
            Msg.error(sender, "'" + args[1] + "' isn't a black-market booth.");
            return;
        }
        boolean open = args[0].equalsIgnoreCase("open");
        int minutes = plugin.config().exchange().blackMarket().openMinutes();
        if (args.length > 2) {
            try {
                minutes = Integer.parseInt(args[2]);
            } catch (NumberFormatException e) {
                Msg.error(sender, "'" + args[2] + "' isn't a number of minutes.");
                return;
            }
        }
        try {
            plugin.exchange().setOpen(b, open ? minutes : 0);
            plugin.getLogger().info("[BlackMarket] " + b.name() + (open ? " opened for " + minutes + "m" : " closed")
                    + " by " + sender.getName());
            Msg.ok(sender, b.name() + (open ? " is open until " + plugin.clock().format(plugin.exchange().openUntil(b)) : " is closed") + ".");
        } catch (TreasuryStore.StorageException e) {
            Msg.error(sender, "Database error; see console.");
        }
    }

    private void trade(CommandSender sender, String label, String[] args) {
        if (args.length < 5) {
            Msg.error(sender, "Usage: /" + label + " exchange trade <player> <booth> buy|sell <medium> <qty|all>");
            return;
        }
        Player player = Bukkit.getPlayerExact(args[0]);
        Booth b = plugin.booths().get(args[1]);
        if (player == null || b == null) {
            Msg.error(sender, player == null ? "'" + args[0] + "' isn't online." : "No booth '" + args[1] + "'.");
            return;
        }
        boolean buy = args[2].equalsIgnoreCase("buy");
        if (!buy && !args[2].equalsIgnoreCase("sell")) {
            Msg.error(sender, "Say buy or sell.");
            return;
        }
        plugin.exchangeCommand().trade(player, sender, b, buy, args[3], args[4]);
    }

    List<String> complete(String[] args) {
        Stream<String> booths = plugin.booths().all().stream().map(Booth::name);
        Stream<String> media = plugin.config().exchange().media().keySet().stream();
        Stream<String> towns = plugin.config().towns().keySet().stream();
        if (args.length == 1) {
            return Msg.filter(Stream.of("status", "booth", "rates", "rate", "stock", "fund", "drain", "market", "sweep", "trade"), args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        return switch (sub) {
            case "booth" -> args.length == 2 ? Msg.filter(Stream.of("create", "region", "npc", "media", "spread", "remove"), args[1])
                    : args.length == 3 && !args[1].equalsIgnoreCase("create") ? Msg.filter(booths, args[2])
                    : args.length == 4 && args[1].equalsIgnoreCase("create") ? Msg.filter(towns, args[3])
                    : args.length == 5 && args[1].equalsIgnoreCase("create") ? Msg.filter(Stream.of("standard", "black"), args[4])
                    : List.of();
            case "status", "stock", "fund", "drain" -> args.length == 2 ? Msg.filter(booths, args[1])
                    : args.length == 3 && sub.equals("stock") ? Msg.filter(media, args[2]) : List.of();
            case "rates" -> args.length == 2 ? Msg.filter(towns, args[1]) : List.of();
            case "rate" -> args.length == 2 ? Msg.filter(Stream.concat(Stream.of("reset"), towns), args[1])
                    : args.length == 3 ? Msg.filter(args[1].equalsIgnoreCase("reset") ? towns : media, args[2])
                    : args.length == 4 && args[1].equalsIgnoreCase("reset") ? Msg.filter(media, args[3]) : List.of();
            case "market" -> args.length == 2 ? Msg.filter(Stream.of("open", "close"), args[1])
                    : args.length == 3 ? Msg.filter(plugin.booths().all().stream().filter(Booth::blackMarket).map(Booth::name), args[2])
                    : List.of();
            case "trade" -> args.length == 2 ? Msg.filter(Bukkit.getOnlinePlayers().stream().map(Player::getName), args[1])
                    : args.length == 3 ? Msg.filter(booths, args[2])
                    : args.length == 4 ? Msg.filter(Stream.of("buy", "sell"), args[3])
                    : args.length == 5 ? Msg.filter(media, args[4]) : List.of();
            default -> List.of();
        };
    }
}
