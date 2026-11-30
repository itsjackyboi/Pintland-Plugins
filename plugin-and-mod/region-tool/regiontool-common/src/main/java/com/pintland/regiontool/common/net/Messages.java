package com.pintland.regiontool.common.net;

import com.pintland.regiontool.common.geom.Col;
import com.pintland.regiontool.common.geom.Shape;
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
     * @param allowed false when the player lacks {@code pintland.regiontool.use}; then nothing else is sent
     */
    public record Welcome(int proto, int minProto, boolean allowed, String world, int worldMinY, int worldMaxY) {}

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
     */
    public record Region(String id, Shape shape, int priority, String parent, String border) {}

    public record Regions(String world, int x, int z, int radius, List<Region> regions) {}

    /**
     * C2S define or redefine a region from this shape. The plugin sets the shape as the player's
     * WorldEdit selection and runs {@code /rg define} or {@code /rg redefine} as the player.
     *
     * @param mode     "define" or "redefine"
     * @param priority the priority the region should have, or null to leave it (0 for a new region).
     *                 Neighbours are worked out at this priority.
     */
    public record Define(String id, String mode, Integer priority, String world, Shape shape) {}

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
