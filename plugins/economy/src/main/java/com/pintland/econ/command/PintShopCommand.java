package com.pintland.econ.command;

import com.pintland.econ.PintEconPlugin;
import com.pintland.econ.money.Money;
import com.pintland.econ.pshop.ContainerIndex;
import com.pintland.econ.pshop.PlayerShopService;
import com.pintland.econ.pshop.PlayerShopStore;
import com.pintland.econ.pshop.PlayerShopStore.Lot;
import com.pintland.econ.pshop.PlayerShopStore.Shop;
import com.pintland.econ.pshop.ShopItems;
import com.pintland.econ.toll.WorldGuardBridge;
import com.pintland.econ.treasury.TreasuryStore;
import com.pintland.econ.wage.Payer;
import com.pintland.econ.wage.WageEntry;
import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/**
 * /pintshop - running a player-owned shop (Tier 3b Part 5). /shop belongs to EconomyShopGUI.
 */
public final class PintShopCommand implements TabExecutor {

    private static final List<String> SUBS = List.of("info", "buylot", "chest", "sell", "listings", "unlist", "price", "open",
            "close", "name", "hire", "fire", "collect", "stats", "transfer", "accept", "release", "escrow", "visit", "preview");

    private final PintEconPlugin plugin;

    public PintShopCommand(PintEconPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            Msg.error(sender, "Players only. Staff: /pintecon pshop and /pintecon lot.");
            return true;
        }
        if (!plugin.config().playerShops().enabled()) {
            Msg.error(p, "Player shops are closed for now.");
            return true;
        }
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        String[] rest = Arrays.copyOfRange(args, Math.min(1, args.length), args.length);
        try {
            switch (sub) {
                case "info" -> info(p);
                case "buylot" -> {
                    Lot lot = lotAt(p);
                    if (lot == null) {
                        Msg.error(p, "Stand inside a shop lot to buy it.");
                        return true;
                    }
                    say(p, plugin.playerShops().buyLot(p, p.getName(), lot.id()));
                }
                case "chest" -> chest(p, rest.length > 0 && rest[0].equalsIgnoreCase("remove"));
                case "sell" -> sell(p, rest);
                case "listings" -> listings(p);
                case "unlist" -> unlist(p, rest);
                case "price" -> price(p, rest);
                case "open", "close" -> {
                    Shop s = myShop(p);
                    if (s != null) {
                        plugin.playerShops().store().putShop(s.withStatus(sub.equals("open")
                                ? PlayerShopStore.ShopStatus.OPEN : PlayerShopStore.ShopStatus.CLOSED));
                        Msg.ok(p, "Your shop is " + (sub.equals("open") ? "open" : "closed to customers") + ".");
                    }
                }
                case "name" -> {
                    Shop s = myShop(p);
                    if (s != null && rest.length > 0) {
                        String name = String.join(" ", rest);
                        plugin.playerShops().store().putShop(s.withName(name.length() > 32 ? name.substring(0, 32) : name));
                        Msg.ok(p, "Renamed.");
                    }
                }
                case "hire" -> hire(p, rest.length > 0 ? String.join(" ", rest) : p.getName() + "'s clerk");
                case "fire" -> {
                    Shop s = myShop(p);
                    if (s != null && s.npcId() >= 0) {
                        plugin.shopWorld().dismissClerk(s.npcId());
                        plugin.playerShops().setClerk(s, -1);
                        Msg.ok(p, "Your clerk has gone. The shop trades only while you're online.");
                    } else if (s != null) {
                        Msg.error(p, "You have no clerk.");
                    }
                }
                case "collect" -> {
                    Shop s = myShop(p);
                    if (s != null) {
                        say(p, plugin.playerShops().collect(s, rest.length > 0 ? Money.parse(rest[0]) : 0));
                    }
                }
                case "stats" -> stats(p, rest.length > 0 ? parseInt(rest[0], 7) : 7);
                case "transfer" -> {
                    Shop s = myShop(p);
                    Player to = rest.length > 0 ? Bukkit.getPlayerExact(rest[0]) : null;
                    if (s != null && (to == null || to == p)) {
                        Msg.error(p, "Usage: /pintshop transfer <online player>");
                    } else if (s != null) {
                        Lot lot = plugin.playerShops().store().lot(s.lot());
                        PlayerShopService.Result r = plugin.playerShops().offer(s, to.getUniqueId());
                        say(p, r);
                        if (r.ok()) {
                            Msg.info(to, p.getName() + " offers you their shop on lot " + s.lot() + ". Fee: "
                                    + plugin.config().money(lot == null ? 0 : plugin.playerShops().transferFee(lot))
                                    + ". Type /pintshop accept within 2 minutes.");
                        }
                    }
                }
                case "accept" -> say(p, plugin.playerShops().accept(p, p.getName()));
                case "release" -> {
                    Shop s = myShop(p);
                    if (s != null && (rest.length == 0 || !rest[0].equalsIgnoreCase("confirm"))) {
                        Msg.error(p, "This gives lot " + s.lot() + " back to " + s.town() + " with no refund. Your stock is held "
                                + "for you (/pintshop escrow). Type /pintshop release confirm.");
                    } else if (s != null) {
                        say(p, plugin.playerShops().end(s, "released by its owner", false, p.getName()));
                    }
                }
                case "escrow" -> escrow(p, rest.length > 0 && rest[0].equalsIgnoreCase("claim"));
                case "visit" -> {
                    Lot lot = lotAt(p);
                    Shop s = lot == null || lot.shop() == null ? null : plugin.playerShops().store().shop(lot.shop());
                    if (s == null) {
                        Msg.error(p, "There's no shop here.");
                    } else {
                        plugin.shopGui().open(p, s, 0);
                    }
                }
                case "preview" -> {
                    Shop s = myShop(p);
                    if (s != null) {
                        plugin.shopGui().open(p, s, 0);
                    }
                }
                default -> help(p);
            }
        } catch (TreasuryStore.StorageException e) {
            Msg.error(p, "Database error; see console.");
        }
        return true;
    }

    private static void help(Player p) {
        Msg.header(p, "Your shop (/pintshop):");
        Msg.info(p, " info | buylot | release        - lots (stand in one)");
        Msg.info(p, " chest [remove]                 - look at a chest/barrel in your lot");
        Msg.info(p, " sell <price> [amount]          - hold the item; price is for that many");
        Msg.info(p, " listings | unlist <#> | price <#> <price>");
        Msg.info(p, " open | close | name <text> | preview");
        Msg.info(p, " hire [name] | fire             - a clerk keeps the shop open while you're away");
        Msg.info(p, " collect [amount] | stats [days] | transfer <player> | accept | escrow [claim] | visit");
    }

    private static void say(Player p, PlayerShopService.Result r) {
        if (r.message() == null || r.message().isEmpty()) {
            return;
        }
        if (r.ok()) {
            Msg.ok(p, r.message());
        } else {
            Msg.error(p, r.message());
        }
    }

    /** The lot the player is standing in, or null. */
    Lot lotAt(Player p) throws TreasuryStore.StorageException {
        WorldGuardBridge wg = plugin.worldGuard();
        if (wg == null) {
            return null;
        }
        Set<String> here = wg.regionIdsAt(p.getLocation());
        String world = p.getWorld().getName();
        for (Lot l : plugin.playerShops().store().lots()) {
            if (l.region() != null && world.equals(l.world()) && here.contains(l.region())) {
                return l;
            }
        }
        return null;
    }

    /** The player's shop: the one whose lot they're standing in, or their only one. Messages if none. */
    Shop myShop(Player p) throws TreasuryStore.StorageException {
        String uuid = p.getUniqueId().toString();
        List<Shop> mine = plugin.playerShops().store().shops(false).stream().filter(s -> s.owner().equals(uuid)).toList();
        if (mine.isEmpty()) {
            Msg.error(p, "You don't own a shop. Stand in a lot for sale and use /pintshop buylot.");
            return null;
        }
        Lot here = lotAt(p);
        if (here != null) {
            for (Shop s : mine) {
                if (s.lot().equals(here.id())) {
                    return s;
                }
            }
        }
        if (mine.size() == 1) {
            return mine.get(0);
        }
        Msg.error(p, "You own several shops: stand in the one you mean.");
        return null;
    }

    private void info(Player p) throws TreasuryStore.StorageException {
        Lot lot = lotAt(p);
        if (lot == null) {
            Msg.error(p, "You're not standing in a shop lot.");
            return;
        }
        Msg.header(p, "Lot " + lot.id() + " (" + lot.town() + ")");
        if (lot.status() == PlayerShopStore.LotStatus.FOR_SALE) {
            Msg.line(p, "For sale:", plugin.config().money(lot.price()) + ", rent " + plugin.config().money(lot.rent())
                    + " every " + plugin.config().tax().property().periodDays() + " day(s)");
            long fee = plugin.config().tax().licence().fee(lot.town());
            Msg.line(p, "Up front:", plugin.config().money(plugin.playerShops().upfront(lot)) + " (price + first rent"
                    + (fee > 0 ? " + licence " + Money.format(fee) : "") + "). /pintshop buylot");
            return;
        }
        Shop s = lot.shop() == null ? null : plugin.playerShops().store().shop(lot.shop());
        Msg.line(p, "Shop:", s == null ? "?" : s.name() + " by " + s.ownerName());
        if (s != null && s.owner().equals(p.getUniqueId().toString())) {
            Msg.line(p, "Till:", plugin.config().money(plugin.treasury().accountBalance(s.till()).orElse(0)));
            Msg.line(p, "Rent paid until:", lot.rentPaidUntil() == 0 ? "-" : plugin.clock().format(lot.rentPaidUntil()));
            if (s.licencePaidUntil() > 0) {
                Msg.line(p, "Licence paid until:", plugin.clock().format(s.licencePaidUntil()));
            }
            Msg.line(p, "Containers:", plugin.shopContainers().count(s.id()) + ", clerk: " + (s.npcId() >= 0
                    ? (plugin.playerShops().clerkCurrent(s) ? "paid" : "UNPAID") : "none"));
            String closed = plugin.playerShops().closedReason(s);
            Msg.line(p, "Status:", closed == null ? "trading" : closed);
        }
    }

    private void chest(Player p, boolean remove) throws TreasuryStore.StorageException {
        Shop s = myShop(p);
        if (s == null) {
            return;
        }
        Block b = p.getTargetBlockExact(5);
        if (b == null || !ContainerIndex.ALLOWED.contains(b.getType())) {
            Msg.error(p, "Look at a chest, trapped chest or barrel (within 5 blocks).");
            return;
        }
        if (remove) {
            if (!s.id().equals(plugin.shopContainers().shopAt(b))) {
                Msg.error(p, "That isn't one of your shop's containers.");
                return;
            }
            plugin.shopContainers().unregister(b);
            Msg.ok(p, "Removed from your shop.");
            return;
        }
        Lot lot = plugin.playerShops().store().lot(s.lot());
        WorldGuardBridge wg = plugin.worldGuard();
        for (Block part : ContainerIndex.halves(b)) {
            if (wg == null || lot == null || !part.getWorld().getName().equals(lot.world())
                    || !wg.regionIdsAt(part.getLocation()).contains(lot.region())) {
                Msg.error(p, "The container must be inside your lot.");
                return;
            }
        }
        if (!plugin.shopContainers().register(s.id(), b)) {
            Msg.error(p, "That container already belongs to a shop.");
            return;
        }
        Msg.ok(p, "Added to your shop. Customers who click it see your shop; only you can open it.");
    }

    private void sell(Player p, String[] args) throws TreasuryStore.StorageException {
        Shop s = myShop(p);
        if (s == null) {
            return;
        }
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) {
            Msg.error(p, "Hold the item you want to sell.");
            return;
        }
        if (plugin.tokens() != null && plugin.tokens().isToken(hand)) {
            Msg.error(p, "Exchange tokens are traded at exchange booths, not shops.");
            return;
        }
        if (args.length < 1) {
            Msg.error(p, "Usage: /pintshop sell <price> [amount]  (price is for that many)");
            return;
        }
        long price = Money.parse(args[0]);
        int unit = args.length > 1 ? parseInt(args[1], -1) : 1;
        if (price <= 0 || unit <= 0 || unit > 64 * 36) {
            Msg.error(p, "Price must be above 0 and amount between 1 and 2304.");
            return;
        }
        say(p, plugin.playerShops().addListing(s, ShopItems.serialize(hand), hand.getType().name(), ShopItems.custom(hand), unit, price));
    }

    private void listings(Player p) throws TreasuryStore.StorageException {
        Shop s = myShop(p);
        if (s == null) {
            return;
        }
        var all = plugin.playerShops().store().listings(s.id());
        if (all.isEmpty()) {
            Msg.info(p, "Nothing listed. Hold an item and /pintshop sell <price> [amount].");
            return;
        }
        var stock = plugin.shopItems().stock(plugin.shopContainers().inventories(s.id(), false));
        Msg.header(p, s.name() + " - listings:");
        for (var l : all) {
            Msg.line(p, "#" + l.id(), l.unit() + " x " + l.material().toLowerCase(Locale.ROOT).replace('_', ' ')
                    + (l.custom() ? " (custom)" : "") + " for " + Money.format(l.price()) + " - stock " + stock.count(l));
        }
    }

    private void unlist(Player p, String[] args) throws TreasuryStore.StorageException {
        Shop s = myShop(p);
        if (s == null || args.length < 1) {
            return;
        }
        long id = parseInt(args[0].replace("#", ""), -1);
        if (plugin.playerShops().store().removeListing(s.id(), id)) {
            plugin.shopItems().forget(id);
            Msg.ok(p, "Listing #" + id + " removed.");
        } else {
            Msg.error(p, "No listing #" + id + ".");
        }
    }

    private void price(Player p, String[] args) throws TreasuryStore.StorageException {
        Shop s = myShop(p);
        if (s == null || args.length < 2) {
            if (s != null) {
                Msg.error(p, "Usage: /pintshop price <#> <price>");
            }
            return;
        }
        say(p, plugin.playerShops().reprice(s, parseInt(args[0].replace("#", ""), -1), Money.parse(args[1])));
    }

    private void hire(Player p, String name) throws TreasuryStore.StorageException {
        Shop s = myShop(p);
        if (s == null) {
            return;
        }
        if (plugin.citizens() == null) {
            Msg.error(p, "Clerks need Citizens, which isn't installed.");
            return;
        }
        if (s.npcId() >= 0) {
            Msg.error(p, "You already have a clerk. /pintshop fire first.");
            return;
        }
        Lot here = lotAt(p);
        if (here == null || !here.id().equals(s.lot())) {
            Msg.error(p, "Stand in your lot where the clerk should work.");
            return;
        }
        PlayerShopService.Result charged = plugin.playerShops().chargeClerk(s);
        if (!charged.ok()) {
            say(p, charged);
            return;
        }
        int npc = plugin.citizens().spawnClerk(name.length() > 16 ? name.substring(0, 16) : name, p.getLocation());
        var ps = plugin.config().playerShops();
        plugin.wages().put(new WageEntry(npc, Payer.player(p.getUniqueId(), p.getName()), s.town(), ps.clerkWage(),
                ps.clerkIntervalMinutes()));
        plugin.store().setWageLastSettled(npc, System.currentTimeMillis());
        plugin.playerShops().setClerk(s, npc);
        plugin.getLogger().info("[PShop] CLERK hired at " + s.id() + " (NPC " + npc + ") by " + p.getName());
        Msg.ok(p, "Hired " + name + " (NPC " + npc + "). Wage " + plugin.config().money(ps.clerkWage()) + " every "
                + ps.clerkIntervalMinutes() + " minutes from your wallet, to " + s.town() + ". The shop now trades while you're away.");
    }

    private void stats(Player p, int days) throws TreasuryStore.StorageException {
        Shop s = myShop(p);
        if (s == null) {
            return;
        }
        var t = plugin.playerShops().totals(s, Math.max(1, Math.min(days, 365)));
        long net = t.revenue() - t.tax() - t.wages() - t.rent() - t.licence();
        Msg.header(p, s.name() + " - last " + days + " day(s):");
        Msg.line(p, "Sales:", t.sales() + ", revenue " + plugin.config().money(t.revenue()));
        Msg.line(p, "Costs:", "tax " + Money.format(t.tax()) + ", wages " + Money.format(t.wages()) + ", rent "
                + Money.format(t.rent()) + ", licence " + Money.format(t.licence()));
        Msg.line(p, "Net:", plugin.config().money(net));
        Msg.line(p, "In till:", plugin.config().money(plugin.treasury().accountBalance(s.till()).orElse(0)));
    }

    private void escrow(Player p, boolean claim) throws TreasuryStore.StorageException {
        var rows = plugin.playerShops().store().escrow(p.getUniqueId().toString());
        long cash = plugin.playerShops().claimCash(p);
        if (cash > 0) {
            Msg.ok(p, "Paid you " + plugin.config().money(cash) + " held from a closed shop.");
        }
        if (rows.isEmpty()) {
            if (cash == 0) {
                Msg.info(p, "Nothing is held for you.");
            }
            return;
        }
        if (!claim) {
            Msg.header(p, rows.size() + " stack(s) held for you from closed shops. /pintshop escrow claim to take them.");
            return;
        }
        int given = 0;
        for (var e : rows) {
            ItemStack it = ItemStack.deserializeBytes(e.item());
            if (p.getInventory().firstEmpty() < 0) {
                break;
            }
            if (plugin.playerShops().store().removeEscrow(e.id())) {
                p.getInventory().addItem(it).values().forEach(o -> p.getWorld().dropItemNaturally(p.getLocation(), o));
                given++;
            }
        }
        Msg.ok(p, "Gave you " + given + " stack(s)" + (given < rows.size() ? "; make room for the other "
                + (rows.size() - given) + "." : "."));
    }

    private static int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return Msg.filter(SUBS.stream(), args[0]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("transfer")) {
            return Msg.filter(Bukkit.getOnlinePlayers().stream().map(Player::getName), args[1]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("escrow")) {
            return Msg.filter(Stream.of("claim"), args[1]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("chest")) {
            return Msg.filter(Stream.of("remove"), args[1]);
        }
        return List.of();
    }
}
