package com.pintland.econ;

import com.pintland.econ.command.PintEconCommand;
import com.pintland.econ.config.PintEconConfig;
import com.pintland.econ.guard.CallerResolver;
import com.pintland.econ.guard.GuardedEconomy;
import com.pintland.econ.guard.PaymentContext;
import com.pintland.econ.guard.SupplyService;
import com.pintland.econ.health.AlertService;
import com.pintland.econ.health.HealthMonitor;
import com.pintland.econ.money.Money;
import com.pintland.econ.pricing.GlobalDrift;
import com.pintland.econ.pricing.PricingSettings;
import com.pintland.econ.roster.RosterService;
import com.pintland.econ.roster.RosterShop;
import com.pintland.econ.roster.ShopkeeperListener;
import com.pintland.econ.tax.EsguiTaxListener;
import com.pintland.econ.tax.TaxCalculator;
import com.pintland.econ.tax.TaxEngine;
import com.pintland.econ.till.ShopTradeCoordinator;
import com.pintland.econ.till.TillService;
import com.pintland.econ.toll.TollCooldowns;
import com.pintland.econ.toll.TollListener;
import com.pintland.econ.toll.TollRegistry;
import com.pintland.econ.toll.TollZone;
import com.pintland.econ.toll.WorldGuardBridge;
import com.pintland.econ.treasury.EconomyRecords;
import com.pintland.econ.treasury.LedgerType;
import com.pintland.econ.treasury.SqliteTreasuryStore;
import com.pintland.econ.treasury.TreasuryService;
import com.pintland.econ.treasury.TreasuryStore;
import com.pintland.econ.treasury.TxResult;
import com.pintland.econ.wage.CitizensBridge;
import com.pintland.econ.wage.WageEntry;
import com.pintland.econ.wage.WageRegistry;
import com.pintland.econ.wage.WageScheduler;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.ServicesManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.stream.Collectors;

/**
 * Startup happens in two stages.
 *
 * onEnable (PintEcon loads right after Vault/Essentials and BEFORE every other plugin that
 * uses Vault - see loadbefore in plugin.yml): config -> real Vault provider -> database ->
 * fixed money supply (genesis) -> treasury -> the Vault GUARD is registered in front of the
 * real provider, so every plugin that loads after us pays through it.
 *
 * ServerLoadEvent (every plugin is enabled): hook Citizens / WorldGuard / EconomyShopGUI,
 * open shop tills, push rosters and start the scheduled tasks.
 */
public final class PintEconPlugin extends JavaPlugin implements Listener {

    private PintEconConfig config;
    private com.pintland.econ.time.CalendarClock clock;
    private Economy rawEconomy;
    private GuardedEconomy guard;
    private CallerResolver callers;
    private final PaymentContext payments = new PaymentContext(Bukkit::getCurrentTick);
    private SqliteTreasuryStore store;
    private SupplyService supply;
    private TreasuryService treasury;
    private TaxEngine taxEngine;
    private ShopTradeCoordinator trades;
    private TillService tills;
    private AlertService alerts;
    private HealthMonitor health;
    private com.pintland.econ.prosperity.ProsperityService prosperity;
    private com.pintland.econ.modifier.ModifierRegistry modifiers;
    private WageRegistry wages;
    private TollRegistry tolls;
    private RosterService rosters;
    private final TollCooldowns tollCooldowns = new TollCooldowns();
    private com.pintland.econ.exchange.BoothRegistry booths;
    private com.pintland.econ.exchange.ExchangeService exchange;
    private com.pintland.econ.exchange.TokenFactory tokens;
    private com.pintland.econ.exchange.BoothLocator boothLocator;
    private com.pintland.econ.command.ExchangeCommand exchangeCommand;
    private com.pintland.econ.pshop.PlayerShopService playerShops;
    private com.pintland.econ.pshop.ContainerIndex shopContainers;
    private final com.pintland.econ.pshop.ShopItems shopItems = new com.pintland.econ.pshop.ShopItems();
    private com.pintland.econ.pshop.ShopGui shopGui;
    private com.pintland.econ.pshop.ShopWorld shopWorld;
    /** Always reads the CURRENT clock, which /pintecon reload replaces (time-zone may change). */
    private final com.pintland.econ.time.CalendarClock liveClock = new com.pintland.econ.time.CalendarClock() {
        @Override
        public long now() {
            return clock.now();
        }

        @Override
        public long dayIndex(long ts) {
            return clock.dayIndex(ts);
        }

        @Override
        public long startOfDay(long dayIndex) {
            return clock.startOfDay(dayIndex);
        }

        @Override
        public String format(long ts) {
            return clock.format(ts);
        }
    };

    private CitizensBridge citizens;
    private WorldGuardBridge worldGuard;
    private String citizensStatus = "waiting for server start";
    private String worldGuardStatus = "waiting for server start";
    private String esguiStatus = "waiting for server start";
    private String guardStatus = "off";
    private boolean serverLoaded;

    private final List<BukkitTask> tasks = new ArrayList<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        checkConfigSections();
        config = PintEconConfig.load(getConfig(), getLogger());
        clock = com.pintland.econ.time.CalendarClock.realTime(config.timeZone());

        rawEconomy = hookVault();
        if (rawEconomy == null) {
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        store = new SqliteTreasuryStore(getDataFolder().toPath().resolve(config.sqliteFile()));
        try {
            getDataFolder().mkdirs();
            store.open();
            getLogger().info("[Storage] SQLite database ready: " + config.sqliteFile());
        } catch (TreasuryStore.StorageException e) {
            getLogger().log(Level.SEVERE, "[Storage] " + e.getMessage() + ". PintEcon is disabling itself so no money "
                    + "moves without being recorded.", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        supply = new SupplyService(store, store, this::playersTotal, getLogger());
        treasury = new TreasuryService(store, rawEconomy, getLogger(), () -> config.towns(), this::fixedSupply);
        getServer().getServicesManager().register(TreasuryService.class, treasury, this, ServicePriority.Normal);
        startFixedSupplyIfConfigured();
        installGuard();

        taxEngine = new TaxEngine(town -> config.tax().rateFor(town), TaxCalculator::taxFor);
        trades = new ShopTradeCoordinator(treasury, taxEngine, payments, store, this::fixedSupply,
                () -> config.tax().enabled(), System::currentTimeMillis, getLogger());
        tills = new TillService(treasury, store, store, () -> config.supply().tillDefaults(), getLogger());
        alerts = new AlertService(this);
        prosperity = new com.pintland.econ.prosperity.ProsperityService(treasury, store, () -> config.prosperity(),
                clock, getLogger());
        modifiers = new com.pintland.econ.modifier.ModifierRegistry(store, () -> config.modifiers(),
                () -> config.categories(), clock, getLogger());
        health = new HealthMonitor(treasury, store, () -> config.health(), () -> rosters.shops(), tills::specFor,
                alerts, System::currentTimeMillis, getLogger());
        tokens = new com.pintland.econ.exchange.TokenFactory(this);
        booths = new com.pintland.econ.exchange.BoothRegistry(getDataFolder(), getLogger());
        exchange = new com.pintland.econ.exchange.ExchangeService(treasury, store, store, store, () -> config.exchange(),
                () -> booths.all(), (town, medium) -> com.pintland.econ.exchange.ExchangeService.fxFactor(town, medium,
                modifiers.all(), config.categories(), config.modifiers(), clock.now()),
                town -> config.tax().rateFor(town), TaxCalculator::taxFor, liveClock, alerts, new java.util.Random(),
                getLogger());
        boothLocator = new com.pintland.econ.exchange.BoothLocator(booths, () -> worldGuard,
                () -> config.exchange().useRadius());
        shopWorld = new com.pintland.econ.pshop.ShopWorld(this);
        shopContainers = new com.pintland.econ.pshop.ContainerIndex(store, getLogger());
        playerShops = new com.pintland.econ.pshop.PlayerShopService(treasury, store, store, store, () -> config.playerShops(),
                () -> config.tax(), TaxCalculator::taxFor, this::ambientPrice, Bukkit::getOfflinePlayer, liveClock, alerts,
                shopWorld, getLogger());
        shopGui = new com.pintland.econ.pshop.ShopGui(this);
        wages = new WageRegistry(getDataFolder(), getLogger());
        tolls = new TollRegistry(getDataFolder(), getLogger());
        rosters = new RosterService(this);
        getServer().getServicesManager().register(com.pintland.econ.api.PintEconAPI.class,
                new com.pintland.econ.api.PintEconAPIImpl(this), this, ServicePriority.Normal);

        PintEconCommand command = new PintEconCommand(this);
        PluginCommand cmd = getCommand("pintecon");
        if (cmd != null) {
            cmd.setExecutor(command);
            cmd.setTabCompleter(command);
        }
        exchangeCommand = new com.pintland.econ.command.ExchangeCommand(this);
        PluginCommand fx = getCommand("exchange");
        if (fx != null) {
            fx.setExecutor(exchangeCommand);
            fx.setTabCompleter(exchangeCommand);
        }
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(new com.pintland.econ.exchange.TokenGuard(tokens), this);
        com.pintland.econ.command.PintShopCommand pintShop = new com.pintland.econ.command.PintShopCommand(this);
        PluginCommand ps = getCommand("pintshop");
        if (ps != null) {
            ps.setExecutor(pintShop);
            ps.setTabCompleter(pintShop);
        }
        getServer().getPluginManager().registerEvents(shopGui, this);
        getServer().getPluginManager().registerEvents(new com.pintland.econ.pshop.ContainerGuard(this), this);

        loadData();
        getLogger().info("PintEcon " + getPluginMeta().getVersion() + " enabled; finishing setup once the server has started.");
    }

    @Override
    public void onDisable() {
        cancelTasks();
        ServicesManager sm = getServer().getServicesManager();
        sm.unregisterAll(this);
        if (store != null) {
            store.close();
        }
    }

    /** Second stage: every plugin is enabled now. */
    @EventHandler
    public void onServerLoad(ServerLoadEvent event) {
        if (serverLoaded) {
            return;
        }
        serverLoaded = true;
        callers.refresh(getServer().getPluginManager().getPlugins());
        reportGuard();
        hookCitizens();
        hookWorldGuard();
        if (worldGuard != null) {
            getServer().getPluginManager().registerEvents(new TollListener(this, worldGuard, tollCooldowns), this);
        }
        hookEsgui();
        if (citizens != null) {
            getServer().getPluginManager().registerEvents(new com.pintland.econ.exchange.BoothNpcListener(this), this);
            getServer().getPluginManager().registerEvents(new com.pintland.econ.pshop.ClerkListener(this), this);
            getServer().getPluginManager().registerEvents(new ShopkeeperListener(this), this);
            rosters.load(); // re-check shopkeeper NPC ids now that Citizens is up
        }
        afterRostersLoaded();
        startTasks();
        getLogger().info("PintEcon is fully running.");
    }

    /** Re-reads config.yml, wages.yml, tolls.yml and rosters; restarts tasks. Main thread only. */
    public void reload() {
        String oldDb = config.sqliteFile();
        reloadConfig();
        config = PintEconConfig.load(getConfig(), getLogger());
        clock = com.pintland.econ.time.CalendarClock.realTime(config.timeZone());
        if (!oldDb.equals(config.sqliteFile())) {
            getLogger().warning("[Config] storage.sqlite-file changed; this only takes effect after a restart.");
        }
        startFixedSupplyIfConfigured();
        loadData();
        if (serverLoaded) {
            afterRostersLoaded();
            startTasks();
        }
    }

    private void loadData() {
        try {
            treasury.syncTowns();
        } catch (TreasuryStore.StorageException e) {
            getLogger().log(Level.SEVERE, "[Treasury] Could not create town treasuries", e);
        }
        wages.load();
        tolls.load(config.defaultTollCooldownMinutes());
        booths.load();
        shopContainers.reload();
        if (config.roster().enabled()) {
            rosters.load();
        } else {
            rosters.clear();
            getLogger().info("[Roster] Rosters are turned off in config.yml.");
        }
        validateReferences();
    }

    /** Tills follow the rosters: open new ones, close removed ones, then push to ESGUI. */
    private void afterRostersLoaded() {
        try {
            prosperity.update(); // bands first, so the push scales restock timers for current prosperity
        } catch (TreasuryStore.StorageException e) {
            getLogger().log(Level.WARNING, "[Prosperity] Update failed", e);
        }
        if (fixedSupply()) {
            try {
                tills.ensure(rosters.shops());
                tills.retireOrphans(rosters.shops().stream().map(RosterShop::section).collect(Collectors.toSet()));
            } catch (TreasuryStore.StorageException e) {
                getLogger().log(Level.SEVERE, "[Till] Could not open/close tills", e);
            }
        }
        if (config.roster().enabled() && config.roster().pushOnStartup()) {
            rosters.push(null);
        }
        try {
            exchange.ensure();
            exchange.retireOrphans();
        } catch (TreasuryStore.StorageException e) {
            getLogger().log(Level.SEVERE, "[Exchange] Could not open/close booth accounts", e);
        }
    }

    /** Warns about wages/tolls pointing at towns that aren't in config. They're kept but inactive. */
    private void validateReferences() {
        for (WageEntry w : wages.all()) {
            if (!treasury.isTown(w.town())) {
                getLogger().warning("[Wage] NPC " + w.npcId() + " pays into unknown town '" + w.town() + "'.");
            }
        }
        for (TollZone z : tolls.all()) {
            if (!treasury.isTown(z.town())) {
                getLogger().warning("[Toll] Toll '" + z.name() + "' pays unknown town '" + z.town() + "'; it will fail.");
            }
            if (worldGuard != null && !worldGuard.regionExists(z.world(), z.region())) {
                getLogger().warning("[Toll] Toll '" + z.name() + "': WorldGuard region '" + z.region()
                        + "' not found in world '" + z.world() + "'.");
            }
        }
        for (com.pintland.econ.exchange.Booth b : booths.all()) {
            if (!treasury.isTown(b.town())) {
                getLogger().warning("[Exchange] Booth '" + b.name() + "' belongs to unknown town '" + b.town() + "'.");
            }
            if (worldGuard != null && b.region() != null && !worldGuard.regionExists(b.world(), b.region())) {
                getLogger().warning("[Exchange] Booth '" + b.name() + "': WorldGuard region '" + b.region()
                        + "' not found in world '" + b.world() + "'.");
            }
            if (b.npcId() >= 0 && rosters.sectionForNpc(b.npcId()) != null) {
                getLogger().warning("[Exchange] Booth '" + b.name() + "' uses NPC " + b.npcId() + ", which is also the "
                        + "shopkeeper of " + rosters.sectionForNpc(b.npcId()) + "; clicking it will do both. Use separate NPCs.");
            }
        }
        // A token made of a material a town shop BUYS could be sold to EconomyShopGUI as a plain item.
        for (var m : config.exchange().media().values()) {
            if (m.kind() != com.pintland.econ.exchange.Medium.Kind.TOKEN) {
                continue;
            }
            for (RosterShop s : rosters.shops()) {
                for (var item : s.items()) {
                    if (item.material().equalsIgnoreCase(m.material()) && item.sell() >= 0) {
                        getLogger().warning("[Exchange] Token '" + m.id() + "' is made of " + m.material() + ", which roster shop "
                                + s.section() + " buys from players. EconomyShopGUI may accept a token as a plain "
                                + m.material().toLowerCase() + "; give the token another material.");
                    }
                }
            }
        }
    }

    /**
     * Bukkit never adds new sections to an existing config.yml, so a server that upgrades PintEcon keeps
     * running without them (e.g. no exchange media). Warn about every section the bundled config has
     * and the server's lacks, and drop the full current default next to it as config-latest.yml.
     */
    private void checkConfigSections() {
        try (var in = getResource("config.yml")) {
            if (in == null) {
                return;
            }
            byte[] bytes = in.readAllBytes();
            var bundled = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                    new java.io.StringReader(new String(bytes, java.nio.charset.StandardCharsets.UTF_8)));
            var file = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(new java.io.File(getDataFolder(), "config.yml"));
            List<String> missing = new ArrayList<>();
            for (String key : bundled.getKeys(false)) {
                if (!file.contains(key)) {
                    missing.add(key);
                }
            }
            for (String key : List.of("tax.types.property", "tax.types.licence")) {
                if (file.contains("tax") && !file.contains(key)) {
                    missing.add(key);
                }
            }
            java.nio.file.Path latest = getDataFolder().toPath().resolve("config-latest.yml");
            java.nio.file.Files.write(latest, bytes);
            if (!missing.isEmpty()) {
                getLogger().warning("[Config] Your config.yml is missing section(s) added in newer PintEcon versions: " + missing
                        + ". Built-in defaults are used where possible, but lists (exchange media and rates, licence fees, "
                        + "categories) stay EMPTY. Copy those sections from plugins/PintEcon/config-latest.yml into "
                        + "config.yml, then /pintecon reload.");
            }
        } catch (java.io.IOException e) {
            getLogger().warning("[Config] Could not compare config.yml with the bundled one: " + e.getMessage());
        }
    }

    // ---- Fixed money supply ---------------------------------------------------------

    /** True once the money supply is fixed: config says so AND genesis has happened. */
    public boolean fixedSupply() {
        return config != null && config.supply().enabled() && supply != null && supply.initialized();
    }

    private void startFixedSupplyIfConfigured() {
        if (!config.supply().enabled() || supply.initialized()) {
            return;
        }
        try {
            supply.genesis(config.supply().reserveSeed());
            // Everyone who has ever played already has their money; only truly new players get a stipend.
            List<UUID> known = new ArrayList<>();
            for (OfflinePlayer p : getServer().getOfflinePlayers()) {
                known.add(p.getUniqueId());
            }
            store.markAllSeen(known, System.currentTimeMillis());
        } catch (TreasuryStore.StorageException e) {
            getLogger().log(Level.SEVERE, "[Supply] Could not fix the money supply; running WITHOUT the guard.", e);
        }
    }

    /** Sum of every player's Vault balance, in cents (exact, then rounded once). */
    public long playersTotal() {
        BigDecimal sum = BigDecimal.ZERO;
        for (OfflinePlayer p : getServer().getOfflinePlayers()) {
            try {
                if (rawEconomy.hasAccount(p)) {
                    sum = sum.add(BigDecimal.valueOf(rawEconomy.getBalance(p)));
                }
            } catch (RuntimeException e) {
                getLogger().fine("[Supply] Could not read balance of " + p.getUniqueId() + ": " + e.getMessage());
            }
        }
        return Money.fromDouble(sum.doubleValue());
    }

    /**
     * Puts the guard in front of the real Vault provider. If the real provider is registered at
     * the same (Highest) priority, Bukkit would keep returning it first, so it is re-registered
     * at Lowest under its own plugin; PintEcon still talks to it directly.
     */
    private void installGuard() {
        Plugin vault = getServer().getPluginManager().getPlugin("Vault");
        callers = new CallerResolver(getClass().getClassLoader(), vault == null ? null : vault.getClass().getClassLoader());
        guard = new GuardedEconomy(rawEconomy, store, payments, this::fixedSupply, this::idForName, callers, getLogger());
        ServicesManager sm = getServer().getServicesManager();
        RegisteredServiceProvider<Economy> original = sm.getRegistration(Economy.class);
        sm.register(Economy.class, guard, this, ServicePriority.Highest);
        if (sm.getRegistration(Economy.class).getProvider() != guard && original != null) {
            sm.unregister(Economy.class, original.getProvider());
            sm.register(Economy.class, original.getProvider(), original.getPlugin(), ServicePriority.Lowest);
        }
        boolean first = sm.getRegistration(Economy.class).getProvider() == guard;
        guardStatus = !first ? "NOT FIRST - another provider wins" : fixedSupply() ? "active" : "pass-through (supply not fixed)";
        getLogger().info("[Guard] Vault economy guard " + guardStatus + ", wrapping " + rawEconomy.getName() + ".");
    }

    private void reportGuard() {
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null || rsp.getProvider() != guard) {
            guardStatus = "NOT FIRST - " + (rsp == null ? "no provider" : rsp.getProvider().getName()) + " wins";
            getLogger().severe("[Guard] Another plugin replaced the Vault economy after PintEcon: " + guardStatus
                    + ". Payments by plugins will NOT be balanced; the auditor will report the leaks.");
            return;
        }
        List<String> early = new ArrayList<>();
        for (String name : List.of("Essentials")) {
            if (getServer().getPluginManager().isPluginEnabled(name)) {
                early.add(name);
            }
        }
        getLogger().info("[Guard] Every plugin that loaded after PintEcon pays through the guard. "
                + "Loaded before it (their own commands bypass Vault - see README settings): " + early);
    }

    private UUID idForName(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return online.getUniqueId();
        }
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
        return cached == null ? null : cached.getUniqueId();
    }

    /** New players get their starting money from the reserve (Essentials starting-balance should be 0). */
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!fixedSupply()) {
            return;
        }
        Player p = event.getPlayer();
        try {
            if (!store.markSeen(p.getUniqueId(), System.currentTimeMillis()) || config.supply().stipend() <= 0) {
                return;
            }
        } catch (TreasuryStore.StorageException e) {
            getLogger().warning("[Supply] Could not record first join of " + p.getName() + ": " + e.getMessage());
            return;
        }
        TxResult r = treasury.payPlayer(p, TreasuryService.RESERVE, config.supply().stipend(), LedgerType.STIPEND,
                "starting stipend", "pintecon");
        if (r.success()) {
            getLogger().info("[Supply] STIPEND " + Money.plain(config.supply().stipend()) + " to new player " + p.getName());
            p.sendMessage(Component.text("Welcome to the Isles! You start with " + config.money(config.supply().stipend())
                    + ".", NamedTextColor.GOLD));
        } else {
            getLogger().warning("[Supply] Could not pay new player " + p.getName() + " a stipend (" + r.status()
                    + "): the Isles Reserve is short.");
        }
    }

    // ---- Hooks ------------------------------------------------------------------

    private Economy hookVault() {
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) {
            getLogger().severe("[Hook] Vault is installed but no economy plugin is registered with it "
                    + "(is Essentials/EssentialsX loaded?). PintEcon cannot move Duckets and is disabling itself.");
            return null;
        }
        getLogger().info("[Hook] Vault economy provider: " + rsp.getProvider().getName());
        return rsp.getProvider();
    }

    private void hookCitizens() {
        Plugin p = getServer().getPluginManager().getPlugin("Citizens");
        if (p == null || !p.isEnabled()) {
            citizens = null;
            citizensStatus = "missing (NPC wages + shopkeepers disabled)";
            getLogger().warning("[Hook] Citizens not found or not enabled: NPC wages and shopkeepers are disabled.");
            return;
        }
        try {
            citizens = new CitizensBridge();
            citizensStatus = "ok (" + p.getPluginMeta().getVersion() + ")";
            getLogger().info("[Hook] Citizens " + p.getPluginMeta().getVersion() + " found: NPC wages and shopkeepers enabled.");
        } catch (LinkageError e) {
            citizens = null;
            citizensStatus = "incompatible (NPC wages disabled)";
            getLogger().log(Level.WARNING, "[Hook] Citizens API mismatch: NPC wages are disabled.", e);
        }
    }

    private void hookWorldGuard() {
        Plugin wgPlugin = getServer().getPluginManager().getPlugin("WorldGuard");
        boolean we = getServer().getPluginManager().isPluginEnabled("WorldEdit")
                || getServer().getPluginManager().isPluginEnabled("FastAsyncWorldEdit");
        if (wgPlugin == null || !wgPlugin.isEnabled() || !we) {
            worldGuard = null;
            worldGuardStatus = "missing (tolls disabled)";
            getLogger().warning("[Hook] WorldGuard and WorldEdit/FAWE are both required for tolls; tolls are disabled.");
            return;
        }
        try {
            worldGuard = new WorldGuardBridge();
            worldGuardStatus = "ok (" + wgPlugin.getPluginMeta().getVersion() + ")";
            getLogger().info("[Hook] WorldGuard " + wgPlugin.getPluginMeta().getVersion() + " found: tolls enabled.");
        } catch (LinkageError e) {
            worldGuard = null;
            worldGuardStatus = "incompatible (tolls disabled)";
            getLogger().log(Level.WARNING, "[Hook] WorldGuard API mismatch: tolls are disabled.", e);
        }
    }

    private void hookEsgui() {
        Plugin esgui = RosterService.esgui();
        if (esgui == null) {
            esguiStatus = "missing (shop tax + rosters disabled)";
            getLogger().warning("[Hook] EconomyShopGUI not found or not enabled: shop tax and roster push are disabled.");
            return;
        }
        String edition = RosterService.isPremium(esgui) ? "Premium" : "free";
        try {
            getServer().getPluginManager().registerEvents(new EsguiTaxListener(this), this);
            esguiStatus = "ok (" + esgui.getName() + " " + esgui.getPluginMeta().getVersion() + ", " + edition + ")";
            getLogger().info("[Hook] " + esgui.getName() + " " + esgui.getPluginMeta().getVersion() + " (" + edition
                    + ") found: shop tax, tills and roster push enabled.");
            if (!RosterService.isPremium(esgui)) {
                getLogger().warning("[Hook] Free EconomyShopGUI: roster stock/restock/sell-limit need EconomyShopGUI-Premium.");
            }
        } catch (LinkageError e) {
            esguiStatus = "incompatible (shop tax disabled)";
            getLogger().log(Level.WARNING, "[Hook] EconomyShopGUI API mismatch: shop tax is disabled.", e);
        }
    }

    // ---- Tasks ------------------------------------------------------------------

    private void startTasks() {
        cancelTasks();
        if (citizens != null && config.wagesEnabled()) {
            long period = config.wageCheckSeconds() * 20L;
            tasks.add(getServer().getScheduler().runTaskTimer(this, new WageScheduler(this, citizens), period, period));
        } else if (!config.wagesEnabled()) {
            getLogger().info("[Wage] Wages are turned off in config.yml.");
        }
        // Drop stale toll cooldowns every 10 minutes so the map can't grow forever.
        tasks.add(getServer().getScheduler().runTaskTimer(this, () -> {
            long max = tolls.all().stream().mapToLong(TollZone::cooldownMillis).max().orElse(0);
            tollCooldowns.prune(System.currentTimeMillis(), max);
        }, 12_000L, 12_000L));
        if (fixedSupply()) {
            long audit = config.supply().auditMinutes() * 1200L;
            tasks.add(getServer().getScheduler().runTaskTimer(this, this::runAudit, 200L, audit));
            long sweep = config.supply().sweepMinutes() * 1200L;
            tasks.add(getServer().getScheduler().runTaskTimer(this, this::runSweep, sweep, sweep));
        }
        if (config.prosperity().enabled()) {
            long every = config.prosperity().updateMinutes() * 1200L;
            tasks.add(getServer().getScheduler().runTaskTimer(this, this::runProsperity, every, every));
        }
        if (config.playerShops().enabled()) {
            // Rent, licence, clerks, abandonment, auto-collect: hourly (first round a minute after start).
            tasks.add(getServer().getScheduler().runTaskTimer(this, () -> playerShops.tick(), 1200L, 72_000L));
        }
        if (config.exchange().enabled()) {
            long every = config.exchange().blackMarket().checkMinutes() * 1200L;
            tasks.add(getServer().getScheduler().runTaskTimer(this, () -> {
                exchange.rollBlackMarkets();
                exchange.recordEffectiveRates();
            }, 600L, every));
        }
        if (RosterService.esgui() != null) {
            long cycle = config.pricing().updateMinutes() * 1200L;
            tasks.add(getServer().getScheduler().runTaskTimer(this, this::runPriceCycle, cycle, cycle));
        }
    }

    private void cancelTasks() {
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
    }

    /** Recounts every Ducket. Any difference from the fixed supply is a leak outside PintEcon. */
    public SupplyService.Audit runAudit() {
        try {
            SupplyService.Audit a = supply.audit();
            store.addMetrics(a.ts(), supply.metrics(a));
            if (a.drift() != 0) {
                String msg = "Money supply drifted by " + Money.plain(a.drift()) + " Duckets (" + (a.drift() > 0
                        ? "created" : "destroyed") + " outside PintEcon, e.g. /eco, Essentials signs or a plugin "
                        + "that loaded before the guard).";
                long left = config.supply().autoCorrect() ? supply.correctLeak(a) : a.drift();
                if (config.supply().autoCorrect()) {
                    msg += left == 0 ? " The Isles Reserve absorbed it; the supply is fixed again."
                            : " The reserve could only absorb part of it: " + Money.plain(left) + " remains.";
                }
                alerts.alert(EconomyRecords.AlertLevel.LEAK, null, msg);
            } else {
                debug("[Supply] Audit ok: " + Money.plain(a.m2()) + " Duckets, drift 0.");
            }
            health.checkAll();
            return a;
        } catch (TreasuryStore.StorageException e) {
            getLogger().log(Level.SEVERE, "[Supply] Audit failed", e);
            return null;
        }
    }

    /**
     * The price cycle (hourly by default):
     *  1. global drift: recompute every town's drift factors from Isles-wide trade flows;
     *  2. compose effective factors = drift x price modifiers (PriceComposer);
     *  3. if any effective factor moved past modifiers.push-threshold: record price history,
     *     re-push the rosters (one sreload) and log any NEW arbitrage routes.
     * So modifiers added, starting or expiring take effect at the next cycle; staff can force it
     * with /pintecon roster push all.
     */
    public boolean runPriceCycle() {
        if (rosters.shops().isEmpty()) {
            return false;
        }
        try {
            PricingSettings p = config.pricing();
            if (p.enabled()) {
                long since = clock.now() - p.windowHours() * 3_600_000L;
                Map<String, Set<String>> catalog = new HashMap<>();
                for (RosterShop s : rosters.shops()) {
                    s.items().forEach(i -> catalog.computeIfAbsent(s.town(), k -> new HashSet<>()).add(i.material()));
                }
                Map<String, Map<String, Double>> before = store.priceFactors();
                Map<String, Map<String, Double>> after = GlobalDrift.update(store.flowsSince(since), catalog, before, p);
                for (var t : after.entrySet()) {
                    for (var m : t.getValue().entrySet()) {
                        store.setPriceFactor(t.getKey(), m.getKey(), m.getValue());
                    }
                }
            }
            Map<String, Double> effective = rosters.effectiveFactors();
            Map<String, Double> last = store.latestPriceFactors();
            double threshold = config.modifiers().threshold();
            Map<String, Double> changed = new HashMap<>();
            effective.forEach((k, f) -> {
                if (Math.abs(f - last.getOrDefault(k, 1.0)) > threshold) {
                    changed.put(k, f);
                }
            });
            if (last.isEmpty()) {
                store.addPriceHistory(clock.now(), effective); // first cycle: baseline for the history
            }
            if (changed.isEmpty()) {
                debug("[Pricing] Price cycle: no effective price moved past the threshold.");
                return false;
            }
            if (!last.isEmpty()) {
                store.addPriceHistory(clock.now(), changed);
            }
            getLogger().info("[Pricing] " + changed.size() + " price(s) moved (drift and/or modifiers); re-pushing rosters.");
            rosters.push(null);
            rosters.logEffectiveArbitrage();
            return true;
        } catch (TreasuryStore.StorageException e) {
            getLogger().log(Level.WARNING, "[Pricing] Price cycle failed", e);
            return false;
        }
    }

    /** Recomputes town prosperity; a band change re-pushes rosters with rescaled restock timers. */
    public boolean runProsperity() {
        try {
            if (prosperity.update()) {
                getLogger().info("[Prosperity] A town changed band; re-pushing rosters with new restock speeds.");
                rosters.push(null);
                return true;
            }
        } catch (TreasuryStore.StorageException e) {
            getLogger().log(Level.WARNING, "[Prosperity] Update failed", e);
        }
        return false;
    }

    /** Till sweep, then: a town that couldn't top up a till has missed an obligation. */
    public List<TillService.Shortfall> runSweep() {
        List<TillService.Shortfall> shortfalls = tills.sweep(rosters.shops());
        for (TillService.Shortfall s : shortfalls) {
            health.obligationFailed(s.town(), "top up " + s.till() + " (short " + Money.plain(s.missing()) + ")");
        }
        exchange.sweep(); // booth floats: same top-up/skim pattern, but a shortfall is not a missed obligation
        health.checkAll();
        return shortfalls;
    }

    // ---- Accessors --------------------------------------------------------------

    public void debug(String message) {
        if (config.debug()) {
            getLogger().info("[debug] " + message);
        }
    }

    /** Economy time: every new scheduler / daily limit and every displayed time goes through this. */
    public com.pintland.econ.time.CalendarClock clock() {
        return clock;
    }

    public PintEconConfig config() {
        return config;
    }

    public SqliteTreasuryStore store() {
        return store;
    }

    public SupplyService supply() {
        return supply;
    }

    public TreasuryService treasury() {
        return treasury;
    }

    public ShopTradeCoordinator trades() {
        return trades;
    }

    public TillService tills() {
        return tills;
    }

    public WageRegistry wages() {
        return wages;
    }

    public TollRegistry tolls() {
        return tolls;
    }

    public TollCooldowns tollCooldowns() {
        return tollCooldowns;
    }

    /** Null when Citizens is missing. */
    public CitizensBridge citizens() {
        return citizens;
    }

    /** Null when WorldGuard/WorldEdit are missing. */
    public WorldGuardBridge worldGuard() {
        return worldGuard;
    }

    public String citizensStatus() {
        return citizensStatus;
    }

    public String worldGuardStatus() {
        return worldGuardStatus;
    }

    public String esguiStatus() {
        return esguiStatus;
    }

    public String guardStatus() {
        return guardStatus;
    }

    public com.pintland.econ.modifier.ModifierRegistry modifiers() {
        return modifiers;
    }

    public com.pintland.econ.prosperity.ProsperityService prosperity() {
        return prosperity;
    }

    public HealthMonitor health() {
        return health;
    }

    public AlertService alerts() {
        return alerts;
    }

    public RosterService rosters() {
        return rosters;
    }

    public com.pintland.econ.exchange.BoothRegistry booths() {
        return booths;
    }

    public com.pintland.econ.exchange.ExchangeService exchange() {
        return exchange;
    }

    public com.pintland.econ.exchange.TokenFactory tokens() {
        return tokens;
    }

    public com.pintland.econ.exchange.BoothLocator boothLocator() {
        return boothLocator;
    }

    public com.pintland.econ.command.ExchangeCommand exchangeCommand() {
        return exchangeCommand;
    }

    public com.pintland.econ.pshop.PlayerShopService playerShops() {
        return playerShops;
    }

    public com.pintland.econ.pshop.ContainerIndex shopContainers() {
        return shopContainers;
    }

    public com.pintland.econ.pshop.ShopItems shopItems() {
        return shopItems;
    }

    public com.pintland.econ.pshop.ShopGui shopGui() {
        return shopGui;
    }

    public com.pintland.econ.pshop.ShopWorld shopWorld() {
        return shopWorld;
    }

    /**
     * A town's effective ambient price for one item: the cheapest roster shop in that town selling it,
     * at roster base x effective factor (drift x modifiers). Empty if no town shop sells it.
     */
    private java.util.OptionalLong ambientPrice(String town, String material) {
        Map<String, Double> factors = rosters.effectiveFactors();
        long best = -1;
        for (RosterShop s : rosters.shops()) {
            if (!s.town().equals(town)) {
                continue;
            }
            for (var item : s.items()) {
                if (item.material().equalsIgnoreCase(material) && item.buy() > 0) {
                    long p = Money.fromDouble(item.buy() * factors.getOrDefault(town + "|" + item.material(), 1.0));
                    best = best < 0 ? p : Math.min(best, p);
                }
            }
        }
        return best < 0 ? java.util.OptionalLong.empty() : java.util.OptionalLong.of(best);
    }

    public boolean tollsActive() {
        return worldGuard != null && config.tollsEnabled();
    }
}
