package com.pintland.log.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pintland.log.client.bundle.BundleManager;
import com.pintland.log.client.net.LogPayload;
import com.pintland.log.client.screen.IdentityScreen;
import com.pintland.log.client.screen.LogBookScreen;
import com.pintland.log.common.Chunks;
import com.pintland.log.common.Envelope;
import com.pintland.log.common.Json;
import com.pintland.log.common.Messages;
import com.pintland.log.common.OfflineQueue;
import com.pintland.log.common.Protocol;
import com.pintland.log.common.ProtocolException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client-side state for the connected server: config from the server, cached tab pages, the
 * offline queue and the handshake. One instance; reset on every join.
 *
 * <p>Folder: {@code .minecraft/pintland-log/<server>/<player>/} holds {@code queue.jsonl}
 * (unsent changes) and {@code cache/} (last known config and pages, so the book opens offline).
 */
public final class LogClient {

    public static final Logger LOG = LoggerFactory.getLogger("PintlandLog");
    private static final LogClient INSTANCE = new LogClient();

    public static LogClient get() {
        return INSTANCE;
    }

    private final BundleManager bundle = new BundleManager();
    private final Map<String, Messages.TabPage> pages = new HashMap<>();
    private Path folder;
    private OfflineQueue queue;
    private JsonObject config;
    private Messages.Welcome welcome;
    private boolean helloSent;
    private Messages.IdentityState identity;
    private String lastIdentityError;

    public BundleManager bundle() {
        return bundle;
    }

    // ---- connection lifecycle ---------------------------------------------------------------

    public void onJoin(Minecraft mc) {
        welcome = null;
        helloSent = false;
        identity = null;
        lastIdentityError = null;
        settings = new JsonObject();
        crews = List.of();
        cosmetics = List.of();
        quoteLines = null;
        searchResult = null;
        pages.clear();
        try {
            folder = FabricLoader.getInstance().getGameDir().resolve("pintland-log")
                    .resolve(serverKey(mc.getCurrentServer())).resolve(mc.getUser().getProfileId().toString());
            queue = OfflineQueue.open(folder.resolve("queue.jsonl"));
            if (queue.damagedLines() > 0) {
                LOG.warn("Skipped {} damaged line(s) in the offline queue; everything else is intact", queue.damagedLines());
            }
            config = readCachedConfig();
            loadCachedPages();
        } catch (IOException e) {
            LOG.error("Could not open the Captain's Log folder", e);
        }
        if (ClientPlayNetworking.canSend(LogPayload.TYPE)) {
            sayHello();
        }
    }

    public void onDisconnect() {
        welcome = null;
        helloSent = false;
        if (queue != null) {
            try {
                queue.compact();
            } catch (IOException e) {
                LOG.warn("Could not compact the offline queue (nothing lost, it will retry)", e);
            }
        }
    }

    public void sayHello() {
        if (helloSent || queue == null) {
            return;
        }
        helloSent = true;
        String version = FabricLoader.getInstance().getModContainer(PintlandLogClient.MOD_ID)
                .map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("dev");
        List<String> caps = new ArrayList<>(Protocol.CLIENT_CAPABILITIES);
        if (hasXaero()) {
            caps.add(Protocol.CAP_XAERO);
        }
        send(Envelope.json(Protocol.HELLO, new Messages.Hello(Protocol.VERSION, version,
                caps, bundle.activeHash(), queue.size())));
    }

    /** Xaero's Minimap (or its Better PVP build) is installed, so waypoint shares become [Add] prompts. */
    public static boolean hasXaero() {
        FabricLoader f = FabricLoader.getInstance();
        return f.isModLoaded("xaerominimap") || f.isModLoaded("xaerobetterpvp");
    }

    // ---- state the screen reads -------------------------------------------------------------

    /** True once the server has answered our hello. */
    public boolean connected() {
        return welcome != null;
    }

    /** The server speaks a newer protocol: the book still works, with a small note. */
    public boolean updateAvailable() {
        return welcome != null && welcome.proto() > Protocol.VERSION;
    }

    public JsonObject config() {
        return config == null ? new JsonObject() : config;
    }

    public Messages.TabPage page(String tab) {
        if ("crew".equals(tab)) {
            String c = selectedCrew();
            return c == null ? new Messages.TabPage("crew", 0, 1, List.of()) : pages.get("crew:" + c);
        }
        if ("search".equals(tab)) {
            Messages.SearchResult r = searchResult;
            return r == null || r.items() == null ? null : new Messages.TabPage("search", 0, 1, r.items());
        }
        return pages.get(tab);
    }

    public int queued() {
        return queue == null ? 0 : queue.size();
    }

    public int rejected() {
        return queue == null ? 0 : queue.rejected().size();
    }

    public void requestTab(String tab, int page) {
        if ("crew".equals(tab)) {
            String c = selectedCrew();
            if (c == null) {
                return;
            }
            tab = "crew:" + c;
        }
        if ("search".equals(tab)) {
            return;
        }
        if (connected()) {
            send(Envelope.json(Protocol.TAB_REQUEST, new Messages.TabRequest(tab, page, 50)));
        }
    }

    // ---- writing ----------------------------------------------------------------------------

    /** Dev test hook (/lognote): writes a journal page through the queue without opening the editor. */
    public String writeJournalPage(String text) {
        if (queue == null) {
            return "Join a server first.";
        }
        Messages.Op op = new Messages.Op(UUID.randomUUID().toString(), Messages.OpKind.CREATE.name(),
                UUID.randomUUID().toString(), "journal", "journal-page", null, text, System.currentTimeMillis());
        try {
            submit(op);
        } catch (IOException e) {
            LOG.error("Could not save the note locally", e);
            return "Could not save locally: " + e.getMessage();
        }
        return connected() ? "Written to your journal." : "Saved. It will sync when the server is reachable.";
    }

    // ---- journal pages ----------------------------------------------------------------------

    /** Start a new journal page. Returns its item id. */
    public String createPage(String tab, String text) throws IOException {
        tab = writableTab(tab);
        String itemId = UUID.randomUUID().toString();
        submit(new Messages.Op(UUID.randomUUID().toString(), Messages.OpKind.CREATE.name(), itemId, tab, "journal-page",
                null, text, System.currentTimeMillis()));
        return itemId;
    }

    public void editPage(String itemId, int baseRev, String text) throws IOException {
        submit(new Messages.Op(UUID.randomUUID().toString(), Messages.OpKind.EDIT.name(), itemId, null, null,
                baseRev, text, System.currentTimeMillis()));
    }

    public void hide(String itemId) throws IOException {
        submit(new Messages.Op(UUID.randomUUID().toString(), Messages.OpKind.HIDE.name(), itemId, null, null, null, null,
                System.currentTimeMillis()));
    }

    public void restore(String itemId) throws IOException {
        submit(new Messages.Op(UUID.randomUUID().toString(), Messages.OpKind.RESTORE.name(), itemId, null, null, null, null,
                System.currentTimeMillis()));
    }

    /** The Ship's Log tab writes into the selected crew's log. */
    public String writableTab(String tab) {
        return "crew".equals(tab) && selectedCrew() != null ? "crew:" + selectedCrew() : tab;
    }

    /** Longest journal page the server accepts (sent with the layout). */
    public int pageLimit() {
        com.google.gson.JsonElement e = config().has("limits") ? config().getAsJsonObject("limits").get("journal-page-chars") : null;
        return e == null ? 20000 : e.getAsInt();
    }

    // ---- quotes and search ------------------------------------------------------------------

    // ---- settings, crews, cosmetics, notices ---------------------------------------------------

    private JsonObject settings = new JsonObject();
    private List<Messages.CrewInfo> crews = List.of();
    private List<Messages.Cosmetic> cosmetics = List.of();
    private String selectedCrew;
    private String notice;
    private long noticeAt;
    private Messages.UploadResult lastUpload;
    private final java.util.Set<String> galleryToasts = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Show "Saved to Gallery" in the corner once the server has this picture. */
    public void expectGalleryToast(String itemId) {
        galleryToasts.add(itemId);
    }

    /** A small pop-up in the corner of the screen, over the game or any screen. */
    public void corner(String title, String body) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> net.minecraft.client.gui.components.toasts.SystemToast.addOrUpdate(mc.getToastManager(),
                net.minecraft.client.gui.components.toasts.SystemToast.SystemToastId.PERIODIC_NOTIFICATION,
                net.minecraft.network.chat.Component.literal(title), body == null ? null : net.minecraft.network.chat.Component.literal(body)));
    }

    public String setting(String key, String def) {
        return settings.has(key) && settings.get(key).isJsonPrimitive() ? settings.get(key).getAsString() : def;
    }

    public boolean settingBool(String key, boolean def) {
        return settings.has(key) && settings.get(key).isJsonPrimitive() ? settings.get(key).getAsBoolean() : def;
    }

    /** Change one setting and keep it on the server (it follows the player to any computer). */
    public void saveSetting(String key, Object value) {
        settings.add(key, Json.GSON.toJsonTree(value));
        send(Envelope.json(Protocol.SETTINGS, new Messages.Settings(settings)));
        refreshScreen();
    }

    public void showNotice(String text) {
        notice = text;
        noticeAt = System.currentTimeMillis();
        refreshScreen();
    }

    /** A recent status message (5 seconds), or null. */
    public String notice() {
        return notice != null && System.currentTimeMillis() - noticeAt < 5000 ? notice : null;
    }

    public List<Messages.CrewInfo> crews() {
        return crews;
    }

    /** The crew whose log the Ship's Log tab shows. */
    public String selectedCrew() {
        if (selectedCrew == null || crews.stream().noneMatch(c -> c.id().equals(selectedCrew) && !c.invited())) {
            selectedCrew = crews.stream().filter(c -> !c.invited()).map(Messages.CrewInfo::id).findFirst().orElse(null);
        }
        return selectedCrew;
    }

    public void selectCrew(String id) {
        selectedCrew = id;
        requestTab("crew:" + id, 0);
    }

    public void crewAction(String action, String crewId, String name, String player) {
        send(Envelope.json(Protocol.CREW_ACTION, new Messages.CrewAction(action, crewId, name, player)));
    }

    public List<Messages.Cosmetic> cosmetics() {
        return cosmetics;
    }

    public void cosmeticAction(String action, String id, String kind, String name, String png, String player) {
        send(Envelope.json(Protocol.COSMETIC_ACTION, new Messages.CosmeticAction(action, id, kind, name, png, player)));
    }

    public void openLetter(String itemId) {
        send(Envelope.json(Protocol.OPEN_LETTER, new Messages.OpenLetter(itemId)));
    }

    public void entryAction(String action, String itemId, String target) {
        send(Envelope.json(Protocol.ENTRY_ACTION, new Messages.EntryAction(action, itemId, target)));
    }

    public void requestExport() {
        send(Envelope.json(Protocol.EXPORT_REQUEST, new Messages.ExportRequest()));
    }

    /** Place a sticker, stamp, item or tape on a page (the "decor" tab). */
    public void placeDecor(JsonObject meta) throws IOException {
        submit(new Messages.Op(UUID.randomUUID().toString(), Messages.OpKind.CREATE.name(), UUID.randomUUID().toString(),
                "decor", "decor", null, "", System.currentTimeMillis(), meta));
    }

    public Messages.UploadResult lastUpload() {
        return lastUpload;
    }

    /**
     * Save a sketch: a local copy first (so nothing is lost if the upload fails), then chunks
     * small enough for Minecraft's client-to-server limit.
     */
    public void uploadSketch(String itemId, Integer baseRev, String tab, String title, byte[] sketch) {
        tab = writableTab(tab);
        try {
            Path dir = folder.resolve("sketches");
            Files.createDirectories(dir);
            Files.write(dir.resolve(itemId + ".sketch"), sketch);
        } catch (IOException e) {
            LOG.warn("Could not keep a local copy of the sketch", e);
        }
        var chunks = Chunks.encode(sketch, Protocol.CHUNK_C2S_BYTES);
        lastUpload = null;
        send(Envelope.json(Protocol.UPLOAD_BEGIN, new Messages.UploadBegin(UUID.randomUUID().toString(), itemId, baseRev, tab, title,
                com.pintland.log.common.Sketch.FORMAT2, Chunks.sha1Hex(sketch), chunks.size(), sketchMeta)));
        sketchMeta = null;
        for (byte[] c : chunks) {
            send(Envelope.binary(Protocol.UPLOAD_CHUNK, c));
        }
    }

    private JsonObject sketchMeta;

    /** Extra facts for the next sketch upload (what was in the frame, for field notes). */
    public void nextSketchMeta(JsonObject meta) {
        sketchMeta = meta;
    }

    /**
     * Save a photo or an image from the player's computer (a PNG we encoded ourselves). A local
     * copy is kept first, as with sketches.
     */
    public void uploadPicture(String itemId, String tab, String title, byte[] png, JsonObject meta) {
        uploadPicture(itemId, null, tab, title, png, meta);
    }

    /** As above; {@code baseRev} set replaces the picture of an existing item (a new revision). */
    public void uploadPicture(String itemId, Integer baseRev, String tab, String title, byte[] png, JsonObject meta) {
        tab = tab == null ? null : writableTab(tab);
        try {
            Path dir = folder.resolve("pictures");
            Files.createDirectories(dir);
            Files.write(dir.resolve(itemId + ".png"), png);
        } catch (IOException e) {
            LOG.warn("Could not keep a local copy of the picture", e);
        }
        var chunks = Chunks.encode(png, Protocol.CHUNK_C2S_BYTES);
        lastUpload = null;
        send(Envelope.json(Protocol.UPLOAD_BEGIN, new Messages.UploadBegin(UUID.randomUUID().toString(), itemId, baseRev, tab, title,
                "png", Chunks.sha1Hex(png), chunks.size(), meta)));
        for (byte[] c : chunks) {
            send(Envelope.binary(Protocol.UPLOAD_CHUNK, c));
        }
    }

    /** A small pop-up for a new entry, if the player asked for one for this kind of entry. */
    private void maybeToast(Messages.Entry e) {
        JsonObject ev = profileDoc(Protocol.DOC_EVENTS);
        JsonObject types = ev.has("types") && ev.get("types").isJsonObject() ? ev.getAsJsonObject("types") : new JsonObject();
        JsonObject t = types.has(e.type()) && types.get(e.type()).isJsonObject() ? types.getAsJsonObject(e.type()) : null;
        if (t == null || !t.has("toast") || !t.get("toast").getAsBoolean() || e.text() == null || e.text().isBlank()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null) {
            return;
        }
        String text = e.text().length() > 60 ? e.text().substring(0, 57) + "..." : e.text();
        mc.execute(() -> net.minecraft.client.gui.components.toasts.SystemToast.addOrUpdate(mc.getToastManager(),
                net.minecraft.client.gui.components.toasts.SystemToast.SystemToastId.PERIODIC_NOTIFICATION,
                net.minecraft.network.chat.Component.literal("Captain's Log"), net.minecraft.network.chat.Component.literal(text)));
    }

    // ---- protocol 3: inbox, field guide, stickers, page actions, NPC lines ----------------------

    /** New automatic entries waiting for the player, newest first. */
    public List<Messages.Entry> inbox() {
        Messages.TabPage p = pages.get(Protocol.TAB_INBOX);
        return p == null || p.items() == null ? List.of() : p.items();
    }

    /** Accept an inbox entry into a tab (laid out as {@code format}), or decline it to the Trash. */
    public void inboxAction(String action, Messages.Entry e, String tab, String format) {
        if ("accept".equals(action) && "layout-gift".equals(e.type()) && e.meta() != null && e.meta().has("layout")) {
            // a friend's page layout: keeping it adds it to your page templates (the note itself goes to the Trash)
            try {
                JsonObject layout = com.google.gson.JsonParser.parseString(e.meta().get("layout").getAsString()).getAsJsonObject();
                JsonObject doc = com.pintland.log.client.custom.JournalStyle.current().editable();
                com.google.gson.JsonArray arr = doc.has("page-templates") && doc.get("page-templates").isJsonArray()
                        ? doc.getAsJsonArray("page-templates") : new com.google.gson.JsonArray();
                arr.add(layout);
                doc.add("page-templates", arr);
                com.pintland.log.client.custom.JournalStyle.save(doc);
                showNotice("Added to your page templates. Find it at the desk, in the Page tab.");
            } catch (RuntimeException ex) {
                showNotice("That layout could not be read.");
            }
            action = "decline";
            tab = null;
        }
        send(Envelope.json(Protocol.INBOX_ACTION, new Messages.InboxAction(action, e.id(), tab, format)));
        Messages.TabPage p = pages.get(Protocol.TAB_INBOX);
        if (p != null && p.items() != null) {
            List<Messages.Entry> rest = new ArrayList<>(p.items());
            rest.removeIf(x -> x.id().equals(e.id()));
            pages.put(Protocol.TAB_INBOX, new Messages.TabPage(Protocol.TAB_INBOX, 0, 1, rest));
        }
        if (tab != null) {
            requestTab(tab, 0);
        }
        refreshScreen();
    }

    private Messages.FieldGuideCounts fieldGuide;

    public Messages.FieldGuideCounts fieldGuide() {
        return fieldGuide;
    }

    public void requestFieldGuide() {
        send(Envelope.json(Protocol.FIELD_GUIDE, new Messages.FieldGuideCounts(List.of())));
    }

    private List<Messages.StickerOwned> stickers = List.of();

    public List<Messages.StickerOwned> stickers() {
        return stickers;
    }

    public void peelSticker(String id) {
        send(Envelope.json(Protocol.STICKERS, new Messages.StickerState(List.of(), "peel", id)));
    }

    private Messages.ScrapState scrapState = new Messages.ScrapState(List.of("starter"), List.of(), false);

    /** Unlocked scrapbook asset groups and achievement progress, from the server. */
    public Messages.ScrapState scrapState() {
        return scrapState;
    }

    /** Can this player place a catalog asset? Starter set, unlocked groups, or a collected sticker. */
    public boolean unlocked(com.pintland.log.client.custom.Scrap.Asset a) {
        if (a == null) {
            return false;
        }
        if (scrapState.everything() || scrapState.groups() != null && scrapState.groups().contains(a.group())) {
            return true;
        }
        for (Messages.StickerOwned st : stickers) {
            if (st.count() > 0 && st.texture() != null && st.texture().endsWith("/" + a.id())) {
                return true;
            }
        }
        return false;
    }

    /** The achievement that unlocks an asset group, for the tray's lock tooltip. */
    public Messages.AchievementInfo unlockerOf(String group) {
        for (Messages.AchievementInfo i : scrapState.achievements()) {
            if (i.unlocks() != null && i.unlocks().contains(group)) {
                return i;
            }
        }
        return null;
    }

    /** Tell the server about something done here that counts toward an achievement. */
    public void scrapEvent(String kind, String key) {
        send(Envelope.json(Protocol.SCRAP_EVENT, new Messages.ScrapEvent(kind, key)));
    }

    /** Bottle, treasure map, time capsule, lectern: see Messages.PageAction. */
    public void pageAction(String action, String itemId, List<String> items, Long until, boolean pintland, String note) {
        send(Envelope.json(Protocol.PAGE_ACTION, new Messages.PageAction(action, itemId, items, until, pintland, note)));
    }

    /** NPCs photographed recently: their chat lines become quotes beside the photo. */
    private record NpcWatch(String imageId, String npc, long until) {}

    private final List<NpcWatch> npcWatches = new java.util.concurrent.CopyOnWriteArrayList<>();

    public void watchNpc(String imageId, String npc) {
        npcWatches.add(new NpcWatch(imageId, npc, System.currentTimeMillis() + 15 * 60_000L));
    }

    /** A chat line arrived; if a watched NPC said it ("Name: words"), send it for their photo. */
    public void onChatLine(String plain) {
        long now = System.currentTimeMillis();
        npcWatches.removeIf(w -> w.until() < now);
        for (NpcWatch w : npcWatches) {
            String line = npcLine(plain, w.npc());
            if (line != null) {
                send(Envelope.json(Protocol.NPC_DIALOGUE, new Messages.NpcDialogue(w.imageId(), w.npc(), List.of(line))));
            }
        }
    }

    /** "Gideon Drake: Welcome!" or "[Gideon Drake] Welcome!" gives "Welcome!" for that NPC. */
    static String npcLine(String plain, String npc) {
        if (plain == null || npc == null || npc.isBlank()) {
            return null;
        }
        String t = plain.strip();
        int at = t.indexOf(npc);
        if (at < 0 || at > 4) {
            return null;
        }
        String rest = t.substring(at + npc.length()).strip();
        while (!rest.isEmpty() && ":>]-»|".indexOf(rest.charAt(0)) >= 0) {
            rest = rest.substring(1).strip();
        }
        return rest.isEmpty() || rest.length() > 200 ? null : rest;
    }

    /** Search with filters. */
    public void search(String query, String tab, String kind, Long from, Long to) {
        searchResult = new Messages.SearchResult(query, null);
        send(Envelope.json(Protocol.SEARCH, new Messages.SearchRequest(query, tab, kind, from, to)));
    }

    /** Where the book was left: reopens there. */
    public static String resumeTab = null;
    public static int resumeSpread = 0;

    // ---- customization documents (protocol 2) ------------------------------------------------

    private final Map<String, JsonObject> profileLocal = new HashMap<>();
    private final Map<String, String> profileIds = new HashMap<>();

    /** The player's settings document of this type (style, tabs, events, wording); never null. */
    public JsonObject profileDoc(String type) {
        JsonObject local = profileLocal.get(type);
        if (local != null) {
            return local;
        }
        Messages.Entry e = profileEntry(type);
        if (e != null && e.text() != null) {
            try {
                return com.google.gson.JsonParser.parseString(e.text()).getAsJsonObject();
            } catch (RuntimeException ex) {
                LOG.warn("Unreadable {} document; starting fresh (the old one stays as a revision)", type);
            }
        }
        return new JsonObject();
    }

    private Messages.Entry profileEntry(String type) {
        Messages.TabPage p = pages.get(Protocol.TAB_PROFILE);
        if (p == null || p.items() == null) {
            return null;
        }
        for (Messages.Entry e : p.items()) {
            if (type.equals(e.type())) {
                return e;
            }
        }
        return null;
    }

    /** Save a settings document: a new revision of the existing one, or the first one. */
    public void saveProfileDoc(String type, JsonObject doc) {
        profileLocal.put(type, doc.deepCopy());
        Messages.Entry existing = profileEntry(type);
        String id = existing != null ? existing.id() : profileIds.get(type);
        try {
            if (id == null) {
                id = UUID.randomUUID().toString();
                profileIds.put(type, id);
                submit(new Messages.Op(UUID.randomUUID().toString(), Messages.OpKind.CREATE.name(), id, Protocol.TAB_PROFILE, type,
                        null, doc.toString(), System.currentTimeMillis()));
            } else {
                submit(new Messages.Op(UUID.randomUUID().toString(), Messages.OpKind.EDIT.name(), id, Protocol.TAB_PROFILE, type,
                        existing == null ? 1 : existing.rev(), doc.toString(), System.currentTimeMillis()));
            }
        } catch (IOException e) {
            showNotice("Could not save locally: " + e.getMessage());
        }
        refreshScreen();
    }

    /** Move an entry to another tab of the player's book. */
    public void moveEntry(String itemId, String toTab) throws IOException {
        submit(new Messages.Op(UUID.randomUUID().toString(), Messages.OpKind.MOVE.name(), itemId, toTab, null, null, null,
                System.currentTimeMillis()));
    }

    /** Delete a tab from the book: its pages go to {@code into}, or the Trash when null. */
    public void deleteTab(String tab, String into) {
        send(Envelope.json(Protocol.TAB_ACTION, new Messages.TabAction("delete", tab, into)));
    }

    public void press(String itemId) {
        send(Envelope.json(Protocol.PRESS_ACTION, new Messages.PressAction("press", itemId)));
    }

    /** Create a new item of any type in a writable tab, with presentation meta. */
    public String createItem(String tab, String type, String text, JsonObject meta) throws IOException {
        String itemId = UUID.randomUUID().toString();
        submit(new Messages.Op(UUID.randomUUID().toString(), Messages.OpKind.CREATE.name(), itemId, writableTab(tab), type,
                null, text == null ? "" : text, System.currentTimeMillis(), meta));
        return itemId;
    }

    /** Edit the text of any item (notes, NPC boxes, arrangements). */
    public void editItem(String itemId, int baseRev, String tab, String type, String text) throws IOException {
        submit(new Messages.Op(UUID.randomUUID().toString(), Messages.OpKind.EDIT.name(), itemId, tab, type,
                baseRev, text, System.currentTimeMillis()));
    }

    private List<Messages.QuoteLine> quoteLines;
    private Messages.SearchResult searchResult;

    public void requestQuotes() {
        quoteLines = null;
        send(Envelope.json(Protocol.QUOTE_LIST_REQUEST, new Messages.QuoteListRequest()));
    }

    /** Null while waiting for the server. */
    public List<Messages.QuoteLine> quoteLines() {
        return quoteLines;
    }

    public void saveQuote(String id) {
        send(Envelope.json(Protocol.QUOTE_SAVE, new Messages.QuoteSave(id)));
    }

    public void search(String query) {
        searchResult = new Messages.SearchResult(query, null);
        send(Envelope.json(Protocol.SEARCH, new Messages.SearchRequest(query)));
    }

    public Messages.SearchResult searchResult() {
        return searchResult;
    }

    /** Durably queue a change, then send it if we can. Order matters: disk first. */
    public void submit(Messages.Op op) throws IOException {
        queue.append(op);
        if (connected()) {
            send(Envelope.json(Protocol.OP, op));
        }
    }

    // ---- receiving --------------------------------------------------------------------------

    public void receive(byte[] data) {
        Envelope env;
        try {
            env = Envelope.decode(data);
            if (DevAutopilot.ENABLED) {
                LOG.warn("autopilot: received {}", env);
            }
            switch (env.type()) {
                case Protocol.WELCOME -> onWelcome(env.read(Messages.Welcome.class));
                case Protocol.CONFIG -> onConfig(env.read(Messages.ConfigUpdate.class));
                case Protocol.ACK -> onAck(env.read(Messages.Ack.class));
                case Protocol.TAB_PAGE -> onTabPage(env.read(Messages.TabPage.class));
                case Protocol.ENTRY_ADDED -> onEntryAdded(env.read(Messages.EntryAdded.class).entry());
                case Protocol.OPEN -> onOpen(env.read(Messages.Open.class));
                case Protocol.BUNDLE_CHUNK -> bundle.accept(Chunks.decode(env.body()));
                case Protocol.IDENTITY -> {
                    identity = env.read(Messages.IdentityState.class);
                    refreshScreen();
                }
                case Protocol.IDENTITY_RESULT -> onIdentityResult(env.read(Messages.IdentityResult.class));
                case Protocol.QUOTE_LIST -> {
                    quoteLines = env.read(Messages.QuoteList.class).lines();
                    refreshScreen();
                }
                case Protocol.SETTINGS -> {
                    Messages.Settings st = env.read(Messages.Settings.class);
                    settings = st.values() == null ? new JsonObject() : st.values();
                    refreshScreen();
                }
                case Protocol.BLOB_META -> ImageCache.get().onMeta(env.read(Messages.BlobMeta.class));
                case Protocol.BLOB_CHUNK -> ImageCache.get().onChunk(Chunks.decode(env.body()));
                case Protocol.UPLOAD_RESULT -> {
                    Messages.UploadResult r = env.read(Messages.UploadResult.class);
                    lastUpload = r;
                    boolean toast = galleryToasts.remove(r.itemId());
                    if (r.ok()) {
                        ImageCache.get().invalidate(r.itemId());
                        showNotice("Saved.");
                        if (toast) {
                            corner("Saved to Gallery", null);
                        }
                    } else {
                        // never quiet: a picture that didn't make it says so where it can't be missed
                        showNotice("Not saved: " + r.error());
                        corner("Picture not saved", r.error() + " A copy is kept on your computer.");
                    }
                }
                case Protocol.NOTICE -> showNotice(env.read(Messages.Notice.class).text());
                case Protocol.FIELD_GUIDE -> {
                    fieldGuide = env.read(Messages.FieldGuideCounts.class);
                    refreshScreen();
                }
                case Protocol.SCRAP_STATE -> {
                    Messages.ScrapState st = env.read(Messages.ScrapState.class);
                    if (st != null) {
                        scrapState = new Messages.ScrapState(st.groups() == null ? List.of("starter") : st.groups(),
                                st.achievements() == null ? List.of() : st.achievements(), st.everything());
                    }
                    refreshScreen();
                }
                case Protocol.STICKERS -> {
                    Messages.StickerState st = env.read(Messages.StickerState.class);
                    stickers = st.owned() == null ? List.of() : st.owned();
                    refreshScreen();
                }
                case Protocol.CREW_STATE -> {
                    crews = env.read(Messages.CrewState.class).crews();
                    refreshScreen();
                }
                case Protocol.COSMETIC_LIST -> {
                    Messages.CosmeticList list = env.read(Messages.CosmeticList.class);
                    if (list.items() != null && list.items().size() == 1 && list.items().get(0).png() != null) {
                        ImageCache.get().onCosmetic(list.items().get(0));
                    } else {
                        cosmetics = list.items() == null ? List.of() : list.items();
                        refreshScreen();
                    }
                }
                case Protocol.SEARCH_RESULT -> {
                    searchResult = env.read(Messages.SearchResult.class);
                    refreshScreen();
                }
                default -> LOG.debug("Ignoring message type {} (newer server?)", env.type());
            }
        } catch (ProtocolException e) {
            LOG.warn("Bad message from server: {}", e.getMessage());
        }
    }

    private void onWelcome(Messages.Welcome w) {
        welcome = w;
        LOG.info("Captain's Log connected (server protocol {}, ours {})", w.proto(), Protocol.VERSION);
        if (w.config() != null) {
            config = w.config();
            writeCache("config.json", Json.GSON.toJson(config));
        }
        bundle.onServerBundle(w.bundleHash(), w.bundleSize(), this::send);
        // Replay anything written while offline, oldest first. The server ignores duplicates.
        for (Messages.Op op : queue.pending()) {
            send(Envelope.json(Protocol.OP, op));
        }
        requestTab("log", 0);
        requestTab(Protocol.TAB_PROFILE, 0);
        requestTab(Protocol.TAB_LAYOUT, 0);
        requestTab(Protocol.TAB_INBOX, 0);
        DevAutopilot.start();
    }

    private void onConfig(Messages.ConfigUpdate u) {
        if (u.config() != null) {
            config = u.config();
            writeCache("config.json", Json.GSON.toJson(config));
        }
        bundle.onServerBundle(u.bundleHash(), u.bundleSize(), this::send);
        refreshScreen();
    }

    /** Re-request whatever tabs a change could have touched. */
    private void refreshTabsAfterChange() {
        for (String t : List.copyOf(pages.keySet())) {
            requestTab(t, 0);
        }
        requestTab("trash", 0);
    }

    private void onAck(Messages.Ack ack) {
        try {
            if (ack.ok()) {
                queue.ack(ack.opId());
            } else {
                queue.reject(ack.opId(), ack.error());
                LOG.warn("Server kept a change waiting: {}", ack.error());
            }
        } catch (IOException e) {
            LOG.warn("Could not record ack (the change will simply be resent)", e);
        }
        refreshTabsAfterChange();
        refreshScreen();
    }

    /** Server pages of one tab fetched one after another, up to this many (50 items each). */
    private static final int MAX_TAB_PAGES = 40;

    private void onTabPage(Messages.TabPage page) {
        Messages.TabPage merged = page;
        if (page.page() > 0) { // later server pages join the first, so the book holds the whole tab
            Messages.TabPage old = pages.get(page.tab());
            List<Messages.Entry> items = new ArrayList<>(old == null || old.items() == null ? List.of() : old.items());
            java.util.Set<String> have = new java.util.HashSet<>();
            items.forEach(x -> have.add(x.id()));
            if (page.items() != null) {
                page.items().stream().filter(x -> have.add(x.id())).forEach(items::add);
            }
            merged = new Messages.TabPage(page.tab(), 0, page.totalPages(), items);
        }
        pages.put(page.tab(), merged);
        if (page.page() + 1 < Math.min(page.totalPages(), MAX_TAB_PAGES)) {
            requestTab(page.tab(), page.page() + 1);
        }
        if (Protocol.TAB_PROFILE.equals(page.tab()) && queue != null && queue.pending().stream().noneMatch(o -> Protocol.TAB_PROFILE.equals(o.tab()))) {
            profileLocal.clear(); // the server has caught up with every saved change
        }
        if (page.page() + 1 >= Math.min(page.totalPages(), MAX_TAB_PAGES)) { // the whole tab is here: keep it for offline
            writeCache("tab-" + safe(page.tab()) + ".json", Json.GSON.toJson(merged));
        }
        refreshScreen();
    }

    private void onEntryAdded(Messages.Entry e) {
        Messages.TabPage old = pages.get(e.tab());
        List<Messages.Entry> items = new ArrayList<>();
        items.add(e);
        if (old != null && old.items() != null) {
            old.items().stream().filter(x -> !x.id().equals(e.id())).forEach(items::add);
        }
        pages.put(e.tab(), new Messages.TabPage(e.tab(), 0, old == null ? 1 : old.totalPages(), items));
        maybeToast(e);
        refreshScreen();
    }

    private void onOpen(Messages.Open open) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> mc.setScreen(bookOrPicker(open.tab() == null ? "log" : open.tab())));
    }

    // ---- identity: which Liquor King this player is -----------------------------------------

    /** Null until the server says; then either claimed or the list to choose from. */
    public Messages.IdentityState identity() {
        return identity;
    }

    /** The book, unless this player still has to say who they are. */
    public net.minecraft.client.gui.screens.Screen bookOrPicker(String tab) {
        if (identity != null && !identity.claimed() && identity.choices() != null) {
            return new IdentityScreen();
        }
        if (!inbox().isEmpty()) {
            return new com.pintland.log.client.screen.InboxScreen(tab); // new entries first, then the book
        }
        return resumeScreen(tab);
    }

    /** The book, reopened where it was left when it opens on the default tab. */
    public net.minecraft.client.gui.screens.Screen resumeScreen(String tab) {
        if ("log".equals(tab) && resumeTab != null) {
            return new LogBookScreen(resumeTab, resumeSpread);
        }
        return new LogBookScreen(tab);
    }

    public void claimIdentity(String profileId) {
        lastIdentityError = null;
        send(Envelope.json(Protocol.IDENTITY_CLAIM, new Messages.IdentityClaim(profileId)));
    }

    public String lastIdentityError() {
        return lastIdentityError;
    }

    private void onIdentityResult(Messages.IdentityResult r) {
        Minecraft mc = Minecraft.getInstance();
        if (r.ok()) {
            pages.remove("journal");
            pages.remove("log");
            requestTab("journal", 0);
            requestTab("log", 0);
            mc.execute(() -> mc.setScreen(new LogBookScreen("journal")));
        } else {
            lastIdentityError = r.error();
            refreshScreen();
        }
    }

    private void refreshScreen() {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.screen instanceof LogBookScreen s) {
                s.contentChanged();
            } else if (mc.screen instanceof IdentityScreen s) {
                s.stateChanged();
            } else if (mc.screen instanceof com.pintland.log.client.screen.QuotePickerScreen s) {
                s.linesChanged();
            } else if (mc.screen instanceof com.pintland.log.client.screen.CrewScreen s) {
                s.crewsChanged();
            } else if (mc.screen instanceof com.pintland.log.client.screen.CosmeticScreen s) {
                s.listChanged();
            }
        });
    }

    // ---- helpers ----------------------------------------------------------------------------

    public void send(Envelope env) {
        byte[] bytes = env.encode();
        if (bytes.length > Protocol.MAX_C2S_BYTES) {
            LOG.warn("Not sending {}: {} bytes is over the limit", env.type(), bytes.length);
            return;
        }
        if (ClientPlayNetworking.canSend(LogPayload.TYPE)) {
            ClientPlayNetworking.send(new LogPayload(bytes));
        }
    }

    private static String serverKey(ServerData server) {
        String address = server == null ? "singleplayer" : server.ip;
        return Chunks.sha1Hex(address.toLowerCase().getBytes(StandardCharsets.UTF_8)).substring(0, 12);
    }

    private static String safe(String s) {
        return s.replaceAll("[^a-z0-9_-]", "_");
    }

    private JsonObject readCachedConfig() {
        Path f = folder.resolve("cache/config.json");
        try {
            return Files.exists(f) ? JsonParser.parseString(Files.readString(f)).getAsJsonObject() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private void loadCachedPages() {
        Path f = folder.resolve("cache/tab-log.json");
        try {
            if (Files.exists(f)) {
                pages.put("log", Json.GSON.fromJson(Files.readString(f), Messages.TabPage.class));
            }
        } catch (Exception e) {
            LOG.debug("No usable cached log page", e);
        }
    }

    private void writeCache(String name, String json) {
        try {
            Path dir = folder.resolve("cache");
            Files.createDirectories(dir);
            Files.writeString(dir.resolve(name), json, StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.debug("Could not write cache {}", name, e);
        }
    }
}
