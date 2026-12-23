package com.pintland.lastorders.map;

import java.util.ArrayList;
import java.util.List;

/** Is a map fair for teams of two or three? Running times in seconds. No server code. */
public record Fairness(double attackersA, double attackersB, double defendersA, double defendersB, double between, double starts) {

    /** What's good, from the config. */
    public record Limits(double betweenLeast, double betweenMost, double attackersLeast, double attackersMost, double headStart) {}

    /** What an admin should know. Empty = a good map. */
    public List<String> warnings(Limits l) {
        List<String> out = new ArrayList<>();
        if (between > l.betweenMost) out.add("The sites are too far apart: two defenders can't cover both. Good is " + range(l.betweenLeast, l.betweenMost) + ".");
        if (between < l.betweenLeast) out.add("The sites are very close: one defender can watch both. Good is " + range(l.betweenLeast, l.betweenMost) + ".");
        site(out, "A", attackersA, defendersA, l);
        site(out, "B", attackersB, defendersB, l);
        if (Math.abs(attackersA - attackersB) > 4) out.add("One site is much closer to the attackers than the other, so they'll nearly always go there.");
        return out;
    }

    private static void site(List<String> out, String name, double attackers, double defenders, Limits l) {
        if (attackers > l.attackersMost) out.add("Attackers need long to reach " + name + ". Good is " + range(l.attackersLeast, l.attackersMost) + ".");
        if (attackers < l.attackersLeast) out.add("Attackers reach " + name + " very fast. Good is " + range(l.attackersLeast, l.attackersMost) + ".");
        if (attackers - defenders < l.headStart) {
            out.add("Defenders should be at " + name + " at least " + number(l.headStart) + " s before the attackers. Now it's "
                    + (attackers < defenders ? "the other way round." : number(attackers - defenders) + " s."));
        }
    }

    private static String range(double from, double to) {
        return number(from) + " to " + number(to) + " s";
    }

    public static String number(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.format(java.util.Locale.ROOT, "%.1f", d);
    }
}
