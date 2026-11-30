package com.pintland.regiontool.common.net;

/**
 * Constants shared by the client mod and the server plugin.
 *
 * <p>Compatibility rules (the same as Pintland Titles):
 * <ul>
 *   <li>Message types and JSON fields are only ever added, never renamed or repurposed.</li>
 *   <li>A receiver ignores message types and fields it does not know.</li>
 *   <li>The plugin says nothing at all to a player until their mod sends {@link #HELLO}.</li>
 * </ul>
 */
public final class Protocol {
    private Protocol() {}

    public static final String CHANNEL_NAMESPACE = "pintland";
    public static final String CHANNEL_PATH = "regiontool";
    public static final String CHANNEL = CHANNEL_NAMESPACE + ":" + CHANNEL_PATH;

    public static final int VERSION = 1;
    public static final int MIN_SUPPORTED = 1;

    /** Minecraft caps client-to-server custom payloads at 32767 bytes. Stay well under. */
    public static final int MAX_C2S_BYTES = 30_000;
    /** Server-to-client custom payloads are capped at 1 MiB. */
    public static final int MAX_S2C_BYTES = 1_000_000;
    /** Most overlapping columns listed in one result, for drawing. The count is always exact. */
    public static final int MAX_OVERLAP_SAMPLES = 4000;
    /** Biggest radius the overlay may ask for, in blocks. */
    public static final int MAX_REGION_RADIUS = 2048;

    // ---- message types --------------------------------------------------------------------
    public static final String HELLO = "hello";           // C2S on join
    public static final String WELCOME = "welcome";       // S2C reply: allowed or not, world height
    public static final String SELECTION = "selection";   // both ways: the current WorldEdit selection
    public static final String REGIONS_REQ = "regions?";  // C2S regions near a point, for the overlay
    public static final String REGIONS = "regions";       // S2C the answer
    public static final String DEFINE = "define";         // C2S define or redefine a region from a shape
    public static final String RESULT = "result";         // S2C how a define went, with any overlap
    public static final String BORDER = "border";         // C2S set a region's neighbour toggle
}
