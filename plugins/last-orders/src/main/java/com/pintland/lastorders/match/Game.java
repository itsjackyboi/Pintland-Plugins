package com.pintland.lastorders.match;

import com.pintland.lastorders.Settings;
import com.pintland.lastorders.kit.FightClass;
import com.pintland.lastorders.kit.Gadget;
import com.pintland.lastorders.kit.Kits;
import com.pintland.lastorders.map.Layout;
import com.pintland.lastorders.map.WalkMap;
import com.pintland.lastorders.rules.Alert;
import com.pintland.lastorders.rules.Round;
import com.pintland.lastorders.rules.Score;
import com.pintland.lastorders.rules.Side;
import com.pintland.lastorders.rules.Tally;
import com.pintland.lastorders.voice.TeamVoice;
import com.pintland.minigameshub.api.MinigameMatch;
import com.pintland.minigameshub.api.Spot;
import com.pintland.minigameshub.kit.Texts;
import com.pintland.minigameshub.kit.Toolkit;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.function.Function;

import static com.pintland.minigameshub.kit.Texts.tag;

/** One match: rounds, the keg, planting and defusing, and what everybody sees. */
public final class Game implements Listener {

    private enum Phase { READY, LIVE, BREAK, OVER }

    private static final double SITE_HEIGHT = 3, MOVED = 0.12;

    private final Settings settings;
    private final Texts texts;
    private final List<FightClass> classes;
    private final TeamVoice voice;
    private final MinigameMatch match;
    private final Layout layout;
    private final WalkMap map;
    private final Runnable onClose;
    private final Random random = new Random();

    private final Toolkit tools;
    private final Kits kits;
    private final Props props;
    private final Keg keg;
    private final Fight fight;
    private final Gadgets gadgets;
    private final Watch watch;
    private final Silence silence;
    private final Score score;
    private final Alert plantAlert, defuseAlert;

    private final Map<UUID, Member> members = new LinkedHashMap<>();
    /** Everyone who ever played, for the end screen. */
    private final List<Tally> tallies = new ArrayList<>();
    private final Map<UUID, Board> boards = new HashMap<>();
    private final BossBar bar = BossBar.bossBar(Component.empty(), 1, BossBar.Color.WHITE, BossBar.Overlay.PROGRESS);
    private final BossBar alertBar = BossBar.bossBar(Component.empty(), 1, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
    private final String voiceName = "Last Orders ";

    private Phase phase = Phase.READY;
    private Round round = new Round();
    private boolean gadgetsOpen = true;
    private boolean planted, defused; // finished this tick
    private int clock, phaseLength, now;
    private Location wentOffAt;
    private boolean closed;

    public Game(Plugin plugin, Settings settings, Texts texts, List<FightClass> classes, TeamVoice voice, MinigameMatch match,
                Layout layout, WalkMap map, Runnable onClose) {
        this.settings = settings;
        this.texts = texts;
        this.classes = classes;
        this.voice = voice;
        this.match = match;
        this.layout = layout;
        this.map = map;
        this.onClose = onClose;
        this.tools = new Toolkit(plugin, match);
        this.kits = new Kits(plugin, settings, texts);
        this.props = new Props(plugin, match);
        this.keg = new Keg(props, map, texts.get("keg-marker"));
        this.fight = new Fight(this);
        this.gadgets = new Gadgets(this, settings, props, match.area());
        this.watch = new Watch(this, props);
        this.silence = new Silence(texts);
        this.score = new Score(settings.toWin, settings.switchAfter, random);
        this.plantAlert = new Alert(settings.alertQuiet);
        this.defuseAlert = new Alert(settings.alertQuiet);
    }

    // ------------------------------------------------------------------ what the other parts ask

    public boolean is(MinigameMatch m) {
        return match == m;
    }

    public boolean has(Player p) {
        return members.containsKey(p.getUniqueId());
    }

    MinigameMatch match() {
        return match;
    }

    Member member(Entity e) {
        return e == null ? null : members.get(e.getUniqueId());
    }

    List<Member> members() {
        return List.copyOf(members.values());
    }

    boolean live() {
        return phase == Phase.LIVE;
    }

    int now() {
        return now;
    }

    Settings settings() {
        return settings;
    }

    Texts texts() {
        return texts;
    }

    Gadgets gadgets() {
        return gadgets;
    }

    /** Where the keg is, for whoever has nobody left to watch. */
    Location kegSpot() {
        Location l = keg.location();
        return l != null ? l : wentOffAt != null ? wentOffAt : layout.at(Layout.Point.A);
    }

    private List<Member> team(int team) {
        return members.values().stream().filter(m -> m.team == team).toList();
    }

    private List<Member> side(Side s) {
        return team(score.team(s));
    }

    private Side side(Member m) {
        return score.side(m.team);
    }

    private int alive(Side s) {
        List<Member> all = side(s);
        if (all.isEmpty() && match.isTest()) return 1; // alone in a test: the empty team can't lose
        return (int) all.stream().filter(m -> m.alive).count();
    }

    // ------------------------------------------------------------------ beginning and end

    public void begin() {
        List<Player> all = new ArrayList<>(match.onlinePlayers());
        Collections.shuffle(all, random);
        int first = random.nextInt(2); // with an odd number, which team is short is a matter of luck
        for (int i = 0; i < all.size(); i++) {
            Member m = new Member(all.get(i), (first + i) % 2);
            members.put(m.id, m);
            tallies.add(m.tally);
        }
        if (!match.isTest() && (team(0).isEmpty() || team(1).isEmpty())) {
            tools.close();
            onClose.run();
            match.abort("too few players");
            return;
        }
        for (Member m : members.values()) {
            m.cls = free(classes, m, o -> o.cls);
            m.gadget = free(List.of(Gadget.values()), m, o -> o.gadget);
            Board b = new Board(texts.get("title"));
            boards.put(m.id, b);
            b.show(m.player);
            m.player.showBossBar(bar);
        }
        tools.listen(new Lock(this));
        tools.listen(fight);
        tools.listen(gadgets);
        tools.listen(watch);
        tools.listen(silence);
        tools.listen(this);
        tools.onKnockout(this::died);
        showSites();
        tools.every(1, this::tick);
        match.started();
        nextRound();
    }

    /** Something nobody else on the team has. */
    private <T> T free(List<T> all, Member m, Function<Member, T> taken) {
        List<T> left = new ArrayList<>(all);
        for (Member o : team(m.team)) if (o != m) left.remove(taken.apply(o));
        return left.get(random.nextInt(left.size()));
    }

    public void close() {
        if (closed) return;
        closed = true;
        silence.over = true;
        for (Member m : members.values()) farewell(m);
        voice.clear();
        fight.clear();
        gadgets.clear();
        keg.remove();
        watch.clear();
        props.clearRound();
        tools.close();
        onClose.run();
    }

    private void farewell(Member m) {
        m.player.hideBossBar(bar);
        m.player.hideBossBar(alertBar);
        watch.release(m);
    }

    /** @return true if they were alive in this round */
    public boolean left(UUID id) {
        Member m = members.get(id);
        if (m == null) return false;
        boolean was = m.alive;
        if (m.alive) loseKeg(m);
        stopWork(m);
        m.alive = false;
        farewell(m);
        members.remove(id);
        boards.remove(id);
        silence.alive.remove(id);
        silence.dead.remove(id);
        silence.gone.add(id);
        voice.remove(id);
        tools.forget(m.player);
        if (phase == Phase.OVER) return false;
        if (was) m.tally.deaths++;
        if (team(m.team).isEmpty()) finish(1 - m.team);
        return was;
    }

    // ------------------------------------------------------------------ rounds

    private void nextRound() {
        fight.clear();
        gadgets.clear();
        keg.remove();
        watch.clear();
        props.clearRound();
        plantAlert.reset();
        defuseAlert.reset();
        hideAlert();
        score.nextRound();
        round = new Round();
        wentOffAt = null;
        planted = defused = false;
        gadgetsOpen = score.round() == 1;
        phase(Phase.READY, gadgetsOpen ? settings.firstReady : settings.ready);

        for (Board b : boards.values()) for (Member m : members.values()) b.side(m.player, side(m).key());
        for (Side s : Side.values()) {
            List<Location> starts = starts(layout.at(s == Side.ATTACKERS ? Layout.Point.ATTACKERS : Layout.Point.DEFENDERS));
            List<Member> team = side(s);
            for (int i = 0; i < team.size(); i++) spawn(team.get(i), starts.get(i % starts.size()));
        }
        List<Member> attackers = side(Side.ATTACKERS);
        if (!attackers.isEmpty()) carry(attackers.get(random.nextInt(attackers.size())));

        if (score.decider()) say("drawn");
        else if (score.justSwapped()) say("swapped");
        if (gadgetsOpen) say("pick-first");
        Component title = score.decider() ? texts.get("decider-title") : texts.get("ready-title", tag("round", score.round()));
        tools.countdown(phaseLength / 20, title, p -> has(p) ? texts.get("ready-" + side(member(p)).key()) : null, this::go);
    }

    private void spawn(Member m, Location at) {
        m.alive = true;
        m.progress = 0;
        m.still = null;
        m.safeFall = 0;
        silence.dead.remove(m.id);
        silence.alive.put(m.id, m.team);
        voice.put(m.id, voiceName + (m.team + 1));
        if (tools.isSpectating(m.player)) {
            watch.release(m);
            tools.respawn(m.player, 0, p -> at, null, () -> {});
        } else {
            match.teleport(m.player, at);
        }
        tools.heal(m.player);
        outfit(m);
        if (m.shortHanded) texts.send(m.player, "short-team");
        openMenu(m);
    }

    /** The kit of this moment. Whether the team is short is looked at again every time. */
    private void outfit(Member m) {
        m.shortHanded = !match.isTest() && team(m.team).size() < team(1 - m.team).size();
        m.uses = m.gadget.passive() ? 1 : 1 + (m.shortHanded ? settings.shortUses : 0);
        kits.give(m.player, m.cls, m.gadget, m.uses, side(m), m.shortHanded ? settings.shortHealth : 0, phase == Phase.READY);
        if (keg.carrier() == m) m.player.getInventory().setItem(Kits.KEG, kits.keg());
    }

    private void go() {
        if (phase != Phase.READY) return; // a whole team left while it counted down
        phase(Phase.LIVE, settings.round);
        for (Member m : members.values()) {
            if (m.player.getOpenInventory().getTopInventory().getHolder(false) instanceof KitMenu) m.player.closeInventory();
            int slot = m.player.getInventory().getHeldItemSlot();
            outfit(m); // somebody may have left since
            m.player.getInventory().setHeldItemSlot(Math.min(slot, Kits.KEG));
        }
    }

    /** Spots next to each other around a start, as near as they go. */
    private List<Location> starts(Location middle) {
        List<Location> out = new ArrayList<>();
        out.add(middle);
        List<Long> near = new ArrayList<>();
        for (int i = 0; i < map.size(); i++) {
            long s = map.spot(i);
            if (Math.abs(Spot.x(s) - middle.getBlockX()) <= 3 && Math.abs(Spot.z(s) - middle.getBlockZ()) <= 3
                    && Math.abs(Spot.y(s) - middle.getY()) <= 1.5) near.add(s);
        }
        near.sort(java.util.Comparator.comparingDouble(s -> Spot.location(middle.getWorld(), s).distanceSquared(middle)));
        for (long s : near) {
            Location l = Spot.location(middle.getWorld(), s);
            l.setYaw(middle.getYaw());
            if (out.stream().allMatch(o -> o.distanceSquared(l) >= 1.4 * 1.4)) out.add(l);
            if (out.size() == 3) break;
        }
        return out;
    }

    private void phase(Phase p, int ticks) {
        phase = p;
        clock = phaseLength = ticks;
    }

    private void end(Round.Result r) {
        phase(Phase.BREAK, settings.breakTime);
        int winner = score.team(r.winner());
        score.win(winner);
        hideAlert();
        for (Member m : members.values()) stopWork(m);
        String why = "end-" + r.reason().name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
        Component by = texts.get("won-by", tag("team", texts.get(r.winner().key())), tag("score", score.won(winner) + "-" + score.won(1 - winner)));
        tools.title(tools.everyone(), texts.get(why), by, Math.max(2, settings.breakTime / 20 - 1));
        for (Member m : members.values()) {
            m.player.playSound(m.player, m.team == winner ? Sound.ENTITY_PLAYER_LEVELUP : Sound.BLOCK_NOTE_BLOCK_BASS, 0.8f, m.team == winner ? 1.2f : 0.7f);
        }
        say(texts.get(why).append(Component.text("  ")).append(by));
        if (r.reason() == Round.Reason.WENT_OFF) blast();
        if (score.winner() >= 0) tools.later(settings.breakTime, () -> finish(score.winner()));
        else tools.later(settings.breakTime, () -> {
            if (phase == Phase.BREAK) nextRound();
        });
    }

    /** The poison takes everybody close to it. The round is won already, but they do die. */
    private void blast() {
        Location at = keg.location();
        gadgets.poison(at, settings.blast);
        for (Member m : members()) {
            Location l = m.player.getLocation();
            if (m.alive && l.getWorld().equals(at.getWorld()) && l.distance(at) <= settings.blast) died(m.player, null);
        }
        wentOffAt = at;
        keg.remove();
    }

    private void finish(int winner) {
        if (phase == Phase.OVER) return;
        phase(Phase.OVER, settings.endScreen);
        hideAlert();
        silence.over = true;
        for (Member m : members.values()) {
            stopWork(m);
            boolean won = m.team == winner;
            tools.title(List.of(m.player), texts.get(won ? "match-won" : "match-lost"),
                    texts.get("match-score", tag("won", score.won(m.team)), tag("lost", score.won(1 - m.team))), settings.endScreen / 20);
        }
        say("match-score", tag("won", score.won(winner)), tag("lost", score.won(1 - winner)));
        tallies.stream().sorted(java.util.Comparator.comparingInt((Tally t) -> -t.kills)).forEach(t -> say("end-line", tag("player", t.name),
                tag("kills", t.kills), tag("deaths", t.deaths), tag("plants", t.plants), tag("defuses", t.defuses)));
        Tally best = Tally.best(tallies, settings.mvp);
        if (best != null) say("mvp", tag("player", best.name));
        tools.later(settings.endScreen, () -> {
            List<UUID> winners = team(winner).stream().map(m -> m.id).toList();
            close();
            match.end(winners);
        });
    }

    private void say(String key, net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... tags) {
        say(texts.get(key, tags));
    }

    private void say(Component line) {
        for (Member m : members.values()) texts.sendRaw(m.player, line);
    }

    // ------------------------------------------------------------------ dying

    private void died(Player p, Player killer) {
        Member m = member(p), by = killer == null || killer.equals(p) ? null : member(killer);
        if (m == null || !m.alive) return;
        stopWork(m);
        m.alive = false;
        loseKeg(m);
        m.tally.deaths++;
        if (by != null) by.tally.kills++;
        match.death(m.id, by == null ? null : by.id);
        if (by == null) say("died", tag("victim", p.getName()));
        else say("killed", tag("victim", p.getName()), tag("killer", killer.getName()));
        silence.alive.remove(m.id);
        silence.dead.add(m.id);
        voice.put(m.id, voiceName + "dead");
        p.closeInventory();
        tools.spectate(p);
    }

    /** Hit while planting or defusing: start again. */
    void hurt(Member m) {
        stopWork(m);
        if (m.player.hasActiveItem() && kits.kind(m.player.getActiveItem()) != null) m.player.clearActiveItem();
    }

    // ------------------------------------------------------------------ every tick

    private void tick() {
        now++;
        clock--;
        keg.tick();
        fight.tick();
        gadgets.tick();
        if (phase == Phase.LIVE) play();
        watch.tick();
        if (now % 5 == 0) screens();
    }

    private void play() {
        for (Member m : members()) if (m.alive) work(m);
        pickUp();
        if (now % 6 == 0) footsteps();
        boolean wentOff = false;
        if (keg.planted()) {
            keg.fuse--;
            wentOff = keg.fuse <= 0;
            if (!wentOff && !defused) beep();
        }
        Round.Result r = round.settle(new Round.Moment(defused, wentOff, planted, alive(Side.ATTACKERS), alive(Side.DEFENDERS), clock <= 0));
        planted = defused = false;
        if (r != null) end(r);
    }

    /** Planting and defusing: right-click held, standing still, in the right place. */
    private void work(Member m) {
        String item = m.player.hasActiveItem() ? kits.kind(m.player.getActiveItem()) : null;
        boolean plants = "keg".equals(item) && keg.carrier() == m;
        boolean defuses = "antidote".equals(item) && side(m) == Side.DEFENDERS;
        if (!plants && !defuses) {
            stopWork(m);
            return;
        }
        Location l = m.player.getLocation();
        String site = plants ? site(l) : null;
        if (plants ? site == null : !keg.planted() || !keg.near(l, settings.defuseReach)) {
            stopWork(m);
            if (now % 5 == 0 && (plants || keg.planted())) texts.actionBar(m.player, plants ? "not-here" : "not-near");
            return;
        }
        boolean still = m.still != null && m.still.getWorld().equals(l.getWorld()) && m.still.distanceSquared(l) <= MOVED * MOVED;
        if (!still) {
            boolean had = m.progress > 0;
            stopWork(m);
            m.still = l;
            if (had) texts.actionBar(m.player, "stand-still");
            return;
        }
        m.progress++;
        int needed = needed(m, plants ? settings.plant : settings.defuse);
        if ((plants ? plantAlert : defuseAlert).busy(m.id, now)) alert(plants ? "planting" : "defusing", plants);
        if (m.progress % 8 == 1) workSound(m, l, plants);
        if (now % 2 == 0) texts.actionBar(m.player, plants ? "own-plant" : "own-defuse", tag("bar", progress(m.progress / (double) needed)));
        if (m.progress < needed) return;
        stopWork(m);
        if (plants) plant(m, l, site);
        else defuse(m);
    }

    private int needed(Member m, int ticks) {
        if (m.gadget != Gadget.BREWERS_KIT) return ticks;
        return (int) Math.max(1, Math.round(ticks * (1 - (m.shortHanded ? settings.kitFasterShort : settings.kitFaster))));
    }

    private void stopWork(Member m) {
        if (m.progress > 0) m.player.sendActionBar(Component.empty());
        m.progress = 0;
        m.still = null;
        boolean plants = plantAlert.stopped(m.id), defuses = defuseAlert.stopped(m.id);
        if (plants || defuses) hideAlert();
    }

    private String site(Location l) {
        for (Layout.Point p : List.of(Layout.Point.A, Layout.Point.B)) {
            Location s = layout.at(p);
            if (Math.hypot(s.getX() - l.getX(), s.getZ() - l.getZ()) <= settings.siteRadius && Math.abs(s.getY() - l.getY()) <= SITE_HEIGHT) return p.name();
        }
        return null;
    }

    private void plant(Member m, Location at, String site) {
        planted = true;
        m.tally.plants++;
        kits.takeKeg(m.player);
        keg.plant(at, site, settings.fuse);
        for (Member o : members.values()) {
            o.player.playSound(at, Sound.BLOCK_BELL_USE, SoundCategory.PLAYERS, 6f, 0.8f);
            tools.title(List.of(o.player), texts.get("planted-title", tag("site", site)),
                    texts.get("planted-" + side(o).key(), tag("seconds", settings.fuse / 20)), 3);
        }
    }

    private void defuse(Member m) {
        defused = true;
        m.tally.defuses++;
        keg.location().getWorld().playSound(keg.location(), Sound.BLOCK_BREWING_STAND_BREW, 1.5f, 1.4f);
    }

    // ------------------------------------------------------------------ the keg changing hands

    private void carry(Member m) {
        keg.give(m);
        m.player.getInventory().setItem(Kits.KEG, kits.keg());
        texts.send(m.player, "have-keg");
    }

    private void loseKeg(Member m) {
        if (keg.carrier() != m) return;
        kits.takeKeg(m.player);
        List<Member> mates = side(Side.ATTACKERS).stream().filter(o -> o != m).toList();
        if (phase == Phase.READY && !mates.isEmpty()) carry(mates.get(random.nextInt(mates.size()))); // left before it began
        else keg.drop(m.player.getLocation(), m, side(Side.ATTACKERS));
    }

    private void pickUp() {
        for (Member m : side(Side.ATTACKERS)) {
            if (!m.alive || !keg.within(m, settings.pickUp)) continue;
            carry(m);
            m.player.playSound(m.player, Sound.ITEM_ARMOR_EQUIP_CHAIN, 1f, 0.8f);
            return;
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        Member m = member(e.getPlayer());
        if (m == null) return;
        if (phase != Phase.LIVE || keg.carrier() != m || !"keg".equals(kits.kind(e.getItemDrop().getItemStack()))) {
            e.setCancelled(true);
            return;
        }
        e.getItemDrop().remove();
        stopWork(m);
        loseKeg(m);
        m.player.getWorld().playSound(m.player.getLocation(), Sound.BLOCK_BARREL_CLOSE, 1f, 0.8f);
    }

    // ------------------------------------------------------------------ clicking

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent e) {
        Member m = member(e.getPlayer());
        if (m == null || !m.alive || !e.getAction().isRightClick() || e.getHand() != org.bukkit.inventory.EquipmentSlot.HAND) return;
        String kind = kits.kind(e.getItem());
        if ("kit-item".equals(kind)) {
            e.setCancelled(true);
            if (phase == Phase.READY) openMenu(m);
        } else if ("gadget".equals(kind)) {
            e.setCancelled(true);
            if (phase != Phase.LIVE || m.uses < 1 || m.gadget.passive() || now - m.lastUse < 10) return;
            m.lastUse = now;
            if (!gadgets.use(m)) return;
            m.uses--;
            m.player.getInventory().setItemInMainHand(m.uses > 0 ? kits.gadget(m.gadget, m.uses) : null);
        }
    }

    private void openMenu(Member m) {
        KitMenu menu = new KitMenu(texts, kits, classes);
        fill(menu, m);
        match.openMenu(m.player, menu.getInventory());
    }

    private void fill(KitMenu menu, Member m) {
        menu.fill(m, c -> owner(m, o -> o.cls == c), g -> owner(m, o -> o.gadget == g), gadgetsOpen);
    }

    /** Who on their team has it. */
    private Member owner(Member m, java.util.function.Predicate<Member> has) {
        for (Member o : team(m.team)) if (has.test(o)) return o;
        return null;
    }

    void pick(Player p, KitMenu menu, int slot) {
        Member m = member(p);
        if (m == null || phase != Phase.READY) return;
        FightClass c = menu.classAt(slot);
        Gadget g = menu.gadgetAt(slot);
        if (c != null && owner(m, o -> o.cls == c) == null) m.cls = c;
        else if (g != null && gadgetsOpen && owner(m, o -> o.gadget == g) == null) m.gadget = g;
        else return;
        p.playSound(p, Sound.UI_BUTTON_CLICK, 0.5f, 1.2f);
        outfit(m);
        // Teammates looking at the menu see that it's taken.
        for (Member o : team(m.team)) {
            if (o.player.getOpenInventory().getTopInventory().getHolder(false) instanceof KitMenu open) fill(open, o);
        }
    }

    // ------------------------------------------------------------------ on screen

    private void alert(String key, boolean plants) {
        alertBar.name(texts.get(key));
        alertBar.color(plants ? BossBar.Color.RED : BossBar.Color.BLUE);
        for (Member m : members.values()) {
            m.player.showBossBar(alertBar);
            m.player.playSound(m.player, Sound.BLOCK_NOTE_BLOCK_BIT, 0.7f, plants ? 0.8f : 1.4f);
        }
    }

    private void hideAlert() {
        for (Member m : members.values()) m.player.hideBossBar(alertBar);
    }

    private static Component progress(double part) {
        int full = (int) Math.round(Math.clamp(part, 0, 1) * 20);
        return Component.text("█".repeat(full), NamedTextColor.GREEN).append(Component.text("█".repeat(20 - full), NamedTextColor.DARK_GRAY));
    }

    /** Others within earshot. The volume is what carries it: 1 is heard 16 blocks away. */
    private void heard(Member by, Location at, String sound, double blocks, float pitch) {
        for (Member m : members.values()) {
            if (m != by && m.player.getWorld().equals(at.getWorld()) && m.player.getLocation().distanceSquared(at) <= blocks * blocks) {
                m.player.playSound(at, sound, SoundCategory.PLAYERS, (float) (blocks / 16), pitch);
            }
        }
    }

    private static String key(Sound s) {
        return org.bukkit.Registry.SOUNDS.getKeyOrThrow(s).asString();
    }

    private void footsteps() {
        for (Member m : members.values()) {
            Player p = m.player;
            if (!m.alive || !p.isSprinting() || p.isSneaking()) continue;
            Location l = p.getLocation();
            if (!com.pintland.lastorders.map.Floor.within(l, 0.3)) continue;
            heard(m, l, key(l.clone().subtract(0, 0.2, 0).getBlock().getBlockSoundGroup().getStepSound()), settings.sprintHeard, 1f);
        }
    }

    private void workSound(Member m, Location l, boolean plants) {
        Sound s = plants ? Sound.BLOCK_BARREL_OPEN : Sound.BLOCK_BREWING_STAND_BREW;
        heard(m, l, key(s), settings.workHeard, 1.2f);
        m.player.playSound(m.player, s, 0.6f, 1.2f);
    }

    /** From once a second to nearly without a pause. */
    private void beep() {
        double left = keg.fuse / (double) settings.fuse;
        int every = left > 0.5 ? 20 : left > 0.25 ? 10 : left > 0.1 ? 5 : 3;
        if (keg.fuse % every == 0) heard(null, keg.location(), key(Sound.BLOCK_NOTE_BLOCK_HAT), settings.tickHeard, left > 0.25 ? 1.2f : 1.8f);
    }

    private void screens() {
        boolean fuse = keg.planted() && phase == Phase.LIVE;
        int ticks = Math.max(0, fuse ? keg.fuse : clock), length = fuse ? settings.fuse : phaseLength;
        String time = time(ticks);
        if (fuse) bar.name(texts.get("bar-fuse", tag("site", keg.site()), tag("time", time)));
        else bar.name(phase == Phase.READY ? texts.get("bar-ready") : texts.get("bar-round", tag("round", score.round()), tag("time", phase == Phase.LIVE ? time : "")));
        bar.color(fuse ? BossBar.Color.GREEN : phase == Phase.LIVE && ticks <= 200 ? BossBar.Color.RED : BossBar.Color.WHITE);
        bar.progress(Math.clamp(ticks / (float) length, 0f, 1f));
        for (Member m : members.values()) {
            boards.get(m.id).lines(lines(m, phase == Phase.LIVE ? time : "-"));
            if (phase == Phase.LIVE && m.alive && m.progress == 0 && side(m) == Side.ATTACKERS && !keg.planted() && !m.player.hasActiveItem()) kegLine(m);
        }
    }

    private void kegLine(Member m) {
        Member by = keg.carrier();
        if (by == m) texts.actionBar(m.player, "keg-yours");
        else if (by != null) texts.actionBar(m.player, "keg-carried", tag("player", by.player.getName()));
        else texts.actionBar(m.player, "keg-down", tag("arrow", Toolkit.pointer(m.player, keg.location())));
    }

    private static String time(int ticks) {
        int s = (ticks + 19) / 20;
        return s / 60 + ":" + String.format("%02d", s % 60);
    }

    private List<Component> lines(Member me, String time) {
        List<Component> out = new ArrayList<>();
        out.add(texts.get("side-round", tag("rounds", settings.toWin)));
        for (Side s : Side.values()) {
            int team = score.team(s);
            out.add(texts.get(me.team == team ? "side-you" : "side-score", tag("team", texts.get(s.key())), tag("score", score.won(team))));
        }
        out.add(Component.empty());
        out.add(texts.get("side-time", tag("time", time)));
        out.add(texts.get("side-alive", tag("attackers", count(Side.ATTACKERS)), tag("defenders", count(Side.DEFENDERS))));
        out.add(Component.empty());
        out.add(texts.get("side-class", tag("class", me.cls.name())));
        Component gadget = texts.get("gadget-" + me.gadget.key());
        out.add(me.gadget.passive() ? texts.get("side-gadget-on", tag("gadget", gadget)) : texts.get("side-gadget", tag("gadget", gadget), tag("uses", me.uses)));
        return out;
    }

    private long count(Side s) {
        return side(s).stream().filter(m -> m.alive).count();
    }

    /** Letters over the sites and a thin ring on the ground, for the whole match. */
    private void showSites() {
        for (Layout.Point p : List.of(Layout.Point.A, Layout.Point.B)) {
            Location s = layout.at(p);
            props.text(s.clone().add(0, 3.2, 0), Component.text(p.name(), NamedTextColor.GOLD, net.kyori.adventure.text.format.TextDecoration.BOLD), 5f, true);
            int pieces = (int) Math.round(settings.siteRadius * 8);
            for (int i = 0; i < pieces; i++) {
                double turn = i * 2 * Math.PI / pieces;
                Location l = s.clone().add(Math.cos(turn) * settings.siteRadius, 0, Math.sin(turn) * settings.siteRadius);
                int spot = map.near(l.getBlockX(), (int) Math.floor(s.getY() + 0.1), l.getBlockZ());
                if (spot < 0) continue; // in a wall, or off a ledge
                l.setY(Spot.y(map.spot(spot)) + 0.02);
                props.block(l, Material.ORANGE_CONCRETE, 0.18f, 0.03f, 0.18f);
            }
        }
    }
}
