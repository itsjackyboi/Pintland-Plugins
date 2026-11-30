package com.pintland.log.common;

import com.google.gson.JsonObject;
import java.util.List;

/**
 * Message bodies. Records serialise to JSON with Gson.
 *
 * <p>Fields may be added in later protocol versions. A missing field arrives as null (or 0/false),
 * so readers must treat every field as optional.
 */
public final class Messages {
    private Messages() {}

    /** C2S, first thing after joining. */
    public record Hello(int proto, String modVersion, List<String> capabilities, String bundleHash, int queueSize) {}

    /** S2C reply to Hello. {@code config} is layout.yml as JSON. */
    public record Welcome(int proto, int minProto, List<String> features, JsonObject config,
                          String bundleHash, long bundleSize) {}

    /** S2C after /log reload. */
    public record ConfigUpdate(JsonObject config, String bundleHash, long bundleSize) {}

    /**
     * C2S, one change from the client's offline queue. The server applies it at most once,
     * keyed on {@code opId}.
     *
     * @param kind     {@link OpKind} name
     * @param baseRev  revision the player was editing from (null for create)
     */
    public record Op(String opId, String kind, String itemId, String tab, String type,
                     Integer baseRev, String body, long createdAt, JsonObject meta) {
        /** Without presentation hints (most ops). */
        public Op(String opId, String kind, String itemId, String tab, String type, Integer baseRev, String body, long createdAt) {
            this(opId, kind, itemId, tab, type, baseRev, body, createdAt, null);
        }
    }

    /** S2C result of an op. {@code ok=false} means rejected, and the client keeps it in its queue. */
    public record Ack(String opId, boolean ok, String itemId, int rev, boolean conflict, String error) {}

    public record TabRequest(String tab, int page, int pageSize) {}

    public record TabPage(String tab, int page, int totalPages, List<Entry> items) {}

    /** S2C a new automatic entry, so an open book updates live. */
    public record EntryAdded(Entry entry) {}

    /** S2C ask a modded client to open its book (the /log command). */
    public record Open(String tab) {}

    public record BundleRequest(String hash) {}

    /**
     * One item as the client sees it. {@code meta} is a small JSON object with optional
     * presentation hints: {@code title}, {@code seed} (profile it came from), {@code pageBreak}
     * (start on a fresh page), {@code fill} (keep the rest of the page empty for writing or
     * sketching). Unknown keys are ignored.
     */
    public record Entry(String id, String tab, String type, long createdAt, String pintlandDate, Long pintlandDay,
                        String world, Double x, Double y, Double z, String region,
                        String text, int rev, boolean hidden, boolean conflict, String author, JsonObject meta) {}

    // ---- identity: which Liquor King (or new sailor) a player is ---------------------------

    /** One character a player can claim. {@code taken} means another account already has it. */
    public record ProfileChoice(String id, String name, String playedBy, String blurb, boolean taken) {}

    /**
     * S2C after welcome and after any change. {@code profileId} is null until the player has
     * chosen; once chosen it never changes unless an admin resets it.
     */
    public record IdentityState(String profileId, String profileName, List<ProfileChoice> choices) {
        public boolean claimed() {
            return profileId != null;
        }
    }

    /** C2S: "I am this one". {@link #NEW_SAILOR} means a blank journal. */
    public record IdentityClaim(String profileId) {
        public static final String NEW_SAILOR = "new";
    }

    /** S2C answer to a claim. */
    public record IdentityResult(boolean ok, String profileId, String error) {}

    // ---- quotes and search -----------------------------------------------------------------

    /** One chat line this player actually received, kept by the server. */
    public record QuoteLine(String id, String who, String text, long at) {}

    public record QuoteListRequest() {}

    public record QuoteList(List<QuoteLine> lines) {}

    /** C2S save one of the offered lines, by id. The server copies its own record of the line. */
    public record QuoteSave(String id) {}

    /**
     * C2S search, optionally narrowed: {@code tab} (null for all), {@code kind} ("pages", "photos",
     * "sketches", "quotes", "artifacts", "letters", or null), and a real-time range in ms.
     */
    public record SearchRequest(String query, String tab, String kind, Long from, Long to) {
        public SearchRequest(String query) {
            this(query, null, null, null, null);
        }
    }

    public record SearchResult(String query, List<Entry> items) {}

    // ---- settings ----------------------------------------------------------------------------

    /** Per-player choices kept on the server (handwriting, effects on or off). Both directions. */
    public record Settings(JsonObject values) {}

    // ---- blobs: sketches, charts and exports, chunked ----------------------------------------

    /** C2S: send me the stored bytes of this item (a sketch or a chart). */
    public record BlobRequest(String itemId, int rev) {}

    /**
     * S2C, before the chunks: what is coming. {@code format} is "png" or "sketch-v1"; for
     * exports {@code itemId} is null and {@code name} is the zip file name.
     */
    public record BlobMeta(String itemId, int rev, String format, String sha1, int total, long size, String name) {}

    /**
     * C2S, before upload chunks: a sketch being saved. {@code itemId} new or existing,
     * {@code baseRev} null for a new sketch.
     */
    public record UploadBegin(String uploadId, String itemId, Integer baseRev, String tab, String title,
                              String format, String sha1, int total, JsonObject meta) {}

    /** S2C after an upload: stored, or why not (the client keeps its copy if not). */
    public record UploadResult(String uploadId, boolean ok, String itemId, int rev, String error) {}

    // ---- letters, sharing --------------------------------------------------------------------

    /** C2S break the seal on a letter (EssentialsX mail). */
    public record OpenLetter(String itemId) {}

    /** C2S an action on one entry: "tear-out", "send" (to a player), "discord". */
    public record EntryAction(String action, String itemId, String target) {}

    /** S2C a short message for the book's status line. */
    public record Notice(String text) {}

    /** C2S ask for a zip of my whole log. */
    public record ExportRequest() {}

    // ---- ship's log crews --------------------------------------------------------------------

    public record CrewInfo(String id, String name, List<String> members, boolean invited) {}

    public record CrewState(List<CrewInfo> crews) {}

    /** C2S "create" (name), "invite" (crewId + player), "join" / "leave" (crewId). */
    public record CrewAction(String action, String crewId, String name, String player) {}

    // ---- cosmetics: player-made stamps, seals, stickers --------------------------------------

    /**
     * {@code status}: "private", "pending" (waiting for an admin), "public", "denied".
     * {@code png} is base64, only filled when the image itself is sent.
     */
    public record Cosmetic(String id, String kind, String name, String author, String status, boolean owned, String png) {}

    public record CosmeticList(List<Cosmetic> items) {}

    /** C2S "save" (kind, name, png), "gift" (id, player), "publish" (id), "list", "image" (id). */
    public record CosmeticAction(String action, String id, String kind, String name, String png, String player) {}

    // ---- customization (protocol 2) -----------------------------------------------------------

    /**
     * C2S "delete": a player removes a tab from their book. {@code into} is the tab its pages move
     * to, or null to put them in the Trash. Nothing is ever dropped.
     */
    public record TabAction(String action, String tab, String into) {}

    /**
     * C2S what to do with a new entry waiting in the inbox: "accept" (into {@code tab}, laid out
     * as {@code format}), or "decline" (to the Trash, restorable).
     */
    public record InboxAction(String action, String itemId, String tab, String format) {}

    /** C2S lines an NPC said in chat after the player photographed them ({@code imageId}). */
    public record NpcDialogue(String imageId, String npc, List<String> lines) {}

    /** S2C how full each Field Guide category is: id, have, total, in display order. */
    public record FieldGuideCounts(List<FieldGuideCategory> categories) {}

    public record FieldGuideCategory(String id, String section, String name, int have, int total) {}

    /**
     * C2S something done to a page: "bottle" (seal it in a bottle), "map" (tear out a treasure map),
     * "capsule" (seal until {@code until}: real ms, or with {@code pintland} a number of Pintland days from today),
     * "lectern" (place {@code items} on the lectern you look at), "lectern-take" (take it back).
     */
    public record PageAction(String action, String itemId, List<String> items, Long until, boolean pintland, String note) {}

    /** Both ways: S2C the collection; C2S "peel" a sticker off as an item. */
    public record StickerState(List<StickerOwned> owned, String action, String sticker) {}

    public record StickerOwned(String id, String name, String tier, String texture, int count) {}

    /** C2S "press": put this item (from the player's inventory) in the flower press. */
    public record PressAction(String action, String item) {}

    /** S2C which scrapbook asset groups this player has unlocked, and every achievement's progress. */
    public record ScrapState(List<String> groups, List<AchievementInfo> achievements, boolean everything) {}

    public record AchievementInfo(String id, String tier, String cat, String name, String how, String reward,
                                  List<String> unlocks, int have, int need, boolean earned, boolean yours) {}

    /** C2S something done in the client that counts toward an achievement (placing a sticker, searching...). */
    public record ScrapEvent(String kind, String key) {}

    /**
     * The kinds of change an {@link Op} can carry. Unknown kinds are rejected, never guessed at.
     * MOVE (protocol 2) moves the item to {@code tab}.
     */
    public enum OpKind { CREATE, EDIT, HIDE, RESTORE, MOVE }
}
