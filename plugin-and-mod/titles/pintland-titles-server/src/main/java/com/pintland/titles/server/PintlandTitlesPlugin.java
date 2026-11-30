package com.pintland.titles.server;

import com.pintland.titles.common.Protocol;
import com.pintland.titles.server.card.CardService;
import com.pintland.titles.server.card.Visits;
import com.pintland.titles.server.command.TitlesCommand;
import com.pintland.titles.server.date.DateProvider;
import com.pintland.titles.server.date.PlaceholderDateProvider;
import com.pintland.titles.server.date.SeasonsDateProvider;
import com.pintland.titles.server.net.TitlesChannel;
import com.pintland.titles.server.place.Place;
import com.pintland.titles.server.place.PlaceRegistry;
import com.pintland.titles.server.region.ArrivalListener;
import com.pintland.titles.server.region.WorldGuardRegions;
import com.pintland.titles.server.render.CardRenderer;
import com.pintland.titles.server.render.LookLibrary;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Pintland title cards, server side. Draws each place's card into images and sends them to players
 * whose Pintland Titles mod has said hello. Players without the mod get nothing at all.
 */
public final class PintlandTitlesPlugin extends JavaPlugin implements Listener {

    private TitlesConfig config;
    private DateProvider dates;
    private TitlesChannel channel;
    private CardService cards;
    private ArrivalListener arrivals;
    private WorldGuardRegions regions;
    private LookLibrary looks;
    private Plugin seasons;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!new File(getDataFolder(), "places.json").exists()) {
            saveResource("places.json", false);
        }
        for (String dir : new String[] {"looks", "fonts", "textures"}) {
            new File(getDataFolder(), dir).mkdirs(); // drop files here to add to or replace the built-in ones
        }
        config = TitlesConfig.from(getConfig());
        dates = detectDates();
        channel = new TitlesChannel(this);
        cards = new CardService(this, new Visits(this));
        List<String> errors = reloadEverything();
        if (!errors.isEmpty()) {
            getLogger().severe("Title cards could not load, so no cards will show until this is fixed and /titles reload is run:");
            errors.forEach(e -> getLogger().severe("  " + e));
        }

        Bukkit.getMessenger().registerOutgoingPluginChannel(this, Protocol.CHANNEL);
        Bukkit.getMessenger().registerIncomingPluginChannel(this, Protocol.CHANNEL, channel);
        Bukkit.getPluginManager().registerEvents(this, this);
        Plugin wg = Bukkit.getPluginManager().getPlugin("WorldGuard");
        if (wg != null && wg.isEnabled()) {
            regions = new WorldGuardRegions();
            arrivals = new ArrivalListener(this, regions);
            Bukkit.getPluginManager().registerEvents(arrivals, this);
        } else {
            getLogger().warning("WorldGuard not found: cards only show with /titles preview.");
        }
        TitlesCommand cmd = new TitlesCommand(this);
        Objects.requireNonNull(getCommand("titles")).setExecutor(cmd);
        Objects.requireNonNull(getCommand("titles")).setTabCompleter(cmd);
        getLogger().info("Pintland Titles ready: " + cards.places().places().size() + " places. Date source: " + dates.name() + ".");
    }

    @Override
    public void onDisable() {
        Bukkit.getMessenger().unregisterIncomingPluginChannel(this);
        Bukkit.getMessenger().unregisterOutgoingPluginChannel(this);
        if (cards != null) {
            cards.shutdown();
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        channel.forget(e.getPlayer());
        cards.visits().forget(e.getPlayer());
    }

    /**
     * Re-reads config.yml, places.json and the looks, fonts and art. Every card is drawn once as a
     * test before anything changes, so a broken file leaves the live cards untouched.
     *
     * @return what went wrong, or an empty list when the new set is live
     */
    public List<String> reloadEverything() {
        List<String> errors = new ArrayList<>();
        try {
            reloadConfig();
            TitlesConfig newConfig = TitlesConfig.from(getConfig());
            LookLibrary lib = LookLibrary.load(getFile().toPath(), getDataFolder().toPath());
            PlaceRegistry reg = PlaceRegistry.load(getDataFolder().toPath().resolve("places.json"));
            CardRenderer renderer = new CardRenderer(lib, reg.poiTemplate(), reg.tavernTemplate());
            for (Place p : reg.places().values()) {
                try {
                    renderer.first(p, List.of("Test line"));
                    renderer.ret(p, p.returnLines().isEmpty() ? "" : p.returnLines().get(0));
                } catch (RuntimeException e) {
                    errors.add(p.name() + " could not be drawn: " + e.getMessage());
                }
            }
            try {
                renderer.day(new com.pintland.titles.server.date.DayInfo("Brewsday", "in the 10th Keg of Veilfrost", "veilfrost", "Veilfrost", 466, 94, 2, 34), reg.day());
            } catch (RuntimeException e) {
                errors.add("The day card could not be drawn: " + e.getMessage());
            }
            if (!errors.isEmpty()) {
                return errors;
            }
            config = newConfig;
            looks = lib;
            dates = detectDates();
            cards.use(reg, renderer);
        } catch (PlaceRegistry.InvalidPlacesException e) {
            errors.add(e.getMessage());
            return errors;
        } catch (Exception e) {
            getLogger().log(Level.WARNING, "Reload failed", e);
            errors.add(e.getClass().getSimpleName() + ": " + e.getMessage());
            return errors;
        }
        // players with the mod: fetch the new pictures now, and look again at where they stand
        Bukkit.getOnlinePlayers().stream().filter(channel::isModded).forEach(cards::onReload);
        return errors;
    }

    /** Everything /titles check reports: placeholders, missing words, unknown regions, broken files. */
    public List<String> check() {
        List<String> out = new ArrayList<>(cards.places().notes());
        if (looks != null) {
            out.addAll(looks.problems());
            for (Place p : cards.places().places().values()) {
                if (p.town() && (looks.fonts().get(p.font()) == null || looks.awt(looks.fonts().get(p.font())) == null)) {
                    out.add(p.name() + ": font \"" + p.font() + "\" is missing, so it uses its look's first font");
                }
            }
        }
        if (regions != null) {
            Set<String> known = regions.allRegionIds();
            for (Place p : cards.places().places().values()) {
                if (!known.contains(p.region().toLowerCase(java.util.Locale.ROOT))) {
                    out.add(p.name() + ": no WorldGuard region called \"" + p.region() + "\" in any world");
                }
            }
        }
        return out;
    }

    /** Today on the Pintland calendar, for the day card. Empty without PintlandSeasons. */
    public java.util.Optional<com.pintland.titles.server.date.DayInfo> dayInfo() {
        return seasons != null && seasons.isEnabled() ? com.pintland.titles.server.date.DayInfo.fromSeasons(seasons, getLogger()) : java.util.Optional.empty();
    }

    private DateProvider detectDates() {
        seasons = Bukkit.getPluginManager().getPlugin("PintlandSeasons");
        if (seasons != null && seasons.isEnabled()) {
            SeasonsDateProvider p = SeasonsDateProvider.tryCreate(seasons, getLogger());
            if (p != null) {
                return p;
            }
            getLogger().warning("PintlandSeasons is installed but has no currentDate() method.");
        }
        return new PlaceholderDateProvider(config == null ? "" : config.dateFallback());
    }

    public TitlesConfig titlesConfig() { return config; }
    public DateProvider dates() { return dates; }
    public TitlesChannel channel() { return channel; }
    public CardService cards() { return cards; }
    public ArrivalListener arrivals() { return arrivals; }
    public Path dataPath() { return getDataFolder().toPath(); }
}
