package com.pintland.regiontool.common.net;

import com.pintland.regiontool.common.geom.Col;
import com.pintland.regiontool.common.geom.Shape;
import java.util.ArrayList;
import java.util.List;

/**
 * Message bodies, sent as JSON. Every field may be missing in a newer or older peer, so readers
 * treat each one as optional (null, 0 or false).
 */
public final class Messages {
    private Messages() {}

    /** C2S, first thing after joining a server that has the plugin. */
    public record Hello(int proto, String modVersion) {}

    /**
     * S2C reply to Hello.
     *
     * @param towns   true when the plugin can hold towns made of parts, uneven heights and shared edges
     * @param allowed false when the player lacks {@code pintland.regiontool.use}; then nothing else is sent
     */
    public record Welcome(int proto, int minProto, boolean allowed, String world, int worldMinY, int worldMaxY, boolean towns) {
        public Welcome(int proto, int minProto, boolean allowed, String world, int worldMinY, int worldMaxY) {
            this(proto, minProto, allowed, world, worldMinY, worldMaxY, false);
        }
    }

    /**
     * Both ways. C2S: make this my WorldEdit selection. S2C: this is now your WorldEdit selection
     * (shape null when there is none, or it is a kind the tool can't show, like a sphere).
     *
     * @param source S2C only: "worldedit" when it changed by //pos1, //wand and so on, "tool" when it
     *               is the echo of what the mod sent
     */
    public record Selection(String world, Shape shape, String source, String note) {}

    /** C2S the regions within {@code radius} blocks of x, z in the player's world. */
    public record RegionsReq(int x, int z, int radius) {}

    /**
     * One WorldGuard region for the overlay.
     *
     * @param border "auto" (a neighbour when it has the same priority as the region you are making),
     *               "on" (always a neighbour) or "off" (never)
     * @param more   the town's other parts, or null when it has just one
     * @param around ids of regions this one makes room for, or null
     */
    public record Region(String id, Shape shape, int priority, String parent, String border, List<Shape> more, List<String> around) {
        public Region(String id, Shape shape, int priority, String parent, String border) {
            this(id, shape, priority, parent, border, null, null);
        }

        /** Every part of the region: {@code shape} first, then the others. */
        public List<Shape> parts() {
            return Messages.parts(shape, more);
        }

        /** Whether this region makes room for another wherever both would own a block. */
        public boolean makesRoomFor(String other) {
            return other != null && around != null && around.stream().anyMatch(other::equalsIgnoreCase);
        }
    }

    static List<Shape> parts(Shape first, List<Shape> more) {
        List<Shape> out = new ArrayList<>();
        if (first != null) out.add(first);
        if (more != null) out.addAll(more);
        return out;
    }

    public record Regions(String world, int x, int z, int radius, List<Region> regions) {}

    /**
     * C2S define or redefine a region from this shape. The plugin sets the shape as the player's
     * WorldEdit selection and runs {@code /rg define} or {@code /rg redefine} as the player.
     *
     * @param mode     "define" or "redefine"
     * @param priority the priority the region should have, or null to leave it (0 for a new region).
     *                 Neighbours are worked out at this priority.
     * @param more     further parts of the same town
     * @param around   regions that keep the blocks both would own: this one is carved round them
     * @param take     regions that give up the blocks both would own: they are carved round this one
     */
    public record Define(String id, String mode, Integer priority, String world, Shape shape,
                         List<Shape> more, List<String> around, List<String> take) {
        public Define(String id, String mode, Integer priority, String world, Shape shape) {
            this(id, mode, priority, world, shape, null, null, null);
        }

        public List<Shape> parts() {
            return Messages.parts(shape, more);
        }
    }

    /** One neighbour the shape would overlap. */
    public record Clash(String regionId, int priority, int columns, int minY, int maxY, List<Col> samples) {}

    /**
     * S2C how a define went.
     *
     * @param status "ok", "overlap" (refused, see clashes), "denied" or "error"
     */
    public record Result(String status, String regionId, String message, int priority, List<Clash> clashes) {}

    /** C2S set a region's neighbour toggle: "auto", "on" or "off". */
    public record Border(String world, String regionId, String border) {}
}
