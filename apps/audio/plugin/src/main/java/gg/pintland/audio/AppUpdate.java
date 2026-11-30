package gg.pintland.audio;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The self-update the server offers to 1.4+ apps.
 *
 * <p>Drop the two files the signing script produces into
 * {@code plugins/PintlandAudio/app-update/}: the bundle, and {@code update.json}
 * describing it. Every connected app is told about it in its hello, downloads
 * it, and -- only if the Ed25519 signature checks out against the public key
 * built into the app -- switches to it.
 *
 * <p><b>The server is not trusted with code.</b> It never sees the private key;
 * it only relays a signed file. A compromised server can withhold an update or
 * offer an old one (which the app refuses: versions only go up), but it cannot
 * make a player's app run anything the owner did not sign.
 */
final class AppUpdate {

    private static final Pattern SAFE_FILE = Pattern.compile("^[A-Za-z0-9._-]{1,128}$");
    private static final Pattern VERSION = Pattern.compile("^\\d+\\.\\d+\\.\\d+$");
    private static final Pattern HEX64 = Pattern.compile("^[0-9a-f]{64}$");

    private AppUpdate() { }

    /**
     * @return the hello's {@code update} object, or null when there is no valid
     *         update on offer. Problems are reported through {@code warn}; a bad
     *         update.json must never stop the plugin starting.
     */
    static Map<String, Object> load(Path dir, String mediaBaseUrl, java.util.function.Consumer<String> warn) {
        Path descriptor = dir.resolve("update.json");
        if (!Files.isRegularFile(descriptor)) return null;
        try {
            Map<String, Object> d = Json.parse(Files.readString(descriptor, StandardCharsets.UTF_8));
            if (d == null) { warn.accept("app-update/update.json is not valid JSON; ignoring it"); return null; }
            String version = Json.str(d, "version");
            String file = Json.str(d, "file");
            String sha = Json.str(d, "sha256");
            String sig = Json.str(d, "signature");
            if (version == null || !VERSION.matcher(version).matches()
                    || file == null || !SAFE_FILE.matcher(file).matches()
                    || sha == null || !HEX64.matcher(sha).matches()
                    || sig == null || sig.isBlank()) {
                warn.accept("app-update/update.json is missing version/file/sha256/signature; ignoring it");
                return null;
            }
            if (!Files.isRegularFile(dir.resolve(file))) {
                warn.accept("app-update/update.json names " + file + ", which is not in app-update/; ignoring it");
                return null;
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("version", version);
            out.put("url", mediaBaseUrl.replaceAll("/+$", "") + "/~app/" + file);
            out.put("sha256", sha);
            out.put("signature", sig);
            out.put("bytes", Files.size(dir.resolve(file)));
            return out;
        } catch (IOException | RuntimeException e) {
            warn.accept("could not read app-update/update.json: " + e.getMessage());
            return null;
        }
    }
}
