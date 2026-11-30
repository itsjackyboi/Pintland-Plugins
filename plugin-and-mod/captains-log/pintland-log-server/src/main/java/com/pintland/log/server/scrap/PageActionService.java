package com.pintland.log.server.scrap;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pintland.log.common.Messages;
import com.pintland.log.server.PintlandLogPlugin;
import com.pintland.log.server.command.VanillaBook;
import com.pintland.log.server.db.ExtrasRepository;
import com.pintland.log.server.db.LogRepository;
import com.pintland.log.server.entry.EntryService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Lectern;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/**
 * Things done to a page that reach into the world:
 * <ul>
 *   <li><b>Message in a bottle</b>: a page sealed in a bottle and thrown in water washes up on a
 *       shore 50 to 100 blocks away, and keeps washing up somewhere else in that ring until someone
 *       picks it up; the finder gets the page in their inbox with the sender's seal.</li>
 *   <li><b>Treasure maps</b>: a map page torn out as an item that gives warmer/colder hints, and
 *       whoever reaches the X can copy the map into their own book.</li>
 *   <li><b>Time capsules</b>: a page sealed until a real or Pintland date; the server keeps its
 *       words hidden until then, and unseals it on the day.</li>
 *   <li><b>Lecterns</b>: pages placed on a lectern as a written book anyone can read.</li>
 * </ul>
 * The player's own pages are never removed by any of this: bottles, maps and lecterns carry copies.
 */
public final class PageActionService implements Listener {

    private final PintlandLogPlugin plugin;
    private final NamespacedKey bottleKey, bottlePage, mapKey;
    private final Map<UUID, Long> tracked = new ConcurrentHashMap<>(); // thrown bottle entity -> thrown at
    private final Map<UUID, Double> lastDistance = new ConcurrentHashMap<>();
    private final Random random = new Random();

    public PageActionService(PintlandLogPlugin plugin) {
        this.plugin = plugin;
        this.bottleKey = new NamespacedKey(plugin, "bottle");
        this.bottlePage = new NamespacedKey(plugin, "bottle_page");
        this.mapKey = new NamespacedKey(plugin, "treasure");
    }

    private ExtrasRepository extras() {
        return plugin.extras();
    }

    public void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::watchThrown, 20L, 10L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::driftBottles, 200L, 1200L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::treasureHints, 40L, 20L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::openCapsules, 100L, 600L);
    }

    public void handle(Player p, Messages.PageAction a) {
        if (a == null || a.action() == null) {
            return;
        }
        switch (a.action()) {
            case "bottle" -> withOwnItem(p, a.itemId(), v -> giveBottle(p, v));
            case "map-make" -> makeMap(p, a.note());
            case "map" -> withOwnItem(p, a.itemId(), v -> giveMap(p, v));
            case "capsule" -> withOwnItem(p, a.itemId(), v -> seal(p, v, a.until(), a.pintland()));
            case "lectern" -> placeOnLectern(p, a.items());
            case "lectern-take" -> takeFromLectern(p);
            case "file" -> withOwnItem(p, a.itemId(), v -> fileIntoTab(p, v, a.note(), a.items() == null || a.items().isEmpty() ? null : a.items().get(0)));
            default -> { }
        }
    }

    /**
     * Pictures are saved to the Gallery the moment they are taken; choosing a tab then adds a copy
     * to the end of that tab. The copy points at the Gallery's picture, so nothing is stored twice.
     */
    private void fileIntoTab(Player p, LogRepository.ItemView v, String tab, String wantedId) {
        if (tab == null || "photos".equals(tab) || v.meta() == null || !v.meta().contains("\"image\"")) {
            return;
        }
        if (tab.startsWith("crew:") || !plugin.prefs().hasTab(p.getUniqueId(), tab)) {
            plugin.shares().notice(p, "Kept in your Gallery; that tab isn't one you can add pictures to.");
            return;
        }
        com.google.gson.JsonObject meta;
        try {
            meta = com.google.gson.JsonParser.parseString(v.meta()).getAsJsonObject();
        } catch (RuntimeException e) {
            return;
        }
        com.google.gson.JsonObject copy = new com.google.gson.JsonObject();
        copy.addProperty("image", true);
        String ref = meta.has("ref") ? meta.get("ref").getAsString() : v.id();
        copy.addProperty("ref", ref);
        copy.addProperty("refRev", meta.has("refRev") ? meta.get("refRev").getAsInt() : Math.max(1, v.headRev()));
        for (String k : new String[] {"w", "h", "title", "snapshot", "photoStyle", "sketchLook", "biome", "fromLife"}) {
            if (meta.has(k)) {
                copy.add(k, meta.get(k));
            }
        }
        copy.addProperty("fromGallery", v.id());
        String type = "gallery".equals(v.type()) ? (meta.has("sketchLook") ? "sketch" : "photo") : v.type();
        // the desk editor picks the id so the picture can sit on the page it's placing it on
        String id = wantedId != null && wantedId.matches("[0-9a-f-]{36}") ? wantedId : java.util.UUID.randomUUID().toString();
        plugin.entries().writeRaw(p, id, tab, type, "", copy);
    }

    private void withOwnItem(Player p, String itemId, java.util.function.Consumer<LogRepository.ItemView> then) {
        String uuid = p.getUniqueId().toString();
        plugin.database().submit(() -> {
            var v = itemId == null ? null : plugin.repository().get(itemId).orElse(null);
            return v != null && plugin.canRead(uuid, v.owner()) ? v : null;
        }).whenComplete((v, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (err != null || v == null) {
                plugin.shares().notice(p, "That page could not be found.");
            } else {
                then.accept(v);
            }
        }));
    }

    // ---- message in a bottle -----------------------------------------------------------------------

    private void giveBottle(Player p, LogRepository.ItemView v) {
        ItemStack bottle = new ItemStack(Material.GLASS_BOTTLE);
        ItemMeta m = bottle.getItemMeta();
        m.displayName(Component.text("Message in a Bottle", NamedTextColor.GOLD));
        m.lore(List.of(Component.text("A page from your log, corked and sealed.", NamedTextColor.GRAY),
                Component.text("Throw it into the sea (drop it in water).", NamedTextColor.DARK_GRAY)));
        m.getPersistentDataContainer().set(bottlePage, PersistentDataType.STRING, v.id());
        m.setEnchantmentGlintOverride(true);
        bottle.setItemMeta(m);
        give(p, bottle);
        plugin.shares().notice(p, "Corked and sealed. Throw the bottle into the sea; it will wash up somewhere along the coast.");
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        ItemMeta m = e.getItemDrop().getItemStack().getItemMeta();
        if (m != null && m.getPersistentDataContainer().has(bottlePage, PersistentDataType.STRING)) {
            tracked.put(e.getItemDrop().getUniqueId(), System.currentTimeMillis());
        }
    }

    /** Thrown bottles that touch water are swept out to sea. */
    private void watchThrown() {
        long now = System.currentTimeMillis();
        for (var it = tracked.entrySet().iterator(); it.hasNext(); ) {
            var en = it.next();
            Entity ent = Bukkit.getEntity(en.getKey());
            if (!(ent instanceof Item item) || ent.isDead()) {
                it.remove();
                continue;
            }
            if (now - en.getValue() > 60_000) {
                it.remove(); // landed on dry ground: it stays a normal item
                continue;
            }
            if (item.isInWater()) {
                it.remove();
                ItemStack stack = item.getItemStack();
                String page = stack.getItemMeta().getPersistentDataContainer().get(bottlePage, PersistentDataType.STRING);
                UUID thrower = item.getThrower();
                Location at = item.getLocation();
                item.remove();
                String id = UUID.randomUUID().toString();
                String sender = thrower == null ? "unknown" : thrower.toString();
                plugin.database().submit(() -> {
                    extras().addBottle(id, sender, page, at.getWorld().getName(), at.getBlockX(), at.getBlockZ(), System.currentTimeMillis());
                    return null;
                }).whenComplete((x, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
                    if (err == null) {
                        washUp(id, at.getWorld(), at.getBlockX(), at.getBlockZ());
                        plugin.achievements().track(sender, "bottles-thrown", id);
                    } else {
                        plugin.getLogger().log(Level.WARNING, "Could not send a bottle out to sea", err);
                    }
                }));
            }
        }
    }

    /** Put the bottle on a shore 50 to 100 blocks from where it was thrown. */
    private void washUp(String bottleId, World world, int ox, int oz) {
        ShoreFinder.Spot spot = ShoreFinder.find(ox, oz, random, probe(world), 80);
        if (spot == null) {
            return; // all sea: it will try again on the next tide
        }
        ItemStack stack = new ItemStack(Material.GLASS_BOTTLE);
        ItemMeta m = stack.getItemMeta();
        m.displayName(Component.text("Message in a Bottle", NamedTextColor.GOLD));
        m.lore(List.of(Component.text("Washed up on the shore. Pick it up to read it.", NamedTextColor.GRAY)));
        m.getPersistentDataContainer().set(bottleKey, PersistentDataType.STRING, bottleId);
        m.setEnchantmentGlintOverride(true);
        stack.setItemMeta(m);
        Item item = world.dropItem(new Location(world, spot.x() + 0.5, spot.y(), spot.z() + 0.5), stack);
        item.setVelocity(new org.bukkit.util.Vector(0, 0, 0));
        item.setUnlimitedLifetime(true);
        item.setPersistent(true);
        item.setGlowing(true);
        item.setCanMobPickup(false);
        plugin.getLogger().info("A message in a bottle washed up at " + spot.x() + " " + spot.y() + " " + spot.z() + " in "
                + world.getName() + " (" + Math.round(Math.hypot(spot.x() - ox, spot.z() - oz)) + " blocks from where it was thrown"
                + (spot.shore() ? ", on a shore)" : ", no shore nearby)"));
        plugin.database().submit(() -> {
            extras().placeBottle(bottleId, spot.x(), spot.y(), spot.z(), System.currentTimeMillis());
            return null;
        });
    }

    private static ShoreFinder.World probe(World w) {
        Set<Material> land = Set.of(Material.SAND, Material.RED_SAND, Material.GRAVEL, Material.GRASS_BLOCK, Material.DIRT,
                Material.COARSE_DIRT, Material.MUD, Material.CLAY, Material.STONE, Material.PODZOL, Material.SANDSTONE);
        return new ShoreFinder.World() {
            @Override
            public int topY(int x, int z) {
                return w.getHighestBlockYAt(x, z);
            }

            @Override
            public boolean isLand(int x, int z) {
                return land.contains(w.getHighestBlockAt(x, z).getType());
            }

            @Override
            public boolean isWater(int x, int z) {
                return w.getHighestBlockAt(x, z).getType() == Material.WATER;
            }
        };
    }

    /** Bottles nobody found wash up somewhere else in their ring, every so often. */
    private void driftBottles() {
        long every = Math.max(1, plugin.getConfig().getInt("customization.bottle-minutes", 30)) * 60_000L;
        long now = System.currentTimeMillis();
        plugin.database().submit(() -> extras().bottlesAtSea()).whenComplete((list, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (err != null) {
                return;
            }
            for (ExtrasRepository.Bottle b : list) {
                World w = Bukkit.getWorld(b.world());
                if (w == null || b.movedAt() != null && now - b.movedAt() < every) {
                    continue;
                }
                if (b.x() != null) {
                    w.getNearbyEntities(new Location(w, b.x() + 0.5, b.y(), b.z() + 0.5), 3, 3, 3).forEach(ent -> {
                        if (ent instanceof Item it && b.id().equals(it.getItemStack().getItemMeta().getPersistentDataContainer()
                                .get(bottleKey, PersistentDataType.STRING))) {
                            it.remove();
                        }
                    });
                }
                washUp(b.id(), w, b.ox(), b.oz());
            }
        }));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        ItemMeta m = e.getItem().getItemStack().getItemMeta();
        String id = m == null ? null : m.getPersistentDataContainer().get(bottleKey, PersistentDataType.STRING);
        if (id == null) {
            return;
        }
        if (!(e.getEntity() instanceof Player p)) {
            e.setCancelled(true);
            return;
        }
        e.setCancelled(true);
        e.getItem().remove();
        String finder = p.getUniqueId().toString();
        long now = System.currentTimeMillis();
        plugin.database().submit(() -> {
            var b = extras().bottle(id).orElse(null);
            if (b == null || !extras().findBottle(id, finder, now)) {
                return null;
            }
            var page = plugin.repository().get(b.itemId()).orElse(null);
            return new Object[] {b, page};
        }).whenComplete((res, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (err != null || res == null) {
                return;
            }
            var b = (ExtrasRepository.Bottle) res[0];
            var page = (LogRepository.ItemView) res[1];
            String senderName = senderName(b.sender());
            JsonObject meta = new JsonObject();
            meta.addProperty("from", senderName);
            meta.addProperty("opened", false);
            meta.addProperty("bottle", true);
            meta.addProperty("title", "A message in a bottle");
            meta.addProperty("seal-color", plugin.sealColorOf(senderName));
            plugin.entries().writeInbox(p, "journal", "letter", page == null || page.text() == null ? "The ink has run. Only a few words survive." : page.text(), meta);
            plugin.shares().notice(p, "You found a message in a bottle! It's waiting in your book.");
            plugin.achievements().track(p, "bottles-found", id);
            if (!finder.equals(b.sender())) {
                plugin.achievements().track(b.sender(), "my-bottles-found", id);
            }
            Player sender = Bukkit.getPlayer(UUID.fromString(b.sender().length() == 36 ? b.sender() : finder));
            if (sender != null && !sender.equals(p)) {
                plugin.shares().notice(sender, "Your message in a bottle was found by " + p.getName() + ".");
            }
        }));
    }

    private static String senderName(String uuid) {
        try {
            String n = Bukkit.getOfflinePlayer(UUID.fromString(uuid)).getName();
            return n == null ? "a stranger" : n;
        } catch (IllegalArgumentException e) {
            return "a stranger";
        }
    }

    // ---- treasure maps --------------------------------------------------------------------------------

    private void makeMap(Player p, String note) {
        Location l = p.getLocation();
        JsonObject meta = new JsonObject();
        meta.addProperty("title", "A treasure map");
        meta.addProperty("world", l.getWorld().getName());
        meta.addProperty("tx", l.getBlockX());
        meta.addProperty("tz", l.getBlockZ());
        meta.addProperty("seed", random.nextInt(1_000_000));
        String text = note == null || note.isBlank() ? "X marks the spot." : note.strip();
        plugin.entries().writeRaw(p, plugin.prefs().route(p.getUniqueId(), "journal"), "treasure-map", text, meta);
        plugin.shares().notice(p, "Drew a treasure map of this very spot. Tear it out from its page to hide or trade it.");
    }

    private void giveMap(Player p, LogRepository.ItemView v) {
        JsonObject m = v.meta() == null ? new JsonObject() : JsonParser.parseString(v.meta()).getAsJsonObject();
        if (!"treasure-map".equals(v.type()) || !m.has("tx")) {
            plugin.shares().notice(p, "Only a treasure map page can be torn out as a map.");
            return;
        }
        ItemStack map = new ItemStack(Material.PAPER);
        ItemMeta im = map.getItemMeta();
        im.displayName(Component.text("Treasure Map", NamedTextColor.GOLD));
        im.lore(List.of(Component.text(v.text() == null ? "X marks the spot." : v.text(), NamedTextColor.GRAY),
                Component.text("Hold it to feel whether you're getting warmer.", NamedTextColor.DARK_GRAY)));
        im.getPersistentDataContainer().set(mapKey, PersistentDataType.STRING,
                m.get("world").getAsString() + "|" + m.get("tx").getAsInt() + "|" + m.get("tz").getAsInt() + "|" + v.id());
        map.setItemMeta(im);
        give(p, map);
        plugin.shares().notice(p, "Tore out the map. Hide it, trade it, or follow it yourself.");
        plugin.achievements().track(p, "maps-made", v.id());
    }

    private String[] target(ItemStack s) {
        ItemMeta m = s == null || s.getType().isAir() ? null : s.getItemMeta();
        String t = m == null ? null : m.getPersistentDataContainer().get(mapKey, PersistentDataType.STRING);
        return t == null ? null : t.split("\\|");
    }

    private void treasureHints() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            String[] t = target(p.getInventory().getItemInMainHand());
            if (t == null) {
                t = target(p.getInventory().getItemInOffHand());
            }
            if (t == null || !p.getWorld().getName().equals(t[0])) {
                lastDistance.remove(p.getUniqueId());
                continue;
            }
            double d = Math.hypot(p.getLocation().getX() - Integer.parseInt(t[1]), p.getLocation().getZ() - Integer.parseInt(t[2]));
            Double before = lastDistance.put(p.getUniqueId(), d);
            String hint;
            if (d <= 5) {
                hint = "X marks the spot! Right-click to copy this map into your book.";
            } else if (before == null || Math.abs(before - d) < 0.3) {
                hint = d < 30 ? "So close you can almost smell it." : "The map is quiet. Keep moving.";
            } else {
                hint = d < before ? (d < 30 ? "Hot! Very hot!" : "Warmer...") : (d < 30 ? "Cooling off..." : "Colder...");
            }
            p.sendActionBar(Component.text(hint, NamedTextColor.GOLD));
        }
    }

    @EventHandler(ignoreCancelled = false)
    public void onUseMap(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Player p = e.getPlayer();
        String[] t = target(e.getItem());
        if (t == null || !p.getWorld().getName().equals(t[0])
                || Math.hypot(p.getLocation().getX() - Integer.parseInt(t[1]), p.getLocation().getZ() - Integer.parseInt(t[2])) > 5) {
            return;
        }
        String uuid = p.getUniqueId().toString();
        String pageId = t[3];
        long now = System.currentTimeMillis();
        plugin.database().submit(() -> plugin.repository().markSeen(uuid, "treasure", pageId, now) ? plugin.repository().get(pageId).orElse(null) : null)
                .whenComplete((page, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
                    if (err != null || page == null) {
                        return;
                    }
                    JsonObject meta = page.meta() == null ? new JsonObject() : JsonParser.parseString(page.meta()).getAsJsonObject();
                    meta.addProperty("found", true);
                    plugin.entries().writeInbox(p, "journal", "treasure-map", page.text(), meta);
                    plugin.shares().notice(p, "You found the spot! A copy of the map is waiting in your book.");
                    plugin.achievements().check(p);
                }));
    }

    // ---- time capsules ---------------------------------------------------------------------------------

    private void seal(Player p, LogRepository.ItemView v, Long untilArg, boolean pintland) {
        Long until = untilArg;
        if (until == null) {
            return;
        }
        long now = System.currentTimeMillis();
        Long today = plugin.dates().now().absoluteDay();
        if (pintland && today != null) {
            until = today + until; // a Pintland seal counts days from today
        }
        if (pintland ? today == null || until <= today : until <= now) {
            plugin.shares().notice(p, "Pick a day in the future to seal it until.");
            return;
        }
        long sealUntil = until;
        plugin.database().submit(() -> {
            var repo = plugin.repository();
            repo.setMetaFlag(v.id(), "sealed", true);
            repo.setMetaFlag(v.id(), pintland ? "sealedUntilDay" : "sealedUntil", sealUntil);
            repo.setMetaFlag(v.id(), "sealedAt", now);
            return repo.get(v.id()).orElse(null);
        }).whenComplete((after, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (after != null) {
                plugin.channel().pushEntry(p, EntryService.Dto.entry(after));
                plugin.shares().notice(p, "Sealed in wax. It will open itself on the day.");
                plugin.achievements().track(p, "capsules-sealed", v.id());
            }
        }));
    }

    private void openCapsules() {
        Long today = plugin.dates().now().absoluteDay();
        EntryService.Dto.today = today == null ? Long.MIN_VALUE : today;
        long now = System.currentTimeMillis();
        long day = today == null ? Long.MIN_VALUE : today;
        for (Player p : Bukkit.getOnlinePlayers()) {
            String uuid = p.getUniqueId().toString();
            plugin.database().submit(() -> {
                List<LogRepository.ItemView> opened = new ArrayList<>();
                for (String id : extras().dueCapsules(uuid, now, day)) {
                    plugin.repository().setMetaFlag(id, "sealed", false);
                    plugin.repository().setMetaFlag(id, "unsealedAt", now);
                    plugin.repository().get(id).ifPresent(opened::add);
                }
                return opened;
            }).whenComplete((opened, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
                if (err != null) {
                    return;
                }
                for (var v : opened) {
                    plugin.channel().pushEntry(p, EntryService.Dto.entry(v));
                    plugin.shares().notice(p, "A time capsule has opened in your book!");
                    plugin.achievements().track(p, "capsules-opened", v.id());
                }
            }));
        }
    }

    // ---- lecterns ---------------------------------------------------------------------------------------

    private void placeOnLectern(Player p, List<String> items) {
        Block b = p.getTargetBlockExact(6);
        if (b == null || b.getType() != Material.LECTERN || items == null || items.isEmpty()) {
            plugin.shares().notice(p, "Look at a lectern (within a few blocks) to place your pages on it.");
            return;
        }
        String uuid = p.getUniqueId().toString();
        String world = b.getWorld().getName();
        int x = b.getX(), y = b.getY(), z = b.getZ();
        List<String> ids = items.size() > 40 ? items.subList(0, 40) : items;
        plugin.database().submit(() -> {
            var existing = extras().lectern(world, x, y, z);
            if (existing.isPresent() && !existing.get().owner().equals(uuid)) {
                return "taken";
            }
            List<LogRepository.ItemView> views = new ArrayList<>();
            for (String id : ids) {
                plugin.repository().get(id).filter(v -> v.owner().id().equals(uuid)).ifPresent(views::add);
            }
            extras().putLectern(new ExtrasRepository.Lectern(world, x, y, z, uuid, ids), System.currentTimeMillis());
            return views;
        }).whenComplete((res, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if ("taken".equals(res)) {
                plugin.shares().notice(p, "Someone else's pages are on that lectern.");
                return;
            }
            if (err != null || !(res instanceof List<?> list)) {
                return;
            }
            @SuppressWarnings("unchecked")
            var book = VanillaBook.build(p.getName(), (List<LogRepository.ItemView>) list);
            ItemStack written = new ItemStack(Material.WRITTEN_BOOK);
            BookMeta bm = (BookMeta) written.getItemMeta();
            bm.setAuthor(p.getName());
            bm.setTitle(p.getName() + "'s Log");
            bm.pages(book.pages());
            written.setItemMeta(bm);
            if (b.getState() instanceof Lectern lectern) {
                lectern.getInventory().setItem(0, written);
            }
            plugin.shares().notice(p, "Your pages are on the lectern for anyone to read. Your book is untouched.");
            plugin.achievements().track(p, "lecterns", world + ":" + x + "," + y + "," + z);
        }));
    }

    private void takeFromLectern(Player p) {
        Block b = p.getTargetBlockExact(6);
        if (b == null || b.getType() != Material.LECTERN) {
            plugin.shares().notice(p, "Look at the lectern you placed your pages on.");
            return;
        }
        String uuid = p.getUniqueId().toString();
        plugin.database().submit(() -> {
            var l = extras().lectern(b.getWorld().getName(), b.getX(), b.getY(), b.getZ());
            if (l.isEmpty() || !l.get().owner().equals(uuid)) {
                return false;
            }
            extras().clearLectern(b.getWorld().getName(), b.getX(), b.getY(), b.getZ());
            return true;
        }).whenComplete((ok, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (Boolean.TRUE.equals(ok) && b.getState() instanceof Lectern lectern) {
                lectern.getInventory().setItem(0, null);
                plugin.shares().notice(p, "Took your pages back from the lectern.");
            } else {
                plugin.shares().notice(p, "Those aren't your pages.");
            }
        }));
    }

    /** Players with the mod see the lectern's pages styled, read-only. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onLectern(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null || e.getClickedBlock().getType() != Material.LECTERN
                || !plugin.channel().isModded(e.getPlayer()) || e.getPlayer().isSneaking()) {
            return;
        }
        Block b = e.getClickedBlock();
        String key = "lectern:" + b.getWorld().getName() + "," + b.getX() + "," + b.getY() + "," + b.getZ();
        plugin.database().submit(() -> extras().lectern(b.getWorld().getName(), b.getX(), b.getY(), b.getZ()).isPresent())
                .whenComplete((has, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
                    if (Boolean.TRUE.equals(has)) {
                        plugin.channel().open(e.getPlayer(), key);
                    }
                }));
    }

    /** DB thread: the entries on a lectern, for a modded reader's styled view. */
    public List<LogRepository.ItemView> lecternEntries(String key) throws java.sql.SQLException {
        String[] parts = key.substring("lectern:".length()).split(",");
        var l = extras().lectern(parts[0], Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3]));
        List<LogRepository.ItemView> out = new ArrayList<>();
        if (l.isPresent()) {
            for (String id : l.get().items()) {
                plugin.repository().get(id).filter(v -> !v.hidden()).ifPresent(out::add);
            }
        }
        return out;
    }

    private static void give(Player p, ItemStack s) {
        p.getInventory().addItem(s).values().forEach(left -> p.getWorld().dropItemNaturally(p.getLocation(), left));
    }
}
