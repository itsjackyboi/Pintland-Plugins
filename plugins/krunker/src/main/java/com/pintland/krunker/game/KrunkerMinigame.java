package com.pintland.krunker.game;

import com.pintland.krunker.KrunkerPlugin;
import com.pintland.krunker.place.TownSpots;
import com.pintland.krunker.rules.ModeCatalog;
import com.pintland.krunker.rules.ModeType;
import com.pintland.krunker.rules.Style;
import com.pintland.krunker.rules.modes.CaptureTheFlag;
import com.pintland.minigameshub.api.AreaRequest;
import com.pintland.minigameshub.api.GamePlace;
import com.pintland.minigameshub.api.LeaveReason;
import com.pintland.minigameshub.api.Minigame;
import com.pintland.minigameshub.api.MinigameMatch;
import com.pintland.minigameshub.api.MinigameTown;
import com.pintland.minigameshub.api.OptionVote;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Krunker as the minigames hub sees it: one entry in the vote, with a mode and a style to vote on. */
public final class KrunkerMinigame implements Minigame {

    public static final String ID = "krunker";
    private static final int SMALLEST = 30;

    private record Forced(ModeType mode, Style style) {}

    private final KrunkerPlugin plugin;
    private LiveMatch live;
    private Forced forced;

    public KrunkerMinigame(KrunkerPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int apiVersion() {
        return 2;
    }

    @Override
    public String displayName() {
        return "Krunker";
    }

    private String plain(String key) {
        return PlainTextComponentSerializer.plainText().serialize(plugin.texts().get(key));
    }

    @Override
    public List<String> description() {
        return List.of(plain("vote-line-1"), plain("vote-line-2"));
    }

    @Override
    public Material icon() {
        return Material.CROSSBOW;
    }

    @Override
    public int minPlayers() {
        return plugin.enabledModes().stream().mapToInt(ModeType::minPlayers).min().orElse(2);
    }

    @Override
    public int maxPlayers() {
        return Math.max(minPlayers(), plugin.getConfig().getInt("max-players", 12));
    }

    @Override
    public Set<GamePlace> places() {
        return Set.of(GamePlace.TOWN, GamePlace.WILD);
    }

    @Override
    public List<String> commands() {
        return List.of("krunker");
    }

    @Override
    public String unavailableReason() {
        if (live != null) return "it's still running";
        if (plugin.classes().isEmpty()) return "classes.yml has no class that works";
        return plugin.enabledModes().isEmpty() ? "every mode is switched off" : null;
    }

    /** One pop-up with both questions. The hub draws three of the modes this many players can play. */
    @Override
    public List<OptionVote> optionVotes() {
        List<OptionVote.Choice> modes = new ArrayList<>(), styles = new ArrayList<>();
        for (ModeType m : forced != null ? List.of(forced.mode) : plugin.enabledModes()) {
            modes.add(new OptionVote.Choice(m.id(), plain("mode-" + m.id()), icon(m), plain("about-" + m.id())).needs(m.minPlayers()));
        }
        for (Style s : forced != null ? List.of(forced.style) : List.of(Style.values())) {
            styles.add(new OptionVote.Choice(s.id(), plain("style-" + s.id()),
                    s == Style.NORMAL ? Material.IRON_SWORD : Material.DIAMOND_SWORD, plain("about-" + s.id())));
        }
        return List.of(new OptionVote("mode", plain("vote-mode"), modes, 1), new OptionVote("style", plain("vote-style"), styles, 1));
    }

    private static Material icon(ModeType m) {
        return switch (m.id()) {
            case "ffa" -> Material.IRON_SWORD;
            case "gungame" -> Material.BOW;
            case "koth" -> Material.GOLDEN_HELMET;
            case "oitc" -> Material.ARROW;
            case "bounty" -> Material.COMPASS;
            case "tdm" -> Material.SHIELD;
            case "confirmed" -> Material.NAME_TAG;
            case "ctf" -> Material.RED_BANNER;
            default -> Material.TOTEM_OF_UNDYING;
        };
    }

    @Override
    public AreaRequest area(MinigameTown town, Map<String, String> options, int players) {
        String key = players <= 3 ? "small" : players <= 6 ? "medium" : "large";
        int size = Math.max(SMALLEST, plugin.getConfig().getInt("area." + key, players <= 3 ? 60 : players <= 6 ? 80 : 110));
        ModeType mode = options.get("mode") == null ? null : ModeCatalog.byId(options.get("mode"));
        TownSpots.Saved saved = town == null ? TownSpots.Saved.NONE : plugin.spots().get(town.id());
        boolean ctf = mode == CaptureTheFlag.TYPE;
        // A play area can be redrawn after its spots were set: the ones outside it now don't count.
        List<Location> spawns = saved.spawns().stream().filter(l -> town.contains(l)).toList();
        boolean bases = saved.bases() && town.contains(saved.red()) && town.contains(saved.blue());
        // Two bases that far apart need more room than the other modes.
        int least = ctf && !bases ? (int) Math.ceil(plugin.getConfig().getDouble("area.flag-distance", 40) * 1.3) : SMALLEST;
        AreaRequest want = new AreaRequest(Math.max(size, least), least, 200, true, true);
        List<Location> must = new ArrayList<>();
        if (mode != null && spawns.size() >= 4) must.addAll(spawns);
        if (ctf && bases) must.addAll(List.of(saved.red(), saved.blue()));
        if (mode != null && mode.id().equals("koth")) must.addAll(saved.zones().stream().filter(l -> town.contains(l)).toList());
        return must.isEmpty() ? want : want.covering(must);
    }

    @Override
    public void start(MinigameMatch match) {
        ModeType mode = ModeCatalog.byId(match.option("mode"));
        if (mode == null) throw new IllegalStateException("no mode was voted for");
        live = new LiveMatch(plugin, match, mode, Style.valueOf(match.option("style").toUpperCase(java.util.Locale.ROOT)));
        try {
            live.start();
        } catch (RuntimeException e) {
            if (live != null) live.close();
            throw e;
        }
    }

    @Override
    public void stop(MinigameMatch match) {
        if (live != null) live.close();
    }

    void ended(LiveMatch ended) {
        if (live == ended) live = null;
    }

    @Override
    public boolean playerLeft(MinigameMatch match, UUID player, LeaveReason reason) {
        return live != null && live.left(player);
    }

    // ---- for the command ----

    /** Opens the class pop-up during a match. False if there is none to open. */
    public boolean openClasses(Player p) {
        return live != null && live.openClasses(p);
    }

    /** Runs the hub's own solo test, with this mode and style as the only choices. */
    public void test(Player admin, ModeType mode, Style style, String place) {
        // A command inside a command only runs once the first is over, so this waits for the next tick.
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            forced = new Forced(mode, style);
            try {
                admin.performCommand("minigames test " + ID + (place == null ? "" : " " + place));
            } finally {
                forced = null;
            }
        });
    }
}
