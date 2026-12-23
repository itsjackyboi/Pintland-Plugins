package com.pintland.krunker.game;

import com.pintland.krunker.KrunkerPlugin;
import com.pintland.krunker.classes.KrunkerClass;
import com.pintland.krunker.combat.Fight;
import com.pintland.krunker.combat.FightHost;
import com.pintland.krunker.combat.StyleRules;
import com.pintland.krunker.place.Places;
import com.pintland.krunker.place.TownSpots;
import com.pintland.krunker.rules.Kill;
import com.pintland.krunker.rules.Match;
import com.pintland.krunker.rules.MatchEvents;
import com.pintland.krunker.rules.ModeType;
import com.pintland.krunker.rules.Objective;
import com.pintland.krunker.rules.Outcome;
import com.pintland.krunker.rules.Side;
import com.pintland.krunker.rules.Style;
import com.pintland.krunker.rules.Teams;
import com.pintland.krunker.rules.modes.CaptureTheFlag;
import com.pintland.minigameshub.api.MinigameMatch;
import com.pintland.minigameshub.kit.Texts;
import com.pintland.minigameshub.kit.Toolkit;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

import static com.pintland.minigameshub.kit.Texts.tag;

/**
 * One match on the server. {@link Match} knows the rules, {@link Fight} the combat, the hub's {@link Toolkit} does
 * countdowns, respawns and cleanup; this class passes things between them.
 */
final class LiveMatch implements MatchEvents, FightHost {

    private static final double FLAG_REACH = 1.8, TAG_REACH = 1.6;

    final KrunkerPlugin plugin;
    final MinigameMatch hub;
    final Toolkit tools;
    final Texts texts;
    final ModeType type;
    final Style style;
    final Match rules;
    final Hud hud;
    private final Random random = new Random();
    private final StyleRules styleRules;
    private final Arsenal arsenal;
    private final Places places;
    private final Props props;
    private final double hillRadius;

    private final Map<UUID, KrunkerClass> chosen = new HashMap<>();
    private final Map<UUID, Integer> weapon = new HashMap<>();
    private final Map<Side.Team, Location> bases = new EnumMap<>(Side.Team.class);
    private final Map<Side.Team, ItemDisplay> flags = new EnumMap<>(Side.Team.class);
    private final Map<Integer, ItemDisplay> tags = new HashMap<>();
    private List<Location> hills = List.of();
    private Location hill;
    private Props.Ring ring;
    private Fight fight;
    private boolean closed;

    LiveMatch(KrunkerPlugin plugin, MinigameMatch hub, ModeType type, Style style) {
        this.plugin = plugin;
        this.hub = hub;
        this.type = type;
        this.style = style;
        this.texts = plugin.texts();
        this.styleRules = plugin.style(style);
        this.arsenal = new Arsenal(plugin.classes().values());
        this.hillRadius = plugin.getConfig().getDouble("area.hill-radius", 4);
        this.places = new Places(hub.area(), hub.town() == null ? TownSpots.Saved.NONE : plugin.spots().get(hub.town().id()), random);
        this.props = new Props(hub);
        this.tools = new Toolkit(plugin, hub);
        this.rules = new Match(type, plugin.settings(type), Math.max(0, plugin.getConfig().getInt("sudden-death-seconds", 60)),
                hub.onlinePlayers().stream().map(Player::getUniqueId).toList(), random, this);
        if (hub.isTest()) rules.practice();
        this.hud = new Hud(this);
    }

    // ---- before play ----

    void start() {
        String problem = prepare();
        if (problem != null) {
            for (Player p : hub.onlinePlayers()) texts.send(p, problem);
            close();
            hub.abort(texts.plain(problem + "-reason"));
            return;
        }
        tools.listen(new Lock(p -> hub.isPlaying(p.getUniqueId()), this::menuClick));
        tools.noHungerOrFallDamage();
        toStarts();
        hud.start();
        for (Player p : tools.everyone()) {
            Side.Team t = team(p.getUniqueId());
            if (t != null) hub.voiceGroup(p.getUniqueId(), t == Side.Team.RED ? "Red team" : "Blue team");
        }
        if (type.classes()) {
            int seconds = Math.max(1, plugin.getConfig().getInt("class-pick-seconds", 10));
            for (Player p : tools.everyone()) openClasses(p);
            tools.countdown(seconds, texts.get("pick-title"), p -> texts.get("pick-subtitle"), () -> {
                for (Player p : tools.everyone()) {
                    if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof ClassMenu) p.closeInventory();
                }
                countdown();
            });
        } else {
            countdown();
        }
    }

    private void countdown() {
        tools.countdown(5, hud.modeName(), p -> hud.goal(), this::go);
    }

    /** Works out the places this mode needs. Returns the message for why it can't be played here, or null. */
    private String prepare() {
        if (!places.usable()) return "no-room";
        if (rules.teams()) {
            boolean flagsNeeded = type == CaptureTheFlag.TYPE;
            double apart = plugin.getConfig().getDouble("area.flag-distance", 40);
            Location[] pair = places.bases(apart);
            // Other team modes only need two sides to start from.
            if (pair == null && !flagsNeeded) pair = places.bases(20);
            if (pair == null && flagsNeeded) return "no-bases";
            if (pair != null) {
                bases.put(Side.Team.RED, pair[0]);
                bases.put(Side.Team.BLUE, pair[1]);
            }
        }
        if (type.id().equals("koth")) {
            hills = places.hills(hillRadius);
            if (hills.isEmpty()) return "no-hill";
        }
        return null;
    }

    private void toStarts() {
        Map<Side.Team, List<Player>> sides = new HashMap<>();
        for (Player p : tools.everyone()) sides.computeIfAbsent(team(p.getUniqueId()), t -> new ArrayList<>()).add(p);
        sides.forEach((team, players) -> {
            List<Location> spots = places.starts(players.size(), team == null ? null : bases.get(team));
            for (int i = 0; i < players.size(); i++) hub.teleport(players.get(i), spots.get(i));
        });
    }

    private void go() {
        hub.started();
        fight = plugin.newFight(style, this, places);
        for (Player p : active()) {
            fight.add(p, team(p.getUniqueId()));
            // The locator bar would give away everyone's position, and with it the secret target.
            var range = p.getAttribute(Attribute.WAYPOINT_TRANSMIT_RANGE);
            NamespacedKey key = new NamespacedKey(plugin, "hidden");
            if (range != null && range.getModifier(key) == null) {
                range.addTransientModifier(new AttributeModifier(key, -1, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
            }
        }
        if (type == CaptureTheFlag.TYPE) {
            for (Side.Team t : Side.Team.values()) {
                props.base(bases.get(t), t, texts.get("base-label", tag("team", hud.team(t))));
                flags.put(t, props.flag(bases.get(t), t));
            }
        }
        for (Player p : active()) enter(p);
        rules.start();
        hud.begin();
        tools.every(20, () -> {
            rules.second();
            hud.draw();
        });
        tools.every(2, this::objectives);
        tools.every(5, hud::pointers);
        hud.draw();
    }

    // ---- classes ----

    private List<KrunkerClass> classes() {
        return List.copyOf(plugin.classes().values());
    }

    private KrunkerClass chosen(UUID id) {
        return chosen.computeIfAbsent(id, k -> {
            KrunkerClass d = plugin.classes().get(plugin.getConfig().getString("default-class", "assault"));
            return d != null ? d : classes().getFirst();
        });
    }

    /** False if this mode has no classes, or the player isn't in this match. */
    boolean openClasses(Player p) {
        if (!type.classes() || !rules.active().contains(p.getUniqueId()) || rules.phase() == Match.Phase.OVER) return false;
        hub.openMenu(p, new ClassMenu(texts, classes(), chosen(p.getUniqueId())).getInventory());
        return true;
    }

    private void menuClick(Player p, int slot) {
        if (!(p.getOpenInventory().getTopInventory().getHolder(false) instanceof ClassMenu menu)) return;
        KrunkerClass c = menu.at(slot);
        if (c == null || rules.phase() == Match.Phase.OVER) return;
        chosen.put(p.getUniqueId(), c);
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.3f);
        boolean later = rules.playing() && !tools.isSpectating(p);
        texts.send(p, later ? "class-next-respawn" : "class-picked", tag("class", c.name()));
        // Not from inside the click itself.
        tools.later(1, () -> {
            if (p.getOpenInventory().getTopInventory() == menu.getInventory()) p.closeInventory();
        });
    }

    private KrunkerClass kit(UUID id) {
        return switch (type.id()) {
            case "gungame" -> arsenal.gunGame(weapon.getOrDefault(id, 0));
            case "oitc" -> arsenal.chamber();
            default -> chosen(id);
        };
    }

    // ---- players ----

    Side.Team team(UUID id) {
        return rules.side(id) instanceof Side.Team t ? t : null;
    }

    /** Still in the match and online, whether they are waiting to respawn or not. */
    List<Player> active() {
        return rules.active().stream().map(Bukkit::getPlayer).filter(Objects::nonNull).toList();
    }

    /** On their feet right now. */
    boolean up(Player p) {
        return rules.active().contains(p.getUniqueId()) && !tools.isSpectating(p) && p.getGameMode() == GameMode.SURVIVAL;
    }

    private void enter(Player p) {
        if (!rules.active().contains(p.getUniqueId()) || rules.phase() == Match.Phase.OVER) return;
        p.setItemOnCursor(null);
        if (fight.fighter(p.getUniqueId()) != null) fight.spawn(p, kit(p.getUniqueId()));
    }

    private Location safest(Player p) {
        List<Player> enemies = active().stream().filter(o -> up(o) && rules.enemies(p.getUniqueId(), o.getUniqueId())).toList();
        Side.Team t = team(p.getUniqueId());
        return places.respawn(p, enemies, type == CaptureTheFlag.TYPE ? bases.get(t) : null, hill);
    }

    @Override
    public boolean canHurt(UUID attacker, UUID victim) {
        return rules.playing() && rules.mode().killsCount() && rules.enemies(attacker, victim);
    }

    @Override
    public boolean slowed(UUID player) {
        return rules.mode() instanceof CaptureTheFlag ctf && ctf.isCarrier(player);
    }

    @Override
    public boolean oneArrow() {
        return type.id().equals("oitc");
    }

    @Override
    public void hit(Player attacker, Player victim) {
        attacker.playSound(attacker.getLocation(), Sound.ENTITY_ARROW_HIT_PLAYER, 0.5f, 1.4f);
    }

    /** Combat runs in event handlers, where the toolkit can't catch a mistake. */
    private void guarded(Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            plugin.getLogger().log(Level.SEVERE, "Krunker broke in the middle of a match", t);
            close();
            hub.abort("it broke");
        }
    }

    @Override
    public void defeated(Player victim, Kill kill) {
        guarded(() -> {
            UUID id = victim.getUniqueId();
            if (tools.isSpectating(victim) || !rules.active().contains(id)) return;
            victim.setItemOnCursor(null);
            if (!(victim.getOpenInventory().getTopInventory().getHolder(false) instanceof ClassMenu)) victim.closeInventory();
            boolean counts = rules.playing() && rules.mode().killsCount();
            rules.killed(kill);
            hud.draw();
            if (!counts || !rules.playing()) {
                // Between rounds or after the end: nothing lost, just back to a safe place.
                tools.respawn(victim, 0, this::safest, s -> null, () -> enter(victim));
            } else if (rules.canRespawn(id)) {
                Side side = rules.side(id);
                int ticks = side instanceof Side.Team t
                        ? Teams.respawnTicks(styleRules.respawn(), rules.members(t).size(), rules.members(t.other()).size())
                        : styleRules.respawn();
                Component by = hud.killedBy(kill);
                if (type.classes()) texts.send(victim, "change-class");
                tools.respawn(victim, ticks, this::safest, s -> by, () -> enter(victim));
            } else {
                tools.spectate(victim);
                tools.title(List.of(victim), texts.get(rules.mode().inPlay(id) ? "out-round" : "out"), hud.killedBy(kill), 3);
            }
        });
    }

    /** Someone is gone for good. Returns true if they were still in it. */
    boolean left(UUID id) {
        boolean in = rules.active().contains(id) && rules.phase() != Match.Phase.OVER && rules.mode().inPlay(id)
                || rules.active().contains(id) && rules.phase() == Match.Phase.READY;
        Player p = Bukkit.getPlayer(id);
        rules.left(id);
        if (p != null) {
            p.setGlowing(false);
            if (fight != null) fight.remove(p);
            tools.forget(p);
        }
        hud.left(id);
        return in;
    }

    // ---- objectives ----

    private void objectives() {
        if (!rules.playing()) return;
        if (rules.mode() instanceof CaptureTheFlag ctf) carryFlags(ctf);
        for (Player p : active()) {
            if (!up(p)) continue;
            UUID id = p.getUniqueId();
            for (Map.Entry<Integer, ItemDisplay> t : List.copyOf(tags.entrySet())) {
                if (near(p, t.getValue().getLocation().subtract(0, 0.7, 0), TAG_REACH)) rules.touched(id, new Objective.Tag(t.getKey()));
            }
            if (rules.mode() instanceof CaptureTheFlag ctf) {
                for (Side.Team t : Side.Team.values()) {
                    if (!rules.playing()) return;
                    if (ctf.state(t) != FlagState.CARRIED && near(p, flags.get(t).getLocation().subtract(0, 1.2, 0), FLAG_REACH)) {
                        rules.touched(id, new Objective.Flag(t));
                    }
                    if (near(p, bases.get(t), 2)) rules.touched(id, new Objective.Base(t));
                }
            }
            if (!rules.playing()) return;
        }
    }

    private static boolean near(Player p, Location at, double reach) {
        Location l = p.getLocation();
        return l.getWorld().equals(at.getWorld()) && Math.abs(l.getY() - at.getY()) <= 2
                && Math.hypot(l.getX() - at.getX(), l.getZ() - at.getZ()) <= reach;
    }

    private void carryFlags(CaptureTheFlag ctf) {
        for (Player p : active()) {
            if (!ctf.isCarrier(p.getUniqueId())) continue;
            Location over = p.getLocation().add(0, 2.4, 0);
            over.setPitch(0);
            flags.get(team(p.getUniqueId()).other()).teleport(over);
        }
    }

    Location flagAt(Side.Team owner) {
        ItemDisplay f = flags.get(owner);
        return f == null ? null : f.getLocation();
    }

    Location base(Side.Team team) {
        return bases.get(team);
    }

    Location hill() {
        return hill;
    }

    // ---- what the rules say ----

    @Override
    public void died(Kill kill) {
        hub.death(kill.victim(), kill.killer());
        hud.feed(kill);
        Player killer = kill.killer() == null ? null : Bukkit.getPlayer(kill.killer());
        if (killer != null) killer.playSound(killer.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.9f, 1.2f);
        Player victim = Bukkit.getPlayer(kill.victim());
        if (victim != null) victim.getWorld().playSound(victim.getLocation(), Sound.ENTITY_PLAYER_DEATH, 0.7f, 1f);
    }

    @Override
    public void streak(UUID player, int kills) {
        hud.streak(player, kills);
    }

    @Override
    public void scored(Side side, UUID player, int points, int total) {
        hud.dirty();
    }

    @Override
    public void suddenDeath(int seconds) {
        if (seconds <= 0) return;
        tools.title(tools.everyone(), texts.get("sudden-death"), texts.get("sudden-death-line", tag("seconds", seconds)), 3);
        tools.sound(tools.everyone(), Sound.ENTITY_WITHER_SPAWN, 1.6f);
    }

    @Override
    public void weaponLevel(UUID player, int level) {
        weapon.put(player, level);
        Player p = Bukkit.getPlayer(player);
        if (p == null || level == 0 || fight == null) return;
        if (up(p)) fight.rearm(p, kit(player));
        hud.weapon(p, level);
    }

    @Override
    public void newTarget(UUID hunter, UUID target) {
        Player p = Bukkit.getPlayer(hunter);
        if (p != null) texts.send(p, "bounty-target", tag("target", hud.name(target)));
    }

    @Override
    public void arrowEarned(UUID player) {
        Player p = Bukkit.getPlayer(player);
        if (p != null && up(p)) p.getInventory().addItem(new ItemStack(Material.ARROW));
    }

    @Override
    public void eliminated(UUID player) {
        hud.say("eliminated", tag("player", hud.name(player)));
    }

    @Override
    public void tagDropped(int id, UUID victim) {
        Player p = Bukkit.getPlayer(victim);
        if (p != null) tags.put(id, props.tag(places.reachable(p.getLocation()), team(victim)));
    }

    @Override
    public void tagTaken(int id, UUID player, boolean denied) {
        ItemDisplay d = tags.remove(id);
        if (d != null) d.remove();
        Player p = Bukkit.getPlayer(player);
        if (p == null) return;
        texts.actionBar(p, denied ? "tag-denied" : "tag-scored");
        p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, denied ? 0.8f : 1.5f);
    }

    @Override
    public void flag(Side.Team owner, FlagState state, UUID player) {
        ItemDisplay flag = flags.get(owner);
        Player p = player == null ? null : Bukkit.getPlayer(player);
        if (flag == null) return;
        switch (state) {
            case CARRIED -> {
                p.setGlowing(true);
                fight.updateLunge(p);
                hud.say("flag-taken", tag("player", hud.name(player)), tag("team", hud.team(owner)));
            }
            case DROPPED -> {
                flag.teleport(flat(places.reachable(flag.getLocation().subtract(0, 2.4, 0)).add(0, 1.2, 0)));
                freed(p);
                hud.say("flag-dropped", tag("player", hud.name(player)), tag("team", hud.team(owner)));
            }
            case HOME -> {
                boolean captured = player != null && team(player) != owner;
                flag.teleport(flat(bases.get(owner).clone().add(0, 1.2, 0)));
                if (captured) freed(p);
                if (!rules.playing() || fight == null) return;
                if (captured) hud.say("flag-captured", tag("player", hud.name(player)), tag("team", hud.team(owner)));
                else if (hud.started()) hud.say("flag-returned", tag("team", hud.team(owner)));
            }
        }
        if (hud.started()) tools.sound(tools.everyone(), Sound.BLOCK_NOTE_BLOCK_BELL, state == FlagState.DROPPED ? 0.7f : 1.2f);
        hud.dirty();
    }

    private static Location flat(Location l) {
        l.setPitch(0);
        return l;
    }

    private void freed(Player carrier) {
        if (carrier == null) return;
        carrier.setGlowing(false);
        fight.updateLunge(carrier);
    }

    @Override
    public void hillMoved(int number) {
        if (ring != null) ring.remove();
        hill = hills.get(number % hills.size());
        ring = props.new Ring(hill, hillRadius, texts.get("hill-label"), places::reachable);
        if (number > 0) {
            hud.say("hill-moved");
            tools.sound(tools.everyone(), Sound.BLOCK_BEACON_ACTIVATE, 1.4f);
        }
    }

    @Override
    public Set<UUID> hillOccupants() {
        Set<UUID> in = new HashSet<>();
        Set<Side> sides = new HashSet<>();
        for (Player p : active()) {
            Location l = p.getLocation();
            if (!up(p) || Math.abs(l.getY() - hill.getY()) > 4
                    || Math.hypot(l.getX() - hill.getX(), l.getZ() - hill.getZ()) > hillRadius) continue;
            in.add(p.getUniqueId());
            sides.add(rules.side(p.getUniqueId()));
        }
        ring.colour(sides.size() > 1 ? Material.ORANGE_CONCRETE : sides.isEmpty() ? Material.WHITE_CONCRETE
                : sides.iterator().next() == Side.Team.RED ? Material.RED_CONCRETE
                : sides.iterator().next() == Side.Team.BLUE ? Material.BLUE_CONCRETE : Material.LIME_CONCRETE);
        return in;
    }

    @Override
    public void roundStarted(int round) {
        if (round > 1) {
            toStarts();
            for (Player p : active()) {
                Location at = p.getLocation();
                // A bump back to life where they were just put, for those who are watching.
                tools.respawn(p, 0, o -> at, s -> null, () -> enter(p));
            }
        }
        tools.title(tools.everyone(), texts.get("round", tag("round", round)), hud.goal(), 2);
    }

    @Override
    public void roundOver(int round, Side winner) {
        hud.say(winner == null ? "round-drawn" : "round-won", tag("round", round),
                tag("team", winner == null ? Component.empty() : hud.team((Side.Team) winner)));
        tools.sound(tools.everyone(), Sound.BLOCK_NOTE_BLOCK_BELL, 1.5f);
    }

    @Override
    public void over(Outcome outcome) {
        hub.setPvp(false);
        for (Player p : active()) p.setGlowing(false);
        hud.end(outcome);
        List<UUID> winners = List.copyOf(outcome.winners());
        int seconds = Math.max(1, plugin.getConfig().getInt("end-screen-seconds", 8));
        tools.later(seconds * 20, () -> {
            close();
            hub.end(winners);
        });
    }

    /** Lets go of everything. The hub removes tracked entities and restores the players. */
    void close() {
        if (closed) return;
        closed = true;
        if (fight != null) fight.close();
        tools.close();
        plugin.game().ended(this);
    }
}
