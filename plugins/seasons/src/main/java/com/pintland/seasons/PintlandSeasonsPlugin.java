package com.pintland.seasons;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

public final class PintlandSeasonsPlugin extends JavaPlugin {

    private static final SeasonWeather VANILLA_ISH = new SeasonWeather(0.25D, 0.15D, 6, 15, 10, 30);

    private WeatherController weather;
    private DaylightController daylight;
    private JoinTitleListener joinTitle;
    private JoinQuitMessageListener joinQuitMessages;

    private ZoneId zone;
    private LocalDate anchorRealDate;
    private long anchorAbsoluteDay;
    private long daysPerRealDay;

    private final Map<Season, SeasonWeather> weatherSettings = new EnumMap<>(Season.class);

    private Season override;
    private Season lastSeason;

    private BukkitTask task;
    private int intervalTicks;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        weather = new WeatherController(this);
        daylight = new DaylightController(this);
        joinQuitMessages = new JoinQuitMessageListener(this);

        loadSettings();

        joinTitle = new JoinTitleListener(this);
        getServer().getPluginManager().registerEvents(joinTitle, this);
        getServer().getPluginManager().registerEvents(joinQuitMessages, this);

        PintlandCommand command = new PintlandCommand(this);
        if (getCommand("pintland") != null) {
            getCommand("pintland").setExecutor(command);
            getCommand("pintland").setTabCompleter(command);
        }

        lastSeason = currentSeason();
        startTask();

        PintlandDate today = currentDate();
        getLogger().info("Pintland calendar online: " + today.format() + " (day " + today.dayOfYear() + "/360).");
        getLogger().info("Season: " + currentSeason().displayName() + ".");
    }

    @Override
    public void onDisable() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        if (getConfig().getBoolean("restore-gamerules-on-disable", true)) {
            if (weather != null) {
                weather.restore();
            }
            if (daylight != null) {
                daylight.restore();
            }
        }
    }

    // ---------------------------------------------------------------- settings

    /** (Re)reads config.yml. Safe to call at runtime. */
    public void loadSettings() {
        reloadConfig();

        String zoneName = getConfig().getString("calendar.timezone", "system");
        if (zoneName == null || zoneName.isBlank() || zoneName.equalsIgnoreCase("system")) {
            zone = ZoneId.systemDefault();
        } else {
            try {
                zone = ZoneId.of(zoneName);
            } catch (DateTimeException ex) {
                getLogger().warning("Unknown timezone '" + zoneName + "', falling back to the system default.");
                zone = ZoneId.systemDefault();
            }
        }

        String rawAnchor = getConfig().getString("calendar.anchor-real-date", "2026-08-05");
        try {
            anchorRealDate = LocalDate.parse(rawAnchor);
        } catch (DateTimeException ex) {
            getLogger().warning("Could not parse calendar.anchor-real-date '" + rawAnchor + "', using 2026-08-05.");
            anchorRealDate = LocalDate.of(2026, 8, 5);
        }

        int anchorYear = getConfig().getInt("calendar.anchor-year", 466);
        int anchorDayOfYear = getConfig().getInt("calendar.anchor-day-of-year", 217);
        if (anchorDayOfYear < 1 || anchorDayOfYear > PintlandDate.DAYS_PER_YEAR) {
            getLogger().warning("calendar.anchor-day-of-year must be 1-360, using 217.");
            anchorDayOfYear = 217;
        }
        anchorAbsoluteDay = PintlandDate.toAbsoluteDay(anchorYear, anchorDayOfYear);

        daysPerRealDay = Math.max(1L, getConfig().getLong("calendar.pintland-days-per-real-day", 1L));

        weatherSettings.clear();
        ConfigurationSection weatherRoot = getConfig().getConfigurationSection("weather");
        for (Season season : Season.values()) {
            ConfigurationSection section = weatherRoot == null ? null : weatherRoot.getConfigurationSection(season.configKey());
            weatherSettings.put(season, SeasonWeather.fromSection(section, VANILLA_ISH));
        }

        intervalTicks = Math.max(1, getConfig().getInt("update-interval-ticks", 20));

        if (weather != null) {
            weather.reset();
        }
        if (joinQuitMessages != null) {
            joinQuitMessages.reload();
        }
        if (task != null) {
            startTask();   // restart so a changed interval takes effect
        }
    }

    private void startTask() {
        if (task != null) {
            task.cancel();
        }
        task = Bukkit.getScheduler().runTaskTimer(this, this::onTick, intervalTicks, intervalTicks);
    }

    private void onTick() {
        Season season = currentSeason();

        if (season != lastSeason) {
            announceSeasonChange(lastSeason, season);
            lastSeason = season;
            weather.rollAll(season);   // don't leave a Goldsun blue sky hanging over Stormtide
        }

        weather.tick(season);
        daylight.tick(season, intervalTicks);
    }

    private void announceSeasonChange(Season from, Season to) {
        getLogger().info("Season change: " + from.displayName() + " -> " + to.displayName() + ".");
        if (!getConfig().getBoolean("calendar.announce-season-change", true)) {
            return;
        }
        String rule = "§8§m                                                    ";
        String message = to.colour() + "§l" + to.displayName() + " §r" + to.colour() + "has come to Pintland. §7"
                + to.flavour();
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.sendMessage(rule);
            player.sendMessage(message);
            player.sendMessage(rule);
        }
    }

    // ---------------------------------------------------------------- calendar

    /** The Pintland date for the current real-world day in the configured timezone. */
    public PintlandDate currentDate() {
        long elapsed = ChronoUnit.DAYS.between(anchorRealDate, LocalDate.now(zone));
        return PintlandDate.ofAbsoluteDay(anchorAbsoluteDay + elapsed * daysPerRealDay);
    }

    /** The season currently in force, honouring an admin override if one is set. */
    public Season currentSeason() {
        return override != null ? override : currentDate().season();
    }

    public Season override() {
        return override;
    }

    /** Pass null to clear. Takes effect on the next tick. */
    public void setOverride(Season season) {
        this.override = season;
        weather.reset();
        lastSeason = currentSeason();
    }

    // ---------------------------------------------------------------- accessors

    public List<World> managedWorlds() {
        List<String> configured = getConfig().getStringList("worlds");
        if (configured.isEmpty()) {
            List<World> worlds = new ArrayList<>();
            for (World world : Bukkit.getWorlds()) {
                if (world.getEnvironment() == World.Environment.NORMAL) {
                    worlds.add(world);
                }
            }
            return worlds;
        }
        List<World> worlds = new ArrayList<>();
        for (String name : configured) {
            World world = Bukkit.getWorld(name);
            if (world != null) {
                worlds.add(world);
            }
        }
        return worlds;
    }

    public SeasonWeather weatherSettings(Season season) {
        return weatherSettings.getOrDefault(season, VANILLA_ISH);
    }

    public WeatherController weather() {
        return weather;
    }

    public DaylightController daylight() {
        return daylight;
    }

    public JoinTitleListener joinTitle() {
        return joinTitle;
    }

    public JoinQuitMessageListener joinQuitMessages() {
        return joinQuitMessages;
    }

    public ZoneId zone() {
        return zone;
    }
}
