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
    private final java.util.Map<String, String> before = new java.util.HashMap<>();

    private static void blocks(java.util.Map<String, String> into) {
        var w = Bukkit.getWorlds().getFirst();
        for (int x = -50; x < 50; x++) for (int z = -50; z < 50; z++) for (int y = -63; y < -40; y++) {
            into.put(x + "," + y + "," + z, w.getBlockAt(x, y, z).getBlockData().getAsString());
        }
    }

    @Override
    public void onEnable() {
        krunker = (KrunkerPlugin) Bukkit.getPluginManager().getPlugin("PintlandKrunker");
        Bukkit.getPluginManager().registerEvents(this, this);
    }

    private void say(String text) {
        getLogger().info("KA " + text);
    }

    private static String plain(net.kyori.adventure.text.Component c) {
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(c);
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
            case "board" -> {
                Player p = Bukkit.getPlayerExact(a[1]);
                var o = p.getScoreboard().getObjective(org.bukkit.scoreboard.DisplaySlot.SIDEBAR);
                List<String> lines = new ArrayList<>();
                if (o != null) p.getScoreboard().getEntries().stream().map(o::getScore).filter(x -> x.isScoreSet() && x.customName() != null)
                        .sorted((x, y) -> y.getScore() - x.getScore()).forEach(x -> lines.add(plain(x.customName())));
                say("board " + a[1] + " " + (o == null ? "-" : plain(o.displayName())) + " | " + String.join(" | ", lines));
            }
            case "team" -> {
                Player p = Bukkit.getPlayerExact(a[1]);
                var t = p.getScoreboard().getEntryTeam(a[1]);
                say("team " + a[1] + " " + (t == null ? "-" : t.getName()));
            }
            case "who" -> {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    var l = p.getLocation();
                    say(String.format(java.util.Locale.ROOT, "who %s %.1f %.1f %.1f %s glow=%s hp=%.1f sky=%s", p.getName(), l.getX(), l.getY(),
                            l.getZ(), p.getGameMode(), p.isGlowing(), p.getHealth(), l.getWorld().getHighestBlockYAt(l) < l.getY()));
                }
                say("who done");
            }
            case "spots" -> {
                for (var e : Bukkit.getWorlds().getFirst().getEntities()) {
                    if (!(e instanceof org.bukkit.entity.Display)) continue;
                    var l = e.getLocation();
                    say(String.format(java.util.Locale.ROOT, "display %s %.2f %.2f %.2f %s", e.getType(), l.getX(), l.getY(), l.getZ(),
                            e instanceof org.bukkit.entity.ItemDisplay i ? i.getItemStack().getType() : e instanceof org.bukkit.entity.BlockDisplay b
                                    ? b.getBlock().getMaterial() : plain(((org.bukkit.entity.TextDisplay) e).text())));
                }
                say("display done");
            }
            case "tp" -> {
                Player p = Bukkit.getPlayerExact(a[1]);
                p.teleport(new org.bukkit.Location(p.getWorld(), Double.parseDouble(a[2]), Double.parseDouble(a[3]), Double.parseDouble(a[4])));
            }
            case "snapshot" -> {
                before.clear();
                blocks(before);
                say("snapshot " + before.size());
            }
            case "diff" -> {
                java.util.Map<String, String> now = new java.util.HashMap<>();
                blocks(now);
                List<String> changed = new ArrayList<>();
                before.forEach((at, was) -> { if (!was.equals(now.get(at))) changed.add(at + " " + was + " -> " + now.get(at)); });
                say("diff " + changed.size() + " " + changed.stream().limit(5).toList());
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

    /** The hub's toolkit does these two in a real match. */
    @EventHandler(priority = EventPriority.LOW)
    public void onFall(EntityDamageEvent e) {
        if (fight != null && e.getCause() == EntityDamageEvent.DamageCause.FALL && e.getEntity() instanceof Player) e.setCancelled(true);
    }

    @EventHandler
    public void onHunger(org.bukkit.event.entity.FoodLevelChangeEvent e) {
        if (fight != null) e.setCancelled(true);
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
