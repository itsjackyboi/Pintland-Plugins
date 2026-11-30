package com.pintland.regiontool.common.geom;

import com.pintland.regiontool.common.net.Messages;
import java.util.ArrayList;
import java.util.List;

/**
 * Which existing regions a new shape must stay clear of. The mod uses this to snap and to paint
 * overlaps; the plugin uses the very same rule to refuse a define.
 *
 * <p>The rule: a region is a neighbour when it has the same priority as the region you are making.
 * Higher or lower priority regions are meant to sit inside or around (a tavern inside a town), so
 * they don't count. Each region's toggle on the overlay can override that: "on" always counts,
 * "off" never does.
 */
public final class Neighbours {
    private Neighbours() {}

    public static final String AUTO = "auto";
    public static final String ON = "on";
    public static final String OFF = "off";

    public static boolean isNeighbour(int myPriority, int theirPriority, String border) {
        if (ON.equals(border)) return true;
        if (OFF.equals(border)) return false;
        return myPriority == theirPriority;
    }

    public static String normalise(String border) {
        return ON.equals(border) || OFF.equals(border) ? border : AUTO;
    }

    /**
     * The neighbours of a shape about to get {@code myPriority}, ignoring {@code selfId} (the region
     * being redefined, which may of course overlap its old self), the global region, and any region
     * whose height range misses ours.
     */
    public static List<Messages.Region> of(List<Messages.Region> regions, String selfId, int myPriority, Shape mine) {
        List<Messages.Region> out = new ArrayList<>();
        for (Messages.Region r : regions) {
            if (r.shape() == null || r.shape().problem() != null) continue;
            if (selfId != null && selfId.equalsIgnoreCase(r.id())) continue;
            if (!isNeighbour(myPriority, r.priority(), r.border())) continue;
            if (mine != null && !mine.overlapsY(r.shape())) continue;
            out.add(r);
        }
        return out;
    }

    /** What the player reads when a define is refused, in plain words. */
    public static String overlapMessage(List<Messages.Clash> clashes, int priority) {
        StringBuilder sb = new StringBuilder("Not saved: it would share blocks with ");
        for (int i = 0; i < clashes.size(); i++) {
            Messages.Clash c = clashes.get(i);
            if (i > 0) sb.append(i == clashes.size() - 1 ? " and " : ", ");
            sb.append(c.regionId()).append(" (").append(c.columns()).append(c.columns() == 1 ? " column" : " columns").append(')');
        }
        sb.append(". Both are priority ").append(priority)
                .append(". Move the red parts off it, or pick a different priority to nest inside it.");
        return sb.toString();
    }

    /** Every clash between a shape and its neighbours. Empty means the define may go ahead. */
    public static List<Messages.Clash> clashes(Shape mine, List<Messages.Region> neighbours, int sampleCap) {
        List<Messages.Clash> out = new ArrayList<>();
        Footprint me = new Footprint(mine);
        int left = sampleCap;
        for (Messages.Region r : neighbours) {
            Overlap.Result o = Overlap.find(me, new Footprint(r.shape()), Math.max(0, left));
            if (o.any()) {
                left -= o.samples().size();
                out.add(new Messages.Clash(r.id(), r.priority(), o.columns(), o.sharedMinY(), o.sharedMaxY(), o.samples()));
            }
        }
        return out;
    }
}
