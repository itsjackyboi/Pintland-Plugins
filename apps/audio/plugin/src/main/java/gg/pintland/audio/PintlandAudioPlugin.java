package gg.pintland.audio;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Pintland Audio v1.1.
 *
 * <p>v1.0 dialled out to a Node relay on free hosting, which spun down when idle
 * and dropped the plugin's socket -- the direct cause of players sitting on "No
 * region" with no way to tell why. The Minecraft server is already public and
 * already running, so v1.1 hosts the control socket here and serves the music
 * itself. Two tiers instead of three, one runtime instead of two, and no shared
 * secrets to disagree about.
 *
 * <p>Threading: this class and {@link RegionTracker} are main-thread only.
 * {@link ControlServer} callbacks arrive on decoder threads and hop back via
 * {@link #onClientConnected}. {@link MediaWatcher} runs its own thread and does
 * the same. {@link StatusServer} never touches Bukkit at all -- it serialises
 * {@link #snapshot}, which the heartbeat rebuilds on the main thread.
 */
public final class PintlandAudioPlugin extends JavaPlugin
        implements RegionTracker.Sink, ControlServer.Listener {

    private int controlPort;
    private int mediaPort;
    private int statusPort;
    private String statusBind;
    private String publicWsUrl;
    private String mediaBaseUrl;
    private String serverName;
    private String minClientVersion;
    private String downloadUrl;
    private int heartbeatSeconds;
    private int orphanGraceSeconds;

    private TokenStore tokens;
    private DurationStore durations;
    private MediaLibrary library;
    private MediaLibrary ambientLib;
    private MediaLibrary soundsLib;
    private MediaLibrary eventsLib;
    private List<MediaWatcher> extraWatchers = List.of();
    private java.nio.file.Path appUpdateDir;
    private volatile Map<String, Object> appUpdate;
    private volatile Map<String, Object> serverSettings = Map.of();
    private MediaWatcher watcher;
    private ClientHub hub;
    private ControlServer control;
    private MediaServer media;
    private StatusServer status;
    private RegionTracker tracker;
    private WorldGuardBridge worldGuard;

    private Map<String, RegionOverrides> overrides = Map.of();
    private volatile StatusSnapshot snapshot;
    private long startedAt;

    @Override
    public void onEnable() {
        startedAt = System.currentTimeMillis();
        saveDefaultConfig();
        saveResourceIfMissing("regions.yml");
        loadSettings();
        logEffectiveConfig();
        warnAboutPlaceholderConfig();

        snapshot = StatusSnapshot.empty(getDescription().getVersion());

        tokens = new TokenStore(new File(getDataFolder(), "tokens.yml").toPath());
        try {
            tokens.load();
            getLogger().info("tokens: " + tokens.size() + " paired (file: "
                + tokens.path().toAbsolutePath() + ")");
        } catch (IOException e) {
            getLogger().severe("could not read tokens file: " + e.getMessage()
                + " -- players will need to re-link");
        }

        durations = new DurationStore(new File(getDataFolder(), "durations.tsv").toPath());
        try {
            durations.load();
            getLogger().info("durations: " + durations.size() + " learned rows kept from "
                + durations.path().toAbsolutePath());
        } catch (IOException e) {
            getLogger().warning("could not read durations.tsv (" + e.getMessage()
                + ") -- server-parsed lengths will be used");
        }

        String badCharset = MediaLibrary.filenameCharsetProblem();
        if (badCharset != null) {
            getLogger().warning("this JVM decodes filenames as " + badCharset + ", not UTF-8. "
                + "Accented/non-Latin filenames still play, and their real names are recovered with "
                + "`find`; adding LC_ALL=C.UTF-8 to the server's start environment avoids the workaround.");
        }

        // The extra folders. Created up front so an operator can see where things go.
        ambientLib = new MediaLibrary(new File(getDataFolder(), "ambient").toPath());
        soundsLib = new MediaLibrary(new File(getDataFolder(), "sounds").toPath(), true);
        eventsLib = new MediaLibrary(new File(getDataFolder(), "events").toPath());
        for (MediaLibrary extra : List.of(ambientLib, soundsLib, eventsLib)) {
            try {
                extra.scan();
                extra.scan();   // settle pass; see the music library below
            } catch (IOException e) {
                getLogger().warning("could not read " + extra.root() + ": " + e.getMessage());
            }
        }
        appUpdateDir = new File(getDataFolder(), "app-update").toPath();
        loadAppUpdate();

        library = new MediaLibrary(new File(getDataFolder(), "music").toPath());
        try {
            // A file must be seen twice before it is served, so one pass here
            // reported EVERY song as "still being written" at every startup and
            // left the library empty until the watcher's first scan.
            library.scan();
            MediaLibrary.Snapshot s = library.scan();
            getLogger().info("music library: " + s.tracks().size() + " region folders, "
                + s.trackCount() + " tracks (" + (s.byteCount() / (1024 * 1024)) + " MB) in "
                + library.root().toAbsolutePath());
            reportRejects(s);
            reportDurationDisagreements();
        } catch (IOException e) {
            getLogger().severe("could not read the music folder: " + e.getMessage());
        }

        hub = new ClientHub(System::currentTimeMillis, msg -> getLogger().info(msg));
        worldGuard = new WorldGuardBridge(getLogger());
        tracker = new RegionTracker(this, worldGuard, this::regionHasAudio,
            getConfig().getInt("hysteresis.consecutive-crossings", 2),
            getConfig().getInt("hysteresis.blocks-past-boundary", 2));

        control = new ControlServer(controlPort, tokens, hub, this, this::buildHello,
            msg -> getLogger().info(msg), msg -> getLogger().warning(msg));
        // start() is non-blocking; onStart()/onError report the real outcome.
        control.start();

        media = new MediaServer(mediaPort, library, tokens,
            msg -> getLogger().info(msg), msg -> getLogger().warning(msg))
            .withLibrary("ambient", ambientLib)
            .withLibrary("sounds", soundsLib)
            .withLibrary("events", eventsLib)
            .withAppUpdateDir(appUpdateDir);
        try {
            media.start();
        } catch (IOException e) {
            getLogger().severe("media server could NOT bind port " + mediaPort + ": " + e.getMessage()
                + " -- no audio can be served. Is the port allocated by your host?");
        }

        status = new StatusServer(statusBind, statusPort, hub, () -> snapshot,
            () -> control.isBound(), controlPort, mediaPort, msg -> getLogger().info(msg));
        try {
            status.start();
        } catch (IOException e) {
            getLogger().warning("status endpoint unavailable on " + statusBind + ":" + statusPort
                + ": " + e.getMessage() + " -- use /pa status instead");
        } catch (NoClassDefFoundError e) {
            getLogger().warning("this JVM has no jdk.httpserver module; /status is unavailable. "
                + "Use /pa status instead.");
        }

        watcher = new MediaWatcher(library,
            getConfig().getLong("media.debounce-ms", 4000L),
            getConfig().getLong("media.poll-seconds", 0L),
            this::onLibraryChanged,
            msg -> getLogger().info(msg), msg -> getLogger().warning(msg));
        watcher.start();
        long debounce = getConfig().getLong("media.debounce-ms", 4000L);
        long poll = getConfig().getLong("media.poll-seconds", 0L);
        extraWatchers = List.of(
            new MediaWatcher(ambientLib, debounce, poll, this::onAmbientChanged,
                msg -> getLogger().info(msg), msg -> getLogger().warning(msg)),
            new MediaWatcher(eventsLib, debounce, poll, this::onEventsChanged,
                msg -> getLogger().info(msg), msg -> getLogger().warning(msg)),
            // Sounds are looked up on demand; the watcher only keeps the index fresh.
            new MediaWatcher(soundsLib, debounce, poll, changed -> { },
                msg -> getLogger().info(msg), msg -> getLogger().warning(msg)));
        extraWatchers.forEach(MediaWatcher::start);
        PintlandAudioApi.bind(this);

        getServer().getPluginManager().registerEvents(tracker, this);
        getServer().getPluginManager().registerEvents(new JoinListener(this, tracker), this);

        // Ack retry: one 1 Hz sweep over a small map, rather than v1.0's timer
        // per command. Bounded threads and nothing dangling at shutdown.
        getServer().getScheduler().runTaskTimerAsynchronously(this,
            () -> safely("ack reaper", hub::reapAcks), 20L, 20L);

        // Deliberately synchronous: it re-asserts regions and rebuilds the status
        // snapshot, both of which read Bukkit state.
        getServer().getScheduler().runTaskTimer(this,
            () -> safely("heartbeat", this::heartbeat),
            heartbeatSeconds * 20L, heartbeatSeconds * 20L);

        // Playthrough boundaries need ~1s precision; the 15s heartbeat is too
        // coarse (a late window would let the app loop back to the old order).
        getServer().getScheduler().runTaskTimer(this,
            () -> safely("program tick", this::programTick), 20L, 20L);

        for (Player p : getServer().getOnlinePlayers()) tracker.seed(p);
        rebuildSnapshot();
    }

    @Override
    public void onDisable() {
        // Order matters. Cancel timers first so nothing fires into a
        // half-stopped server, then stop the socket BLOCKING -- on a /reload the
        // plugin re-enables in the same JVM, and a non-blocking stop means the
        // next onEnable fails to bind and comes up silently broken.
        getServer().getScheduler().cancelTasks(this);
        PintlandAudioApi.bind(null);
        if (watcher != null) watcher.stop();
        extraWatchers.forEach(MediaWatcher::stop);
        if (hub != null) hub.stopAll("server_stopping");
        if (control != null) {
            try {
                control.stop(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                getLogger().warning("control socket did not stop cleanly: " + e);
            }
        }
        if (media != null) media.stop();
        if (status != null) status.stop();
        saveDurations();
    }

    // ---- RegionTracker.Sink (main thread) ----------------------------------

    @Override
    public boolean send(UUID player, String regionKey, boolean force) {
        // An event override wins over the region for music; ambience still
        // follows where the player actually is.
        String event = eventOverrides.get(player);
        boolean sent = hub.deliver(player,
            buildCommand(event != null ? EVENT_PREFIX + event : regionKey), force);
        deliverAmbient(player, regionKey, force);
        // During an event the music is deliberately unchanged, but the player HAS
        // moved: report success so the tracker commits the new region. stopEvent()
        // then returns them to where they really are, not where the event began.
        return sent || (event != null && hub.isConnected(player));
    }

    @Override
    public void playerQuit(UUID player) {
        hub.stop(player, "player_quit");
        eventOverrides.remove(player);
        ambientSent.remove(player);
        placeOf.remove(player);
    }

    /** Regions at each player's position, kept so an app connecting later gets them. */
    private final Map<UUID, List<String>> placeOf = new java.util.concurrent.ConcurrentHashMap<>();

    @Override
    public void place(UUID player, List<String> regions) {
        placeOf.put(player, List.copyOf(regions));
        sendPlace(player);
    }

    /** Tell a 1.4+ app where its player is standing, so it can show that place. */
    private void sendPlace(UUID player) {
        List<String> regions = placeOf.get(player);
        if (regions != null && hub.supports(player, "place")) {
            hub.sendRaw(player, Json.object("type", "place", "regions", regions));
        }
    }

    @Override
    public void onClientHello(UUID player) {
        // Capabilities arrive after the connect-time resync, which therefore
        // could not know this app takes an ambient layer. Send it now.
        getServer().getScheduler().runTask(this, () -> safely("ambient on hello", () -> {
            if (getServer().getPlayer(player) != null) {
                deliverAmbient(player, tracker.committedRegion(player), true);
                sendPlace(player);
            }
        }));
    }

    /** Off-thread from the ambient watcher. */
    private void onAmbientChanged(Set<String> regions) {
        getServer().getScheduler().runTask(this, () -> safely("ambient update", () -> {
            for (UUID player : List.copyOf(hub.connectedPlayers())) {
                String region = tracker.committedRegion(player);
                if (region != null && regions.contains(region.toLowerCase(Locale.ROOT))) {
                    deliverAmbient(player, region, false);
                }
            }
        }));
    }

    /** Off-thread from the events watcher. */
    private void onEventsChanged(Set<String> folders) {
        getServer().getScheduler().runTask(this, () -> safely("event update", () -> {
            for (Map.Entry<UUID, String> e : Map.copyOf(eventOverrides).entrySet()) {
                if (folders.contains(e.getValue())) {
                    hub.deliver(e.getKey(), buildCommand(EVENT_PREFIX + e.getValue()), false);
                }
            }
        }));
    }

    private void loadAppUpdate() {
        appUpdate = AppUpdate.load(appUpdateDir, mediaBaseUrl, msg -> getLogger().warning(msg));
        if (appUpdate != null) {
            getLogger().info("offering app update " + appUpdate.get("version") + " to 1.4+ apps");
        }
    }

    @Override
    public boolean anyClients() {
        return hub.connectedCount() > 0;
    }

    // ---- ControlServer.Listener (decoder thread -> main thread) ------------

    @Override
    public void onClientConnected(UUID player) {
        // The guaranteed path: launching the app is by itself enough to get
        // audio, whatever state anything was in beforehand.
        getServer().getScheduler().runTask(this, () -> safely("resync on connect", () -> {
            Player p = getServer().getPlayer(player);
            if (p != null) tracker.resync(p);
            else hub.deliver(player, RegionCommand.silence("default"), true);
        }));
    }

    @Override
    public void onClientDisconnected(UUID player) {
        // Nothing to do: the hub already forgot the socket, and the player's
        // committed region is re-asserted when they reconnect.
    }

    // ---- library -----------------------------------------------------------

    private boolean regionHasAudio(String regionId) {
        return !library.snapshot().forRegion(regionId).isEmpty();
    }

    /** Region keys starting with this play an event folder instead of a region. */
    static final String EVENT_PREFIX = "event:";

    private RegionCommand buildCommand(String regionKey) {
        String key = regionKey == null ? "default" : regionKey.toLowerCase(Locale.ROOT);
        boolean event = key.startsWith(EVENT_PREFIX);
        // An event override is an ordinary region command whose tracks come from
        // events/<name>/ and are served under ~events/. Nothing about it is new to
        // the app, so even a 1.2 app plays event music, in sync, with no update.
        MediaLibrary lib = event ? eventsLib : library;
        String folder = event ? key.substring(EVENT_PREFIX.length()) : key;
        String pathPrefix = event ? "~events/" : "";
        MediaLibrary.Snapshot snap = lib.snapshot();
        RegionOverrides o = overrides.getOrDefault(key, RegionOverrides.DEFAULT);

        List<MediaLibrary.Track> tracks = new ArrayList<>();
        for (MediaLibrary.Track t : snap.forRegion(folder)) {
            Long learned = durations == null ? null : durations.learned(t.path(), t.etag(), t.size());
            MediaLibrary.Track resolved = t.withDuration(chooseDuration(t.durationMs(), learned));
            tracks.add(pathPrefix.isEmpty() ? resolved : new MediaLibrary.Track(
                pathPrefix + resolved.path(), resolved.bytes(), resolved.etag(), resolved.durationMs()));
        }
        List<MediaLibrary.Track> songs = List.copyOf(tracks);
        boolean allKnown = !songs.isEmpty() && songs.stream().allMatch(t -> t.durationMs() > 0);
        if (!allKnown) {
            // No shared timeline possible: the app shuffles and loops on its own.
            programs.remove(key);
            return new RegionCommand(key, o.volume(), o.fadeMs(), o.shuffle(), o.loop(),
                songs, snap.creditsFor(folder));
        }

        // On the shared timeline the app plays exactly the order sent and never
        // shuffles locally (player.js: queue = timeline ? tracks : ...), so the
        // program decides order -- and gaps -- identically for everyone.
        RegionProgram program = programFor(key, songs, o);
        RegionProgram.Window w = program.at(System.currentTimeMillis());
        return new RegionCommand(key, o.volume(), o.fadeMs(), o.shuffle(), o.loop(),
            songs, snap.creditsFor(folder), w.entries(), w.originMs(),
            programAnchors.get(key) + ":" + w.identity());
    }

    // ---- extras: ambient layers, events, one-shot sounds, voice ---------------

    /** Player -> event folder overriding their region music. */
    private final Map<UUID, String> eventOverrides = new java.util.concurrent.ConcurrentHashMap<>();
    /** Player -> signature of the ambient layer last sent, to suppress repeats. */
    private final Map<UUID, String> ambientSent = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Keep the player's ambient layer matching their region: loops from
     * ambient/&lt;region&gt;/ under the music. 1.4+ apps only; older apps never
     * declared "layers" and simply do not get it.
     */
    private void deliverAmbient(UUID player, String regionKey, boolean force) {
        if (ambientLib == null || !hub.supports(player, "layers")) return;
        String key = regionKey == null ? "default" : regionKey.toLowerCase(Locale.ROOT);
        List<MediaLibrary.Track> loops = new ArrayList<>();
        for (MediaLibrary.Track t : ambientLib.snapshot().forRegion(key)) {
            loops.add(new MediaLibrary.Track("~ambient/" + t.path(), t.bytes(), t.etag(), t.durationMs()));
        }
        RegionOverrides o = overrides.getOrDefault("ambient:" + key, RegionOverrides.DEFAULT);
        RegionCommand cmd = new RegionCommand(key, o.volume(), o.fadeMs(), true, true, List.copyOf(loops), null);
        String sig = loops.isEmpty() ? "none" : cmd.signature();
        if (!force && sig.equals(ambientSent.get(player))) return;
        ambientSent.put(player, sig);
        hub.sendRaw(player, loops.isEmpty()
            ? RegionCommand.layerStopJson("ambient", o.fadeMs())
            : cmd.toLayerPlayJson("ambient", System.currentTimeMillis()));
    }

    /**
     * Play a file from sounds/ once. {@code channel} "voice" is NPC dialogue: it
     * ducks the music while it plays and shows {@code speaker}/{@code subtitle}.
     *
     * @return false if the player's app is not connected, predates sounds, or
     *         the file is not (yet) in sounds/
     */
    boolean playSound(UUID player, String soundPath, int volume, String channel,
                      String speaker, String subtitle) {
        if (soundsLib == null || !hub.supports(player, "sounds")) return false;
        String want = soundPath.replace('\\', '/').replaceFirst("^/+", "");
        MediaLibrary.Track found = null;
        for (List<MediaLibrary.Track> group : soundsLib.snapshot().tracks().values()) {
            for (MediaLibrary.Track t : group) {
                if (t.path().equalsIgnoreCase(want)) { found = t; break; }
            }
            if (found != null) break;
        }
        if (found == null) return false;
        boolean voice = "voice".equals(channel);
        return hub.sendRaw(player, Json.object(
            "type", "play_sound",
            "id", UUID.randomUUID().toString().substring(0, 8),
            "channel", voice ? "voice" : "sfx",
            "path", "~sounds/" + found.path(),
            "etag", found.etag(),
            "bytes", found.bytes(),
            "volume", RegionOverrides.clampVolume(volume),
            // Music drops to this fraction while a voice line plays.
            "duck", voice ? serverSettings.getOrDefault("voiceDuck", 0.3) : 1.0,
            "speaker", speaker,
            "subtitle", subtitle));
    }

    /** Replace a player's region music with events/&lt;folder&gt;/ until stopped. */
    boolean startEvent(UUID player, String folder) {
        String name = folder.toLowerCase(Locale.ROOT);
        if (eventsLib == null || eventsLib.snapshot().forRegion(name).isEmpty()) return false;
        eventOverrides.put(player, name);
        hub.deliver(player, buildCommand(EVENT_PREFIX + name), true);
        return true;
    }

    void stopEvent(UUID player) {
        if (eventOverrides.remove(player) == null) return;
        String region = tracker.committedRegion(player);
        hub.deliver(player, buildCommand(region), true);
    }

    boolean isAppConnected(UUID player) {
        return hub.isConnected(player);
    }

    /** region -> its running program, and what it was built from. */
    private final Map<String, RegionProgram> programs = new HashMap<>();
    private final Map<String, String> programInputs = new HashMap<>();
    private final Map<String, Long> programAnchors = new HashMap<>();

    /**
     * The region's program, rebuilt only when its songs or settings change.
     * Rebuilding starts a fresh playthrough for everyone in the region, which is
     * right after a library change and wrong at any other time.
     */
    private RegionProgram programFor(String key, List<MediaLibrary.Track> songs, RegionOverrides o) {
        boolean openWorld = o.openWorldFor(key);
        StringBuilder in = new StringBuilder()
            .append(o.shuffle()).append('|').append(openWorld).append('|')
            .append(o.gapMinSec()).append('-').append(o.gapMaxSec()).append('|');
        for (MediaLibrary.Track t : songs) {
            in.append(t.path()).append('@').append(t.etag()).append('#').append(t.durationMs()).append(';');
        }
        String inputs = in.toString();
        RegionProgram p = programs.get(key);
        if (p == null || !inputs.equals(programInputs.get(key))) {
            long anchor = System.currentTimeMillis();
            p = new RegionProgram(key, songs, o.shuffle(), openWorld, o.gapMinSec(), o.gapMaxSec(), anchor);
            programs.put(key, p);
            programInputs.put(key, inputs);
            programAnchors.put(key, anchor);
        }
        return p;
    }

    /**
     * Once a second: move anyone whose region has reached the end of a
     * playthrough onto the next one. Cheap when nothing is due -- one window
     * lookup per region and a string compare per player -- and nothing is sent
     * unless the schedule actually changed.
     */
    private void programTick() {
        Map<String, RegionCommand> fresh = new HashMap<>();
        for (UUID player : List.copyOf(hub.connectedPlayers())) {
            RegionCommand last = hub.lastCommandFor(player);
            if (last == null || last.window() == null) continue;
            RegionCommand next = fresh.computeIfAbsent(last.region(), this::buildCommand);
            if (!next.signature().equals(last.signature())) hub.deliver(player, next, false);
        }
    }

    /**
     * Decide which length a track is scheduled with.
     *
     * @param parsedMs  read from the file by {@link AudioDuration}; 0 if the
     *                  format could not be parsed (m4a/aac, or a damaged file)
     * @param learnedMs measured by a player's app and kept in durations.tsv;
     *                  null if no player has ever reported this file
     * @return the duration to schedule with, or 0 for "unknown" (which keeps
     *         the whole region off the shared timeline)
     */
    static long chooseDuration(long parsedMs, Long learnedMs) {
        boolean haveLearned = learnedMs != null && learnedMs > 0;
        // Owner's call: what a player's app measured wins -- it is what the
        // decoder actually plays. Except when it is wildly off the file's own
        // frame count: Chromium ESTIMATES VBR files that lack a length header,
        // and three rows in Pintland's log overshoot by 46-108 s, which on a
        // shared timeline is that much silence after every play.
        if (haveLearned && (parsedMs <= 0 || Math.abs(learnedMs - parsedMs) <= MAX_LEARNED_DISAGREEMENT_MS)) {
            return learnedMs;
        }
        return Math.max(0, parsedMs);
    }

    /** Beyond this, a learned length is treated as a bad estimate (see chooseDuration). */
    static final long MAX_LEARNED_DISAGREEMENT_MS = 5000;

    /** Paths already warned about, so a bad row is reported once, not every heartbeat. */
    private final Set<String> warnedDisagreements = new java.util.HashSet<>();

    /** Name every logged length that chooseDuration is ignoring, once each. */
    private void reportDurationDisagreements() {
        if (durations == null) return;
        for (List<MediaLibrary.Track> region : library.snapshot().tracks().values()) {
            for (MediaLibrary.Track t : region) {
                Long l = durations.learned(t.path(), t.etag(), t.size());
                if (l == null || t.durationMs() <= 0) continue;
                if (Math.abs(l - t.durationMs()) > MAX_LEARNED_DISAGREEMENT_MS && warnedDisagreements.add(t.path())) {
                    getLogger().warning("ignoring logged length for " + t.path() + ": logged "
                        + (l / 1000) + "s but the file is " + (t.durationMs() / 1000)
                        + "s -- using the file's length");
                }
            }
        }
    }

    /**
     * Pull learned durations out of the state reports apps send every few
     * seconds. Only a report whose etag matches the file as it is NOW counts --
     * an app still holding an old copy must not key its measurement to the new
     * one. A newly learned value changes the region's signature, so the very
     * next heartbeat re-sends the region to everyone standing in it.
     *
     * <p>Only tracks the server could NOT read a length from are learned
     * (owner's call). Learning the rest would add nothing audible and cost every
     * listener in the region a re-send crossfade per track. Rows already in
     * durations.tsv still override -- this only stops new ones.
     */
    private void learnDurations() {
        if (durations == null) return;
        MediaLibrary.Snapshot snap = library.snapshot();
        for (UUID player : List.copyOf(hub.connectedPlayers())) {
            Map<String, Object> st = hub.stateOf(player);
            if (st == null) continue;
            Object path = st.get("path");
            Object etag = st.get("etag");
            Object sec = st.get("durationSec");
            if (!(path instanceof String p) || !(etag instanceof String e) || !(sec instanceof Number n)) continue;
            double s = n.doubleValue();
            if (!(s > 1) || s > 6 * 3600) continue;   // NaN, a not-yet-loaded 0, or nonsense
            boolean unknownAndCurrent = snap.tracks().values().stream().flatMap(List::stream)
                .anyMatch(t -> t.path().equals(p) && t.etag().equals(e) && t.durationMs() <= 0);
            if (unknownAndCurrent && durations.record(p, e, Math.round(s * 1000))) {
                getLogger().info("learned duration " + p + " = " + Math.round(s) + "s");
            }
        }
        saveDurations();
    }

    private void saveDurations() {
        if (durations == null) return;
        try {
            durations.saveIfDirty();
        } catch (IOException e) {
            getLogger().warning("could not write durations.tsv: " + e.getMessage());
        }
    }

    /** Fired off-thread by the watcher. */
    private void onLibraryChanged(Set<String> changedRegions) {
        getServer().getScheduler().runTask(this, () -> safely("library update", () -> {
            for (UUID player : List.copyOf(hub.connectedPlayers())) {
                RegionCommand last = hub.lastCommandFor(player);
                if (last == null || !changedRegions.contains(last.region())) continue;

                RegionCommand next = buildCommand(last.region());
                // A shared region's schedule belongs to the server, and the
                // client deliberately ignores library_update while on a timeline
                // (player.js updateLibrary). Re-issue the region instead so every
                // listener moves to the new timeline together.
                if (last.shared() || next.shared()) {
                    hub.deliver(player, next, false);
                    continue;
                }
                // Whether what they are playing right now still exists decides
                // urgency. Anything else waits for a track boundary, so dropping
                // a file in never interrupts someone mid-song.
                Map<String, Object> st = hub.stateOf(player);
                String playing = st == null ? null : (String) st.get("path");
                boolean stillThere = playing == null
                    || next.tracks().stream().anyMatch(t -> t.path().equals(playing));
                hub.notifyLibraryUpdate(player, next, stillThere ? "next-track" : "now");
            }
            reportDurationDisagreements();
            rebuildSnapshot();
        }));
    }

    private void reportRejects(MediaLibrary.Snapshot s) {
        for (MediaLibrary.Reject r : s.rejects()) {
            getLogger().warning("skipped " + r.path() + ": " + r.reason());
        }
    }

    // ---- periodic ----------------------------------------------------------

    private void heartbeat() {
        learnDurations();
        tracker.heartbeat(getServer().getOnlinePlayers());
        rebuildSnapshot();
    }

    /** Main thread only. Rebuilt here because the player list is already in hand. */
    private void rebuildSnapshot() {
        Map<UUID, String> names = new LinkedHashMap<>();
        Map<UUID, String> standing = new LinkedHashMap<>();
        Map<UUID, String> committed = new LinkedHashMap<>();
        for (Player p : getServer().getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            names.put(id, p.getName());
            standing.put(id, safeLiveRegion(p));
            committed.put(id, tracker.committedRegion(id));
        }

        MediaLibrary.Snapshot lib = library.snapshot();
        List<String> unmatched = new ArrayList<>();
        Set<String> known = worldGuard.knownRegionIds();
        // null means "unknown", not "none": stay quiet rather than tell an
        // operator every one of their folders is a typo.
        if (known != null) {
            for (String region : lib.tracks().keySet()) {
                if (!region.equals("default") && !known.contains(region)) unmatched.add(region);
            }
        }

        snapshot = new StatusSnapshot(
            System.currentTimeMillis(),
            getDescription().getVersion(),
            (System.currentTimeMillis() - startedAt) / 1000,
            names, standing, committed,
            lib.tracks().size(), lib.trackCount(), lib.byteCount(),
            lib.rejects(), unmatched);
    }

    private String safeLiveRegion(Player p) {
        try {
            return tracker.liveRegion(p);
        } catch (RuntimeException e) {
            return "(unavailable)";
        }
    }

    private String buildHello(UUID player) {
        Player p = getServer().getPlayer(player);
        // protocol 2 = 1 plus layers, sounds, voice, update offers and ping
        // echo. A 1.2 app ignores every field it does not know, so this stays one
        // hello for every client.
        return Json.object(
            "type", "hello",
            "protocol", 2,
            "serverName", serverName,
            "playerName", p == null ? null : p.getName(),
            "playerUuid", player.toString(),
            "minClientVersion", minClientVersion,
            "downloadUrl", downloadUrl.isEmpty() ? null : downloadUrl,
            "orphanGraceSec", orphanGraceSeconds,
            "mediaBase", mediaBaseUrl,
            "pluginVersion", getDescription().getVersion(),
            // Server-side switches the app reads at runtime. Anything a future
            // update wants to tune without a new install belongs in here.
            "settings", serverSettings,
            "update", appUpdate);
    }

    /** Run a callback, never letting it escape into the scheduler or a socket thread. */
    private void safely(String what, Runnable body) {
        try {
            body.run();
        } catch (Throwable t) {
            getLogger().warning("[PintlandAudio] " + what + " failed: " + t);
        }
    }

    // ---- config ------------------------------------------------------------

    private void loadSettings() {
        controlPort = getConfig().getInt("server.control-port", 8064);
        mediaPort = getConfig().getInt("server.media-port", 8101);
        statusBind = getConfig().getString("server.status-bind", "127.0.0.1");
        statusPort = getConfig().getInt("server.status-port", 8102);
        publicWsUrl = getConfig().getString("server.public-ws-url", "");
        mediaBaseUrl = getConfig().getString("server.media-base-url", "");
        serverName = getConfig().getString("server.name", "Pintland");
        minClientVersion = getConfig().getString("client.min-version", "1.1.0");
        downloadUrl = getConfig().getString("client.download-url", "");
        orphanGraceSeconds = getConfig().getInt("client.orphan-grace-seconds", 45);
        // Read by 1.4+ apps from the hello. Defaults match the app's own, so an
        // empty `app:` section changes nothing.
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("prefetchTracks", Math.max(0, Math.min(5, getConfig().getInt("app.prefetch-tracks", 2))));
        s.put("driftToleranceMs", Math.max(500, getConfig().getInt("app.drift-tolerance-ms", 2500)));
        s.put("cacheLimitMb", Math.max(256, getConfig().getInt("app.cache-limit-mb", 2048)));
        s.put("voiceDuck", Math.max(0, Math.min(100, getConfig().getInt("app.voice-duck-percent", 30))) / 100.0);
        serverSettings = s;
        heartbeatSeconds = Math.max(5, getConfig().getInt("heartbeat-seconds", 15));
        overrides = loadOverrides();
    }

    private Map<String, RegionOverrides> loadOverrides() {
        Map<String, RegionOverrides> map = new HashMap<>();
        File f = new File(getDataFolder(), "regions.yml");
        if (!f.isFile()) return map;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(f);
        for (String key : yaml.getKeys(false)) {
            ConfigurationSection r = yaml.getConfigurationSection(key);
            if (r == null) continue;
            RegionOverrides o = RegionOverrides.DEFAULT
                .withVolume(r.getInt("volume", RegionOverrides.DEFAULT.volume()))
                .withFadeMs(r.getInt("fade-ms", RegionOverrides.DEFAULT.fadeMs()))
                .withShuffle(r.getBoolean("shuffle", true))
                .withLoop(r.getBoolean("loop", true))
                .withOpenWorld(r.contains("open-world") ? r.getBoolean("open-world", false) : null)
                .withGaps(r.getInt("gap-min-seconds", RegionOverrides.DEFAULT_GAP_MIN_SEC),
                          r.getInt("gap-max-seconds", RegionOverrides.DEFAULT_GAP_MAX_SEC));
            map.put(key.toLowerCase(Locale.ROOT), o);
        }
        return map;
    }

    /**
     * Says exactly which file was loaded and what came out of it.
     *
     * <p>Without this, a plugin reading a different config.yml than the one you
     * edited is indistinguishable from one that ignored your edit -- the only
     * symptom is placeholder values appearing in chat, with nothing pointing at
     * the cause. Printing the absolute path turns that into a one-glance answer.
     */
    private void logEffectiveConfig() {
        getLogger().info("config loaded from: "
            + new File(getDataFolder(), "config.yml").getAbsolutePath());
        getLogger().info("  control port    = " + controlPort);
        getLogger().info("  media port      = " + mediaPort);
        getLogger().info("  status          = " + statusBind + ":" + statusPort);
        getLogger().info("  public ws url   = " + (publicWsUrl.isEmpty() ? "(unset)" : publicWsUrl));
        getLogger().info("  media base url  = " + (mediaBaseUrl.isEmpty() ? "(unset)" : mediaBaseUrl));
        getLogger().info("  min client      = " + minClientVersion);
    }

    /**
     * v1.0's two shared secrets are gone, so their whole failure class went with
     * them -- but the placeholder-URL failure did not. A public URL left at
     * localhost points every pairing code and every media URL at the player's own
     * machine, which looks exactly like "the music doesn't work".
     */
    private void warnAboutPlaceholderConfig() {
        String file = new File(getDataFolder(), "config.yml").getAbsolutePath();
        if (publicWsUrl.isEmpty() || publicWsUrl.contains("localhost")
                || publicWsUrl.contains("127.0.0.1") || publicWsUrl.contains("example.com")) {
            getLogger().severe("[PintlandAudio] server.public-ws-url is unset or still local — "
                + "pairing codes will point at each player's OWN machine and nothing will connect. "
                + "Set it to this server's public address in: " + file);
        }
        if (mediaBaseUrl.isEmpty() || mediaBaseUrl.contains("localhost")
                || mediaBaseUrl.contains("127.0.0.1") || mediaBaseUrl.contains("example.com")) {
            getLogger().severe("[PintlandAudio] server.media-base-url is unset or still local — "
                + "players will not be able to fetch any audio. "
                + "Set it to this server's public address in: " + file);
        }
    }

    private void saveResourceIfMissing(String name) {
        if (!new File(getDataFolder(), name).exists()) saveResource(name, false);
    }

    String publicWsUrl() {
        return publicWsUrl;
    }

    TokenStore tokens() {
        return tokens;
    }

    // ---- commands ----------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "sound" -> { return cmdSound(sender, args, "sfx"); }
            case "voice" -> { return cmdSound(sender, args, "voice"); }
            case "event" -> { return cmdEvent(sender, args); }
            case "link", "code" -> { return cmdCode(sender, args); }
            case "unlink" -> { return cmdUnlink(sender, args); }
            case "status" -> { return cmdStatus(sender); }
            case "music" -> { return cmdMusic(sender, args); }
            case "resync" -> { return cmdResync(sender, args); }
            case "reload" -> { return cmdReload(sender); }
            default -> {
                sender.sendMessage("/pa code [--new]  - get your pairing code");
                sender.sendMessage("/pa unlink [player]");
                sender.sendMessage("/pa status | /pa music [reload] | /pa resync [player] | /pa reload");
                sender.sendMessage("/pa sound <player|@all|@region:id> <file> [volume]");
                sender.sendMessage("/pa voice <player|@all|@region:id> <file> [Speaker: subtitle text]");
                sender.sendMessage("/pa event <player|@all|@region:id> <folder|stop>");
                return true;
            }
        }
    }

    private boolean cmdCode(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Only a player can request a pairing code.");
            return true;
        }
        try {
            boolean fresh = args.length > 1 && args[1].equalsIgnoreCase("--new");
            String token = fresh ? tokens.reissue(p.getUniqueId()) : tokens.tokenFor(p.getUniqueId());
            sender.sendMessage("Paste this into Pintland Audio:");
            sender.sendMessage(PairingCode.encode(publicWsUrl, token));
        } catch (IOException e) {
            sender.sendMessage("Could not create a pairing code: " + e.getMessage());
        }
        return true;
    }

    private boolean cmdUnlink(CommandSender sender, String[] args) {
        UUID target;
        if (args.length > 1) {
            if (!isAdmin(sender)) { sender.sendMessage("No permission."); return true; }
            Player p = getServer().getPlayer(args[1]);
            if (p == null) { sender.sendMessage("Player not found: " + args[1]); return true; }
            target = p.getUniqueId();
        } else if (sender instanceof Player p) {
            target = p.getUniqueId();
        } else {
            sender.sendMessage("Usage: /pa unlink <player>");
            return true;
        }
        try {
            boolean had = tokens.revoke(target);
            ClientHub.Client c = hub.clientOf(target);
            if (c != null) c.close(ClientHub.CLOSE_BAD_TOKEN, "unlinked");
            sender.sendMessage(had ? "Unlinked." : "That player was not linked.");
        } catch (IOException e) {
            sender.sendMessage("Could not unlink: " + e.getMessage());
        }
        return true;
    }

    private boolean cmdStatus(CommandSender sender) {
        if (!isAdmin(sender)) { sender.sendMessage("No permission."); return true; }
        StatusSnapshot s = snapshot;
        sender.sendMessage("Pintland Audio " + s.pluginVersion()
            + "  up " + s.uptimeSeconds() + "s");
        sender.sendMessage("control port " + controlPort + " bound=" + control.isBound()
            + ", media port " + mediaPort + ", clients " + hub.connectedCount()
            + "/" + s.onlineNames().size() + " online");
        sender.sendMessage("library: " + s.libraryRegions() + " regions, "
            + s.libraryTracks() + " tracks");
        for (Map.Entry<UUID, String> e : s.onlineNames().entrySet()) {
            UUID id = e.getKey();
            Map<String, Object> st = hub.stateOf(id);
            sender.sendMessage("  " + e.getValue()
                + " | standing in: " + s.standingRegion().get(id)
                + " | last sent: " + s.committedRegion().get(id)
                + " | app: " + appLabel(hub.clientOf(id))
                + (eventOverrides.containsKey(id) ? " | event: " + eventOverrides.get(id) : "")
                + (st == null ? "" : " | playing " + st.get("path") + " @ " + st.get("positionSec") + "s"));
        }
        return true;
    }

    private boolean cmdMusic(CommandSender sender, String[] args) {
        if (!isAdmin(sender)) { sender.sendMessage("No permission."); return true; }
        if (args.length > 1 && args[1].equalsIgnoreCase("reload")) {
            try {
                MediaLibrary.Snapshot before = library.snapshot();
                MediaLibrary.Snapshot after = library.scan();
                // Two passes: the settle check needs a previous observation, so a
                // manual reload of brand-new files would otherwise report them all
                // as still being written.
                if (after.pending()) after = library.scan();
                onLibraryChanged(MediaWatcher.diff(before.tracks(), after.tracks()));
                sender.sendMessage("Rescanned.");
            } catch (IOException e) {
                sender.sendMessage("Rescan failed: " + e.getMessage());
                return true;
            }
        }
        MediaLibrary.Snapshot s = library.snapshot();
        sender.sendMessage("music: " + library.root().toAbsolutePath());
        for (Map.Entry<String, List<MediaLibrary.Track>> e : s.tracks().entrySet()) {
            long bytes = e.getValue().stream().mapToLong(MediaLibrary.Track::bytes).sum();
            String note = e.getValue().isEmpty() ? "  (empty — region will be silent)" : "";
            String credits = s.creditsFor(e.getKey()) == null ? "  (no CREDITS.md)" : "";
            RegionCommand cmd = buildCommand(e.getKey());
            long unknown = cmd.tracks().stream().filter(t -> t.durationMs() <= 0).count();
            RegionOverrides ov = overrides.getOrDefault(e.getKey(), RegionOverrides.DEFAULT);
            String style = ov.openWorldFor(e.getKey())
                ? " open-world (" + ov.gapMinSec() + "-" + ov.gapMaxSec() + "s gaps)" : "";
            String sync = !cmd.hasAudio() ? ""
                : cmd.shared() ? "  [in sync" + style + "]"
                : "  [NOT in sync: " + unknown + " track(s) with no known length]";
            sender.sendMessage("  " + e.getKey() + "  " + e.getValue().size() + " tracks  "
                + (bytes / (1024 * 1024)) + " MB" + sync + note + credits);
            if (!cmd.shared()) {
                cmd.tracks().stream().filter(t -> t.durationMs() <= 0)
                    .forEach(t -> sender.sendMessage("      no length: " + t.path()));
            }
        }
        for (String u : snapshot.unmatchedFolders()) {
            sender.sendMessage("  ! " + u + " matches no WorldGuard region (typo?)");
        }
        for (MediaLibrary.Reject r : s.rejects()) {
            sender.sendMessage("  rejected: " + r.path() + " (" + r.reason() + ")");
        }
        return true;
    }

    private boolean cmdResync(CommandSender sender, String[] args) {
        if (!isAdmin(sender)) { sender.sendMessage("No permission."); return true; }
        if (args.length > 1) {
            Player p = getServer().getPlayer(args[1]);
            if (p == null) { sender.sendMessage("Player not found: " + args[1]); return true; }
            tracker.resync(p);
            sender.sendMessage("Resynced " + p.getName());
        } else {
            tracker.resyncAll(getServer().getOnlinePlayers());
            sender.sendMessage("Resynced all online players.");
        }
        return true;
    }

    /** Read once: the client can disconnect between two lookups. */
    private static String appLabel(ClientHub.Client c) {
        return c == null ? "NOT connected" : "connected v" + c.clientVersion();
    }

    /** "@all", "@region:<id>", or a player name -> UUIDs of online players. */
    private List<UUID> targets(String spec) {
        List<UUID> out = new ArrayList<>();
        if (spec.equalsIgnoreCase("@all")) {
            for (Player p : getServer().getOnlinePlayers()) out.add(p.getUniqueId());
        } else if (spec.toLowerCase(Locale.ROOT).startsWith("@region:")) {
            String region = spec.substring("@region:".length()).toLowerCase(Locale.ROOT);
            for (Player p : getServer().getOnlinePlayers()) {
                String r = tracker.committedRegion(p.getUniqueId());
                if (r != null && r.toLowerCase(Locale.ROOT).equals(region)) out.add(p.getUniqueId());
            }
        } else {
            Player p = getServer().getPlayer(spec);
            if (p != null) out.add(p.getUniqueId());
        }
        return out;
    }

    private boolean cmdSound(CommandSender sender, String[] args, String channel) {
        if (!isAdmin(sender)) { sender.sendMessage("No permission."); return true; }
        if (args.length < 3) {
            sender.sendMessage(channel.equals("voice")
                ? "Usage: /pa voice <player|@all|@region:id> <file> [Speaker: subtitle text]"
                : "Usage: /pa sound <player|@all|@region:id> <file> [volume 0-100]");
            return true;
        }
        int volume = 100;
        String speaker = null;
        String subtitle = null;
        if (channel.equals("voice") && args.length > 3) {
            String text = String.join(" ", java.util.Arrays.copyOfRange(args, 3, args.length));
            int colon = text.indexOf(':');
            if (colon > 0 && colon < 40) {
                speaker = text.substring(0, colon).trim();
                subtitle = text.substring(colon + 1).trim();
            } else {
                subtitle = text;
            }
        } else if (args.length > 3) {
            try { volume = Integer.parseInt(args[3]); } catch (NumberFormatException ignored) { }
        }
        int ok = 0;
        List<UUID> who = targets(args[1]);
        for (UUID id : who) {
            if (playSound(id, args[2], volume, channel, speaker, subtitle)) ok++;
        }
        sender.sendMessage("Sent to " + ok + "/" + who.size() + " player(s)."
            + (ok < who.size() ? " Others: app not connected, too old (needs 1.4), or file not in sounds/." : ""));
        return true;
    }

    private boolean cmdEvent(CommandSender sender, String[] args) {
        if (!isAdmin(sender)) { sender.sendMessage("No permission."); return true; }
        if (args.length < 3) {
            sender.sendMessage("Usage: /pa event <player|@all|@region:id> <folder in events/|stop>");
            return true;
        }
        List<UUID> who = targets(args[1]);
        if (args[2].equalsIgnoreCase("stop")) {
            who.forEach(this::stopEvent);
            sender.sendMessage("Stopped event music for " + who.size() + " player(s).");
            return true;
        }
        int ok = 0;
        for (UUID id : who) if (startEvent(id, args[2])) ok++;
        sender.sendMessage(ok > 0
            ? "Event '" + args[2] + "' playing for " + ok + " player(s)."
            : "No such event folder with music: events/" + args[2] + "/");
        return true;
    }

    private boolean cmdReload(CommandSender sender) {
        if (!isAdmin(sender)) { sender.sendMessage("No permission."); return true; }
        reloadConfig();
        loadSettings();
        loadAppUpdate();
        logEffectiveConfig();
        warnAboutPlaceholderConfig();
        sender.sendMessage("Config reloaded. Port changes need a full server restart.");
        return true;
    }

    private boolean isAdmin(CommandSender sender) {
        return sender.hasPermission("pintlandaudio.admin") || sender.isOp();
    }
}
