package com.pintland.titles.client;

import com.pintland.titles.client.net.TitlesPayload;
import com.pintland.titles.common.Chunks;
import com.pintland.titles.common.Envelope;
import com.pintland.titles.common.Messages;
import com.pintland.titles.common.Protocol;
import com.pintland.titles.common.ProtocolException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client state for one connection: the handshake, image downloads and the card player.
 *
 * <p>On a server without the Pintland Titles plugin, the hello is never sent (the channel is not
 * registered there) and nothing else happens.
 */
public final class TitlesClient {

    public static final String MOD_ID = "pintland_titles";
    public static final Logger LOG = LoggerFactory.getLogger("PintlandTitles");
    private static final TitlesClient INSTANCE = new TitlesClient();
    /** A card whose images have not all arrived after this long is dropped, not shown late. */
    private static final long WAIT_MS = 6000;

    public static TitlesClient get() {
        return INSTANCE;
    }

    private ImageCache images;
    private CardPlayer player;
    private final Map<String, Chunks.Assembler> downloads = new HashMap<>();
    private final Set<String> requested = new LinkedHashSet<>();
    private Messages.Show waiting;
    private long waitingSince;
    /** A place card ready to play, held until the day card in front of it finishes. */
    private Messages.Show next;
    private boolean helloSent;
    private boolean welcomed;

    private ImageCache images() {
        if (images == null) {
            images = new ImageCache();
            player = new CardPlayer(images);
        }
        return images;
    }

    CardPlayer player() {
        images();
        return player;
    }

    public boolean welcomed() {
        return welcomed;
    }

    // ---- connection lifecycle ---------------------------------------------------------------

    void onJoin() {
        reset();
        if (ClientPlayNetworking.canSend(TitlesPayload.TYPE)) {
            sayHello();
        }
    }

    /** Fired on the network thread, so the cleanup (which frees textures) is handed to the render thread. */
    void onDisconnect() {
        Minecraft.getInstance().execute(() -> {
            reset();
            if (images != null) images.releaseAll();
        });
    }

    private void reset() {
        helloSent = false;
        welcomed = false;
        waiting = null;
        next = null;
        downloads.clear();
        requested.clear();
        if (player != null) player.stop();
    }

    void sayHello() {
        if (helloSent) return;
        helloSent = true;
        String version = FabricLoader.getInstance().getModContainer(MOD_ID)
                .map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("dev");
        send(Envelope.json(Protocol.HELLO, new Messages.Hello(Protocol.VERSION, version, Protocol.clientCapabilities())));
    }

    // ---- messages ---------------------------------------------------------------------------

    void receive(byte[] data) {
        try {
            Envelope env = Envelope.decode(data);
            switch (env.type()) {
                case Protocol.WELCOME -> {
                    welcomed = true;
                    Messages.Welcome w = env.read(Messages.Welcome.class);
                    LOG.info("Pintland Titles: server speaks protocol {}", w.proto());
                    DevAutopilot.welcomed();
                }
                case Protocol.PRELOAD -> fetch(env.read(Messages.Preload.class).sha1s());
                case Protocol.ASSET -> onChunk(Chunks.decode(env.body()));
                case Protocol.SHOW -> onShow(env.read(Messages.Show.class));
                case Protocol.STOP -> {
                    waiting = null;
                    next = null;
                    player().stop();
                }
                default -> LOG.debug("Ignoring unknown message {}", env.type());
            }
        } catch (ProtocolException e) {
            LOG.warn("Bad message from the server: {}", e.getMessage());
        }
    }

    /** Asks for every image in the list that is neither loaded, on disk, nor already on its way. */
    private void fetch(List<String> sha1s) {
        if (sha1s == null) return;
        List<String> need = new ArrayList<>();
        for (String h : sha1s) {
            if (h == null || images().loadFromDisk(h) || requested.contains(h)) continue;
            need.add(h);
            requested.add(h);
        }
        for (int i = 0; i < need.size(); i += Protocol.MAX_NEED) {
            send(Envelope.json(Protocol.NEED, new Messages.Need(need.subList(i, Math.min(need.size(), i + Protocol.MAX_NEED)))));
        }
    }

    private void onChunk(Chunks.Chunk c) throws ProtocolException {
        Chunks.Assembler a = downloads.computeIfAbsent(c.sha1(), h -> new Chunks.Assembler(h, c.total()));
        if (a.add(c)) {
            downloads.remove(c.sha1());
            requested.remove(c.sha1());
            images().store(c.sha1(), a.result());
            tryStartWaiting();
        }
    }

    private void onShow(Messages.Show show) {
        if (show.layers() == null || show.layers().isEmpty()) return;
        waiting = show;
        waitingSince = System.currentTimeMillis();
        fetch(show.layers().stream().map(Messages.Layer::sha1).toList());
        tryStartWaiting();
    }

    private void tryStartWaiting() {
        if (waiting == null) return;
        for (Messages.Layer l : waiting.layers()) {
            if (!images().has(l.sha1())) return;
        }
        // The day card always plays to the end; a place card waits its turn behind it.
        if (player().playingDay() && !"day".equals(waiting.kind())) {
            next = waiting;
        } else {
            start(waiting);
        }
        waiting = null;
    }

    private void start(Messages.Show s) {
        if (!worldVisible()) { // still on the loading screen: hold it until the world shows
            next = s;
            return;
        }
        Minecraft.getInstance().gui.clearTitles(); // a plain title from a plugin would sit on top of the card
        player().start(s);
        DevAutopilot.cardStarted(s);
    }

    /** The world is on screen: not loading, and a player exists. */
    private static boolean worldVisible() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.level != null && !(mc.screen instanceof LevelLoadingScreen);
    }

    /** A card is showing or about to: plain titles stay hidden so they never overlap it. */
    public boolean busy() {
        return player != null && player.playing();
    }

    /** Every client tick: sounds, the end of a card, and giving up on a card that never arrived. */
    void tick() {
        if (waiting != null && System.currentTimeMillis() - waitingSince > WAIT_MS) {
            LOG.warn("Card for {} never fully arrived; skipped", waiting.place());
            waiting = null;
        }
        if (player != null) player.tick();
        if (next != null && player != null && !player.playing() && worldVisible()) {
            Messages.Show s = next;
            next = null;
            start(s);
        }
    }

    private void send(Envelope env) {
        byte[] bytes = env.encode();
        if (bytes.length > Protocol.MAX_C2S_BYTES) {
            LOG.warn("Not sending {}: too large", env.type());
            return;
        }
        if (ClientPlayNetworking.canSend(TitlesPayload.TYPE)) {
            ClientPlayNetworking.send(new TitlesPayload(bytes));
        }
    }
}
