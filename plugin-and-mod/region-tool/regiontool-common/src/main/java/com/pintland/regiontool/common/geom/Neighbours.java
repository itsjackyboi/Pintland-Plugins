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
        return of(regions, selfId, myPriority, mine == null ? List.of() : List.of(mine));
    }

    public static List<Messages.Region> of(List<Messages.Region> regions, String selfId, int myPriority, List<Shape> mine) {
        List<Messages.Region> out = new ArrayList<>();
        for (Messages.Region r : regions) {
            if (r.shape() == null || r.shape().problem() != null) continue;
            if (selfId != null && selfId.equalsIgnoreCase(r.id())) continue;
            if (!isNeighbour(myPriority, r.priority(), r.border())) continue;
            if (!mine.isEmpty() && mine.stream().noneMatch(m -> r.parts().stream().anyMatch(m::overlapsY))) continue;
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
                .append(". Move the red parts off it, choose who keeps the shared blocks, or pick a different priority to nest inside it.");
        return sb.toString();
    }

    /** The blocks a listed region owns, with room made for the regions it goes round. */
    public static Volume volume(Messages.Region r, List<Messages.Region> all) {
        return new Volume(r.parts(), room(r.around(), r.id(), all));
    }

    /** Every part of the regions in {@code around}. */
    public static List<Shape> room(List<String> around, String selfId, List<Messages.Region> all) {
        List<Shape> out = new ArrayList<>();
        if (around == null) return out;
        for (Messages.Region o : all) {
            if (o.shape() != null && !o.id().equalsIgnoreCase(selfId) && around.stream().anyMatch(o.id()::equalsIgnoreCase)) out.addAll(o.parts());
        }
        return out;
    }

    /**
     * Every clash for a whole town. A neighbour the town goes round, or that goes round the town, or that
     * is about to ({@code take}), can't share a block with it, so it is never a clash.
     */
    public static List<Messages.Clash> clashes(String selfId, List<Shape> parts, List<String> around, List<String> take,
                                               List<Messages.Region> neighbours, List<Messages.Region> all, int sampleCap) {
        List<Messages.Clash> out = new ArrayList<>();
        Volume me = new Volume(parts, room(around, selfId, all));
        int left = sampleCap;
        for (Messages.Region r : neighbours) {
            if (has(around, r.id()) || has(take, r.id()) || r.makesRoomFor(selfId)) continue;
            Overlap.Result o = Overlap.find(me, volume(r, all), Math.max(0, left));
            if (o.any()) {
                left -= o.samples().size();
                out.add(new Messages.Clash(r.id(), r.priority(), o.columns(), o.sharedMinY(), o.sharedMaxY(), o.samples()));
            }
        }
        return out;
    }

    private static boolean has(List<String> ids, String id) {
        return ids != null && ids.stream().anyMatch(id::equalsIgnoreCase);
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
