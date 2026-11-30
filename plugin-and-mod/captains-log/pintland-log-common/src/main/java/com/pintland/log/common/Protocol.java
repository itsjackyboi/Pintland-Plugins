package com.pintland.log.common;

import java.util.List;

/**
 * Constants shared by the client mod and the server plugin.
 *
 * <p>Compatibility rules (see docs/DESIGN.md section 5):
 * <ul>
 *   <li>Message types and JSON fields are only ever added, never renamed or repurposed.</li>
 *   <li>A receiver ignores message types and fields it does not know.</li>
 *   <li>Bump {@link #VERSION} when a new message or capability is added. Old clients keep working
 *       with what they support and show an "update available" note.</li>
 * </ul>
 */
public final class Protocol {
    private Protocol() {}

    /** The one plugin message channel. */
    public static final String CHANNEL_NAMESPACE = "pintland";
    public static final String CHANNEL_PATH = "log";
    public static final String CHANNEL = CHANNEL_NAMESPACE + ":" + CHANNEL_PATH;

    /** Protocol version spoken by this build. */
    public static final int VERSION = 3;
    /** Oldest protocol version this build still understands. */
    public static final int MIN_SUPPORTED = 1;

    /** Minecraft caps client-to-server custom payloads at 32767 bytes. Stay well under. */
    public static final int MAX_C2S_BYTES = 30_000;
    /** Server-to-client custom payloads are capped at 1 MiB. */
    public static final int MAX_S2C_BYTES = 1_000_000;
    public static final int CHUNK_S2C_BYTES = 512 * 1024;
    public static final int CHUNK_C2S_BYTES = 24 * 1024;

    // ---- message types --------------------------------------------------------------------
    public static final String HELLO = "hello";               // C2S on join
    public static final String WELCOME = "welcome";           // S2C reply: config, features, bundle hash
    public static final String CONFIG = "config";             // S2C after /log reload
    public static final String OP = "op";                     // C2S one queued change
    public static final String ACK = "ack";                   // S2C result of an op
    public static final String TAB_REQUEST = "tab_request";   // C2S ask for a page of a tab
    public static final String TAB_PAGE = "tab_page";         // S2C a page of items
    public static final String ENTRY_ADDED = "entry_added";   // S2C a new automatic entry
    public static final String OPEN = "open";                 // S2C ask the client to open the book (/log)
    public static final String BUNDLE_REQUEST = "bundle_request"; // C2S send me the asset bundle
    public static final String BUNDLE_CHUNK = "bundle_chunk";     // S2C one binary chunk of it
    public static final String IDENTITY = "identity";             // S2C who this player is, or the choices
    public static final String IDENTITY_CLAIM = "identity_claim"; // C2S the one-time choice
    public static final String IDENTITY_RESULT = "identity_result"; // S2C accepted or why not
    public static final String QUOTE_LIST_REQUEST = "quote_list_request"; // C2S what can I quote?
    public static final String QUOTE_LIST = "quote_list";         // S2C recent chat lines this player saw
    public static final String QUOTE_SAVE = "quote_save";         // C2S save one of them
    public static final String SEARCH = "search";                 // C2S search every tab
    public static final String SEARCH_RESULT = "search_result";   // S2C matching items
    public static final String SETTINGS = "settings";             // both ways: per-player choices
    public static final String BLOB_REQUEST = "blob_request";     // C2S send me an item's bytes
    public static final String BLOB_META = "blob_meta";           // S2C what is coming
    public static final String BLOB_CHUNK = "blob_chunk";         // S2C one binary chunk of it
    public static final String UPLOAD_BEGIN = "upload_begin";     // C2S a sketch upload starts
    public static final String UPLOAD_CHUNK = "upload_chunk";     // C2S one binary chunk of it
    public static final String UPLOAD_RESULT = "upload_result";   // S2C stored or why not
    public static final String OPEN_LETTER = "open_letter";       // C2S break the seal
    public static final String ENTRY_ACTION = "entry_action";     // C2S tear out, send, post to Discord
    public static final String NOTICE = "notice";                 // S2C a line for the status bar
    public static final String EXPORT_REQUEST = "export_request"; // C2S zip of my whole log
    public static final String CREW_ACTION = "crew_action";       // C2S create, invite, join, leave
    public static final String CREW_STATE = "crew_state";         // S2C my crews and invitations
    public static final String COSMETIC_ACTION = "cosmetic_action"; // C2S save, gift, publish, list, image
    public static final String COSMETIC_LIST = "cosmetic_list";   // S2C what I own and can use
    public static final String TAB_ACTION = "tab_action";         // C2S delete a tab: move its pages or bin them
    public static final String PRESS_ACTION = "press_action";     // C2S put a flower in the press
    public static final String INBOX_ACTION = "inbox_action";     // C2S accept / decline a new entry (protocol 3)
    public static final String NPC_DIALOGUE = "npc_dialogue";     // C2S lines an NPC said after being photographed
    public static final String FIELD_GUIDE = "field_guide";       // both: counters per Field Guide category
    public static final String PAGE_ACTION = "page_action";       // C2S bottle, treasure map, time capsule, lectern
    public static final String STICKERS = "stickers";             // both: the sticker collection, peel off
    public static final String SCRAP_STATE = "scrap_state";       // S2C unlocked asset groups and achievement progress
    public static final String SCRAP_EVENT = "scrap_event";       // C2S something that counts toward an achievement

    // ---- hidden tabs and document types for customization (protocol 2) --------------------
    /** Per-player customization documents: one item per document, edits are revisions. */
    public static final String TAB_PROFILE = "_profile";
    /** Arranged pages: one item per arranged page. */
    public static final String TAB_LAYOUT = "_layout";
    /** New automatic entries waiting for the player to accept, place and format them. */
    public static final String TAB_INBOX = "_inbox";
    /** Inbox entries the player tossed: never shown or offered again; an admin can still restore them. */
    public static final String TAB_TOSSED = "_tossed";
    public static final String DOC_STYLE = "prefs-style";
    public static final String DOC_TABS = "prefs-tabs";
    public static final String DOC_EVENTS = "prefs-events";
    public static final String DOC_WORDING = "prefs-wording";
    public static final String TYPE_ARRANGEMENT = "arrangement";
    /** Custom tabs players make start with this, so they never collide with the server's. */
    public static final String CUSTOM_TAB_PREFIX = "u-";
    /** Biggest customization document, in characters. */
    public static final int MAX_PROFILE_CHARS = 24_000;

    /** Largest sketch (compressed) the client should try to upload; the server enforces its own. */
    public static final int MAX_SKETCH_BYTES = 256 * 1024;

    // ---- capabilities the client advertises ----------------------------------------------
    public static final String CAP_TEXT = "text-v1";
    public static final String CAP_BUNDLE = "bundle-v1";
    public static final String CAP_OPEN = "open-v1";
    public static final String CAP_IDENTITY = "identity-v1";
    public static final String CAP_SKETCH = "sketch-v1";
    public static final String CAP_SCRAPBOOK = "scrapbook-v1";
    public static final String CAP_EXPORT = "export-download";
    /** Sent only when Xaero's Minimap is installed: the server may offer waypoint shares. */
    public static final String CAP_XAERO = "xaero-minimap";
    /** Profile documents, custom tabs, MOVE ops, arranged pages. */
    public static final String CAP_CUSTOM = "custom-v1";
    /** Layers, looks and new tools in sketches ("sketch-v2" bodies). */
    public static final String CAP_SKETCH2 = "sketch-v2";
    /** Camera photos and uploaded images (PNG items) with subject notes. */
    public static final String CAP_PHOTO = "photo-v1";
    /** Scrapbook asset catalog, unlocks and the desk editor. */
    public static final String CAP_SCRAP_ASSETS = "scrap-assets-v1";

    public static final List<String> CLIENT_CAPABILITIES = List.of(CAP_TEXT, CAP_BUNDLE, CAP_OPEN, CAP_IDENTITY,
            CAP_SKETCH, CAP_SCRAPBOOK, CAP_EXPORT, CAP_CUSTOM, CAP_SKETCH2, CAP_PHOTO, CAP_SCRAP_ASSETS);
}
