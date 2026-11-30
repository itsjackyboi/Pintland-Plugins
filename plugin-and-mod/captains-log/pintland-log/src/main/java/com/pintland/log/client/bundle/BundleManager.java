package com.pintland.log.client.bundle;

import com.pintland.log.client.LogClient;
import com.pintland.log.common.Chunks;
import com.pintland.log.common.Envelope;
import com.pintland.log.common.Messages;
import com.pintland.log.common.Protocol;
import com.pintland.log.common.ProtocolException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

/**
 * Downloads the server's asset bundle (fonts, textures, sounds) over the log channel, caches it
 * by SHA-1, and turns it on as an always-enabled resource pack (see PackRepositoryMixin).
 *
 * <p>A bundle is only downloaded when its hash is new. The last few are kept so moving between
 * servers or rolling art back is instant.
 */
public final class BundleManager {

    private static final int KEEP = 3;

    private final Path dir = FabricLoader.getInstance().getGameDir().resolve("pintland-log").resolve("assets");
    private volatile Path activeZip;
    private volatile String activeHash = "";
    private Chunks.Assembler assembler;
    private String wantedHash = "";

    /** The zip the pack mixin should load, or null for none. */
    public Path activeZip() {
        return activeZip;
    }

    public String activeHash() {
        return activeHash;
    }

    public boolean isActive() {
        return activeZip != null;
    }

    /** Called with the hash from welcome/config. Downloads only if we do not have it. */
    public void onServerBundle(String hash, long size, Consumer<Envelope> send) {
        if (hash == null || hash.isEmpty()) {
            return;
        }
        wantedHash = hash;
        Path cached = dir.resolve(hash + ".zip");
        if (Files.isRegularFile(cached)) {
            activate(hash, cached);
            return;
        }
        LogClient.LOG.info("Downloading Captain's Log assets ({} KB)", size / 1024);
        assembler = null;
        send.accept(Envelope.json(Protocol.BUNDLE_REQUEST, new Messages.BundleRequest(hash)));
    }

    public void accept(Chunks.Chunk chunk) throws ProtocolException {
        if (!chunk.sha1().equals(wantedHash)) {
            return; // stale transfer from before a reload
        }
        if (assembler == null) {
            assembler = new Chunks.Assembler(chunk.sha1(), chunk.total());
        }
        if (!assembler.add(chunk)) {
            return;
        }
        byte[] zip = assembler.result(); // verifies the checksum
        assembler = null;
        try {
            Files.createDirectories(dir);
            Path tmp = dir.resolve(chunk.sha1() + ".zip.part");
            Path target = dir.resolve(chunk.sha1() + ".zip");
            Files.write(tmp, zip);
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            pruneOld();
            activate(chunk.sha1(), target);
        } catch (IOException e) {
            LogClient.LOG.error("Could not save the asset bundle", e);
        }
    }

    private void activate(String hash, Path zip) {
        if (hash.equals(activeHash) && zip.equals(activeZip)) {
            return;
        }
        activeHash = hash;
        activeZip = zip;
        LogClient.LOG.info("Captain's Log assets {} active, reloading resources", hash.substring(0, 10));
        Minecraft mc = Minecraft.getInstance();
        mc.execute(mc::reloadResourcePacks);
    }

    private void pruneOld() {
        try (Stream<Path> files = Files.list(dir)) {
            List<Path> zips = files.filter(p -> p.toString().endsWith(".zip"))
                    .sorted(Comparator.comparingLong(BundleManager::modified).reversed()).toList();
            for (int i = KEEP; i < zips.size(); i++) {
                Files.deleteIfExists(zips.get(i)); // old cached art only, never log content
            }
        } catch (IOException e) {
            LogClient.LOG.debug("Could not prune old bundles", e);
        }
    }

    private static long modified(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }
}
