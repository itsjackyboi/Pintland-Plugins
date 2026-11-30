package com.pintland.econ.command;

import com.pintland.econ.PintEconPlugin;
import com.pintland.econ.exchange.Booth;
import com.pintland.econ.exchange.ExchangeService;
import com.pintland.econ.exchange.ExchangeService.Outcome;
import com.pintland.econ.exchange.Medium;
import com.pintland.econ.exchange.PlayerHands;
import com.pintland.econ.money.Money;
import org.bukkit.GameMode;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Player-facing currency exchange, used at a booth (stand in its region or click its NPC):
 * <pre>
 *   /exchange                         rates and limits at this booth
 *   /exchange buy  &lt;medium&gt; &lt;qty&gt;     pay Duckets, receive the medium
 *   /exchange sell &lt;medium&gt; &lt;qty|all&gt; hand in the medium, receive Duckets
 * </pre>
 * Denizen can run these as the player, or call /pintecon exchange trade from the console.
 */
public final class ExchangeCommand implements TabExecutor {

    private final PintEconPlugin plugin;

    public ExchangeCommand(PintEconPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            Msg.error(sender, "Players only. From the console use /pintecon exchange trade <player> <booth> buy|sell <medium> <qty>.");
            return true;
        }
        if (!plugin.config().exchange().enabled()) {
            Msg.error(sender, "Currency exchange is closed.");
            return true;
        }
        Booth booth = plugin.boothLocator().at(player);
        if (booth == null) {
            Msg.error(player, "You need to be at an exchange booth: stand at the counter or talk to the clerk.");
            return true;
        }
        String sub = args.length == 0 ? "rates" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "buy", "sell" -> {
                if (args.length < 3) {
                    Msg.error(player, "Usage: /" + label + " " + sub + " <medium> <amount" + (sub.equals("sell") ? "|all" : "") + ">");
                    return true;
                }
                trade(player, player, booth, sub.equals("buy"), args[1], args[2]);
            }
            default -> showBooth(player, booth);
        }
        return true;
    }

    /** Rates, stock and today's allowance at a booth. Also shown when a player clicks the booth NPC. */
    public void showBooth(Player player, Booth booth) {
        ExchangeService fx = plugin.exchange();
        Msg.header(player, (booth.blackMarket() ? "Black market" : "Exchange") + " - " + pretty(booth.name()));
        if (!fx.isOpen(booth)) {
            Msg.error(player, " Nobody's here. Come back later.");
            return;
        }
        var stock = fx.stock(booth);
        int shown = 0;
        for (Medium m : plugin.config().exchange().media().values()) {
            if (!booth.trades(m.id())) {
                continue;
            }
            var r = fx.rate(booth, m);
            if (r == null) {
                continue;
            }
            shown++;
            Msg.line(player, m.plainName() + " (" + m.id() + "):", "buy " + Money.format(r.buyUnit()) + "  sell "
                    + Money.format(r.sellUnit()) + "  stock " + stock.getOrDefault(m.id(), 0L));
        }
        if (shown == 0) {
            Msg.info(player, " This booth isn't trading anything right now.");
            return;
        }
        Msg.info(player, " Today you can still trade " + plugin.config().money(fx.dailyLeft(player, booth)) + " here (max "
                + plugin.config().money(plugin.config().exchange().perTradeMax()) + " per trade).");
        Msg.info(player, " /exchange buy <medium> <amount>   /exchange sell <medium> <amount|all>");
    }

    /**
     * Runs one trade for {@code player}; messages go to {@code feedback} too when staff/console ran it.
     * Main thread only.
     */
    void trade(Player player, CommandSender feedback, Booth booth, boolean buy, String mediumArg, String qtyArg) {
        Medium medium = plugin.config().exchange().medium(mediumArg);
        if (medium == null) {
            tell(player, feedback, false, "There's no currency called '" + mediumArg + "'. Try "
                    + plugin.config().exchange().media().keySet() + ".");
            return;
        }
        if (plugin.config().exchange().refuseCreative() && player.getGameMode() == GameMode.CREATIVE) {
            tell(player, feedback, false, "The exchange won't deal with you in creative mode.");
            return;
        }
        PlayerHands hands = new PlayerHands(player, plugin.tokens());
        int qty;
        if (!buy && qtyArg.equalsIgnoreCase("all")) {
            qty = hands.count(medium);
        } else {
            try {
                qty = Integer.parseInt(qtyArg);
            } catch (NumberFormatException e) {
                qty = -1;
            }
        }
        if (qty <= 0) {
            tell(player, feedback, false, qtyArg.equalsIgnoreCase("all") ? "You have no " + medium.plainName() + "."
                    : "'" + qtyArg + "' isn't an amount.");
            return;
        }
        ExchangeService fx = plugin.exchange();
        Outcome o = buy ? fx.buy(player, hands, booth, medium.id(), qty) : fx.sell(player, hands, booth, medium.id(), qty);
        if (!o.ok()) {
            tell(player, feedback, false, refusal(o, player, booth, medium));
            return;
        }
        var q = o.quote();
        if (o.confiscated()) {
            tell(player, feedback, false, "The watch raids the stall! Your " + (buy ? plugin.config().money(q.cash())
                    : qty + " " + medium.plainName()) + " " + (buy ? "is" : "are") + " confiscated.");
            return;
        }
        tell(player, feedback, true, (buy ? "Bought " : "Sold ") + qty + " " + medium.plainName() + " for "
                + plugin.config().money(q.cash()) + (q.tax() > 0 ? " (incl. " + Money.format(q.tax()) + " tax)" : "") + ".");
    }

    private String refusal(Outcome o, Player player, Booth booth, Medium m) {
        var q = o.quote();
        return switch (o.refusal()) {
            case DISABLED -> "Currency exchange is closed.";
            case CLOSED -> "Nobody's at the " + pretty(booth.name()) + " right now.";
            case UNKNOWN_MEDIUM -> "There's no such currency.";
            case NOT_TRADED_HERE, NO_RATE -> "This booth doesn't trade " + m.plainName() + ".";
            case BAD_AMOUNT -> "That isn't an amount.";
            case OVER_TRADE_LIMIT -> "That's too big a trade; the limit is "
                    + plugin.config().money(plugin.config().exchange().perTradeMax()) + " at a time.";
            case OVER_DAILY_LIMIT -> "You've hit today's limit here. You can still trade "
                    + plugin.config().money(plugin.exchange().dailyLeft(player, booth)) + ".";
            case OUT_OF_STOCK -> "The booth hasn't got that many " + m.plainName() + " (it has "
                    + plugin.exchange().stock(booth).getOrDefault(m.id(), 0L) + ").";
            case BOOTH_FULL -> "The booth can't take any more " + m.plainName() + " right now.";
            case BOOTH_CANT_PAY -> "The booth can't afford to buy that right now.";
            case PLAYER_CANT_PAY -> "You can't afford that: it costs " + plugin.config().money(q == null ? 0 : q.cash()) + ".";
            case NOT_ENOUGH_ITEMS -> "You don't have that many " + m.plainName() + ".";
            case NO_ROOM -> "You haven't got room for that many.";
            case ERROR -> "Something went wrong; nothing was traded.";
        };
    }

    private static void tell(Player player, CommandSender feedback, boolean ok, String message) {
        if (ok) {
            Msg.ok(player, message);
        } else {
            Msg.error(player, message);
        }
        if (feedback != player) {
            Msg.info(feedback, "[" + player.getName() + "] " + message);
        }
    }

    static String pretty(String id) {
        StringBuilder sb = new StringBuilder();
        for (String w : id.split("_")) {
            if (!w.isEmpty()) {
                sb.append(sb.length() > 0 ? " " : "").append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
            }
        }
        return sb.toString();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return Msg.filter(Stream.of("buy", "sell", "rates"), args[0]);
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("buy") || args[0].equalsIgnoreCase("sell"))) {
            return Msg.filter(plugin.config().exchange().media().keySet().stream(), args[1]);
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("sell")) {
            return Msg.filter(Stream.of("all", "1", "16", "64"), args[2]);
        }
        return List.of();
    }
}
