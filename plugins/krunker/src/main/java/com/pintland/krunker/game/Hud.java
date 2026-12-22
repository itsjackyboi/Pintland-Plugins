package com.pintland.krunker.game;

import com.pintland.krunker.rules.Kill;
import com.pintland.krunker.rules.Match;
import com.pintland.krunker.rules.MatchEvents.FlagState;
import com.pintland.krunker.rules.Outcome;
import com.pintland.krunker.rules.Side;
import com.pintland.krunker.rules.modes.Bounty;
import com.pintland.krunker.rules.modes.CaptureTheFlag;
import com.pintland.krunker.rules.modes.GunGame;
import com.pintland.krunker.rules.modes.LastTeamStanding;
import com.pintland.krunker.rules.modes.OneInTheChamber;
import com.pintland.minigameshub.kit.Sidebar;
import com.pintland.minigameshub.kit.Texts;
import com.pintland.minigameshub.kit.Toolkit;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.pintland.minigameshub.kit.Texts.tag;

/** Everything players read: sidebar, kill feed, pointers and the end screen. All of the wording is in config.yml. */
final class Hud {

    private final LiveMatch live;
    private final Texts texts;
    private final Toolkit tools;
    private final Match rules;
    private final Map<UUID, String> names = new HashMap<>();
    /** One each, because everyone's rank, score and target differ. */
    private final Map<UUID, Sidebar> sidebars = new HashMap<>();
    private boolean begun;
    private boolean dirty;

    Hud(LiveMatch live) {
        this.live = live;
        this.texts = live.texts;
        this.tools = live.tools;
        this.rules = live.rules;
        for (Player p : live.hub.onlinePlayers()) names.put(p.getUniqueId(), p.getName());
    }

    // ---- words ----

    Component modeName() {
        return texts.get("mode-" + live.type.id());
    }

    Component goal() {
        return texts.get("goal-" + live.type.id(), tag("target", live.rules.settings().target()));
    }

    Component team(Side.Team t) {
        return texts.get(t == Side.Team.RED ? "team-red" : "team-blue");
    }

    static NamedTextColor colour(Side side) {
        return side == Side.Team.RED ? NamedTextColor.RED : side == Side.Team.BLUE ? NamedTextColor.BLUE : NamedTextColor.WHITE;
    }

    Component name(UUID id) {
        return Component.text(names.getOrDefault(id, "?"), colour(rules.side(id)));
    }

    private Component side(Side s) {
        return s instanceof Side.Team t ? team(t) : name(((Side.Solo) s).player());
    }

    private Component weapon(String id) {
        if (id == null) return Component.empty();
        if (texts.has("weapon-" + id)) return texts.get("weapon-" + id);
        return Component.text(id.replace('_', ' '));
    }

    void say(String key, TagResolver... tags) {
        for (Player p : tools.everyone()) texts.send(p, key, tags);
    }

    // ---- events ----

    void feed(Kill k) {
        if (k.killer() == null) say("death", tag("victim", name(k.victim())));
        else say("kill", tag("killer", name(k.killer())), tag("victim", name(k.victim())), tag("weapon", weapon(k.weapon())));
        dirty();
    }

    Component killedBy(Kill k) {
        return k.killer() == null || k.killer().equals(k.victim()) ? texts.get("you-died")
                : texts.get("killed-by", tag("killer", name(k.killer())), tag("weapon", weapon(k.weapon())));
    }

    void streak(UUID player, int kills) {
        if (!texts.has("streak-" + kills)) return;
        say("streak-" + kills, tag("player", name(player)), tag("kills", kills));
        tools.sound(tools.everyone(), Sound.ENTITY_PLAYER_LEVELUP, 1.2f);
    }

    void weapon(Player p, int level) {
        texts.actionBar(p, level == GunGame.WEAPONS.size() - 1 ? "weapon-last" : "weapon-next",
                tag("weapon", weapon(GunGame.WEAPONS.get(level))), tag("level", level + 1), tag("levels", GunGame.WEAPONS.size()));
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.6f);
    }

    void left(UUID id) {
        sidebars.remove(id);
        dirty();
    }

    // ---- sidebar ----

    void start() {
        List<Player> all = tools.everyone();
        for (Player p : all) {
            Sidebar s = tools.sidebar(texts.get("sidebar-title", tag("mode", modeName())));
            for (Side.Team t : Side.Team.values()) {
                List<Player> members = all.stream().filter(o -> live.team(o.getUniqueId()) == t).toList();
                if (!members.isEmpty()) s.colour(t.name().toLowerCase(java.util.Locale.ROOT), (NamedTextColor) colour(t), members);
            }
            sidebars.put(p.getUniqueId(), s);
        }
        // Each new one went on every screen, so put everyone's own back.
        for (Player p : all) sidebars.get(p.getUniqueId()).show(p);
        draw();
    }

    void begin() {
        begun = true;
    }

    boolean started() {
        return begun;
    }

    /** Redraws soon. Several changes at once cost one redraw. */
    void dirty() {
        dirty = true;
    }

    void draw() {
        dirty = false;
        List<Match.Line> ranking = rules.ranking();
        for (Player p : tools.everyone()) {
            Sidebar s = sidebars.get(p.getUniqueId());
            if (s != null) s.lines(lines(p.getUniqueId(), ranking));
        }
    }

    private List<Component> lines(UUID me, List<Match.Line> ranking) {
        List<Component> out = new ArrayList<>();
        out.add(texts.get("sidebar-style", tag("style", texts.get("style-" + live.style.id()))));
        if (rules.mode() instanceof LastTeamStanding lts) out.add(texts.get("sidebar-round", tag("round", Math.max(1, lts.round()))));
        else {
            int left = rules.phase() == Match.Phase.READY ? rules.settings().seconds() : rules.secondsLeft();
            out.add(texts.get(rules.phase() == Match.Phase.SUDDEN_DEATH ? "sidebar-sudden-death" : "sidebar-time",
                    tag("time", left / 60 + ":" + String.format("%02d", left % 60))));
        }
        out.add(Component.empty());
        int target = rules.settings().target();
        String of = target > 0 ? "/" + target : "";
        if (rules.teams()) {
            for (Side.Team t : Side.Team.values()) {
                Component line = texts.get("sidebar-team", tag("team", team(t)), tag("score", rules.score(t) + of));
                if (rules.mode() instanceof CaptureTheFlag ctf && begun && ctf.state(t) != FlagState.HOME) {
                    line = line.append(texts.get(ctf.state(t) == FlagState.CARRIED ? "sidebar-flag-carried" : "sidebar-flag-dropped"));
                }
                if (rules.mode() instanceof LastTeamStanding lts && begun) {
                    long alive = rules.members(t).stream().filter(lts::alive).count();
                    line = line.append(texts.get("sidebar-alive", tag("count", alive)));
                }
                out.add(line);
            }
        } else {
            int shown = 0;
            for (Match.Line l : ranking) {
                if (!rules.active().contains(l.player()) || ++shown > 5) continue;
                out.add(texts.get("sidebar-player", tag("rank", shown), tag("player", name(l.player())), tag("score", points(l) + of)));
            }
        }
        out.add(Component.empty());
        for (int i = 0; i < ranking.size(); i++) {
            Match.Line l = ranking.get(i);
            if (!l.player().equals(me)) continue;
            if (!rules.teams()) out.add(texts.get("sidebar-rank", tag("rank", i + 1), tag("players", rules.active().size()), tag("score", points(l) + of)));
            out.add(texts.get("sidebar-kills", tag("kills", l.kills()), tag("deaths", l.deaths())));
        }
        if (rules.mode() instanceof OneInTheChamber oitc && begun) out.add(texts.get("sidebar-lives", tag("lives", Math.max(0, oitc.lives(me)))));
        if (rules.mode() instanceof Bounty b && b.target(me) != null) out.add(texts.get("sidebar-target", tag("target", name(b.target(me)))));
        return out;
    }

    /** What counts in this mode, as people would say it. */
    private String points(Match.Line l) {
        if (rules.mode() instanceof GunGame) return (l.score() + 1) + "/" + GunGame.WEAPONS.size();
        return String.valueOf(l.score());
    }

    // ---- above the hotbar ----

    /** Which way to go, a few times a second. */
    void pointers() {
        if (dirty) draw();
        if (!rules.playing()) return;
        for (Player p : live.active()) {
            if (!live.up(p)) continue;
            UUID id = p.getUniqueId();
            if (rules.mode() instanceof Bounty b) {
                Player t = b.target(id) == null ? null : Bukkit.getPlayer(b.target(id));
                if (t != null) texts.actionBar(p, "point-target", tag("target", name(t.getUniqueId())), tag("where", Toolkit.pointer(p, t.getLocation())));
            } else if (live.hill() != null) {
                texts.actionBar(p, "point-hill", tag("where", Toolkit.pointer(p, live.hill())));
            } else if (rules.mode() instanceof CaptureTheFlag ctf) {
                Side.Team own = live.team(id);
                boolean carrying = ctf.isCarrier(id);
                Location to = carrying ? live.base(own) : live.flagAt(own.other());
                texts.actionBar(p, carrying ? "point-base" : "point-flag", tag("where", Toolkit.pointer(p, to)));
            }
        }
    }

    // ---- the end ----

    void end(Outcome o) {
        draw();
        Component who = o.draw() ? texts.get("end-draw") : texts.get(rules.teams() ? "end-team" : "end-winner", tag("winner", side(o.side())));
        List<Match.Line> ranking = rules.ranking();
        List<Component> lines = new ArrayList<>();
        lines.add(texts.get("end-header", tag("mode", modeName())));
        lines.add(who);
        for (int i = 0; i < Math.min(3, ranking.size()); i++) {
            Match.Line l = ranking.get(i);
            lines.add(texts.get("end-line", tag("rank", i + 1), tag("player", name(l.player())), tag("kills", l.kills()), tag("deaths", l.deaths())));
        }
        int most = ranking.stream().mapToInt(Match.Line::objectives).max().orElse(0);
        if (most > 0 && texts.has("end-most-" + live.type.id())) {
            Component best = Component.join(JoinConfiguration.commas(true),
                    ranking.stream().filter(l -> l.objectives() == most).map(l -> name(l.player())).toList());
            lines.add(texts.get("end-most-" + live.type.id(), tag("players", best), tag("count", most)));
        }
        for (Player p : tools.everyone()) {
            lines.stream().filter(Objects::nonNull).forEach(p::sendMessage);
            boolean won = o.winners().contains(p.getUniqueId());
            Match.Line own = ranking.stream().filter(l -> l.player().equals(p.getUniqueId())).findFirst().orElse(null);
            tools.title(List.of(p), o.draw() ? texts.get("end-title-draw") : texts.get(won ? "end-title-won" : "end-title-lost"),
                    own == null ? who : who.append(Component.text("  ")).append(texts.get("end-own", tag("kills", own.kills()), tag("deaths", own.deaths()))), 5);
            p.playSound(p.getLocation(), won ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 1f);
        }
    }
}
