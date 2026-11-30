package com.pintland.titles.common;

import java.util.List;

/**
 * Constants shared by the client mod and the server plugin.
 *
 * <p>The plugin draws every card into images; the mod only animates them. So a new look, font or
 * effect style needs a plugin update, never a mod update. Only a new kind of motion (a new entrance
 * effect) needs the mod, and older mods fall back to a plain fade for anything they don't list.
 *
 * <p>Compatibility rules:
 * <ul>
 *   <li>Message types and JSON fields are only ever added, never renamed or repurposed.</li>
 *   <li>A receiver ignores message types and fields it does not know.</li>
 *   <li>The plugin says nothing at all to a player until their mod sends {@link #HELLO}.</li>
 * </ul>
 */
public final class Protocol {
    private Protocol() {}

    public static final String CHANNEL_NAMESPACE = "pintland";
    public static final String CHANNEL_PATH = "titles";
    public static final String CHANNEL = CHANNEL_NAMESPACE + ":" + CHANNEL_PATH;

    public static final int VERSION = 1;
    public static final int MIN_SUPPORTED = 1;

    /** Minecraft caps client-to-server custom payloads at 32767 bytes. Stay well under. */
    public static final int MAX_C2S_BYTES = 30_000;
    /** Server-to-client custom payloads are capped at 1 MiB. */
    public static final int MAX_S2C_BYTES = 1_000_000;
    public static final int CHUNK_S2C_BYTES = 256 * 1024;
    /** Most hashes one NEED message may ask for. */
    public static final int MAX_NEED = 200;

    // ---- message types --------------------------------------------------------------------
    public static final String HELLO = "hello";       // C2S on join: version and what this mod can draw
    public static final String WELCOME = "welcome";   // S2C reply
    public static final String PRELOAD = "preload";   // S2C images worth fetching now (every place's fixed layers)
    public static final String NEED = "need";         // C2S images this client does not have yet
    public static final String ASSET = "asset";       // S2C one chunk of one PNG (Chunks format)
    public static final String SHOW = "show";         // S2C play a card
    public static final String STOP = "stop";         // S2C clear any card now

    // ---- capabilities the client advertises ----------------------------------------------
    public static final String CAP_FIRST = "card:first";
    public static final String CAP_RETURN = "card:return";
    /** The day card on join (today's date). Shown before any place's card, never over one. */
    public static final String CAP_DAY = "card:day";
    /** Entrance effects for the name. The server swaps anything not listed for "fade". */
    public static final List<String> EFFECTS = List.of("fade", "mist", "ink", "brush", "stamp", "spray", "carve", "unfurl", "swing", "shimmer");

    public static List<String> clientCapabilities() {
        List<String> caps = new java.util.ArrayList<>(List.of(CAP_FIRST, CAP_RETURN, CAP_DAY));
        EFFECTS.forEach(e -> caps.add("fx:" + e));
        return List.copyOf(caps);
    }
}
