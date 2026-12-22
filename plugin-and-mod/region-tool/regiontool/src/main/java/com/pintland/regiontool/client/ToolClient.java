package com.pintland.regiontool.client;

import com.pintland.regiontool.client.net.ToolPayload;
import com.pintland.regiontool.common.geom.Neighbours;
import com.pintland.regiontool.common.geom.Shape;
import com.pintland.regiontool.common.net.Envelope;
import com.pintland.regiontool.common.net.Messages;
import com.pintland.regiontool.common.net.Protocol;
import com.pintland.regiontool.common.net.ProtocolException;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One connection's worth of state: the handshake, what the server told us, and sending.
 *
 * <p>On a server without the plugin the channel is never registered, so the hello is never sent and
 * nothing at all happens. The tool key then only shows a short note.
 */
public final class ToolClient {

    public static final Logger LOG = LoggerFactory.getLogger("PintlandRegionTool");
    private static final ToolClient INSTANCE = new ToolClient();
    /** Overlay and snapping look this far around the player. */
    public static final int REGION_RADIUS = 512;

    public static ToolClient get() {
        return INSTANCE;
    }

    private boolean helloSent;
    private Messages.Welcome welcome;
    private List<Messages.Region> regions = List.of();
    private int regionsX, regionsZ;
    private boolean regionsAsked;
    private long regionsAskedAt;
    private Messages.Result lastResult;
    private long lastResultAt;

    public boolean welcomed() {
        return welcome != null;
    }

    /** True once the server has said this player may use the tool. */
    public boolean allowed() {
        return welcome != null && welcome.allowed();
    }

    /** True when the server's plugin can keep parts, uneven heights and shared edges. */
    public boolean towns() {
        return welcome != null && welcome.towns();
    }

    public String world() {
        return welcome == null ? null : welcome.world();
    }

    public int worldMinY() {
        return welcome == null ? -64 : welcome.worldMinY();
    }

    public int worldMaxY() {
        return welcome == null ? 319 : welcome.worldMaxY();
    }

    public List<Messages.Region> regions() {
        return regions;
    }

    public Messages.Result lastResult() {
        return lastResult;
    }

    public long lastResultAt() {
        return lastResultAt;
    }

    // ---- connection lifecycle ---------------------------------------------------------------

    void onJoin() {
        reset();
        if (ClientPlayNetworking.canSend(ToolPayload.TYPE)) sayHello();
    }

    void onDisconnect() {
        Minecraft.getInstance().execute(() -> {
            reset();
            SelectionTool.get().reset();
        });
    }

    private void reset() {
        helloSent = false;
        welcome = null;
        regions = List.of();
        regionsAsked = false;
        lastResult = null;
    }

    void sayHello() {
        if (helloSent) return;
        helloSent = true;
        String version = FabricLoader.getInstance().getModContainer(RegionToolClient.MOD_ID)
                .map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?");
        send(Envelope.json(Protocol.HELLO, new Messages.Hello(Protocol.VERSION, version)));
    }

    // ---- receiving ----------------------------------------------------------------------------

    void receive(byte[] data) {
        try {
            Envelope env = Envelope.decode(data);
            if (env.protocol() < Protocol.MIN_SUPPORTED) return;
            switch (env.type()) {
                case Protocol.WELCOME -> {
                    Messages.Welcome w = env.read(Messages.Welcome.class);
                    boolean worldChanged = welcome != null && !java.util.Objects.equals(welcome.world(), w.world());
                    welcome = w;
                    LOG.info("Region tool server says hello (allowed: {}, world {} y {}..{})", w.allowed(), w.world(), w.worldMinY(), w.worldMaxY());
                    if (worldChanged) {
                        regions = List.of();
                        regionsAsked = false;
                        SelectionTool.get().onWorldChanged();
                    }
                    DevAutopilot.welcomed();
                }
                case Protocol.SELECTION -> SelectionTool.get().onServerSelection(env.read(Messages.Selection.class));
                case Protocol.REGIONS -> {
                    Messages.Regions r = env.read(Messages.Regions.class);
                    regions = r.regions() == null ? List.of() : r.regions();
                    regionsX = r.x();
                    regionsZ = r.z();
                    SelectionTool.get().onRegionsChanged();
                }
                case Protocol.RESULT -> {
                    lastResult = env.read(Messages.Result.class);
                    lastResultAt = System.currentTimeMillis();
                    LOG.info("Define result: {} {}", lastResult.status(), lastResult.message());
                    SelectionTool.get().onResult(lastResult);
                    requestRegions(true);
                }
                default -> { /* a newer plugin; ignore what we don't know */ }
            }
        } catch (ProtocolException e) {
            LOG.warn("Bad message from the server: {}", e.getMessage());
        }
    }

    // ---- sending ------------------------------------------------------------------------------

    public void sendSelection(Shape shape) {
        if (allowed()) send(Envelope.json(Protocol.SELECTION, new Messages.Selection(world(), shape, "tool", null)));
    }

    /** @param around regions this one is carved round; @param take regions to carve round this one */
    public void sendDefine(String id, boolean redefine, Integer priority, List<Shape> parts, List<String> around, List<String> take) {
        if (!allowed() || parts.isEmpty()) return;
        send(Envelope.json(Protocol.DEFINE, new Messages.Define(id, redefine ? "redefine" : "define", priority, world(), parts.get(0),
                parts.size() > 1 ? parts.subList(1, parts.size()) : null, around.isEmpty() ? null : around, take.isEmpty() ? null : take)));
    }

    public void sendBorder(String regionId, String border) {
        if (!allowed()) return;
        send(Envelope.json(Protocol.BORDER, new Messages.Border(world(), regionId, border)));
        // show it straight away; the next region list confirms it
        List<Messages.Region> copy = new ArrayList<>();
        for (Messages.Region r : regions) {
            copy.add(r.id().equalsIgnoreCase(regionId) ? new Messages.Region(r.id(), r.shape(), r.priority(), r.parent(), Neighbours.normalise(border), r.more(), r.around()) : r);
        }
        regions = List.copyOf(copy);
        SelectionTool.get().onRegionsChanged();
        requestRegions(true);
    }

    /** Asks for the regions around the player, when the tool is on and they have moved a fair way. */
    public void requestRegions(boolean force) {
        Minecraft mc = Minecraft.getInstance();
        if (!allowed() || mc.player == null) return;
        int x = mc.player.getBlockX(), z = mc.player.getBlockZ();
        long now = System.currentTimeMillis();
        boolean moved = !regionsAsked || Math.abs(x - regionsX) > REGION_RADIUS / 4 || Math.abs(z - regionsZ) > REGION_RADIUS / 4;
        if ((force || moved) && now - regionsAskedAt > (force ? 100 : 2000)) {
            regionsAsked = true;
            regionsAskedAt = now;
            regionsX = x;
            regionsZ = z;
            send(Envelope.json(Protocol.REGIONS_REQ, new Messages.RegionsReq(x, z, REGION_RADIUS)));
        }
    }

    private void send(Envelope env) {
        byte[] bytes = env.encode();
        if (bytes.length > Protocol.MAX_C2S_BYTES) {
            LOG.warn("Not sending {}: {} bytes is too big", env.type(), bytes.length);
            return;
        }
        if (ClientPlayNetworking.canSend(ToolPayload.TYPE)) {
            ClientPlayNetworking.send(new ToolPayload(bytes));
        }
    }
}
