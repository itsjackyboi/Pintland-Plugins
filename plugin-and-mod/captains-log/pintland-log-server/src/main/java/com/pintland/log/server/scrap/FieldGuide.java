package com.pintland.log.server.scrap;

import com.google.gson.JsonObject;
import com.pintland.log.server.PintlandLogPlugin;
import java.util.Map;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Tag;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * The field guide: specimen plates for the first creature of each kind a player bests and the
 * first flower or sapling they pick (survival and adventure only), plus plates drawn on request:
 * {@code /log draw} for an item with a /lore tag, {@code /log press} to press a held flower.
 */
public final class FieldGuide implements Listener {

    private final PintlandLogPlugin plugin;

    public FieldGuide(PintlandLogPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean counts(Player p) {
        return plugin.logConfig().eventEnabled("specimen") && plugin.logConfig().eventAllowsMode("specimen", p.getGameMode().name());
    }

    /** 0.4.0: the guide fills from photos and sketches only, so kills no longer add plates. */
    public void onKill(EntityDeathEvent e) {
        LivingEntity dead = e.getEntity();
        Player p = dead.getKiller();
        if (p == null || dead instanceof Player || !counts(p)) {
            return;
        }
        String key = dead.getType().getKey().getKey();
        String name = pretty(key);
        String egg = "minecraft:" + key + "_spawn_egg";
        boolean hasEgg = Registry.MATERIAL.get(NamespacedKey.minecraft(key + "_spawn_egg")) != null;
        record(p, "fauna", key, name, hasEgg ? egg : "minecraft:bone", "specimen-fauna");
    }

    /** 0.4.0: picking no longer adds plates (photos and sketches only). */
    public void onPick(BlockBreakEvent e) {
        Material m = e.getBlock().getType();
        if (!(Tag.FLOWERS.isTagged(m) || Tag.SAPLINGS.isTagged(m) || m == Material.RED_MUSHROOM || m == Material.BROWN_MUSHROOM
                || m == Material.FERN || m == Material.SWEET_BERRY_BUSH || m == Material.CACTUS || m == Material.SUGAR_CANE)) {
            return;
        }
        if (!counts(e.getPlayer())) {
            return;
        }
        String key = m.getKey().getKey();
        Material item = m == Material.SWEET_BERRY_BUSH ? Material.SWEET_BERRIES : m.isItem() ? m : Material.SHORT_GRASS;
        record(e.getPlayer(), "flora", key, pretty(key), item.getKey().toString(), "specimen-flora");
    }

    private void record(Player p, String kind, String key, String name, String item, String template) {
        if (!plugin.prefs().wants(p.getUniqueId(), "specimen")) {
            return; // the player switched field guide plates off
        }
        String uuid = p.getUniqueId().toString();
        long now = System.currentTimeMillis();
        plugin.database().submit(() -> plugin.repository().markSeen(uuid, kind, key, now)).whenComplete((first, err) -> {
            if (err != null || !Boolean.TRUE.equals(first)) {
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!p.isOnline()) {
                    return;
                }
                JsonObject meta = plate(name, item, kind);
                meta.addProperty("latin", latin(key));
                String region = plugin.regionAt(p.getLocation());
                String text = plugin.templates().render(template, uuid, Map.of(
                        "name", name, "latin", latin(key),
                        "location", region == null ? "the open sea" : plugin.firstVisitNames().apply(region)));
                plugin.entries().writeRaw(p, plugin.prefs().route(p.getUniqueId(), plugin.prefs().decide(p.getUniqueId(), "specimen",
                        Map.of(), "fieldguide", null).tab()), "specimen", text, meta);
            });
        });
    }

    /** /log draw: a plate of the held item with its name and lore. Returns a message for the player. */
    public String draw(Player p) {
        ItemStack stack = p.getInventory().getItemInMainHand();
        ItemMeta im = stack.getItemMeta();
        if (stack.getType().isAir() || im == null || !im.hasLore()) {
            return "Hold an item with a lore tag to draw it into your field guide.";
        }
        String name = PlainTextComponentSerializer.plainText().serialize(stack.effectiveName());
        StringBuilder lore = new StringBuilder();
        for (var line : im.lore()) {
            lore.append(PlainTextComponentSerializer.plainText().serialize(line)).append('\n');
        }
        JsonObject meta = plate(name, stack.getType().getKey().toString(), "relic");
        plugin.entries().writeRaw(p, "fieldguide", "relic", lore.toString().strip(), meta);
        return "Drew " + name + " into your field guide.";
    }

    /** Things that can go in the flower press, beyond the flower, sapling and leaf tags. */
    private static final java.util.Set<String> PRESSABLE = java.util.Set.of("fern", "large_fern", "short_grass", "tall_grass",
            "vine", "lily_pad", "seagrass", "kelp", "sea_pickle", "red_mushroom", "brown_mushroom", "feather", "glow_lichen",
            "azalea", "flowering_azalea", "pink_petals", "spore_blossom", "dead_bush", "hanging_roots", "moss_carpet",
            "wildflowers", "leaf_litter", "cactus_flower", "firefly_bush", "short_dry_grass", "tall_dry_grass", "bush",
            "sweet_berries", "glow_berries", "cocoa_beans", "wheat", "sugar_cane", "bamboo", "twisting_vines", "weeping_vines",
            "crimson_roots", "warped_roots", "nether_sprouts", "crimson_fungus", "warped_fungus", "pitcher_plant", "torchflower");

    public static boolean pressable(Material m) {
        return Tag.FLOWERS.isTagged(m) || Tag.SAPLINGS.isTagged(m) || Tag.LEAVES.isTagged(m) || PRESSABLE.contains(m.getKey().getKey());
    }

    /** /log press: press the held item. */
    public String press(Player p) {
        return pressItem(p, p.getInventory().getItemInMainHand());
    }

    /** From the press screen in the book: "press" one of these from the player's inventory. */
    public void pressAction(Player p, com.pintland.log.common.Messages.PressAction a) {
        if (a == null || !"press".equals(a.action()) || a.item() == null) {
            return;
        }
        Material m = Material.matchMaterial(a.item());
        ItemStack found = null;
        if (m != null) {
            for (ItemStack s : p.getInventory().getContents()) {
                if (s != null && s.getType() == m) {
                    found = s;
                    break;
                }
            }
        }
        plugin.shares().notice(p, found == null ? "You aren't carrying that any more." : pressItem(p, found));
    }

    /**
     * Put an item in the press. It becomes a "pressed" page straight away, marked as still in the
     * press until {@code press-minutes} have passed; then it is flattened and the player is told.
     */
    private String pressItem(Player p, ItemStack stack) {
        Material m = stack.getType();
        if (m.isAir() || !pressable(m)) {
            return "That won't press. Try a flower, a leaf, a fern, a feather or a sapling.";
        }
        var rules = plugin.logConfig().customization();
        String name = PlainTextComponentSerializer.plainText().serialize(stack.effectiveName());
        JsonObject meta = plate(name, m.getKey().toString(), "pressed");
        meta.addProperty("pressed", true);
        meta.addProperty("latin", latin(m.getKey().getKey()));
        long ready = System.currentTimeMillis() + rules.pressMinutes() * 60_000L;
        if (rules.pressMinutes() > 0) {
            meta.addProperty("pressing", true);
            meta.addProperty("readyAt", ready);
        }
        plugin.achievements().onPressed(p, m.getKey().getKey());
        if (rules.pressConsumesItem()) {
            stack.setAmount(stack.getAmount() - 1);
        }
        String region = plugin.regionAt(p.getLocation());
        String where = region == null ? "the open sea" : plugin.firstVisitNames().apply(region);
        plugin.entries().writeRaw(p, plugin.prefs().route(p.getUniqueId(), "fieldguide"), "pressed",
                "Found at " + where + ", " + plugin.dates().now().text() + ".", meta);
        return rules.pressMinutes() > 0
                ? "The " + name + " is in the press. It will be ready in " + rules.pressMinutes() + " minute(s)."
                : "Pressed a " + name + " between the pages.";
    }

    /** Every 30 seconds: flatten anything whose time in the press is up, for players online. */
    public void schedulePress() {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            long now = System.currentTimeMillis();
            for (Player p : Bukkit.getOnlinePlayers()) {
                String uuid = p.getUniqueId().toString();
                plugin.database().submit(() -> {
                    var repo = plugin.repository();
                    java.util.List<com.pintland.log.server.db.LogRepository.ItemView> done = new java.util.ArrayList<>();
                    for (String id : repo.duePresses(com.pintland.log.server.db.LogRepository.Owner.player(uuid), now)) {
                        repo.setMetaFlag(id, "pressing", false);
                        repo.get(id).ifPresent(done::add);
                    }
                    return done;
                }).whenComplete((done, err) -> {
                    if (err != null || done.isEmpty()) {
                        return;
                    }
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        for (var v : done) {
                            plugin.channel().pushEntry(p, com.pintland.log.server.entry.EntryService.Dto.entry(v));
                            plugin.shares().notice(p, "Your pressed " + titleOf(v) + " is ready. It's in your field guide.");
                        }
                    });
                });
            }
        }, 200L, 600L);
    }

    private static String titleOf(com.pintland.log.server.db.LogRepository.ItemView v) {
        try {
            return com.google.gson.JsonParser.parseString(v.meta()).getAsJsonObject().get("title").getAsString().toLowerCase(java.util.Locale.ROOT);
        } catch (RuntimeException e) {
            return "flower";
        }
    }

    // ---- the guide's four categories (field-guide.yml) -----------------------------------------

    /** One category: id, section ("Overworld"), name ("Plants") and its species ids. */
    public record Category(String id, String section, String name, java.util.List<String> ids) {}

    private java.util.List<Category> categories;

    @SuppressWarnings("unchecked")
    public java.util.List<Category> categories() {
        if (categories != null) {
            return categories;
        }
        java.util.List<Category> out = new java.util.ArrayList<>();
        try {
            java.io.File f = new java.io.File(plugin.getDataFolder(), "field-guide.yml");
            if (!f.exists()) {
                plugin.saveResource("field-guide.yml", false);
            }
            Object y = new org.yaml.snakeyaml.Yaml().load(java.nio.file.Files.readString(f.toPath()));
            if (y instanceof Map<?, ?> m && m.get("categories") instanceof Map<?, ?> cats) {
                for (Map.Entry<?, ?> e : cats.entrySet()) {
                    if (e.getValue() instanceof Map<?, ?> c) {
                        java.util.List<String> ids = new java.util.ArrayList<>();
                        if (c.get("ids") instanceof java.util.List<?> l) {
                            l.forEach(x -> ids.add(String.valueOf(x).toLowerCase(java.util.Locale.ROOT)));
                        }
                        out.add(new Category(String.valueOf(e.getKey()), String.valueOf(((Map<String, Object>) c).getOrDefault("section", "")),
                                String.valueOf(((Map<String, Object>) c).getOrDefault("name", e.getKey())), ids));
                    }
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Could not read field-guide.yml: " + e.getMessage());
        }
        categories = out;
        return out;
    }

    public void reload() {
        categories = null;
    }

    public Category categoryOf(String key) {
        for (Category c : categories()) {
            if (c.ids().contains(key)) {
                return c;
            }
        }
        return null;
    }

    /** Counts per category from the species this player has seen: [have, total], in file order. */
    public static java.util.Map<String, int[]> count(java.util.List<Category> cats, java.util.Set<String> seen) {
        java.util.Map<String, int[]> out = new java.util.LinkedHashMap<>();
        for (Category c : cats) {
            int have = 0;
            for (String id : c.ids()) {
                if (seen.contains(id)) {
                    have++;
                }
            }
            out.put(c.id(), new int[] {have, c.ids().size()});
        }
        return out;
    }

    /**
     * A living thing was photographed or sketched as the subject. The first time a species from
     * the guide is captured, a plate (with that very picture) waits in the inbox for the guide.
     */
    public void fromPicture(Player p, String key, String imageId, int rev) {
        Category cat = categoryOf(key);
        if (cat == null) {
            return;
        }
        String uuid = p.getUniqueId().toString();
        long now = System.currentTimeMillis();
        plugin.database().submit(() -> plugin.repository().markSeen(uuid, "fg", key, now)).whenComplete((first, err) -> {
            if (err != null || !Boolean.TRUE.equals(first)) {
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!p.isOnline()) {
                    return;
                }
                JsonObject meta = new JsonObject();
                meta.addProperty("title", pretty(key));
                meta.addProperty("latin", latin(key));
                meta.addProperty("category", cat.id());
                meta.addProperty("image", true);
                meta.addProperty("ref", imageId);
                meta.addProperty("refRev", rev);
                meta.addProperty("tape", true);
                String region = plugin.regionAt(p.getLocation());
                String where = region == null ? "the open sea" : plugin.firstVisitNames().apply(region);
                String template = cat.id().endsWith("plants") ? "specimen-flora" : "specimen-fauna";
                String text = plugin.templates().render(template, uuid, Map.of("name", pretty(key), "latin", latin(key), "location", where));
                plugin.entries().writeInbox(p, "fieldguide", "specimen", text, meta);
                sendCounts(p);
                plugin.achievements().check(p);
            });
        });
    }

    public void sendCounts(Player p) {
        String uuid = p.getUniqueId().toString();
        java.util.List<Category> cats = categories();
        plugin.database().submit(() -> plugin.repository().seenKeys(uuid, "fg")).whenComplete((seen, err) -> {
            if (err != null) {
                return;
            }
            java.util.Map<String, int[]> counts = count(cats, seen);
            java.util.List<com.pintland.log.common.Messages.FieldGuideCategory> list = new java.util.ArrayList<>();
            for (Category c : cats) {
                int[] hc = counts.get(c.id());
                list.add(new com.pintland.log.common.Messages.FieldGuideCategory(c.id(), c.section(), c.name(), hc[0], hc[1]));
            }
            Bukkit.getScheduler().runTask(plugin, () -> plugin.channel().send(p, com.pintland.log.common.Envelope.json(
                    com.pintland.log.common.Protocol.FIELD_GUIDE, new com.pintland.log.common.Messages.FieldGuideCounts(list))));
        });
    }

    private static JsonObject plate(String title, String item, String kind) {
        JsonObject meta = new JsonObject();
        meta.addProperty("title", title);
        meta.addProperty("item", item);
        meta.addProperty("kind", kind);
        return meta;
    }

    static String pretty(String key) {
        return SpecimenNames.pretty(key);
    }

    static String latin(String key) {
        return SpecimenNames.latin(key);
    }
}
