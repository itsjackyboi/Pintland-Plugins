package com.pintland.econ.command;

import com.pintland.econ.PintEconPlugin;
import com.pintland.econ.money.Money;
import com.pintland.econ.pshop.PlayerShopStore;
import com.pintland.econ.pshop.PlayerShopStore.Lot;
import com.pintland.econ.pshop.PlayerShopStore.Shop;
import com.pintland.econ.toll.WorldGuardBridge;
import com.pintland.econ.treasury.TreasuryStore;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Staff side of player shops:
 * <pre>
 * /pintecon lot create &lt;id&gt; &lt;town&gt; &lt;price&gt; &lt;rent&gt; [regionId]   (no region: your WorldEdit selection)
 * /pintecon lot set &lt;id&gt; &lt;price&gt; &lt;rent&gt;  |  lot remove &lt;id&gt;  |  lot list [town]
 * /pintecon pshop list  |  pshop inspect &lt;shop&gt;  |  pshop close &lt;shop&gt; &lt;reason...&gt;  |  pshop tick
 * </pre>
 */
final class PlayerShopCommands {

    private final PintEconPlugin plugin;

    PlayerShopCommands(PintEconPlugin plugin) {
        this.plugin = plugin;
    }

    void lot(CommandSender sender, String label, String[] args) {
        String sub = args.length == 0 ? "list" : args[0].toLowerCase(Locale.ROOT);
        try {
            switch (sub) {
                case "create" -> create(sender, label, args);
                case "set" -> {
                    Lot l = args.length > 3 ? plugin.playerShops().store().lot(args[1].toLowerCase(Locale.ROOT)) : null;
                    long price = args.length > 3 ? Money.parse(args[2]) : -1;
                    long rent = args.length > 3 ? Money.parse(args[3]) : -1;
                    if (l == null || price < 0 || rent < 0) {
                        Msg.error(sender, "Usage: /" + label + " lot set <id> <price> <rent>");
                        return;
                    }
                    plugin.playerShops().store().putLot(l.withTerms(price, rent));
                    Msg.ok(sender, "Lot " + l.id() + ": price " + Money.format(price) + ", rent " + Money.format(rent)
                            + (l.status() == PlayerShopStore.LotStatus.OWNED ? " (the new rent applies from the next period)" : "") + ".");
                }
                case "remove" -> {
                    Lot l = args.length > 1 ? plugin.playerShops().store().lot(args[1].toLowerCase(Locale.ROOT)) : null;
                    if (l == null) {
                        Msg.error(sender, "No such lot.");
                        return;
                    }
                    if (l.status() == PlayerShopStore.LotStatus.OWNED) {
                        Msg.error(sender, "Lot " + l.id() + " is owned. Close its shop first: /" + label + " pshop close " + l.shop() + " <reason>");
                        return;
                    }
                    if (l.managedRegion() && plugin.worldGuard() != null) {
                        try {
                            plugin.worldGuard().removeRegion(l.world(), l.region());
                        } catch (WorldGuardBridge.BridgeException e) {
                            Msg.error(sender, e.getMessage());
                        }
                    }
                    plugin.playerShops().store().removeLot(l.id());
                    Msg.ok(sender, "Lot " + l.id() + " removed.");
                }
                default -> {
                    String town = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : null;
                    var lots = plugin.playerShops().store().lots().stream().filter(l -> town == null || l.town().equals(town)).toList();
                    if (lots.isEmpty()) {
                        Msg.info(sender, "No shop lots yet. /" + label + " lot create <id> <town> <price> <rent>");
                        return;
                    }
                    Msg.header(sender, "Shop lots (" + lots.size() + "):");
                    for (Lot l : lots) {
                        Msg.line(sender, l.id() + ":", l.town() + ", " + Money.format(l.price()) + " / rent " + Money.format(l.rent())
                                + ", " + (l.status() == PlayerShopStore.LotStatus.OWNED ? "shop " + l.shop() + ", rent paid until "
                                + (l.rentPaidUntil() == 0 ? "-" : plugin.clock().format(l.rentPaidUntil())) : "FOR SALE")
                                + (l.lien() != null ? ", lien " + l.lien() : ""));
                    }
                }
            }
        } catch (TreasuryStore.StorageException e) {
            Msg.error(sender, "Database error; see console.");
        }
    }

    private void create(CommandSender sender, String label, String[] args) throws TreasuryStore.StorageException {
        if (args.length < 5) {
            Msg.error(sender, "Usage: /" + label + " lot create <id> <town> <price> <rent> [regionId]");
            return;
        }
        String id = args[1].toLowerCase(Locale.ROOT);
        String town = args[2].toLowerCase(Locale.ROOT);
        long price = Money.parse(args[3]);
        long rent = Money.parse(args[4]);
        if (!id.matches("[a-z0-9_]{1,24}") || !plugin.treasury().isTown(town) || price < 0 || rent < 0) {
            Msg.error(sender, "Needs an id (1-24 chars a-z0-9_), a known town, and a price and rent of 0 or more.");
            return;
        }
        if (plugin.playerShops().store().lot(id) != null) {
            Msg.error(sender, "Lot " + id + " already exists.");
            return;
        }
        WorldGuardBridge wg = plugin.worldGuard();
        if (wg == null) {
            Msg.error(sender, "Lots need WorldGuard.");
            return;
        }
        String world;
        String region;
        boolean managed;
        if (args.length > 5) {
            region = args[5].toLowerCase(Locale.ROOT);
            world = sender instanceof Player p ? p.getWorld().getName() : Bukkit.getWorlds().get(0).getName();
            if (!wg.regionExists(world, region)) {
                Msg.error(sender, "No WorldGuard region '" + region + "' in " + world + ".");
                return;
            }
            managed = false;
        } else if (sender instanceof Player p) {
            region = "pintecon_lot_" + id;
            try {
                world = wg.createFromSelection(p, region, false);
            } catch (WorldGuardBridge.BridgeException e) {
                Msg.error(sender, e.getMessage());
                return;
            }
            managed = true;
        } else {
            Msg.error(sender, "From the console, give an existing region id.");
            return;
        }
        try {
            String warning = wg.prepareLot(world, region, managed);
            if (warning != null) {
                Msg.error(sender, warning);
            }
        } catch (WorldGuardBridge.BridgeException e) {
            Msg.error(sender, e.getMessage());
            return;
        }
        plugin.playerShops().store().putLot(new Lot(id, town, world, region, managed, price, rent,
                PlayerShopStore.LotStatus.FOR_SALE, null, null, 0, null));
        plugin.getLogger().info("[PShop] LOT CREATED " + id + " in " + town + " (" + region + ") price " + Money.plain(price)
                + " rent " + Money.plain(rent) + " by " + sender.getName());
        Msg.ok(sender, "Lot " + id + " is for sale in " + town + ": " + Money.format(price) + ", rent " + Money.format(rent)
                + " per " + plugin.config().tax().property().periodDays() + " day(s). Players stand in it and /pintshop buylot.");
    }

    void pshop(CommandSender sender, String label, String[] args) {
        String sub = args.length == 0 ? "list" : args[0].toLowerCase(Locale.ROOT);
        try {
            switch (sub) {
                case "inspect" -> {
                    Shop s = args.length > 1 ? plugin.playerShops().store().shop(args[1]) : null;
                    if (s == null) {
                        Msg.error(sender, "No such shop.");
                        return;
                    }
                    var t = plugin.playerShops().totals(s, 7);
                    Msg.header(sender, s.id() + " - " + s.name());
                    Msg.line(sender, "Owner:", s.ownerName() + " (" + s.owner() + ")");
                    Msg.line(sender, "Status:", s.status() + (s.status() == PlayerShopStore.ShopStatus.ENDED ? " (" + s.endReason()
                            + ")" : ", " + (plugin.playerShops().closedReason(s) == null ? "trading" : plugin.playerShops().closedReason(s))));
                    Msg.line(sender, "Till:", Money.format(plugin.treasury().accountBalance(s.till()).orElse(0)));
                    Msg.line(sender, "Clerk:", s.npcId() < 0 ? "none" : "NPC " + s.npcId() + (plugin.playerShops().clerkCurrent(s) ? " (paid)" : " (UNPAID)"));
                    Msg.line(sender, "Containers:", String.valueOf(plugin.shopContainers().count(s.id())));
                    Msg.line(sender, "Listings:", String.valueOf(plugin.playerShops().store().listings(s.id()).size()));
                    Msg.line(sender, "7 days:", t.sales() + " sales, revenue " + Money.format(t.revenue()) + ", tax " + Money.format(t.tax())
                            + ", wages " + Money.format(t.wages()) + ", rent " + Money.format(t.rent()) + ", licence " + Money.format(t.licence()));
                }
                case "close" -> {
                    Shop s = args.length > 2 ? plugin.playerShops().store().shop(args[1]) : null;
                    if (s == null) {
                        Msg.error(sender, "Usage: /" + label + " pshop close <shop> <reason...>");
                        return;
                    }
                    String reason = "closed by staff: " + String.join(" ", Arrays.copyOfRange(args, 2, args.length));
                    var r = plugin.playerShops().end(s, reason, false, sender.getName());
                    if (r.ok()) {
                        Msg.ok(sender, r.message());
                    } else {
                        Msg.error(sender, r.message());
                    }
                }
                case "tick" -> {
                    var ended = plugin.playerShops().tick();
                    Msg.ok(sender, "Player-shop round done" + (ended.isEmpty() ? "." : "; ended " + ended + "."));
                }
                default -> {
                    var shops = plugin.playerShops().store().shops(false);
                    if (shops.isEmpty()) {
                        Msg.info(sender, "No player shops.");
                        return;
                    }
                    Msg.header(sender, "Player shops (" + shops.size() + "):");
                    for (Shop s : shops) {
                        String closed = plugin.playerShops().closedReason(s);
                        Msg.line(sender, s.id() + ":", s.ownerName() + ", " + s.town() + ", till "
                                + Money.format(plugin.treasury().accountBalance(s.till()).orElse(0)) + ", "
                                + (closed == null ? "trading" : "not trading") + (s.npcId() >= 0 ? ", clerk " + s.npcId() : ""));
                    }
                }
            }
        } catch (TreasuryStore.StorageException e) {
            Msg.error(sender, "Database error; see console.");
        }
    }

    List<String> completeLot(String[] args) {
        if (args.length == 1) {
            return Msg.filter(Stream.of("create", "set", "remove", "list"), args[0]);
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("create")) {
            return Msg.filter(plugin.config().towns().keySet().stream(), args[2]);
        }
        if (args.length == 2 && !args[0].equalsIgnoreCase("create")) {
            try {
                return Msg.filter(plugin.playerShops().store().lots().stream().map(Lot::id), args[1]);
            } catch (TreasuryStore.StorageException e) {
                return List.of();
            }
        }
        return List.of();
    }

    List<String> completeShop(String[] args) {
        if (args.length == 1) {
            return Msg.filter(Stream.of("list", "inspect", "close", "tick"), args[0]);
        }
        if (args.length == 2) {
            try {
                return Msg.filter(plugin.playerShops().store().shops(false).stream().map(Shop::id), args[1]);
            } catch (TreasuryStore.StorageException e) {
                return List.of();
            }
        }
        return List.of();
    }
}
