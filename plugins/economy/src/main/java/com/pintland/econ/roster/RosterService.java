package com.pintland.econ.roster;

import com.pintland.econ.PintEconPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Owns the loaded town rosters and everything derived from them: section -> town
 * (for tax), NPC -> section (for shopkeepers), shopkeeper sessions, and pushing
 * rosters into EconomyShopGUI's files.
 */
public final class RosterService {

    private final PintEconPlugin plugin;
    private final File folder;
    private Map<String, RosterShop> shops = Map.of();
    private Map<Integer, String> npcSections = Map.of();
    /** player -> the shop they last opened from a shopkeeper, and where. */
    private final Map<UUID, Session> sessions = new HashMap<>();

    private record Session(String section, Location where) {
    }

    public RosterService(PintEconPlugin plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "rosters");
    }

    // ---- loading --------------------------------------------------------------------

    public void load() {
        if (!folder.exists() && folder.mkdirs()) {
            copyExample();
        }
        Set<String> reserved = plugin.config().roster().disableSections().stream()
                .map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        RosterLoader loader = new RosterLoader(plugin.getLogger(), plugin.treasury()::isTown,
                m -> Material.matchMaterial(m) != null, reserved);
        shops = Collections.unmodifiableMap(loader.loadAll(folder));

        Map<Integer, String> npcs = new HashMap<>();
        for (RosterShop shop : shops.values()) {
            for (int id : shop.npcs()) {
                String prev = npcs.putIfAbsent(id, shop.section());
                if (prev != null) {
                    plugin.getLogger().warning("[Roster] NPC " + id + " is listed as shopkeeper for both " + prev
                            + " and " + shop.section() + "; it opens " + prev + ".");
                } else if (plugin.citizens() != null && !plugin.citizens().exists(id)) {
                    plugin.getLogger().warning("[Roster] Shopkeeper NPC " + id + " (" + shop.section()
                            + ") doesn't exist in Citizens.");
                }
            }
            if (shop.npcs().isEmpty() && plugin.config().roster().hideSections()) {
                plugin.getLogger().warning("[Roster] " + shop.section() + " is hidden from /shop and has no 'npc:' "
                        + "shopkeeper, so players can't reach it.");
            }
        }
        npcSections = Collections.unmodifiableMap(npcs);
        sessions.clear();

        var tax = plugin.config().tax();
        var pricing = plugin.config().pricing();
        boolean fixed = plugin.fixedSupply();
        var loops = ArbitrageCheck.scan(shops.values(), town -> tax.enabled() ? tax.rateFor(town) : 0,
                pricing.enabled() ? pricing.maxDrift() : 0, fixed);
        for (ArbitrageCheck.Finding f : loops) {
            if (f.bounded()) {
                // Built-in, bounded arbitrage: savvy traders profit from the selling town's real money.
                plugin.getLogger().info("[Roster] Arbitrage route " + f);
            } else {
                plugin.getLogger().warning("[Roster] ARBITRAGE " + f
                        + ". Lower the sell price, raise the buy price, or add stock / sell-limit.");
            }
        }
        if (!fixed && !loops.isEmpty() && esgui() != null && !isPremium(esgui())) {
            plugin.getLogger().warning("[Roster] Free EconomyShopGUI ignores stock and sell-limit, so every loop above is unlimited.");
        }
    }

    /** Used when rosters are turned off: no shops, no shopkeepers, tax falls back to section-towns. */
    public void clear() {
        shops = Map.of();
        npcSections = Map.of();
        sessions.clear();
    }

    private void copyExample() {
        try (InputStream in = plugin.getResource("rosters/_example.yml")) {
            if (in != null) {
                Files.copy(in, new File(folder, "_example.yml").toPath());
            }
        } catch (IOException e) {
            plugin.getLogger().warning("[Roster] Could not write rosters/_example.yml: " + e.getMessage());
        }
    }

    public Collection<RosterShop> shops() {
        return shops.values();
    }

    public List<RosterShop> shopsOf(String town) {
        return shops.values().stream().filter(s -> s.town().equals(town)).toList();
    }

    /** Town that owns an ESGUI section: rosters first, then tax.section-towns. Null = untaxed. */
    public String townForSection(String section) {
        if (section == null) {
            return null;
        }
        String id = section.toLowerCase(Locale.ROOT);
        RosterShop shop = shops.get(id);
        if (shop != null) {
            return shop.town();
        }
        String mapped = plugin.config().tax().sectionTowns().get(id);
        return mapped != null && plugin.treasury().isTown(mapped) ? mapped : null;
    }

    /** The roster shop for an ESGUI section, or null. */
    public RosterShop shop(String section) {
        return section == null ? null : shops.get(section.toLowerCase(Locale.ROOT));
    }

    public boolean isRosterSection(String section) {
        return section != null && shops.containsKey(section.toLowerCase(Locale.ROOT));
    }

    public String sectionForNpc(int npcId) {
        return npcSections.get(npcId);
    }

    public Map<Integer, String> npcSections() {
        return npcSections;
    }

    // ---- shopkeepers ----------------------------------------------------------------

    /** Opens a roster section for a player through ESGUI's console command and starts a session. */
    public void openFromShopkeeper(Player player, String section) {
        sessions.put(player.getUniqueId(), new Session(section, player.getLocation()));
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "shop " + section + " " + player.getName());
        plugin.debug("[Roster] Opened " + section + " for " + player.getName() + " via shopkeeper.");
    }

    /**
     * Whether a player may trade in a roster section right now: they opened it from its
     * shopkeeper and haven't wandered off. Non-roster sections are always allowed.
     */
    public boolean mayTrade(Player player, String section) {
        if (!plugin.config().roster().requireShopkeeper() || !isRosterSection(section)
                || player.hasPermission("pintecon.shop.anywhere")) {
            return true;
        }
        Session s = sessions.get(player.getUniqueId());
        if (s == null || !s.section().equalsIgnoreCase(section)) {
            return false;
        }
        Location here = player.getLocation();
        double range = plugin.config().roster().shopkeeperRange();
        return here.getWorld().equals(s.where().getWorld()) && here.distanceSquared(s.where()) <= range * range;
    }

    public void forget(UUID player) {
        sessions.remove(player);
    }

    // ---- pushing --------------------------------------------------------------------

    /** The enabled ESGUI plugin (Premium preferred), or null. */
    public static Plugin esgui() {
        Plugin premium = Bukkit.getPluginManager().getPlugin("EconomyShopGUI-Premium");
        if (premium != null && premium.isEnabled()) {
            return premium;
        }
        Plugin free = Bukkit.getPluginManager().getPlugin("EconomyShopGUI");
        return free != null && free.isEnabled() ? free : null;
    }

    public static boolean isPremium(Plugin esgui) {
        return esgui != null && esgui.getName().equals("EconomyShopGUI-Premium");
    }

    /**
     * Pushes one town's shops, or all when {@code town} is null (which also retires
     * dropped sections and disables vanilla ones). Reloads ESGUI if anything changed.
     * Returns a one-line summary, or an error message.
     */
    public String push(String town) {
        Plugin esgui = esgui();
        if (esgui == null) {
            plugin.getLogger().warning("[Roster] EconomyShopGUI isn't enabled; nothing pushed.");
            return "EconomyShopGUI isn't enabled; nothing pushed.";
        }
        if (!isPremium(esgui) && shops.values().stream().flatMap(s -> s.items().stream())
                .anyMatch(i -> i.stock() != null || i.sellLimit() != null)) {
            plugin.getLogger().warning("[Roster] Using FREE EconomyShopGUI: stock/restock/sell-limit keys are written "
                    + "but only EconomyShopGUI-Premium enforces them.");
        }
        Collection<RosterShop> target = town == null ? shops.values() : shopsOf(town);
        EsguiShopWriter writer = new EsguiShopWriter(esgui.getDataFolder(), plugin.getLogger());
        Map<String, Map<String, Double>> factors = Map.of();
        if (plugin.config().pricing().enabled()) {
            try {
                factors = plugin.store().priceFactors();
            } catch (com.pintland.econ.treasury.TreasuryStore.StorageException e) {
                plugin.getLogger().warning("[Roster] Could not read price factors; pushing base prices.");
            }
        }
        final Map<String, Map<String, Double>> drift = factors;
        // Effective factor = drift x price modifiers (PriceComposer); the same factor scales buy AND sell.
        EsguiShopWriter.RenderContext ctx = new EsguiShopWriter.RenderContext(
                (t, m) -> effective(t, m, drift.getOrDefault(t, Map.of()).getOrDefault(m, 1.0)),
                plugin.prosperity() == null ? Map.of() : plugin.prosperity().bands());
        EsguiShopWriter.Result r = writer.push(target, town == null, plugin.config().roster().hideSections(),
                shops.keySet(), town == null ? plugin.config().roster().disableSections() : List.of(), ctx);

        String summary = "Pushed " + (town == null ? "all towns" : town) + " to " + esgui.getName() + ": "
                + r.written() + " written, " + r.unchanged() + " unchanged"
                + (r.retired() > 0 ? ", " + r.retired() + " retired" : "")
                + (r.disabledVanilla() > 0 ? ", " + r.disabledVanilla() + " vanilla disabled" : "")
                + (r.refused().isEmpty() ? "" : ", REFUSED " + r.refused());
        plugin.getLogger().info("[Roster] " + summary);
        if (r.changed()) {
            String cmd = plugin.config().roster().reloadCommand();
            plugin.getLogger().info("[Roster] Running '" + cmd + "' so EconomyShopGUI picks up the changes.");
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
            summary += ". ESGUI reloaded.";
        } else {
            summary += ". No changes, ESGUI not reloaded.";
        }
        return summary;
    }

    private double effective(String town, String material, double drift) {
        return plugin.modifiers() == null ? drift : plugin.modifiers().effective(town, material, drift);
    }

    /** "town|MATERIAL" -> effective price factor (drift x modifiers) for every roster item. */
    public Map<String, Double> effectiveFactors() {
        Map<String, Map<String, Double>> drift = Map.of();
        try {
            if (plugin.config().pricing().enabled()) {
                drift = plugin.store().priceFactors();
            }
        } catch (com.pintland.econ.treasury.TreasuryStore.StorageException e) {
            plugin.getLogger().warning("[Roster] Could not read drift factors: " + e.getMessage());
        }
        Map<String, Double> out = new LinkedHashMap<>();
        for (RosterShop s : shops.values()) {
            for (RosterItem i : s.items()) {
                double d = drift.getOrDefault(s.town(), Map.of()).getOrDefault(i.material(), 1.0);
                out.put(s.town() + "|" + i.material(), effective(s.town(), i.material(), d));
            }
        }
        return out;
    }

    /** The rosters at today's effective prices (base x drift x modifiers). */
    public List<RosterShop> effectiveShops() {
        Map<String, Double> f = effectiveFactors();
        List<RosterShop> out = new java.util.ArrayList<>();
        for (RosterShop s : shops.values()) {
            List<RosterItem> items = new java.util.ArrayList<>();
            for (RosterItem i : s.items()) {
                double k = f.getOrDefault(s.town() + "|" + i.material(), 1.0);
                items.add(i.withPrices(i.buy() < 0 ? -1 : i.buy() * k, i.sell() < 0 ? -1 : i.sell() * k));
            }
            out.add(new RosterShop(s.town(), s.section(), s.title(), s.icon(), s.npcs(), s.rows(), items, s.till(),
                    s.volatility()));
        }
        return out;
    }

    private Set<String> knownRoutes = new java.util.HashSet<>();

    /**
     * Re-runs the arbitrage scan on EFFECTIVE prices (after drift and modifiers) and logs routes
     * that weren't there last time, in the same "[Roster] Arbitrage route" format as at load.
     */
    public void logEffectiveArbitrage() {
        var tax = plugin.config().tax();
        var routes = ArbitrageCheck.scan(effectiveShops(), town -> tax.enabled() ? tax.rateFor(town) : 0,
                0, plugin.fixedSupply());
        Set<String> now = new java.util.HashSet<>();
        for (ArbitrageCheck.Finding f : routes) {
            String key = f.signature() + "|" + f.buyShop() + "|" + f.sellShop();
            now.add(key);
            if (!knownRoutes.contains(key)) {
                if (f.bounded()) {
                    plugin.getLogger().info("[Roster] Arbitrage route (new at current prices) " + f);
                } else {
                    plugin.getLogger().warning("[Roster] ARBITRAGE (new at current prices) " + f
                            + ". Lower the sell price, raise the buy price, or add stock / sell-limit.");
                }
            }
        }
        knownRoutes = now;
    }

    /** Town -> number of shops, for status lines. */
    public Map<String, Long> shopCounts() {
        Map<String, Long> out = new LinkedHashMap<>();
        shops.values().forEach(s -> out.merge(s.town(), 1L, Long::sum));
        return out;
    }
}
