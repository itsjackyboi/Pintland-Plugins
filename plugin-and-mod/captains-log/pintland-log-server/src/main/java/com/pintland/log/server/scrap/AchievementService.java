package com.pintland.log.server.scrap;

import com.google.gson.JsonObject;
import com.pintland.log.common.Envelope;
import com.pintland.log.common.Messages;
import com.pintland.log.common.Protocol;
import com.pintland.log.common.RichText;
import com.pintland.log.server.PintlandLogPlugin;
import com.pintland.log.server.db.LogRepository;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.advancement.Advancement;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.potion.PotionEffectType;

/**
 * Captain's Log achievements, read from achievements.yml. Each is a real advancement in the
 * "Captain's Log" tab (toast and Advancements screen) and an entry offered to the player's Log
 * through the inbox. Most unlock groups of scrapbook assets (catalog.json in the bundle); the
 * "starter" group is free for everyone.
 *
 * <p>Progress is counted from what the book already holds (pages, photos, the {@code seen}
 * table), so nothing has to be backfilled and an admin can change counts in the file at any time.
 * Earned achievements are remembered in {@code seen} (kind "ach") and never taken away.
 */
public final class AchievementService implements Listener {

    /** Client actions that count toward something. Anything else from a client is ignored. */
    private static final Set<String> CLIENT_KINDS = Set.of("stickers-placed", "searches", "ribbons", "style-changed",
            "quick-notes", "templates-saved");
    private static final Pattern SEASON = Pattern.compile("of ([A-Z][A-Za-z]+)");
    private static final Map<String, String> ICONS = Map.ofEntries(
            Map.entry("Journaling", "minecraft:writable_book"), Map.entry("Camera", "minecraft:spyglass"),
            Map.entry("Scrapbook", "minecraft:paper"), Map.entry("Field Guide", "minecraft:poppy"),
            Map.entry("Exploration", "minecraft:compass"), Map.entry("Postal", "minecraft:glass_bottle"),
            Map.entry("Book", "minecraft:book"), Map.entry("Treasure", "minecraft:filled_map"),
            Map.entry("Pintland", "minecraft:potion"), Map.entry("Crew", "minecraft:oak_boat"));

    private final PintlandLogPlugin plugin;
    private final Map<UUID, Long> respawnedAt = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastCheck = new ConcurrentHashMap<>();
    private volatile AchievementDefs defs;
    private volatile int pressableTotal;
    private boolean advancementsLoaded;

    public AchievementService(PintlandLogPlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public AchievementDefs defs() {
        return defs;
    }

    /** Read achievements.yml (copied out of the jar the first time). Bad rows are logged and skipped. */
    public void reload() {
        List<String> problems = new ArrayList<>();
        AchievementDefs d;
        try {
            File f = new File(plugin.getDataFolder(), "achievements.yml");
            if (!f.exists()) {
                plugin.saveResource("achievements.yml", false);
            }
            d = AchievementDefs.parse(new org.yaml.snakeyaml.Yaml().load(Files.readString(f.toPath(), StandardCharsets.UTF_8)), problems);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Could not read achievements.yml; no achievements this session", e);
            d = AchievementDefs.parse(Map.of(), problems);
        }
        problems.forEach(p -> plugin.getLogger().warning("achievements.yml: " + p));
        defs = d;
        int n = 0;
        for (Material m : Material.values()) {
            if (!m.isLegacy() && m.isItem() && FieldGuide.pressable(m)) {
                n++;
            }
        }
        pressableTotal = n;
        plugin.getLogger().info("Achievements: " + d.all().size() + " loaded");
    }

    // ---- vanilla advancements ------------------------------------------------------------------

    private static NamespacedKey key(String id) {
        return new NamespacedKey("pintland_log", id);
    }

    /**
     * Load the "Captain's Log" advancement tab: one branch per category, easiest first.
     * Advancements are added once per server start; new rows from /log reload appear after a restart.
     */
    @SuppressWarnings("deprecation")
    public void loadAdvancements() {
        if (advancementsLoaded) {
            return;
        }
        advancementsLoaded = true;
        try {
            if (Bukkit.getAdvancement(key("root")) == null) {
                Bukkit.getUnsafe().loadAdvancement(key("root"), json("Captain's Log", "Keep a log of your voyage across the Pintland Isles",
                        "minecraft:writable_book", null, "root"));
            }
            Map<String, String> lastInCat = new HashMap<>();
            for (AchievementDefs.Tier tier : AchievementDefs.Tier.values()) {
                for (AchievementDefs.Def d : defs.all()) {
                    if (d.tier() != tier) {
                        continue;
                    }
                    String parent = lastInCat.getOrDefault(d.cat(), "root");
                    if (Bukkit.getAdvancement(key(d.id())) == null) {
                        String frame = switch (d.tier()) {
                            case EASY, MEDIUM -> "task";
                            case HARD -> "goal";
                            case DEDICATED -> "challenge";
                        };
                        String desc = d.how() + (d.reward().isEmpty() ? "" : "\nUnlocks: " + d.reward());
                        Bukkit.getUnsafe().loadAdvancement(key(d.id()), json(d.name(), desc, ICONS.getOrDefault(d.cat(), "minecraft:paper"),
                                parent, frame));
                    }
                    lastInCat.put(d.cat(), d.id());
                }
            }
        } catch (Throwable t) {
            plugin.getLogger().log(Level.WARNING, "Could not add the Captain's Log advancement tab (achievements still work in the book)", t);
        }
    }

    private static String json(String title, String description, String icon, String parent, String frame) {
        boolean root = "root".equals(frame);
        JsonObject o = new JsonObject();
        JsonObject display = new JsonObject();
        JsonObject ic = new JsonObject();
        ic.addProperty("id", icon);
        display.add("icon", ic);
        display.addProperty("title", title);
        display.addProperty("description", description);
        display.addProperty("frame", root ? "task" : frame);
        display.addProperty("show_toast", !root);
        display.addProperty("announce_to_chat", false);
        if (root) {
            display.addProperty("background", "minecraft:block/spruce_planks");
        }
        o.add("display", display);
        if (parent != null) {
            o.addProperty("parent", "pintland_log:" + parent);
        }
        JsonObject criteria = new JsonObject();
        JsonObject done = new JsonObject();
        done.addProperty("trigger", "minecraft:impossible");
        criteria.add("done", done);
        o.add("criteria", criteria);
        return o.toString();
    }

    private static void grant(Player p, String id) {
        Advancement a = Bukkit.getAdvancement(key(id));
        if (a != null) {
            var progress = p.getAdvancementProgress(a);
            if (!progress.isDone()) {
                progress.awardCriteria("done");
            }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        grant(e.getPlayer(), "root"); // so the tab shows from the start
        Bukkit.getScheduler().runTaskLater(plugin, () -> check(e.getPlayer()), 100L);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        respawnedAt.put(e.getPlayer().getUniqueId(), System.currentTimeMillis());
    }

    // ---- counting --------------------------------------------------------------------------------

    /** Settings the counters need, read on the main thread and handed to the database thread. */
    private record Ctx(int places, int seasons, Pattern tavern, Set<String> kings) {}

    private Ctx ctx() {
        var cfg = plugin.getConfig();
        Pattern tavern;
        try {
            tavern = Pattern.compile(cfg.getString("achievements.tavern-pattern", "(?i).*(tavern|inn|pub).*"));
        } catch (Exception e) {
            tavern = Pattern.compile("(?i).*(tavern|inn|pub).*");
        }
        Set<String> kings = new HashSet<>();
        cfg.getStringList("achievements.liquor-kings").forEach(k -> kings.add(k.toLowerCase(Locale.ROOT)));
        return new Ctx(plugin.totalPlaces(), cfg.getInt("achievements.seasons", cfg.getInt("customization.seasons-for-sailor", 4)),
                tavern, kings);
    }

    /** Per-check cache so each seen kind or count is read once. Database thread only. */
    private final class Counter {
        final String uuid;
        final LogRepository repo;
        final LogRepository.Owner me;
        final Ctx ctx;
        final Map<String, Set<String>> seen = new HashMap<>();
        final Map<String, Integer> types = new HashMap<>();
        Map<String, int[]> fg;
        Set<String> earned;

        Counter(String uuid, Ctx ctx) {
            this.uuid = uuid;
            this.repo = plugin.repository();
            this.me = LogRepository.Owner.player(uuid);
            this.ctx = ctx;
        }

        Set<String> seen(String kind) throws SQLException {
            Set<String> s = seen.get(kind);
            if (s == null) {
                s = repo.seenKeys(uuid, kind);
                seen.put(kind, s);
            }
            return s;
        }

        int type(String type) throws SQLException {
            Integer n = types.get(type);
            if (n == null) {
                n = repo.countType(me, type, null);
                types.put(type, n);
            }
            return n;
        }

        Map<String, int[]> fg() throws SQLException {
            if (fg == null) {
                fg = FieldGuide.count(plugin.fieldGuide().categories(), seen("fg"));
            }
            return fg;
        }

        /** {have, need} for one achievement. */
        int[] progress(AchievementDefs.Def d) throws SQLException {
            int have, total = 0;
            switch (d.type()) {
                case "pages-written" -> have = type("journal-page");
                case "photos" -> have = type("photo");
                case "sketches" -> have = type("sketch");
                case "chapters" -> have = type("chapter");
                case "quotes" -> have = type("quote");
                case "pressed" -> have = type("pressed");
                case "artifacts" -> have = type("artifact");
                case "pressed-distinct" -> {
                    have = seen("pressed").size();
                    total = pressableTotal;
                }
                case "places", "place-stamps" -> {
                    have = seen("region").size();
                    total = ctx.places();
                }
                case "tavern-visits" -> have = (int) seen("region").stream().filter(r -> ctx.tavern().matcher(r).matches()).count();
                case "letters-received" -> have = seen("mail").size();
                case "king-letters" -> {
                    Set<String> from = new HashSet<>();
                    for (String k : seen("mail")) {
                        String sender = k.contains("|") ? k.substring(0, k.indexOf('|')).toLowerCase(Locale.ROOT) : "";
                        if (ctx.kings().contains(sender)) {
                            from.add(sender);
                        }
                    }
                    have = from.size();
                    total = ctx.kings().size();
                }
                case "inbox-kept" -> have = seen("inbox-kept").size();
                case "pages-arranged" -> have = seen("arranged").size();
                case "log-pages-arranged" -> have = seen("scrap").size();
                case "looks-used" -> {
                    have = seen("look").size();
                    total = com.pintland.log.common.Looks.IDS.length;
                }
                case "npc-portraits" -> have = seen("portrait").size();
                case "seasons" -> {
                    have = seen("season").size();
                    total = ctx.seasons();
                }
                case "fieldguide-category" -> {
                    int[] c = fg().get(d.arg());
                    have = c == null ? 0 : c[0];
                    total = c == null ? 0 : c[1];
                    return new int[] {have, Math.max(1, total)};
                }
                case "fieldguide-section", "fieldguide-all" -> {
                    have = 0;
                    for (var cat : plugin.fieldGuide().categories()) {
                        if ("fieldguide-all".equals(d.type()) || cat.section().equalsIgnoreCase(d.arg())) {
                            int[] c = fg().get(cat.id());
                            if (c != null) {
                                have += Math.min(c[0], c[1]);
                                total += c[1];
                            }
                        }
                    }
                    return new int[] {have, Math.max(1, total)};
                }
                case "stickers-owned" -> {
                    have = (int) plugin.extras().stickers(uuid).values().stream().filter(v -> v > 0).count();
                    total = plugin.stickers().catalogSize();
                }
                case "pintland-days" -> have = seen("pday").size();
                case "streak-days" -> have = AchievementDefs.longestStreak(seen("rday"));
                case "entries-kept" -> have = repo.countKept(me);
                case "concept-reports" -> have = seen("concept").size();
                case "crew-writes" -> have = seen("crew-write").size();
                case "maps-found" -> have = seen("treasure").size();
                case "flag" -> {
                    return new int[] {seen("flag").contains(d.arg()) ? 1 : 0, 1};
                }
                case "all-achievements" -> {
                    if (earned == null) {
                        earned = seen("ach");
                    }
                    have = (int) defs.all().stream().filter(x -> !x.id().equals(d.id()) && earned.contains(x.id())).count();
                    total = defs.all().size() - 1;
                    return new int[] {have, Math.max(1, total)};
                }
                // everything else is a plain count of tracked keys under the trigger's own name:
                // stickers-placed, searches, ribbons, style-changed, quick-notes, templates-saved,
                // bottles-thrown, bottles-found, my-bottles-found, maps-made, capsules-sealed,
                // capsules-opened, lecterns
                default -> have = seen(d.type()).size();
            }
            return new int[] {have, d.need(total)};
        }
    }

    /** Re-check every achievement for a player (throttled), earn what is due and send fresh progress. */
    public void check(Player p) {
        long now = System.currentTimeMillis();
        Long last = lastCheck.get(p.getUniqueId());
        if (last != null && now - last < 2000) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> check(p), 50L);
            return;
        }
        lastCheck.put(p.getUniqueId(), now);
        String uuid = p.getUniqueId().toString();
        Ctx ctx = ctx();
        AchievementDefs d = defs;
        plugin.database().submit(() -> {
            Counter c = new Counter(uuid, ctx);
            Set<String> earned = c.seen("ach");
            List<String> due = new ArrayList<>();
            // two passes: "earn every other achievement" can only be due once the rest are counted
            for (int pass = 0; pass < 2; pass++) {
                c.earned = new HashSet<>(earned);
                c.earned.addAll(due);
                for (AchievementDefs.Def def : d.all()) {
                    if (c.earned.contains(def.id()) || due.contains(def.id())) {
                        continue;
                    }
                    if ("all-achievements".equals(def.type()) && pass == 0) {
                        continue;
                    }
                    int[] pr = c.progress(def);
                    if (pr[0] >= pr[1]) {
                        due.add(def.id());
                    }
                }
            }
            return due;
        }).whenComplete((due, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (err != null) {
                plugin.getLogger().log(Level.WARNING, "Achievement check failed for " + p.getName(), err);
                return;
            }
            due.forEach(id -> earn(p, id));
            if (due.isEmpty()) {
                sendState(p);
            }
        }));
    }

    /** Earn one achievement (once ever): the toast, an entry offered to the Log, and its unlocks. Main thread. */
    public void earn(Player p, String id) {
        AchievementDefs.Def d = defs.get(id);
        if (d == null) {
            return;
        }
        String uuid = p.getUniqueId().toString();
        long now = System.currentTimeMillis();
        plugin.database().submit(() -> plugin.repository().markSeen(uuid, "ach", id, now)).whenComplete((first, err) -> {
            if (err != null || !Boolean.TRUE.equals(first)) {
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!p.isOnline()) {
                    return;
                }
                grant(p, id);
                JsonObject meta = new JsonObject();
                meta.addProperty("title", d.name());
                meta.addProperty("achievement", d.id());
                meta.addProperty("tier", d.tier().name().toLowerCase(Locale.ROOT));
                meta.addProperty("item", ICONS.getOrDefault(d.cat(), "minecraft:paper"));
                meta.addProperty("pageBreak", false);
                String text = d.how() + (d.reward().isEmpty() ? "" : " Unlocked for the scrapbook: " + d.reward() + ".");
                plugin.entries().writeInbox(p, "log", "achievement", text, meta);
                if (!d.reward().isEmpty()) {
                    plugin.shares().notice(p, "New in your scrapbook tray: " + d.reward());
                }
                sendState(p);
                check(p); // "earn everything" may now be due
            });
        });
    }

    /** Send unlocked groups and every achievement's progress to a modded client. */
    public void sendState(Player p) {
        if (!plugin.channel().isModded(p)) {
            return;
        }
        String uuid = p.getUniqueId().toString();
        Ctx ctx = ctx();
        AchievementDefs d = defs;
        boolean everything = plugin.getConfig().getBoolean("achievements.everything-unlocked", false);
        plugin.database().submit(() -> {
            Counter c = new Counter(uuid, ctx);
            Set<String> earned = c.seen("ach");
            c.earned = earned;
            List<Messages.AchievementInfo> infos = new ArrayList<>();
            for (AchievementDefs.Def def : d.all()) {
                int[] pr = c.progress(def);
                boolean got = earned.contains(def.id());
                infos.add(new Messages.AchievementInfo(def.id(), def.tier().name().toLowerCase(Locale.ROOT), def.cat(), def.name(), def.how(),
                        def.reward(), def.unlocks(), got ? pr[1] : Math.min(pr[0], pr[1]), pr[1], got, def.yours()));
            }
            return new Messages.ScrapState(new ArrayList<>(d.unlockedGroups(earned).keySet()), infos, everything);
        }).whenComplete((state, err) -> {
            if (err == null) {
                Bukkit.getScheduler().runTask(plugin, () -> plugin.channel().send(p, Envelope.json(Protocol.SCRAP_STATE, state)));
            } else {
                plugin.getLogger().log(Level.WARNING, "Could not send scrapbook unlocks to " + p.getName(), err);
            }
        });
    }

    // ---- hooks from the rest of the plugin -------------------------------------------------------

    /** Remember that a player did something countable (any thread is fine), then re-check if they are online. */
    public void track(String uuid, String kind, String key) {
        if (uuid == null || key == null) {
            return;
        }
        long now = System.currentTimeMillis();
        plugin.database().submit(() -> plugin.repository().markSeen(uuid, kind, key, now)).whenComplete((first, err) -> {
            if (err == null && Boolean.TRUE.equals(first)) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    try {
                        Player p = Bukkit.getPlayer(UUID.fromString(uuid));
                        if (p != null) {
                            check(p);
                        }
                    } catch (IllegalArgumentException ignored) {
                        // not a player uuid (e.g. "unknown" thrower)
                    }
                });
            }
        });
    }

    public void track(Player p, String kind, String key) {
        track(p.getUniqueId().toString(), kind, key);
    }

    /** Something done only on the client: placing a sticker, searching, laying a ribbon... */
    public void clientEvent(Player p, Messages.ScrapEvent e) {
        if (e == null || e.kind() == null || !CLIENT_KINDS.contains(e.kind())) {
            return;
        }
        String key = e.key() == null || e.key().isBlank() ? UUID.randomUUID().toString() : e.key();
        track(p, e.kind(), key.length() > 80 ? key.substring(0, 80) : key);
    }

    public void onPicture(Player p, String type, JsonObject meta) {
        if (meta != null && meta.has("sketchLook")) {
            track(p, "look", meta.get("sketchLook").getAsString());
        } else {
            check(p);
        }
    }

    public void countNpcPortrait(Player p, String npc) {
        track(p, "portrait", npc.toLowerCase(Locale.ROOT));
    }

    public void countArtifact(Player p, String name) {
        check(p);
    }

    public void onPressed(Player p, String flower) {
        track(p, "pressed", flower);
    }

    /** An entry was accepted from the inbox. */
    public void onAccepted(Player p, LogRepository.ItemView v) {
        track(p, "inbox-kept", v.id());
    }

    /** A page or arrangement the player made themselves: seasons, days, flags, Concepts, crews, arranging. */
    public void onPlayerWrote(Player p, String type, String tab, String meta, String body, String itemId) {
        var now = plugin.dates().now();
        Matcher m = SEASON.matcher(now.text() == null ? "" : now.text());
        if (m.find()) {
            track(p, "season", m.group(1));
        }
        if (now.absoluteDay() != null) {
            track(p, "pday", String.valueOf(now.absoluteDay()));
        }
        track(p, "rday", LocalDate.now().toString());
        boolean page = "journal-page".equals(type) || "note".equals(type) || "chapter".equals(type);
        if (page) {
            if (p.hasPotionEffect(PotionEffectType.NAUSEA)) {
                track(p, "flag", "nausea");
            }
            Long back = respawnedAt.get(p.getUniqueId());
            if (back != null && System.currentTimeMillis() - back < 60_000) {
                track(p, "flag", "respawn");
            }
            String word = plugin.getConfig().getString("achievements.concept-word", "concept").toLowerCase(Locale.ROOT);
            String plain = body == null ? "" : RichText.plain(body).toLowerCase(Locale.ROOT);
            if (!word.isBlank() && plain.contains(word)) {
                track(p, "concept", itemId);
            }
        }
        if (meta != null && meta.contains("\"water\"")) {
            track(p, "flag", "water");
        }
        if (tab != null && tab.startsWith("crew")) {
            track(p, "crew-write", itemId);
        }
        if (Protocol.TYPE_ARRANGEMENT.equals(type)) {
            track(p, "arranged", itemId);
            if (body != null && body.contains("\"tab\":\"log\"")) {
                track(p, "scrap", itemId);
            }
        }
        check(p);
    }

    /** For the status command: id to name. */
    public Map<String, String> titles() {
        Map<String, String> out = new LinkedHashMap<>();
        defs.all().forEach(d -> out.put(d.id(), d.name()));
        return out;
    }
}
