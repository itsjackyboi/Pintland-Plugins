package com.pintland.krunker.arena;

import com.pintland.krunker.KrunkerPlugin;
import com.pintland.krunker.classes.KrunkerClass;
import com.pintland.krunker.combat.Fight;
import com.pintland.krunker.combat.FightHost;
import com.pintland.krunker.rules.Kill;
import com.pintland.krunker.rules.Match;
import com.pintland.krunker.rules.MatchEvents;
import com.pintland.krunker.rules.ModeCatalog;
import com.pintland.krunker.rules.ModeType;
import com.pintland.krunker.rules.Outcome;
import com.pintland.krunker.rules.Side;
import com.pintland.krunker.rules.Style;
import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/** /ka start mode style | class player class | stop | state player. Every result goes to the console as "KA ...". */
public final class ArenaPlugin extends JavaPlugin implements Listener {

    private KrunkerPlugin krunker;
    private Fight fight;
    private Match match;
    private int clock;

    @Override
    public void onEnable() {
        krunker = (KrunkerPlugin) Bukkit.getPluginManager().getPlugin("PintlandKrunker");
        Bukkit.getPluginManager().registerEvents(this, this);
    }

    private void say(String text) {
        getLogger().info("KA " + text);
    }

    private static String name(UUID id) {
        Player p = id == null ? null : Bukkit.getPlayer(id);
        return p == null ? "-" : p.getName();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] a) {
        switch (a[0]) {
            case "start" -> start(ModeCatalog.byId(a[1]), Style.valueOf(a[2].toUpperCase()));
            case "stop" -> stop();
            case "class" -> {
                KrunkerClass cls = krunker.classes().get(a[2]);
                fight.spawn(Bukkit.getPlayerExact(a[1]), cls);
                say("class " + a[1] + " " + cls.id());
            }
            case "state" -> {
                Player p = Bukkit.getPlayerExact(a[1]);
                List<String> items = new ArrayList<>();
                for (var i : p.getInventory().getContents()) {
                    if (i != null) items.add(i.getType().getKey().value() + "x" + i.getAmount());
                }
                say("state " + a[1] + " hp=" + p.getHealth() + " max=" + p.getAttribute(Attribute.MAX_HEALTH).getValue()
                        + " speed=" + p.getAttribute(Attribute.MOVEMENT_SPEED).getValue()
                        + " attack=" + p.getAttribute(Attribute.ATTACK_SPEED).getValue() + " y=" + p.getLocation().getY()
                        + " fly=" + p.getAllowFlight() + " fire=" + p.getFireTicks() + " items=" + items);
            }
            case "entities" -> {
                List<String> left = new ArrayList<>();
                for (var e : Bukkit.getWorlds().getFirst().getEntities()) if (!(e instanceof Player)) left.add(e.getType().name());
                say("entities " + left);
            }
            default -> { return false; }
        }
        return true;
    }

    private void start(ModeType type, Style style) {
        stop();
        List<UUID> ids = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) ids.add(p.getUniqueId());
        match = new Match(type, krunker.settings(type), 60, ids, new Random(), new MatchEvents() {
            @Override public void over(Outcome o) {
                say("over " + (o.draw() ? "draw" : String.join(",", o.winners().stream().map(ArenaPlugin::name).toList())));
                Bukkit.getScheduler().runTask(ArenaPlugin.this, ArenaPlugin.this::stop);
            }
            @Override public void died(Kill k) {
                say("died " + name(k.victim()) + " by " + name(k.killer()) + " with " + k.weapon() + " melee=" + k.melee());
            }
        });
        Match m = match;
        fight = krunker.newFight(style, new FightHost() {
            @Override public boolean canHurt(UUID x, UUID y) { return m.playing() && m.enemies(x, y); }
            @Override public void defeated(Player victim, Kill kill) { m.killed(kill); }
            @Override public boolean oneArrow() { return type.id().equals("oitc"); }
        }, at -> Math.abs(at.getX()) < 40 && Math.abs(at.getZ()) < 40);
        for (UUID id : ids) {
            Player p = Bukkit.getPlayer(id);
            fight.add(p, match.side(id) instanceof Side.Team t ? t : null);
            fight.spawn(p, krunker.classes().values().iterator().next());
        }
        match.start();
        clock = Bukkit.getScheduler().scheduleSyncRepeatingTask(this, () -> { if (match != null) match.second(); }, 20, 20);
        say("started " + type.id() + " " + style);
    }

    private void stop() {
        if (fight == null) return;
        Bukkit.getScheduler().cancelTask(clock);
        fight.close();
        fight = null;
        match = null;
        say("stopped");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p) {
            say(String.format("damage %s %s final=%.2f raw=%.2f hp=%.2f cancelled=%s tick=%d", p.getName(), e.getCause(),
                    e.getFinalDamage(), e.getDamage(), p.getHealth(), e.isCancelled(), Bukkit.getCurrentTick()));
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        say("REALDEATH " + e.getPlayer().getName());
    }

    @EventHandler
    public void onExplode(EntityExplodeEvent e) {
        say("EXPLOSION " + e.getEntityType());
    }

    @EventHandler
    public void onLaunch(ProjectileLaunchEvent e) {
        var shot = e.getEntity();
        Bukkit.getScheduler().runTask(this, () -> say(String.format("shot %s speed=%.2f tick=%d", shot.getType(),
                shot.getVelocity().length(), Bukkit.getCurrentTick())));
    }
}
