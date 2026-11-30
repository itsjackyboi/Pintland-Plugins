package com.pintland.econ.tax;

import com.pintland.econ.PintEconPlugin;
import com.pintland.econ.money.Money;
import com.pintland.econ.roster.RosterService;
import com.pintland.econ.roster.RosterShop;
import com.pintland.econ.till.ShopTradeCoordinator;
import com.pintland.econ.till.ShopTradeCoordinator.Trade;
import me.gypopo.economyshopgui.api.EconomyShopGUIHook;
import me.gypopo.economyshopgui.api.events.PostTransactionEvent;
import me.gypopo.economyshopgui.api.events.PreTransactionEvent;
import me.gypopo.economyshopgui.objects.ShopItem;
import me.gypopo.economyshopgui.util.EcoType;
import me.gypopo.economyshopgui.util.EconomyType;
import me.gypopo.economyshopgui.util.Transaction;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Adapts EconomyShopGUI's transaction events (API 1.11, verified against the jar) to
 * {@link ShopTradeCoordinator}, which holds all the money logic (tills, tax, guard context):
 *
 *   PreTransactionEvent  HIGHEST: shopkeeper access check, then coordinator.pre(): may cancel
 *                        (no till / till can't pay) or setPrice() with tax.
 *   PreTransactionEvent  MONITOR: if anything cancelled the trade after us, forget it.
 *   PostTransactionEvent MONITOR: coordinator.post(): tax to the town, trade flow recorded.
 *
 * Registered only when ESGUI is enabled, so its classes are never loaded otherwise.
 */
public final class EsguiTaxListener implements Listener {

    private final PintEconPlugin plugin;
    /** The Trade built in Pre, reused in Post so both sides describe the same trade. */
    private final Map<UUID, Trade> open = new HashMap<>();

    public EsguiTaxListener(PintEconPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPre(PreTransactionEvent event) {
        Player player = event.getPlayer();
        ShopTradeCoordinator coordinator = plugin.trades();
        open.remove(player.getUniqueId());
        coordinator.cancelled(player.getUniqueId());
        if (event.isCancelled()) {
            return;
        }
        RosterService rosters = plugin.rosters();
        Map<ShopItem, Integer> items = itemsOf(event.getItems(), event.getShopItem(), event.getAmount());
        if (items.isEmpty() || rosters == null) {
            return;
        }

        // 1. Town goods can only be traded at the town's shopkeeper.
        for (ShopItem item : items.keySet()) {
            if (!rosters.mayTrade(player, item.section)) {
                deny(event, player, "Town goods can only be traded with a shopkeeper in that town.",
                        "[Tax] BLOCKED " + player.getName() + " " + event.getTransactionType() + " in " + item.section
                                + ": not at that shop's shopkeeper.");
                return;
            }
        }

        // 2. Only Duckets (Vault) trades are handled; anything else is left alone.
        Map<EcoType, Double> prices = event.getPrices();
        if (prices != null && prices.size() > 1) {
            plugin.getLogger().info("[Tax] SKIP " + player.getName() + ": trade uses several currencies " + prices.keySet());
            return;
        }
        for (ShopItem item : items.keySet()) {
            if (item.getEcoType() != null && item.getEcoType().getType() != EconomyType.VAULT) {
                plugin.debug("[Tax] SKIP non-Vault currency " + item.getEcoType());
                return;
            }
        }

        // 3. One trade = one shop (one till). A sell-all spanning several shops must be split.
        Set<String> sections = new HashSet<>();
        items.keySet().forEach(i -> sections.add(i.section.toLowerCase()));
        if (plugin.treasury().fixedSupply() && sections.size() > 1) {
            deny(event, player, "Sell these at their own shops, one shop at a time.",
                    "[Till] BLOCKED " + player.getName() + ": one trade across shops " + sections);
            return;
        }
        String section = sections.size() == 1 ? sections.iterator().next() : null;
        RosterShop shop = section == null ? null : rosters.shop(section);

        boolean buy = Transaction.Mode.getFromType(event.getTransactionType()) == Transaction.Mode.BUY;
        Map<String, Double> weights = new LinkedHashMap<>();
        for (Map.Entry<ShopItem, Integer> e : items.entrySet()) {
            weights.merge(rosters.townForSection(e.getKey().section), weight(e.getKey(), e.getValue(), items.size()),
                    Double::sum);
        }
        Trade trade = new Trade(player.getUniqueId(), player.getName(), fingerprint(event.getTransactionType(), items),
                buy, event.getPrice(), event.getAmount(), shop == null ? null : shop.section(),
                shop == null ? rosters.townForSection(section) : shop.town(), material(items),
                shop == null ? "This shop" : shop.title().replaceAll("&[0-9a-fk-or]", ""), weights, describe(items, buy));

        ShopTradeCoordinator.PreDecision d = coordinator.pre(trade);
        if (d.cancelled()) {
            deny(event, player, d.cancelMessage(), null);
            return;
        }
        if (d.newPrice() != null) {
            event.setPrice(d.newPrice());
        }
        open.put(player.getUniqueId(), trade);
    }

    /** Another plugin may cancel after our HIGHEST handler; make sure nothing is settled for it. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreFinal(PreTransactionEvent event) {
        if (event.isCancelled()) {
            open.remove(event.getPlayer().getUniqueId());
            plugin.trades().cancelled(event.getPlayer().getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPost(PostTransactionEvent event) {
        Player player = event.getPlayer();
        Trade trade = open.remove(player.getUniqueId());
        if (trade == null) {
            return;
        }
        Transaction.Result result = event.getTransactionResult();
        boolean success = result == Transaction.Result.SUCCESS || result == Transaction.Result.SUCCESS_COMMANDS_EXECUTED;
        Map<ShopItem, Integer> items = itemsOf(event.getItems(), event.getShopItem(), event.getAmount());
        Trade seen = new Trade(trade.player(), trade.playerName(), fingerprint(event.getTransactionType(), items),
                trade.buy(), trade.price(), trade.amount(), trade.section(), trade.town(), trade.material(),
                trade.shopTitle(), trade.weightsByTown(), trade.what());
        ShopTradeCoordinator.PostResult r = plugin.trades().post(seen, success, event.getAmount(), event.getPrice());

        TaxEngine.Settlement s = r.settlement();
        switch (s.outcome()) {
            case NO_QUOTE, DEPOSIT -> {
            }
            case TRADE_FAILED -> plugin.debug("[Tax] Trade by " + player.getName() + " ended " + result + "; no tax.");
            default -> plugin.getLogger().warning("[Tax] NOT collected for " + player.getName() + " (" + s.what() + "): "
                    + s.outcome() + (s.detail().isEmpty() ? "" : " - " + s.detail()));
        }
        if (r.taxMoved().isEmpty()) {
            return;
        }
        StringJoiner told = new StringJoiner(", ");
        r.taxMoved().forEach((town, tax) -> {
            plugin.getLogger().info("[Tax] " + Money.plain(tax) + " -> " + town + " (" + s.what() + " by " + player.getName() + ")");
            var def = plugin.treasury().town(town);
            told.add(plugin.config().money(tax) + " " + (def != null ? def.displayName() : town));
        });
        if (plugin.config().tax().notifyPlayer()) {
            player.sendMessage(Component.text((s.buy() ? "Includes " : "Withheld: ") + told + " tax.", NamedTextColor.GRAY));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        open.remove(event.getPlayer().getUniqueId());
        plugin.trades().cancelled(event.getPlayer().getUniqueId());
    }

    // ---- helpers --------------------------------------------------------------------

    private void deny(PreTransactionEvent event, Player player, String message, String log) {
        event.setCancelled(true);
        plugin.trades().cancelled(player.getUniqueId());
        player.sendMessage(Component.text(message, NamedTextColor.RED));
        if (log != null) {
            plugin.getLogger().info(log);
        }
    }

    private static Map<ShopItem, Integer> itemsOf(Map<ShopItem, Integer> many, ShopItem one, int amount) {
        if (many != null && !many.isEmpty()) {
            return many;
        }
        Map<ShopItem, Integer> single = new HashMap<>();
        if (one != null) {
            single.put(one, amount);
        }
        return single;
    }

    /** Identifies a trade by type and the exact shop items (not amounts, which may shrink on completion). */
    private static String fingerprint(Transaction.Type type, Map<ShopItem, Integer> items) {
        TreeSet<String> ids = new TreeSet<>();
        items.keySet().forEach(i -> ids.add(i.section + "/" + i.itemLoc));
        return type + ":" + ids;
    }

    private static String material(Map<ShopItem, Integer> items) {
        if (items.size() != 1) {
            return "MIXED";
        }
        ShopItem i = items.keySet().iterator().next();
        return i.getItemToGive() != null ? i.getItemToGive().getType().name() : "?";
    }

    /**
     * Share of the trade belonging to this item. For a single item it's the whole trade;
     * for multi-item sells it's unit sell price x amount, falling back to amount.
     */
    private static double weight(ShopItem item, int amount, int itemCount) {
        if (itemCount == 1) {
            return 1.0;
        }
        try {
            Double unit = EconomyShopGUIHook.getItemSellPrice(item, item.getItemToGive());
            if (unit != null && unit > 0) {
                return unit * amount;
            }
        } catch (RuntimeException ignored) {
            // fall through to amount weighting
        }
        return amount;
    }

    private static String describe(Map<ShopItem, Integer> items, boolean buy) {
        StringJoiner j = new StringJoiner(", ");
        int shown = 0;
        for (Map.Entry<ShopItem, Integer> e : items.entrySet()) {
            if (shown++ == 3) {
                j.add("+" + (items.size() - 3) + " more");
                break;
            }
            String mat = e.getKey().getItemToGive() != null ? e.getKey().getItemToGive().getType().name() : "?";
            j.add(e.getValue() + "x " + mat + " @ " + e.getKey().section);
        }
        return (buy ? "buy " : "sell ") + j;
    }
}
