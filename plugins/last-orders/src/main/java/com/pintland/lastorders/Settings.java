package com.pintland.lastorders;

import com.pintland.lastorders.map.Fairness;
import com.pintland.lastorders.rules.Tally;
import org.bukkit.configuration.file.FileConfiguration;

/** The numbers in config.yml, kept within limits that can't break a match. Times are in ticks. */
public final class Settings {

    public final int fewest, most;
    public final int toWin, switchAfter;
    public final int firstReady, ready, round, breakTime, endScreen;
    public final int plant, defuse, fuse, alertQuiet;
    public final double siteRadius, defuseReach, blast, pickUp;
    public final double shortHealth;
    public final int shortUses;
    public final double kitFaster, kitFasterShort;
    public final double fallDamage;
    public final double sprintHeard, workHeard, tickHeard;
    public final double runSpeed;
    public final Fairness.Limits limits;
    public final Tally.Points mvp;

    public final double throwSpeed;
    public final double smokeRadius, flashRange, scoutRadius, wireReach, bubbleRadius, orbRadius, orbPush, orbUp;
    public final int smoke, flash, reveal, bubble, decoy;

    private Settings(FileConfiguration c) {
        fewest = Math.max(2, c.getInt("players.fewest"));
        most = Math.max(fewest, c.getInt("players.most"));
        toWin = Math.clamp(c.getInt("match.rounds-to-win"), 1, 20);
        switchAfter = Math.clamp(c.getInt("match.switch-sides-after"), 1, 40);
        firstReady = ticks(c, "match.first-ready-seconds", 3, 60);
        ready = ticks(c, "match.ready-seconds", 3, 60);
        round = ticks(c, "match.round-seconds", 10, 600);
        breakTime = ticks(c, "match.break-seconds", 1, 30);
        endScreen = ticks(c, "match.end-screen-seconds", 1, 30);
        plant = ticks(c, "keg.plant-seconds", 0.5, 30);
        defuse = ticks(c, "keg.defuse-seconds", 0.5, 60);
        fuse = ticks(c, "keg.fuse-seconds", 5, 300);
        alertQuiet = ticks(c, "keg.alert-quiet-seconds", 0, 30);
        siteRadius = Math.clamp(c.getDouble("keg.site-radius"), 1.5, 15);
        defuseReach = Math.clamp(c.getDouble("keg.defuse-reach"), 1, 5);
        blast = Math.clamp(c.getDouble("keg.blast-radius"), 0, 40);
        pickUp = Math.clamp(c.getDouble("keg.pick-up-reach"), 0.8, 4);
        shortHealth = Math.clamp(c.getDouble("short-team.extra-health"), 0, 40);
        shortUses = Math.clamp(c.getInt("short-team.extra-gadget-uses"), 0, 5);
        kitFaster = Math.clamp(c.getDouble("gadgets.brewers-kit.faster"), 0, 0.9);
        kitFasterShort = Math.clamp(c.getDouble("gadgets.brewers-kit.faster-on-short-team"), 0, 0.9);
        fallDamage = Math.clamp(c.getDouble("fall-damage"), 0, 1);
        sprintHeard = Math.clamp(c.getDouble("sounds.sprinting"), 0, 64);
        workHeard = Math.clamp(c.getDouble("sounds.planting-and-defusing"), 0, 64);
        tickHeard = Math.clamp(c.getDouble("sounds.ticking"), 0, 128);
        runSpeed = Math.clamp(c.getDouble("setup.blocks-per-second"), 1, 20);
        limits = new Fairness.Limits(c.getDouble("setup.between-sites.least"), c.getDouble("setup.between-sites.most"),
                c.getDouble("setup.attackers-to-site.least"), c.getDouble("setup.attackers-to-site.most"), c.getDouble("setup.defenders-head-start"));
        mvp = new Tally.Points(c.getInt("mvp.kill"), c.getInt("mvp.plant"), c.getInt("mvp.defuse"));
        throwSpeed = Math.clamp(c.getDouble("gadgets.throw-speed"), 0.3, 3);
        smokeRadius = Math.clamp(c.getDouble("gadgets.smoke.radius"), 1, 6);
        smoke = ticks(c, "gadgets.smoke.seconds", 1, 60);
        flashRange = Math.clamp(c.getDouble("gadgets.flash.range"), 1, 64);
        flash = ticks(c, "gadgets.flash.seconds", 0.5, 10);
        scoutRadius = Math.clamp(c.getDouble("gadgets.scout-arrow.radius"), 1, 40);
        reveal = ticks(c, "gadgets.reveal-seconds", 0.5, 30);
        wireReach = Math.clamp(c.getDouble("gadgets.tripwire.reach"), 0.5, 8);
        bubbleRadius = Math.clamp(c.getDouble("gadgets.shield-bubble.radius"), 1, 8);
        bubble = ticks(c, "gadgets.shield-bubble.seconds", 1, 60);
        orbRadius = Math.clamp(c.getDouble("gadgets.launch-orb.radius"), 1, 10);
        orbPush = Math.clamp(c.getDouble("gadgets.launch-orb.push"), 0, 1.5);
        orbUp = Math.clamp(c.getDouble("gadgets.launch-orb.up"), 0.1, 1.2);
        decoy = ticks(c, "gadgets.decoy.seconds", 1, 60);
    }

    public static Settings load(FileConfiguration c) {
        return new Settings(c);
    }

    private static int ticks(FileConfiguration c, String key, double least, double most) {
        return (int) Math.round(Math.clamp(c.getDouble(key), least, most) * 20);
    }

    /** Longest match possible, for the hub. */
    int minutes() {
        int perRound = ready + round + fuse + breakTime;
        return (firstReady + endScreen + (toWin * 2 - 1) * perRound) / 1200 + 2;
    }
}
