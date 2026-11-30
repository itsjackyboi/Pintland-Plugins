package com.pintland.log.server;

import com.pintland.log.common.Protocol;
import com.pintland.log.server.bundle.BundleService;
import com.pintland.log.server.command.LogCommand;
import com.pintland.log.server.config.LayoutConfig;
import com.pintland.log.server.config.LogConfig;
import com.pintland.log.server.date.DateProvider;
import com.pintland.log.server.date.PlaceholderDateProvider;
import com.pintland.log.server.date.SeasonsDateProvider;
import com.pintland.log.server.db.Database;
import com.pintland.log.server.db.LogRepository;
import com.pintland.log.server.backup.BackupService;
import com.pintland.log.server.db.ScrapbookRepository;
import com.pintland.log.server.lore.LoreEventService;
import com.pintland.log.server.scrap.BlobService;
import com.pintland.log.server.scrap.CosmeticService;
import com.pintland.log.server.scrap.CrewService;
import com.pintland.log.server.scrap.EffectTracker;
import com.pintland.log.server.scrap.ExportService;
import com.pintland.log.server.scrap.FieldGuide;
import com.pintland.log.server.scrap.LetterService;
import com.pintland.log.server.scrap.ShareService;
import com.pintland.log.server.entry.EntryService;
import com.pintland.log.server.events.AutoEventListener;
import com.pintland.log.server.events.NotableItems;
import com.pintland.log.server.quote.QuoteService;
import com.pintland.log.server.identity.IdentityService;
import com.pintland.log.server.identity.ProfileStore;
import com.pintland.log.server.net.LogChannel;
import com.pintland.log.server.region.FirstVisitListener;
import com.pintland.log.server.region.FirstVisitTracker;
import com.pintland.log.server.region.WorldGuardRegions;
import com.pintland.log.server.template.TemplateEngine;
import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.function.Function;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.yaml.snakeyaml.Yaml;

/** Pintland Captain's Log: server side. */
public final class PintlandLogPlugin extends JavaPlugin {

    private Database database;
    private LogRepository repository;
    private LogConfig config;
    private LayoutConfig layout;
    private TemplateEngine templates;
    private Map<String, Object> templatesRaw = Map.of();
    private com.pintland.log.server.template.SubjectNotes subjectNotes;
    private com.pintland.log.server.events.CustomEvents customEvents;
    private com.pintland.log.server.prefs.PrefsService prefs;
    private com.pintland.log.server.events.CustomEventListener customListener;
    private com.pintland.log.server.scrap.PhotoNotes photoNotes;
    private com.pintland.log.server.scrap.AchievementService achievements;
    private com.pintland.log.server.scrap.PageActionService pageActions;
    private com.pintland.log.server.scrap.StickerService stickers;
    private com.pintland.log.server.db.ExtrasRepository extras;
    private DateProvider dates;
    private BundleService bundle;
    private LogChannel channel;
    private EntryService entries;
    private FirstVisitTracker tracker;
    private FirstVisitListener firstVisitListener;
    private ProfileStore profiles = ProfileStore.empty();
    private IdentityService identity;
    private ScrapbookRepository scrapbook;
    private EffectTracker effects;
    private BlobService blobs;
    private LetterService letters;
    private ShareService shares;
    private ExportService exports;
    private CrewService crews;
    private CosmeticService cosmetics;
    private LoreEventService lore;
    private FieldGuide fieldGuide;
    /** Sender name to wax-seal colour, from players' settings (for letters). */
    private final java.util.Map<String, String> sealColors = new java.util.concurrent.ConcurrentHashMap<>();
    private WorldGuardRegions worldGuard;
    private NotableItems notableItems = NotableItems.fromConfig(java.util.List.of());
    private QuoteService quotes;
    private BackupService backups;

    @Override
    public void onEnable() {
        try {
            saveDefaultConfig();
            for (String file : new String[] {"layout.yml", "templates.yml", "tutorial.yml"}) {
                if (!new File(getDataFolder(), file).exists()) {
                    saveResource(file, false);
                }
            }
            applyTestOverrides();
            config = new LogConfig(getConfig());
            database = Database.open(getDataFolder().toPath().resolve(config.databaseFile()), getLogger());
            repository = new LogRepository(database);
            dates = detectDates();
            bundle = new BundleService(this);
            bundle.extractDefaults(getFile());
            java.nio.file.Path profilesDir = getDataFolder().toPath().resolve("profiles");
            if (BundleService.extractFolder(getFile(), "profiles/", profilesDir)) {
                getLogger().info("Created the Liquor King profiles folder (journals for /log identity)");
            } else {
                int added = BundleService.addMissing(getFile(), "profiles/", profilesDir);
                if (added > 0) {
                    getLogger().info("Added " + added + " new default profile file(s)");
                }
            }
            identity = new IdentityService(this);
            scrapbook = new ScrapbookRepository(database);
            effects = new EffectTracker(this);
            blobs = new BlobService(this);
            letters = new LetterService(this);
            shares = new ShareService(this);
            exports = new ExportService(this);
            crews = new CrewService(this);
            cosmetics = new CosmeticService(this);
            lore = new LoreEventService(this);
            fieldGuide = new FieldGuide(this);
            channel = new LogChannel(this);
            entries = new EntryService(this);
            tutorial = new com.pintland.log.server.entry.TutorialSeeder(this);
            tutorial.load(getDataFolder().toPath().resolve("tutorial.yml"));
            prefs = new com.pintland.log.server.prefs.PrefsService(this);
            extras = new com.pintland.log.server.db.ExtrasRepository(database);
            photoNotes = new com.pintland.log.server.scrap.PhotoNotes(this);
            achievements = new com.pintland.log.server.scrap.AchievementService(this);
            pageActions = new com.pintland.log.server.scrap.PageActionService(this);
            stickers = new com.pintland.log.server.scrap.StickerService(this);
            loadDataFiles();
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Captain's Log could not start. Nothing was written.", e);
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        Bukkit.getMessenger().registerOutgoingPluginChannel(this, Protocol.CHANNEL);
        Bukkit.getMessenger().registerIncomingPluginChannel(this, Protocol.CHANNEL, channel);
        Bukkit.getPluginManager().registerEvents(new SessionListener(this), this);
        registerFirstVisits();
        AutoEventListener auto = new AutoEventListener(this);
        Bukkit.getPluginManager().registerEvents(auto, this);
        getLogger().info(auto.hookEssentials() ? "Ducket entries: on (EssentialsX)" : "EssentialsX not found: Ducket entries are off.");
        quotes = new QuoteService(this);
        Bukkit.getPluginManager().registerEvents(quotes, this);
        backups = new BackupService(this);
        backups.schedule();
        Bukkit.getPluginManager().registerEvents(effects, this);
        Bukkit.getPluginManager().registerEvents(letters, this);
        Bukkit.getPluginManager().registerEvents(lore, this);
        Bukkit.getPluginManager().registerEvents(fieldGuide, this);
        customListener = new com.pintland.log.server.events.CustomEventListener(this);
        Bukkit.getPluginManager().registerEvents(customListener, this);
        Bukkit.getPluginManager().registerEvents(prefs, this);
        fieldGuide.schedulePress();
        Bukkit.getPluginManager().registerEvents(achievements, this);
        Bukkit.getPluginManager().registerEvents(pageActions, this);
        Bukkit.getPluginManager().registerEvents(stickers, this);
        achievements.loadAdvancements();
        pageActions.start();
        getLogger().info(letters.hook() ? "Letters: on (EssentialsX mail arrives as envelopes)" : "EssentialsX not found: letters are off.");
        LogCommand cmd = new LogCommand(this);
        Objects.requireNonNull(getCommand("log")).setExecutor(cmd);
        Objects.requireNonNull(getCommand("log")).setTabCompleter(cmd);
        getLogger().info("Captain's Log ready. Date source: " + dates.name() + ".");
    }

    @Override
    public void onDisable() {
        Bukkit.getMessenger().unregisterIncomingPluginChannel(this);
        Bukkit.getMessenger().unregisterOutgoingPluginChannel(this);
        if (database != null) {
            database.close();
        }
    }

    /**
     * Test builds only (PintlandLog-x.y.z-test.jar): the jar carries test-overrides.yml, whose
     * values replace config.yml's in memory. Nothing is written back, so the server's config.yml on
     * disk is untouched and putting the normal jar back restores normal play.
     */
    private void applyTestOverrides() {
        try (var in = getResource("test-overrides.yml")) {
            if (in == null) {
                return; // a normal build
            }
            var overrides = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                    new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
            for (String key : overrides.getKeys(true)) {
                if (!overrides.isConfigurationSection(key)) {
                    getConfig().set(key, overrides.get(key));
                }
            }
            getLogger().warning("TEST BUILD: every scrapbook piece, pigment and the instant flower press are unlocked for everyone."
                    + " Not for the live server.");
        } catch (IOException e) {
            getLogger().log(java.util.logging.Level.WARNING, "Could not read the test build's overrides", e);
        }
    }

    /** /log reload: config, layout, templates and the asset bundle. The database stays open. */
    public void reloadEverything() throws IOException {
        reloadConfig();
        applyTestOverrides();
        config = new LogConfig(getConfig());
        loadDataFiles();
        tutorial.load(getDataFolder().toPath().resolve("tutorial.yml"));
        fieldGuide.reload();
        stickers.load();
        achievements.reload();
        if (firstVisitListener != null) {
            HandlerList.unregisterAll(firstVisitListener);
            firstVisitListener = null;
        }
        registerFirstVisits();
        if (firstVisitListener != null) {
            Bukkit.getOnlinePlayers().forEach(firstVisitListener::prime);
        }
    }

    @SuppressWarnings("unchecked")
    private void loadDataFiles() throws IOException {
        try (java.io.InputStream def = getResource("layout.yml")) {
            layout = LayoutConfig.load(getDataFolder().toPath().resolve("layout.yml"), def);
        }
        try (Reader r = Files.newBufferedReader(getDataFolder().toPath().resolve("templates.yml"), StandardCharsets.UTF_8)) {
            Object yaml = new Yaml().load(r);
            Map<String, Object> map = new java.util.LinkedHashMap<>(yaml instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of());
            // New sections from a plugin update (photo notes, custom events) reach servers whose
            // templates.yml predates them. The admin's own sections always win.
            try (java.io.InputStream def = getResource("templates.yml")) {
                if (def != null) {
                    Object d = new Yaml().load(new java.io.InputStreamReader(def, StandardCharsets.UTF_8));
                    if (d instanceof Map<?, ?> dm) {
                        ((Map<String, Object>) dm).forEach(map::putIfAbsent);
                    }
                }
            }
            templatesRaw = map;
            templates = TemplateEngine.fromYaml(map, new Random());
            subjectNotes = com.pintland.log.server.template.SubjectNotes.fromYaml(map);
            customEvents = com.pintland.log.server.events.CustomEvents.fromYaml(map);
        }
        tracker = new FirstVisitTracker(config.firstVisitIgnore(), config.firstVisitNames());
        notableItems = NotableItems.fromConfig(config.notableItemRules());
        profiles = ProfileStore.load(getDataFolder().toPath().resolve("profiles"));
        getLogger().info("Liquor King profiles: " + profiles.all().size());
        bundle.rebuild();
    }

    private void registerFirstVisits() {
        Plugin wg = Bukkit.getPluginManager().getPlugin("WorldGuard");
        if (wg == null || !wg.isEnabled()) {
            getLogger().warning("WorldGuard not found: first-visit entries are off.");
            return;
        }
        if (!config.eventEnabled("first-visit")) {
            return;
        }
        if (worldGuard == null) {
            worldGuard = new WorldGuardRegions();
        }
        firstVisitListener = new FirstVisitListener(this, worldGuard, tracker);
        Bukkit.getPluginManager().registerEvents(firstVisitListener, this);
    }

    private DateProvider detectDates() {
        Plugin seasons = Bukkit.getPluginManager().getPlugin("PintlandSeasons");
        if (seasons != null && seasons.isEnabled()) {
            SeasonsDateProvider p = SeasonsDateProvider.tryCreate(seasons, getLogger());
            if (p != null) {
                return p;
            }
            getLogger().warning("PintlandSeasons is installed but has no currentDate() method. Using placeholder dates.");
        }
        return new PlaceholderDateProvider();
    }

    // ---- accessors used by the services ------------------------------------------------------

    public Database database() { return database; }
    public LogRepository repository() { return repository; }
    public LogConfig logConfig() { return config; }
    public LayoutConfig layout() { return layout; }
    public TemplateEngine templates() { return templates; }
    public Map<String, Object> templatesRaw() { return templatesRaw; }
    public com.pintland.log.server.template.SubjectNotes subjectNotes() { return subjectNotes; }
    public com.pintland.log.server.events.CustomEvents customEvents() { return customEvents; }
    public com.pintland.log.server.prefs.PrefsService prefs() { return prefs; }
    public com.pintland.log.server.events.CustomEventListener customListener() { return customListener; }
    public com.pintland.log.server.scrap.PhotoNotes photoNotes() { return photoNotes; }
    public com.pintland.log.server.scrap.AchievementService achievements() { return achievements; }

    /** How many places the server has for "every place" achievements (0 when WorldGuard is missing). */
    public int totalPlaces() {
        int fixed = getConfig().getInt("achievements.total-places", 0);
        if (fixed > 0 || worldGuard == null || tracker == null) {
            return fixed;
        }
        return (int) worldGuard.allRegionIds().stream().filter(id -> !tracker.isIgnored(id)).count();
    }
    public com.pintland.log.server.scrap.PageActionService pageActions() { return pageActions; }
    public com.pintland.log.server.scrap.StickerService stickers() { return stickers; }
    public com.pintland.log.server.db.ExtrasRepository extras() { return extras; }
    public DateProvider dates() { return dates; }
    public BundleService bundle() { return bundle; }
    public LogChannel channel() { return channel; }
    public EntryService entries() { return entries; }

    private com.pintland.log.server.entry.TutorialSeeder tutorial;

    public com.pintland.log.server.entry.TutorialSeeder tutorial() { return tutorial; }
    public boolean firstVisitActive() { return firstVisitListener != null; }
    public ProfileStore profiles() { return profiles; }
    public IdentityService identity() { return identity; }
    public NotableItems notableItems() { return notableItems; }
    public QuoteService quotes() { return quotes; }
    public BackupService backups() { return backups; }
    public ScrapbookRepository scrapbook() { return scrapbook; }
    public EffectTracker effects() { return effects; }
    public BlobService blobs() { return blobs; }
    public LetterService letters() { return letters; }
    public ShareService shares() { return shares; }
    public ExportService exports() { return exports; }
    public CrewService crews() { return crews; }
    public CosmeticService cosmetics() { return cosmetics; }
    public LoreEventService lore() { return lore; }
    public FieldGuide fieldGuide() { return fieldGuide; }

    /** DB thread only. May this player read (and write) items with this owner? */
    public boolean canRead(String player, LogRepository.Owner owner) throws java.sql.SQLException {
        if ("player".equals(owner.kind())) {
            return owner.id().equals(player);
        }
        return "crew".equals(owner.kind()) && scrapbook.isMember(owner.id(), player);
    }

    /**
     * DB thread only. Who owns a new item written to this tab: the player for their own tabs,
     * the crew for "crew:<id>" (members only), or null if they may not write there.
     */
    public LogRepository.Owner ownerForTab(String player, String tab) throws java.sql.SQLException {
        if (tab != null && tab.startsWith("crew:")) {
            String crew = tab.substring(5);
            return scrapbook.isMember(crew, player) ? new LogRepository.Owner("crew", crew) : null;
        }
        // Anything else is the player's own book. Which tabs a client may create in is checked
        // before this (LogChannel.validate for ops); here it only matters whose book it is.
        return tab != null && !tab.isBlank() && !"trash".equals(tab) && !"search".equals(tab) ? LogRepository.Owner.player(player) : null;
    }

    /** The wax-seal colour a sender has chosen (their settings), else red. */
    public String sealColorOf(String playerName) {
        return sealColors.getOrDefault(playerName == null ? "" : playerName.toLowerCase(java.util.Locale.ROOT), "#8C1E14");
    }

    public void rememberSeal(String playerName, String color) {
        if (playerName != null && color != null && color.matches("#[0-9A-Fa-f]{6}")) {
            sealColors.put(playerName.toLowerCase(java.util.Locale.ROOT), color);
        }
    }

    /** The most specific non-ignored WorldGuard region at a spot, or null (no WorldGuard, or open country). */
    public String regionAt(org.bukkit.Location loc) {
        if (worldGuard == null || loc == null || loc.getWorld() == null) {
            return null;
        }
        for (String id : worldGuard.regionsAt(loc)) {
            if (!tracker.isIgnored(id)) {
                return id;
            }
        }
        return null;
    }
    public Function<String, String> firstVisitNames() { return tracker::displayName; }
}
