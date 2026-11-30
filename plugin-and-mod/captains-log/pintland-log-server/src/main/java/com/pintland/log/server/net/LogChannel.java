package com.pintland.log.server.net;

import com.pintland.log.common.Envelope;
import com.pintland.log.common.Messages;
import com.pintland.log.common.Protocol;
import com.pintland.log.common.ProtocolException;
import com.pintland.log.server.PintlandLogPlugin;
import com.pintland.log.server.db.LogRepository;
import com.pintland.log.server.entry.EntryService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.bukkit.scheduler.BukkitRunnable;

/**
 * Server end of the {@code pintland:log} channel. A player is "modded" once their client says
 * hello; everyone else gets the vanilla /log view.
 *
 * <p>The server never trusts the client about ownership: every op is checked against the
 * sender's UUID, size limits and the list of tabs clients may write to.
 */
public final class LogChannel implements PluginMessageListener {

    /** What we know about a modded client. */
    public record Session(int proto, String modVersion, List<String> capabilities) {
        public boolean can(String cap) {
            return capabilities != null && capabilities.contains(cap);
        }
    }

    private static final List<String> SERVER_FEATURES = Protocol.CLIENT_CAPABILITIES;
    /** Item types a player may create themselves (in their own tabs). */
    private static final java.util.Set<String> PLAYER_TYPES = java.util.Set.of("journal-page", "chapter", "title-text",
            "subtitle-text", "treasure-map", "note");
    private static final int MAX_OPS_PER_SECOND = 20;

    private final PintlandLogPlugin plugin;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, long[]> rate = new ConcurrentHashMap<>();

    public LogChannel(PintlandLogPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isModded(Player p) {
        return sessions.containsKey(p.getUniqueId());
    }

    /** True if this player's mod said it supports {@code cap} (see Protocol.CAP_*). */
    public boolean has(Player p, String cap) {
        Session s = sessions.get(p.getUniqueId());
        return s != null && s.can(cap);
    }

    public int moddedCount() {
        return sessions.size();
    }

    public void forget(Player p) {
        sessions.remove(p.getUniqueId());
        rate.remove(p.getUniqueId());
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        if (!Protocol.CHANNEL.equals(channel)) {
            return;
        }
        Envelope env;
        try {
            env = Envelope.decode(message);
            switch (env.type()) {
                case Protocol.HELLO -> onHello(player, env.read(Messages.Hello.class));
                case Protocol.OP -> {
                    if (allowOp(player)) {
                        onOp(player, env.read(Messages.Op.class));
                    }
                }
                case Protocol.TAB_REQUEST -> onTabRequest(player, env.read(Messages.TabRequest.class));
                case Protocol.BUNDLE_REQUEST -> plugin.bundle().stream(player);
                case Protocol.QUOTE_LIST_REQUEST -> send(player, Envelope.json(Protocol.QUOTE_LIST,
                        new Messages.QuoteList(plugin.quotes().recentFor(player))));
                case Protocol.QUOTE_SAVE -> plugin.quotes().save(player, env.read(Messages.QuoteSave.class).id());
                case Protocol.SEARCH -> onSearch(player, env.read(Messages.SearchRequest.class));
                case Protocol.SETTINGS -> saveSettings(player, env.read(Messages.Settings.class));
                case Protocol.BLOB_REQUEST -> plugin.blobs().request(player, env.read(Messages.BlobRequest.class));
                case Protocol.UPLOAD_BEGIN -> plugin.blobs().begin(player, env.read(Messages.UploadBegin.class));
                case Protocol.UPLOAD_CHUNK -> plugin.blobs().chunk(player, env.body());
                case Protocol.OPEN_LETTER -> plugin.letters().open(player, env.read(Messages.OpenLetter.class).itemId());
                case Protocol.ENTRY_ACTION -> plugin.shares().handle(player, env.read(Messages.EntryAction.class));
                case Protocol.EXPORT_REQUEST -> onExport(player);
                case Protocol.CREW_ACTION -> plugin.crews().handle(player, env.read(Messages.CrewAction.class));
                case Protocol.COSMETIC_ACTION -> plugin.cosmetics().handle(player, env.read(Messages.CosmeticAction.class));
                case Protocol.TAB_ACTION -> onTabAction(player, env.read(Messages.TabAction.class));
                case Protocol.INBOX_ACTION -> onInboxAction(player, env.read(Messages.InboxAction.class));
                case Protocol.NPC_DIALOGUE -> plugin.photoNotes().dialogue(player, env.read(Messages.NpcDialogue.class));
                case Protocol.FIELD_GUIDE -> plugin.fieldGuide().sendCounts(player);
                case Protocol.PAGE_ACTION -> plugin.pageActions().handle(player, env.read(Messages.PageAction.class));
                case Protocol.STICKERS -> plugin.stickers().handle(player, env.read(Messages.StickerState.class));
                case Protocol.SCRAP_EVENT -> plugin.achievements().clientEvent(player, env.read(Messages.ScrapEvent.class));
                case Protocol.PRESS_ACTION -> plugin.fieldGuide().pressAction(player, env.read(Messages.PressAction.class));
                case Protocol.IDENTITY_CLAIM -> {
                    if (isModded(player)) {
                        plugin.identity().claimFromClient(player, env.read(Messages.IdentityClaim.class).profileId());
                    }
                }
                default -> {
                    if (plugin.logConfig().debug()) {
                        plugin.getLogger().info("Ignoring unknown message '" + env.type() + "' from " + player.getName());
                    }
                }
            }
        } catch (ProtocolException e) {
            plugin.getLogger().warning("Bad message from " + player.getName() + ": " + e.getMessage());
        }
    }

    // ---- handlers --------------------------------------------------------------------------

    private void onHello(Player player, Messages.Hello hello) {
        sessions.put(player.getUniqueId(), new Session(hello.proto(), hello.modVersion(), hello.capabilities()));
        plugin.getLogger().info(player.getName() + " has the Captain's Log mod " + hello.modVersion()
                + " (protocol " + hello.proto() + ", " + hello.queueSize() + " queued change(s))");
        Envelope welcome = Envelope.json(Protocol.WELCOME, new Messages.Welcome(Protocol.VERSION, Protocol.MIN_SUPPORTED,
                SERVER_FEATURES, clientConfig(), plugin.bundle().hash(), plugin.bundle().size()));
        // Paper silently drops plugin messages on channels the client has not registered yet, and
        // the client's hello can arrive before its channel registration. Wait (up to 10 s) until
        // the client is listening, then reply.
        new BukkitRunnable() {
            int tries;

            @Override
            public void run() {
                if (!player.isOnline()) {
                    cancel();
                } else if (player.getListeningPluginChannels().contains(Protocol.CHANNEL)) {
                    send(player, welcome);
                    if (hello.capabilities() != null && hello.capabilities().contains(Protocol.CAP_IDENTITY)) {
                        plugin.identity().sendState(player);
                    }
                    sendSettings(player);
                    plugin.tutorial().ensure(player);
                    plugin.stickers().send(player);
                    plugin.achievements().sendState(player);
                    plugin.fieldGuide().sendCounts(player);
                    plugin.crews().sendState(player);
                    plugin.cosmetics().handle(player, new Messages.CosmeticAction("list", null, null, null, null, null));
                    cancel();
                } else if (++tries > 200) {
                    plugin.getLogger().warning(player.getName() + " said hello but never registered "
                            + Protocol.CHANNEL + " (listening on " + player.getListeningPluginChannels() + ")");
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private void onOp(Player player, Messages.Op op) {
        String uuid = player.getUniqueId().toString();
        if (op.opId() == null || op.opId().isBlank() || op.kind() == null) {
            return; // no id means we cannot ack; the client never sends this
        }
        Messages.OpKind kind;
        try {
            kind = Messages.OpKind.valueOf(op.kind());
        } catch (IllegalArgumentException e) {
            ack(player, new Messages.Ack(op.opId(), false, op.itemId(), 0, false, "unknown change type " + op.kind()));
            return;
        }
        String problem = validate(player, kind, op);
        if (problem != null) {
            ack(player, new Messages.Ack(op.opId(), false, op.itemId(), 0, false, problem));
            return;
        }
        // Capture main-thread state before going to the DB thread.
        Location loc = player.getLocation();
        var stamp = plugin.dates().now();
        long now = System.currentTimeMillis();
        String region = plugin.regionAt(loc);
        String meta = kind == Messages.OpKind.CREATE ? plugin.effects().withFx(player, op.meta() == null ? null : op.meta().toString()) : null;

        plugin.database().submit(() -> {
            LogRepository repo = plugin.repository();
            try {
                LogRepository.Owner owner = kind == Messages.OpKind.CREATE ? plugin.ownerForTab(uuid, op.tab()) : ownerOf(uuid, op.itemId());
                if (owner == null) {
                    throw new LogRepository.NotOwnerException(op.itemId());
                }
                String storedTab = op.tab() != null && op.tab().startsWith("crew:") ? "crew" : op.tab();
                return switch (kind) {
                    case CREATE -> {
                        var item = new LogRepository.NewItem(op.itemId(), owner, storedTab, op.type(),
                                op.createdAt() > 0 ? op.createdAt() : now, stamp.absoluteDay(), stamp.text(),
                                loc.getWorld() == null ? null : loc.getWorld().getName(),
                                loc.getX(), loc.getY(), loc.getZ(), region, meta);
                        var r = repo.create(item, op.body(), LogRepository.FORMAT_TEXT, uuid, op.opId());
                        yield new Messages.Ack(op.opId(), true, r.itemId(), r.rev(), r.conflict(), null);
                    }
                    case EDIT -> {
                        var r = repo.edit(op.itemId(), owner, op.baseRev(), op.body(), LogRepository.FORMAT_TEXT,
                                uuid, op.opId(), now);
                        yield new Messages.Ack(op.opId(), true, r.itemId(), r.rev(), r.conflict(), null);
                    }
                    case HIDE -> {
                        repo.hide(op.itemId(), owner, uuid, now);
                        yield new Messages.Ack(op.opId(), true, op.itemId(), 0, false, null);
                    }
                    case RESTORE -> {
                        repo.restore(op.itemId(), owner);
                        yield new Messages.Ack(op.opId(), true, op.itemId(), 0, false, null);
                    }
                    case MOVE -> {
                        repo.move(op.itemId(), owner, op.tab(), uuid, now);
                        yield new Messages.Ack(op.opId(), true, op.itemId(), 0, false, null);
                    }
                };
            } catch (LogRepository.NotOwnerException | LogRepository.NoSuchItemException e) {
                return new Messages.Ack(op.opId(), false, op.itemId(), 0, false, e.getMessage());
            }
        }).whenComplete((ack, err) -> {
            Messages.Ack result = err == null ? ack
                    : new Messages.Ack(op.opId(), false, op.itemId(), 0, false, "server error, it will be retried");
            Bukkit.getScheduler().runTask(plugin, () -> {
                ack(player, result);
                if (result.ok() && kind == Messages.OpKind.CREATE) {
                    plugin.achievements().onPlayerWrote(player, op.type(), op.tab(), meta, op.body(), op.itemId());
                }
                // A change to the player's own settings documents takes effect for the next entry.
                if (result.ok() && (Protocol.TAB_PROFILE.equals(op.tab())
                        || (op.type() != null && com.pintland.log.server.prefs.PrefsService.profileTypes().contains(op.type())))) {
                    plugin.prefs().reload(player.getUniqueId());
                }
            });
        });
    }

    /** DB thread: the owner of an existing item, if this player may change it; else null. */
    private LogRepository.Owner ownerOf(String player, String itemId) throws java.sql.SQLException {
        var item = plugin.repository().get(itemId);
        if (item.isEmpty()) {
            throw new LogRepository.NoSuchItemException(itemId);
        }
        return plugin.canRead(player, item.get().owner()) ? item.get().owner() : null;
    }

    /** Returns a reason to refuse the op, or null if it is acceptable. */
    private String validate(Player player, Messages.OpKind kind, Messages.Op op) {
        if (op.itemId() == null) {
            return "missing item id";
        }
        try {
            UUID.fromString(op.itemId());
        } catch (IllegalArgumentException e) {
            return "bad item id";
        }
        if (kind == Messages.OpKind.CREATE || kind == Messages.OpKind.EDIT) {
            if (op.body() == null) {
                return "empty change";
            }
            boolean doc = Protocol.TAB_PROFILE.equals(op.tab()) || Protocol.TAB_LAYOUT.equals(op.tab())
                    || (op.type() != null && (com.pintland.log.server.prefs.PrefsService.profileTypes().contains(op.type())
                    || Protocol.TYPE_ARRANGEMENT.equals(op.type())));
            int limit = doc ? Math.max(plugin.logConfig().pageCharLimit(), Protocol.MAX_PROFILE_CHARS) : plugin.logConfig().pageCharLimit();
            if (doc) {
                try {
                    com.google.gson.JsonParser.parseString(op.body()).getAsJsonObject();
                } catch (RuntimeException e) {
                    return "settings document is not valid JSON";
                }
            }
            if (op.body().length() > limit) {
                return "page is " + op.body().length() + " characters, the limit is " + limit;
            }
        }
        if (kind == Messages.OpKind.CREATE) {
            if (op.tab() == null || !(op.tab().startsWith("crew:") || plugin.logConfig().clientWritableTabs().contains(op.tab())
                    || writableNow(player, op))) {
                return "players cannot write to the " + op.tab() + " tab";
            }
            if (op.type() == null || op.type().isBlank()) {
                return "missing entry type";
            }
            if (op.meta() != null && op.meta().toString().length() > (Protocol.TAB_LAYOUT.equals(op.tab()) ? 16384 : 2048)) {
                return "too much page decoration in one go";
            }
        }
        if (kind == Messages.OpKind.MOVE) {
            if (op.tab() == null || !plugin.prefs().hasTab(player.getUniqueId(), op.tab()) || "trash".equals(op.tab())) {
                return "there is no " + op.tab() + " tab in your book to move it to";
            }
        }
        return null;
    }

    /** Protocol 2 tabs: settings documents, arranged pages, and the player's own tabs. */
    private boolean writableNow(Player player, Messages.Op op) {
        String tab = op.tab();
        if (Protocol.TAB_PROFILE.equals(tab)) {
            return com.pintland.log.server.prefs.PrefsService.profileTypes().contains(op.type());
        }
        if (Protocol.TAB_LAYOUT.equals(tab)) {
            return Protocol.TYPE_ARRANGEMENT.equals(op.type());
        }
        if (tab.startsWith(Protocol.CUSTOM_TAB_PREFIX)) {
            return !plugin.logConfig().customization().locked("tabs") && plugin.prefs().hasTab(player.getUniqueId(), tab);
        }
        // Pages, headings and maps can go in any tab of the player's own book, the Log included
        // (it's their scrapbook now). The server's own automatic types can't be faked.
        return PLAYER_TYPES.contains(op.type()) && plugin.prefs().hasTab(player.getUniqueId(), tab);
    }

    /** A new entry in the inbox: accepted into a tab (with a layout), or declined to the Trash. */
    private void onInboxAction(Player player, Messages.InboxAction a) {
        if (a == null || a.itemId() == null || a.action() == null) {
            return;
        }
        String uuid = player.getUniqueId().toString();
        boolean accept = "accept".equals(a.action());
        if (accept && (a.tab() == null || !plugin.prefs().hasTab(player.getUniqueId(), a.tab()))) {
            plugin.shares().notice(player, "There is no " + a.tab() + " tab in your book.");
            return;
        }
        long now = System.currentTimeMillis();
        plugin.database().submit(() -> {
            LogRepository repo = plugin.repository();
            var item = repo.get(a.itemId());
            LogRepository.Owner me = LogRepository.Owner.player(uuid);
            if (item.isEmpty() || !item.get().owner().equals(me) || !Protocol.TAB_INBOX.equals(item.get().tab())) {
                return null;
            }
            if (accept) {
                repo.move(a.itemId(), me, a.tab(), uuid, now);
                if (a.format() != null && a.format().matches("[a-z-]{1,24}")) {
                    repo.setMetaFlag(a.itemId(), "format", a.format());
                }
                repo.setMetaFlag(a.itemId(), "accepted", now);
            } else {
                // Tossed: out of the inbox and out of sight for good (not even the Trash). The row
                // stays in a hidden tab so an admin can bring it back with /log restore.
                repo.move(a.itemId(), me, Protocol.TAB_TOSSED, uuid, now);
                repo.setMetaFlag(a.itemId(), "tossed", now);
            }
            return repo.get(a.itemId()).orElse(null);
        }).whenComplete((v, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (err != null || v == null) {
                plugin.shares().notice(player, "That entry is no longer waiting.");
                return;
            }
            if (!accept) {
                return; // the client already dropped it; nothing about it goes back
            }
            pushEntry(player, EntryService.Dto.entry(v));
            if (accept) {
                plugin.achievements().onAccepted(player, v);
            }
        }));
    }

    /** A player deletes a tab from their book: its pages go to another tab or the Trash. */
    private void onTabAction(Player player, Messages.TabAction a) {
        if (a == null || !"delete".equals(a.action()) || a.tab() == null || "trash".equals(a.tab())) {
            return;
        }
        if (plugin.logConfig().customization().locked("tabs")) {
            plugin.shares().notice(player, "Tabs are fixed on this server.");
            return;
        }
        String into = a.into() == null || a.into().isBlank() || "trash".equals(a.into()) ? null : a.into();
        if (into != null && (into.equals(a.tab()) || !plugin.prefs().hasTab(player.getUniqueId(), into))) {
            plugin.shares().notice(player, "There is no " + into + " tab to move those pages to.");
            return;
        }
        String uuid = player.getUniqueId().toString();
        long now = System.currentTimeMillis();
        plugin.database().submit(() -> plugin.repository().moveAll(LogRepository.Owner.player(uuid), a.tab(), into, uuid, now))
                .whenComplete((n, err) -> Bukkit.getScheduler().runTask(plugin, () -> plugin.shares().notice(player, err != null
                        ? "Could not move those pages; nothing was changed."
                        : n + " page(s) " + (into == null ? "put in the Trash" : "moved to " + into) + ". Nothing was thrown away.")));
    }

    private void onTabRequest(Player player, Messages.TabRequest req) {
        String uuid = player.getUniqueId().toString();
        String requested = req.tab() == null ? "log" : req.tab();
        if (requested.startsWith("lectern:")) { // a lectern's pages, read only, for a player with the mod
            plugin.database().submit(() -> {
                List<Messages.Entry> entries = new ArrayList<>();
                for (var v : plugin.pageActions().lecternEntries(requested)) {
                    entries.add(EntryService.Dto.entry(v));
                }
                return new Messages.TabPage(requested, 0, 1, entries);
            }).whenComplete((pg, err) -> {
                if (err == null) {
                    Bukkit.getScheduler().runTask(plugin, () -> send(player, Envelope.json(Protocol.TAB_PAGE, pg)));
                }
            });
            return;
        }
        boolean crewTab = requested.startsWith("crew:");
        LogRepository.Owner owner = crewTab ? new LogRepository.Owner("crew", requested.substring(5)) : LogRepository.Owner.player(uuid);
        String tab = crewTab ? "crew" : requested;
        if (Protocol.TAB_TOSSED.equals(tab)) {
            return; // tossed entries are never sent back to the player
        }
        int size = Math.max(1, Math.min(50, req.pageSize() <= 0 ? 20 : req.pageSize()));
        int page = Math.max(0, req.page());
        boolean trash = "trash".equals(tab);
        plugin.database().submit(() -> {
            LogRepository repo = plugin.repository();
            if (crewTab && !plugin.scrapbook().isMember(owner.id(), uuid)) {
                return new Messages.TabPage(requested, 0, 1, List.of());
            }
            var items = trash ? repo.trash(owner, page * size, size)
                    : repo.list(owner, tab, page * size, size, plugin.layout().oldestFirst(tab));
            int total = repo.count(owner, tab, trash);
            List<Messages.Entry> entries = new ArrayList<>(items.size());
            for (var v : items) {
                entries.add(EntryService.Dto.entry(v));
            }
            return new Messages.TabPage(requested, page, Math.max(1, (total + size - 1) / size), entries);
        }).whenComplete((pageMsg, err) -> {
            if (err != null) {
                plugin.getLogger().log(Level.WARNING, "Tab request failed for " + player.getName(), err);
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> send(player, Envelope.json(Protocol.TAB_PAGE, pageMsg)));
        });
    }

    private void saveSettings(Player player, Messages.Settings s) {
        if (s.values() == null || s.values().toString().length() > 4096) {
            return;
        }
        String json = s.values().toString();
        if (s.values().has("seal-color")) {
            plugin.rememberSeal(player.getName(), s.values().get("seal-color").getAsString());
        }
        String uuid = player.getUniqueId().toString();
        plugin.database().submit(() -> {
            plugin.scrapbook().saveSettings(uuid, json);
            return null;
        });
    }

    private void sendSettings(Player player) {
        String uuid = player.getUniqueId().toString();
        plugin.database().submit(() -> plugin.scrapbook().settings(uuid).orElse("{}")).whenComplete((json, err) -> {
            if (err != null) {
                return;
            }
            com.google.gson.JsonObject values = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
            if (values.has("seal-color")) {
                plugin.rememberSeal(player.getName(), values.get("seal-color").getAsString());
            }
            Bukkit.getScheduler().runTask(plugin, () -> send(player, Envelope.json(Protocol.SETTINGS, new Messages.Settings(values))));
        });
    }

    private void onExport(Player player) {
        plugin.shares().notice(player, "Bundling your log...");
        plugin.exports().export(player.getUniqueId(), player.getName()).whenComplete((r, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (err != null || !player.isOnline()) {
                return;
            }
            plugin.blobs().sendBlob(player, null, 0, "zip", r.zip(), r.file().getFileName().toString());
        }));
    }

    private void onSearch(Player player, Messages.SearchRequest req) {
        String q = req.query() == null ? "" : req.query().strip();
        if (q.length() < 2 || q.length() > 64) {
            send(player, Envelope.json(Protocol.SEARCH_RESULT, new Messages.SearchResult(q, List.of())));
            return;
        }
        LogRepository.Owner owner = LogRepository.Owner.player(player.getUniqueId().toString());
        plugin.database().submit(() -> {
            List<Messages.Entry> out = new ArrayList<>();
            for (var v : plugin.repository().search(owner, q, 50, req.tab(), kindTypes(req.kind()), req.from(), req.to())) {
                out.add(EntryService.Dto.entry(v));
            }
            return out;
        }).whenComplete((items, err) -> {
            if (err == null) {
                Bukkit.getScheduler().runTask(plugin, () -> send(player, Envelope.json(Protocol.SEARCH_RESULT,
                        new Messages.SearchResult(q, items))));
            }
        });
    }

    private static List<String> kindTypes(String kind) {
        if (kind == null) {
            return null;
        }
        return switch (kind) {
            case "pages" -> List.of("journal-page", "chapter", "title-text", "subtitle-text", "note");
            case "photos" -> List.of("photo", "image", "gallery");
            case "sketches" -> List.of("sketch");
            case "quotes" -> List.of("quote");
            case "artifacts" -> List.of("artifact", "relic");
            case "letters" -> List.of("letter", "received-note");
            default -> null;
        };
    }

    // ---- outgoing --------------------------------------------------------------------------

    public void pushEntry(Player player, Messages.Entry entry) {
        if (isModded(player)) {
            send(player, Envelope.json(Protocol.ENTRY_ADDED, new Messages.EntryAdded(entry)));
        }
    }

    /** layout.yml plus the limits the client needs to warn before they are hit. */
    private com.google.gson.JsonObject clientConfig() {
        com.google.gson.JsonObject cfg = plugin.layout().json().deepCopy();
        com.google.gson.JsonObject limits = new com.google.gson.JsonObject();
        limits.addProperty("journal-page-chars", plugin.logConfig().pageCharLimit());
        cfg.add("limits", limits);
        // What the player's settings screens may offer (the server enforces it again).
        var rules = plugin.logConfig().customization();
        com.google.gson.JsonObject custom = new com.google.gson.JsonObject();
        com.google.gson.JsonArray locks = new com.google.gson.JsonArray();
        rules.locks().forEach(locks::add);
        custom.add("locks", locks);
        custom.addProperty("max-custom-tabs", rules.maxCustomTabs());
        custom.addProperty("max-wording-length", rules.maxWordingLength());
        custom.addProperty("allow-own-wording", rules.allowOwnWording());
        custom.addProperty("pigments-need-items", rules.pigmentsNeedItems());
        custom.addProperty("allow-uploads", rules.allowUploads());
        custom.addProperty("max-image-kb", rules.maxImageKb());
        custom.addProperty("press-minutes", rules.pressMinutes());
        if (plugin.customEvents() != null) {
            com.google.gson.JsonArray ces = new com.google.gson.JsonArray();
            plugin.customEvents().all().forEach(e -> {
                com.google.gson.JsonObject ce = new com.google.gson.JsonObject();
                ce.addProperty("key", e.key());
                ce.addProperty("title", e.title());
                ce.addProperty("trigger", e.trigger());
                ces.add(ce);
            });
            custom.add("custom-events", ces);
        }
        cfg.add("customization", custom);
        return cfg;
    }

    public void pushConfig(Player player) {
        if (isModded(player)) {
            send(player, Envelope.json(Protocol.CONFIG, new Messages.ConfigUpdate(clientConfig(),
                    plugin.bundle().hash(), plugin.bundle().size())));
        }
    }

    /** Ask the client to open its book. Returns false for vanilla clients. */
    public boolean open(Player player, String tab) {
        Session s = sessions.get(player.getUniqueId());
        if (s == null || !s.can(Protocol.CAP_OPEN)) {
            return false;
        }
        send(player, Envelope.json(Protocol.OPEN, new Messages.Open(tab)));
        return true;
    }

    private void ack(Player player, Messages.Ack ack) {
        if (player.isOnline()) {
            send(player, Envelope.json(Protocol.ACK, ack));
        }
    }

    public void send(Player player, Envelope env) {
        byte[] bytes = env.encode();
        if (bytes.length > Protocol.MAX_S2C_BYTES) {
            plugin.getLogger().warning("Not sending " + env.type() + " to " + player.getName() + ": " + bytes.length
                    + " bytes is over the limit");
            return;
        }
        if (plugin.logConfig().debug() && !player.getListeningPluginChannels().contains(Protocol.CHANNEL)) {
            plugin.getLogger().warning("Sending " + env.type() + " to " + player.getName()
                    + " but their client is not listening on " + Protocol.CHANNEL + "; Paper will drop it");
        }
        player.sendPluginMessage(plugin, Protocol.CHANNEL, bytes);
    }

    /** Streams chunks one per tick so a big bundle never stalls the connection. */
    public void sendChunks(Player player, String type, List<byte[]> chunks) {
        new BukkitRunnable() {
            int i;

            @Override
            public void run() {
                if (!player.isOnline() || i >= chunks.size()) {
                    cancel();
                    return;
                }
                send(player, Envelope.binary(type, chunks.get(i++)));
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    private boolean allowOp(Player player) {
        long nowSec = System.currentTimeMillis() / 1000;
        long[] r = rate.computeIfAbsent(player.getUniqueId(), k -> new long[2]);
        if (r[0] != nowSec) {
            r[0] = nowSec;
            r[1] = 0;
        }
        // Over the limit: no ack, so the client simply resends it later. Nothing is lost.
        return ++r[1] <= MAX_OPS_PER_SECOND;
    }
}
