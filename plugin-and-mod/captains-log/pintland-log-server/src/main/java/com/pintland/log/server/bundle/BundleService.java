package com.pintland.log.server.bundle;

import com.pintland.log.common.Chunks;
import com.pintland.log.common.Protocol;
import com.pintland.log.server.PintlandLogPlugin;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.bukkit.entity.Player;

/**
 * The asset bundle (fonts, textures, sounds) that the mod downloads over the log channel.
 *
 * <p>Lives as a normal resource-pack folder at {@code plugins/PintlandLog/assets/}, copied out of
 * the jar on first run. Edit it, run {@code /log reload}, and modded players get the new art. The
 * zip is built deterministically (sorted entries, fixed timestamps) so unchanged files always
 * give the same hash and nobody re-downloads for nothing.
 */
public final class BundleService {

    private static final String JAR_PREFIX = "bundle/";
    private static final long FIXED_TIME = 1_577_836_800_000L; // 2020-01-01, keeps the zip reproducible

    private final PintlandLogPlugin plugin;
    private final Path folder;
    private byte[] zip = new byte[0];
    private String hash = "";
    private List<byte[]> chunks = List.of();

    public BundleService(PintlandLogPlugin plugin) {
        this.plugin = plugin;
        this.folder = plugin.getDataFolder().toPath().resolve("assets");
    }

    /**
     * Copy the default bundle out of the jar. The first run copies everything; later runs only add
     * files that are missing, so art added in a plugin update reaches players while a server
     * owner's edited files are never overwritten. (To take a new default version of a file you
     * edited, delete your copy and restart.)
     */
    public void extractDefaults(File pluginJar) throws IOException {
        if (extractFolder(pluginJar, JAR_PREFIX, folder)) {
            plugin.getLogger().info("Created the asset bundle folder at " + folder);
            return;
        }
        int added = addMissing(pluginJar, JAR_PREFIX, folder);
        if (added > 0) {
            plugin.getLogger().info("Added " + added + " new default file(s) to the asset bundle");
        }
        refreshCatalog(pluginJar);
    }

    private static final String CATALOG = "assets/pintland_log/scrap/catalog.json";

    /**
     * The scrapbook catalog lists every asset and its unlock group, so it has to follow plugin
     * updates: when the jar's catalog has a higher "version", it replaces the folder's copy (the
     * old one is kept beside it as catalog.json.old). Art files themselves are only ever added.
     */
    private void refreshCatalog(File pluginJar) throws IOException {
        Path disk = folder.resolve(CATALOG);
        try (JarFile jar = new JarFile(pluginJar)) {
            JarEntry e = jar.getJarEntry(JAR_PREFIX + CATALOG);
            if (e == null) {
                return;
            }
            byte[] fresh;
            try (InputStream in = jar.getInputStream(e)) {
                fresh = in.readAllBytes();
            }
            int jarVersion = catalogVersion(new String(fresh, java.nio.charset.StandardCharsets.UTF_8));
            int diskVersion = Files.exists(disk) ? catalogVersion(Files.readString(disk)) : -1;
            if (jarVersion > diskVersion) {
                if (Files.exists(disk)) {
                    Files.copy(disk, disk.resolveSibling("catalog.json.old"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                Files.createDirectories(disk.getParent());
                Files.write(disk, fresh);
                plugin.getLogger().info("Scrapbook catalog updated to version " + jarVersion);
            }
        }
    }

    static int catalogVersion(String json) {
        try {
            return com.google.gson.JsonParser.parseString(json).getAsJsonObject().get("version").getAsInt();
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** The scrapbook catalog as it is in the bundle folder, or null. */
    public com.google.gson.JsonObject catalog() {
        try {
            return com.google.gson.JsonParser.parseString(Files.readString(folder.resolve(CATALOG))).getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Copy jar entries under {@code prefix} that do not exist in {@code target}. Never overwrites. */
    public static int addMissing(File pluginJar, String prefix, Path target) throws IOException {
        int added = 0;
        try (JarFile jar = new JarFile(pluginJar)) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry e = entries.nextElement();
                if (e.isDirectory() || !e.getName().startsWith(prefix)) {
                    continue;
                }
                Path out = target.resolve(e.getName().substring(prefix.length())).normalize();
                if (!out.startsWith(target) || Files.exists(out)) {
                    continue;
                }
                Files.createDirectories(out.getParent());
                try (InputStream in = jar.getInputStream(e)) {
                    Files.copy(in, out);
                }
                added++;
            }
        }
        return added;
    }

    /**
     * Copy every jar entry under {@code prefix} into {@code target}, only if {@code target} does
     * not exist yet, so a server owner's edits are never overwritten. Returns true if it copied.
     */
    public static boolean extractFolder(File pluginJar, String prefix, Path target) throws IOException {
        if (Files.exists(target)) {
            return false;
        }
        try (JarFile jar = new JarFile(pluginJar)) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry e = entries.nextElement();
                if (e.isDirectory() || !e.getName().startsWith(prefix)) {
                    continue;
                }
                Path out = target.resolve(e.getName().substring(prefix.length())).normalize();
                if (!out.startsWith(target)) {
                    continue;
                }
                Files.createDirectories(out.getParent());
                try (InputStream in = jar.getInputStream(e)) {
                    Files.copy(in, out);
                }
            }
        }
        return true;
    }

    /** Re-zip the folder and recompute the hash. */
    public void rebuild() throws IOException {
        if (!Files.isDirectory(folder)) {
            zip = new byte[0];
            hash = "";
            chunks = List.of();
            plugin.getLogger().warning("No asset bundle at " + folder + ". Modded players will see plain pages.");
            return;
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes); Stream<Path> walk = Files.walk(folder)) {
            List<Path> files = walk.filter(Files::isRegularFile).sorted().toList();
            for (Path f : files) {
                String name = folder.relativize(f).toString().replace(File.separatorChar, '/');
                ZipEntry entry = new ZipEntry(name);
                entry.setTime(FIXED_TIME);
                out.putNextEntry(entry);
                Files.copy(f, out);
                out.closeEntry();
            }
        }
        zip = bytes.toByteArray();
        hash = Chunks.sha1Hex(zip);
        chunks = Chunks.encode(zip, Protocol.CHUNK_S2C_BYTES);
        plugin.getLogger().info("Asset bundle ready: " + (zip.length / 1024) + " KB in " + chunks.size()
                + " chunk(s), sha1 " + hash.substring(0, 10));
    }

    public String hash() {
        return hash;
    }

    public long size() {
        return zip.length;
    }

    public void stream(Player player) {
        if (chunks.isEmpty()) {
            return;
        }
        plugin.channel().sendChunks(player, Protocol.BUNDLE_CHUNK, chunks);
    }
}
