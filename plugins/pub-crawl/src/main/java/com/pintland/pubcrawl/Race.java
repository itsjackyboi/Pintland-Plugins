package com.pintland.pubcrawl;

import com.pintland.minigameshub.api.MinigameMatch;
import com.pintland.minigameshub.kit.Sidebar;
import com.pintland.minigameshub.kit.Texts;
import com.pintland.minigameshub.kit.Toolkit;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Consumable;
import io.papermc.paper.datacomponent.item.consumable.ItemUseAnimation;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.CompassMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static com.pintland.minigameshub.kit.Texts.tag;

/** One race. */
final class Race implements Listener {

    private static final int DRINK_SLOT = 0, WATER_SLOT = 1, COMPASS_SLOT = 8;

    private final Settings s;
    private final Texts texts;
    private final Comfort comfort;
    private final MinigameMatch match;
    private final Route<Pub> route;
    private final Runnable onClose;
    private final Plugin plugin;
    private final Toolkit tools;
    private final NamespacedKey itemKey;

    /** Everyone still here, and whoever finished before they left. */
    private final Map<UUID, Runner> runners = new LinkedHashMap<>();
    private final Map<UUID, Drunk> drunk = new HashMap<>();
    /** What hangs above each pub, only visible to people on their way there. */
    private final Map<Pub, List<Entity>> signs = new HashMap<>();
    private Sidebar sidebar;
    private Toolkit.Handle limit;
    private int tick, finished;
    private boolean over;

    Race(Plugin plugin, Settings s, Texts texts, Comfort comfort, MinigameMatch match, Route<Pub> route, Runnable onClose) {
        this.plugin = plugin;
        this.s = s;
        this.texts = texts;
        this.comfort = comfort;
        this.match = match;
        this.route = route;
        this.onClose = onClose;
        this.tools = new Toolkit(plugin, match);
        this.itemKey = new NamespacedKey(plugin, "item");
    }

    boolean is(MinigameMatch m) {
        return match == m;
    }

    boolean has(Player p) {
        return match.isPlaying(p.getUniqueId());
    }

    // ------------------------------------------------------------------ start and end

    void begin() {
        List<Location> places = around(route.first().location(), tools.everyone().size());
        int i = 0;
        for (Player p : tools.everyone()) {
            runners.put(p.getUniqueId(), new Runner(p.getUniqueId(), p.getName()));
            drunk.put(p.getUniqueId(), new Drunk(s, match.area(), this::babble));
            match.teleport(p, places.get(i++ % places.size()));
        }
        tools.noHungerOrFallDamage();
        tools.onKnockout((p, killer) -> backToLastPub(p)); // only /kill gets this far
        tools.listen(this);
        sidebar = tools.sidebar(texts.get("sidebar"));
        drawSidebar();
        route.stops().stream().distinct().forEach(this::hangSign);
        tools.countdown(5, texts.get("name"), p -> texts.get("goal"), this::go);
    }

    /** Safe spots in the first pub, so nobody stands in somebody else. */
    private static List<Location> around(Location pub, int count) {
        List<Location> out = new ArrayList<>(List.of(pub));
        for (int ring = 1; ring <= 3 && out.size() < count; ring++) {
            for (int i = 0; i < ring * 6 && out.size() < count; i++) {
                double angle = Math.PI * 2 * i / (ring * 6);
                Location l = pub.clone().add(Math.cos(angle) * ring, 0, Math.sin(angle) * ring);
                if (Pub.problem(l) == null && sees(pub, l)) out.add(l);
            }
        }
        return out;
    }

    private static boolean sees(Location feet, Location otherFeet) {
        Location from = feet.clone().add(0, 1.5, 0);
        Vector way = otherFeet.clone().add(0, 1.5, 0).toVector().subtract(from.toVector());
        double far = way.length();
        return far < 0.1 || from.getWorld().rayTraceBlocks(from, way, far, FluidCollisionMode.NEVER, true) == null;
    }

    private void go() {
        if (over) return;
        match.started();
        match.setPvp(false);
        limit = tools.timer(s.limit(), null, this::finish);
        for (Runner r : runners.values()) {
            Player p = Bukkit.getPlayer(r.id);
            if (p == null) continue;
            p.getInventory().clear();
            p.getInventory().setItem(WATER_SLOT, water());
            headFor(p, r);
            texts.send(p, "set-off", tag("count", route.drinks()), tag("pub", route.next(0).name()));
        }
        tools.every(1, this::tick);
        check(); // somebody may have left during the countdown
    }

    /** Is there still a race? */
    private void check() {
        if (over) return;
        long running = runners.values().stream().filter(r -> !r.finished()).count();
        if (running == 0 || running == 1 && finished == 0 && !match.isTest()) finish();
    }

    private void finish() {
        if (over) return;
        over = true;
        if (limit != null) limit.stop();
        for (Player p : tools.everyone()) {
            drunk.get(p.getUniqueId()).clear(p);
            p.getInventory().clear();
        }
        List<Runner> best = runners.values().stream().sorted(Runner.BEST_FIRST).toList();
        // The last one left wins, wherever they had got to.
        Runner winner = best.size() == 1 && !match.isTest() ? best.getFirst() : Runner.winner(best);
        tools.title(tools.everyone(), winner == null ? texts.get("nobody-wins") : texts.get("winner", tag("player", winner.name)),
                Component.empty(), 4);
        tools.sound(tools.everyone(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f);
        tools.say(texts.get("places-header"));
        for (int i = 0; i < best.size(); i++) {
            Runner r = best.get(i);
            tools.say(texts.get(r.finished() ? "place-finished" : "place-drinks", tag("place", i + 1), tag("player", r.name),
                    tag("drinks", r.drinks), tag("all", route.drinks())));
        }
        tools.later(100, () -> {
            close();
            match.end(winner == null ? List.of() : List.of(winner.id));
        });
    }

    void close() {
        over = true;
        tools.close();
        onClose.run();
    }

    /** Someone is gone for good. True if they were still racing. */
    boolean left(UUID id) {
        Player p = Bukkit.getPlayer(id);
        Runner r = runners.get(id);
        if (p != null) {
            tools.forget(p);
            drunk.get(id).clear(p);
        }
        if (over || r == null || r.finished()) return false;
        runners.remove(id);
        drawSidebar();
        check();
        return true;
    }

    // ------------------------------------------------------------------ all the time

    private void tick() {
        if (over) return;
        tick++;
        for (Player p : tools.everyone()) {
            Runner r = runners.get(p.getUniqueId());
            Drunk d = drunk.get(p.getUniqueId());
            if (r == null || p.isDead()) continue;
            d.follow(p);
            if (tick >= r.clearUntil && !p.isHandRaised()) d.tick(p, r.drinks, comfort.on(p));
            if (tick % 4 == 0) {
                arrive(p, r);
                bar(p, r);
            }
        }
    }

    /** The mug is full when they're at the right pub, and empty anywhere else. */
    private void arrive(Player p, Runner r) {
        Pub next = route.next(r.drinks);
        boolean there = next != null && isAt(p, next, r.atPub ? 1 : 0);
        if (there == r.atPub) return;
        r.atPub = there;
        p.getInventory().setItem(DRINK_SLOT, there ? drink(r.drinks) : mug());
        if (there) p.playSound(p.getLocation(), Sound.BLOCK_BREWING_STAND_BREW, 0.7f, 1.3f);
    }

    /** @param more a little further away is fine for somebody who's already there, so a nudge doesn't take their drink */
    private boolean isAt(Player p, Pub pub, double more) {
        Location l = pub.location(), at = p.getLocation();
        if (l == null || !l.getWorld().equals(at.getWorld())) return false;
        return Math.hypot(l.getX() - at.getX(), l.getZ() - at.getZ()) <= s.reach() + more && Math.abs(l.getY() - at.getY()) <= 2.5
                && sees(l, at);
    }

    private void bar(Player p, Runner r) {
        Pub next = route.next(r.drinks);
        if (next == null) texts.actionBar(p, "finished-bar");
        else if (r.atPub) texts.actionBar(p, "drink-up", tag("pub", next.name()));
        else if (tick < r.clearUntil && (tick / 20) % 2 == 0) texts.actionBar(p, "sober", tag("seconds", (r.clearUntil - tick + 19) / 20));
        else {
            Location l = next.location();
            double up = l.getY() - p.getLocation().getY();
            texts.actionBar(p, "next", tag("pub", next.name()), tag("pointer", Toolkit.pointer(p, l)),
                    tag("height", up > 3 ? texts.get("above") : up < -3 ? texts.get("below") : Component.empty()));
        }
    }

    private void drawSidebar() {
        sidebar.lines(runners.values().stream().sorted(Runner.BEST_FIRST).map(r -> texts.get(r.finished() ? "sidebar-finished" : "sidebar-line",
                tag("player", r.name), tag("drinks", r.drinks), tag("all", route.drinks()), tag("place", r.place))).toList());
    }

    /** One of the players says something silly. */
    private void babble(Player p) {
        if (s.lines().isEmpty()) return;
        tools.say(texts.get("drunk-chat", tag("player", p.getName()), tag("line", s.lines().get(ThreadLocalRandom.current().nextInt(s.lines().size())))));
    }

    // ------------------------------------------------------------------ the pubs

    private void hangSign(Pub pub) {
        Location l = pub.location();
        List<Entity> sign = new ArrayList<>();
        sign.add(l.getWorld().spawn(l.clone().add(0, 1.3, 0), ItemDisplay.class, d -> {
            show(d);
            d.setItemStack(new ItemStack(Material.HONEY_BOTTLE));
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.GROUND);
        }));
        sign.add(l.getWorld().spawn(l.clone().add(0, 1.9, 0), TextDisplay.class, d -> {
            show(d);
            d.text(Component.text(pub.name()));
            d.setSeeThrough(true);
        }));
        signs.put(pub, sign);
    }

    private void show(Display d) {
        match.track(d);
        d.setVisibleByDefault(false);
        d.setBillboard(Display.Billboard.VERTICAL);
        d.setBrightness(new Display.Brightness(15, 15));
    }

    /** Shows them the way to their next stop, and nobody else's. */
    private void headFor(Player p, Runner r) {
        Pub next = route.next(r.drinks);
        signs.forEach((pub, sign) -> sign.forEach(e -> {
            if (pub.equals(next)) p.showEntity(plugin, e);
            else p.hideEntity(plugin, e);
        }));
        r.atPub = false;
        p.getInventory().setItem(DRINK_SLOT, mug());
        p.getInventory().setItem(COMPASS_SLOT, next == null ? null : compass(next));
    }

    private void backToLastPub(Player p) {
        Runner r = runners.get(p.getUniqueId());
        if (r == null) return;
        match.teleport(p, (r.drinks == 0 ? route.first() : route.stops().get(r.drinks - 1)).location());
    }

    // ------------------------------------------------------------------ drinking

    /** First of all listeners, so no other plugin that knows about drinks does anything with ours. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onConsume(PlayerItemConsumeEvent e) {
        Player p = e.getPlayer();
        Runner r = runners.get(p.getUniqueId());
        if (r == null || !match.isPlaying(p.getUniqueId())) return;
        e.setCancelled(true);
        if (over) return;
        String kind = e.getItem().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING);
        if ("drink".equals(kind)) tools.later(1, () -> drank(p, r));
        else if ("water".equals(kind)) tools.later(1, () -> hadWater(p, r));
    }

    private void drank(Player p, Runner r) {
        Pub at = route.next(r.drinks);
        if (over || !runners.containsKey(r.id) || at == null || !r.atPub || !isAt(p, at, 1)) return;
        r.drink(tick);
        headFor(p, r);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_BURP, 0.8f, 0.9f);
        Pub next = route.next(r.drinks);
        if (next == null) {
            finished(p, r);
            return;
        }
        boolean last = r.drinks == route.drinks() - 1;
        tools.title(List.of(p), texts.get("drank", tag("drinks", r.drinks), tag("all", route.drinks())),
                texts.get(last ? "drank-last" : "drank-next", tag("pub", next.name())), 2);
        drawSidebar();
    }

    private void finished(Player p, Runner r) {
        r.place = ++finished;
        drawSidebar();
        tools.sound(tools.everyone(), Sound.BLOCK_BELL_USE, 1f);
        if (r.place == 1 && runners.values().stream().anyMatch(o -> !o.finished())) {
            tools.say(texts.get("first", tag("player", r.name), tag("seconds", s.lastCall())));
            limit.stop();
            limit = tools.timer(s.lastCall(), null, this::finish);
        } else {
            tools.say(texts.get("finished", tag("player", r.name), tag("place", r.place)));
        }
        check();
    }

    private void hadWater(Player p, Runner r) {
        if (over || r.hadWater) return;
        r.hadWater = true;
        r.clearUntil = tick + s.waterSeconds() * 20;
        p.getInventory().setItem(WATER_SLOT, null);
        drunk.get(r.id).clear(p);
        texts.send(p, "water", tag("seconds", s.waterSeconds()));
    }

    private ItemStack drink(int number) {
        ItemStack i = drinkable("drink", "drink-item", s.drinkSeconds());
        Color[] colours = {Color.fromRGB(0xE39A1F), Color.fromRGB(0x8C1C2B), Color.fromRGB(0x6B3A16), Color.fromRGB(0x4F8A3C), Color.fromRGB(0xD9C26A)};
        i.editMeta(PotionMeta.class, m -> m.setColor(colours[number % colours.length]));
        return i;
    }

    private ItemStack water() {
        ItemStack i = drinkable("water", "water-item", 1f);
        i.editMeta(PotionMeta.class, m -> m.setColor(Color.fromRGB(0x8FD3FF)));
        return i;
    }

    private ItemStack drinkable(String kind, String name, float seconds) {
        ItemStack i = named(new ItemStack(Material.POTION), name);
        i.editPersistentDataContainer(c -> c.set(itemKey, PersistentDataType.STRING, kind));
        i.setData(DataComponentTypes.CONSUMABLE, Consumable.consumable().consumeSeconds(seconds).animation(ItemUseAnimation.DRINK)
                .hasConsumeParticles(false).build());
        return i;
    }

    private ItemStack mug() {
        return named(new ItemStack(Material.GLASS_BOTTLE), "mug-item");
    }

    private ItemStack compass(Pub to) {
        ItemStack i = named(new ItemStack(Material.COMPASS), "compass-item");
        i.editMeta(CompassMeta.class, m -> {
            m.setLodestone(to.location());
            m.setLodestoneTracked(false);
        });
        return i;
    }

    private ItemStack named(ItemStack i, String key) {
        i.editMeta(m -> m.itemName(texts.get(key)));
        return i;
    }

    // ------------------------------------------------------------------ shoving, and no harm at all

    /** Every hit stops here. On another racer it becomes a shove. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onAttack(PrePlayerAttackEntityEvent e) {
        Player p = e.getPlayer();
        Runner r = runners.get(p.getUniqueId());
        if (r == null || !match.isPlaying(p.getUniqueId())) return;
        e.setCancelled(true);
        if (over || r.finished() || limit == null || !(e.getAttacked() instanceof Player victim)) return;
        Runner v = runners.get(victim.getUniqueId());
        if (v == null || v.finished() || !match.isPlaying(v.id)) return;
        if (tick < r.shoveAt) {
            texts.actionBar(p, "shove-wait", tag("seconds", (r.shoveAt - tick + 19) / 20));
            return;
        }
        if (victim.isHandRaised()) {
            texts.actionBar(p, "shove-drinking");
            return;
        }
        Vector way = victim.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0);
        if (way.lengthSquared() < 0.001) way = p.getLocation().getDirection().setY(0);
        if (way.lengthSquared() < 0.0001) return;
        way.normalize().multiply(s.shove());
        if (!Push.push(victim, new Vector(), way, 0.25, match.area())) return; // no room: they keep their shove
        r.shoveAt = tick + s.shoveTicks();
        p.swingMainHand();
        victim.getWorld().playSound(victim.getLocation(), Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 0.8f, 1f);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageEvent e) {
        if (!ours(e.getEntity()) || e.getCause() == EntityDamageEvent.DamageCause.KILL) return;
        e.setCancelled(true);
        if (e.getCause() == EntityDamageEvent.DamageCause.VOID) backToLastPub((Player) e.getEntity());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCombust(EntityCombustEvent e) {
        if (ours(e.getEntity())) e.setCancelled(true);
    }

    private boolean ours(Entity e) {
        return e instanceof Player p && match.isPlaying(p.getUniqueId());
    }

    // ------------------------------------------------------------------ the items stay where they are

    @EventHandler(priority = EventPriority.LOW)
    public void onDrop(PlayerDropItemEvent e) {
        if (ours(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (ours(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent e) {
        if (ours(e.getWhoClicked())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrag(InventoryDragEvent e) {
        if (ours(e.getWhoClicked())) e.setCancelled(true);
    }
}
