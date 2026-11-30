package com.pintland.titles.server.card;

import com.pintland.titles.common.Envelope;
import com.pintland.titles.common.Messages;
import com.pintland.titles.common.Protocol;
import com.pintland.titles.server.PintlandTitlesPlugin;
import com.pintland.titles.server.net.TitlesChannel;
import com.pintland.titles.server.place.Place;
import com.pintland.titles.server.place.PlaceRegistry;
import com.pintland.titles.server.render.CardRenderer;
import com.pintland.titles.server.render.CardRenderer.Card;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Decides which card a player gets and sends it. Cards are drawn on a background thread and kept by
 * their exact content (place, kind, words), so each distinct card is drawn once and every player
 * gets byte-identical images, which their mod then caches by hash.
 */
public final class CardService {

    private static final int MAX_CACHED_CARDS = 300;

    private final PintlandTitlesPlugin plugin;
    private final Visits visits;
    private final ExecutorService render = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "PintlandTitles-render");
        t.setDaemon(true);
        return t;
    });
    private final Map<String, CompletableFuture<Card>> cards = new ConcurrentHashMap<>();
    private final Map<String, byte[]> pngs = new ConcurrentHashMap<>();
    private volatile CardRenderer renderer;
    private volatile PlaceRegistry places = PlaceRegistry.empty();

    public CardService(PintlandTitlesPlugin plugin, Visits visits) {
        this.plugin = plugin;
        this.visits = visits;
    }

    public Visits visits() {
        return visits;
    }

    public PlaceRegistry places() {
        return places;
    }

    /** Swap in a new set of places and looks. Cards already drawn are dropped and redrawn on demand. */
    public void use(PlaceRegistry places, CardRenderer renderer) {
        this.places = places;
        this.renderer = renderer;
        cards.clear();
        pngs.clear();
    }

    public void shutdown() {
        render.shutdownNow();
    }

    /** A card image by hash, for a client that asked for it. */
    public byte[] png(String sha1) {
        return pngs.get(sha1);
    }

    // ---- words -----------------------------------------------------------------------------

    /** The small lines under the tagline: today's date and a rumor. */
    List<String> linesFor(Place p) {
        List<String> lines = new ArrayList<>();
        if (!p.town()) {
            return lines; // taverns and points of interest: just the name and their one first-entry line
        }
        if (p.showDate()) {
            String date = plugin.dates().now().text();
            if (date != null && !date.isBlank()) {
                lines.add(date);
            }
        }
        if (p.showRumor() && !p.rumors().isEmpty()) {
            List<String> r = p.rumors();
            int i = switch (plugin.titlesConfig().rumorRotation()) {
                case "first" -> 0;
                case "random" -> ThreadLocalRandom.current().nextInt(r.size());
                // one rumor per real day, the same for everyone, and not the same index in every town
                default -> (int) Math.floorMod(LocalDate.now(ZoneOffset.UTC).toEpochDay() + p.id().hashCode(), (long) r.size());
            };
            lines.add(r.get(i));
        }
        return lines;
    }

    // ---- drawing ---------------------------------------------------------------------------

    public CompletableFuture<Card> first(Place p) {
        List<String> lines = linesFor(p);
        return draw("first|" + p.id() + "|" + String.join("\n", lines), () -> renderer.first(p, lines));
    }

    /** Today's day card, or empty when the Seasons plugin can't tell us the date. */
    public java.util.Optional<CompletableFuture<Card>> day() {
        return plugin.dayInfo().map(info -> {
            Place.DaySettings s = places.day();
            return draw("day|" + info + "|" + s, () -> renderer.day(info, s));
        });
    }

    public CompletableFuture<Card> ret(Place p, String line) {
        return draw("return|" + p.id() + "|" + line, () -> renderer.ret(p, line));
    }

    private CompletableFuture<Card> draw(String key, java.util.function.Supplier<Card> how) {
        if (cards.size() > MAX_CACHED_CARDS) {
            cards.clear(); // dates and random rumors make new cards over time; start fresh rather than grow
        }
        CardRenderer r = renderer;
        return cards.computeIfAbsent(key, k -> CompletableFuture.supplyAsync(() -> {
            if (r == null) {
                throw new IllegalStateException("cards are not loaded");
            }
            Card c = how.get();
            c.layers().forEach(l -> pngs.put(l.sha1(), l.png()));
            return c;
        }, render));
    }

    /** Draws today's cards for every place (in the background) and returns their image hashes. */
    public CompletableFuture<Set<String>> drawAll() {
        List<CompletableFuture<Card>> all = new ArrayList<>();
        day().ifPresent(all::add);
        for (Place p : places.places().values()) {
            all.add(first(p));
            for (String line : p.returnLines()) {
                all.add(ret(p, line));
            }
        }
        return CompletableFuture.allOf(all.toArray(CompletableFuture[]::new)).handle((v, err) -> {
            Set<String> hashes = new LinkedHashSet<>();
            for (CompletableFuture<Card> f : all) {
                if (!f.isCompletedExceptionally()) {
                    f.join().layers().forEach(l -> hashes.add(l.sha1()));
                }
            }
            return hashes;
        });
    }

    // ---- showing ---------------------------------------------------------------------------

    /** A modded player has just been welcomed: start their image download, then look where they stand. */
    public void onModdedJoin(Player player) {
        drawAll().thenAccept(hashes -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                plugin.channel().preload(player, hashes);
            }
        }));
        // Today's date first, then (once it is on its way) the place they are standing in. The mod
        // plays them one after the other, never on top of each other.
        TitlesChannel.Session s = plugin.channel().session(player);
        java.util.Optional<CompletableFuture<Card>> day = plugin.titlesConfig().dayCardOnJoin() && s != null && s.can(Protocol.CAP_DAY)
                ? day() : java.util.Optional.empty();
        if (day.isPresent()) {
            send(player, day.get(), () -> primeArrivals(player));
        } else {
            primeArrivals(player);
        }
    }

    /** After /titles reload: fetch the new pictures and look where they stand, but don't replay the day card. */
    public void onReload(Player player) {
        drawAll().thenAccept(hashes -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                plugin.channel().preload(player, hashes);
            }
        }));
        primeArrivals(player);
    }

    private void primeArrivals(Player player) {
        if (plugin.arrivals() != null && player.isOnline()) {
            plugin.arrivals().prime(player);
        }
    }

    /** /titles preview day */
    public boolean previewDay(Player player) {
        java.util.Optional<CompletableFuture<Card>> d = day();
        d.ifPresent(f -> send(player, f));
        return d.isPresent();
    }

    /**
     * A player walked into a place. First entry this session: the full card. Later entries that session:
     * the re-entry card (the corner scroll, or for a tavern its small sign), unless it showed for this
     * place a moment ago. Players without the mod are skipped entirely.
     */
    public void arrive(Player player, Place place, boolean quietIfSeen) {
        if (!plugin.channel().isModded(player)) {
            return;
        }
        long now = System.currentTimeMillis();
        TitlesChannel.Session s = plugin.channel().session(player);
        if (!visits.hasSeen(player, place.id())) {
            if (!s.can(Protocol.CAP_FIRST)) return;
            visits.markSeen(player, place.id());
            visits.shown(player, place.id(), now);
            send(player, first(place));
        } else if (!quietIfSeen && plugin.titlesConfig().scrollOnReturn() && s.can(Protocol.CAP_RETURN)
                && !visits.coolingDown(player, place.id(), plugin.titlesConfig().cooldownSeconds(), now)) {
            visits.shown(player, place.id(), now);
            send(player, ret(place, pickReturnLine(place)));
        }
    }

    /** /titles preview: shows a card to one player without touching their visits. */
    public void preview(Player player, Place place, boolean returnCard) {
        send(player, returnCard ? ret(place, pickReturnLine(place)) : first(place));
    }

    private static String pickReturnLine(Place p) {
        List<String> l = p.returnLines();
        return l.isEmpty() ? "" : l.get(ThreadLocalRandom.current().nextInt(l.size()));
    }

    private void send(Player player, CompletableFuture<Card> card) {
        send(player, card, () -> { });
    }

    /** Sends a card once it is drawn, then runs {@code after} on the main thread (even if drawing failed). */
    private void send(Player player, CompletableFuture<Card> card, Runnable after) {
        card.whenComplete((c, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            try {
                sendNow(player, c, err);
            } finally {
                after.run();
            }
        }));
    }

    private void sendNow(Player player, Card c, Throwable err) {
        {
            if (err != null) {
                plugin.getLogger().log(Level.WARNING, "Could not draw a title card", err);
                return;
            }
            if (!player.isOnline()) return;
            TitlesChannel.Session s = plugin.channel().session(player);
            if (s == null) return;
            String effect = s.can("fx:" + c.effect()) ? c.effect() : "fade";
            Messages.Show show = new Messages.Show(c.place(), c.kind(), CardRenderer.GW, CardRenderer.GH, c.card(),
                    c.layers().stream().map(CardRenderer.Layer::message).toList(), effect, c.stagger(),
                    c.openMs(), c.holdMs(), c.outMs(), c.sounds());
            plugin.channel().send(player, Envelope.json(Protocol.SHOW, show));
        }
    }
}
