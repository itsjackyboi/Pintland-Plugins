package gg.pintland.audio;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-player pairing tokens.
 *
 * <p>v1.0 HMAC-signed each UUID with a secret that had to match between the
 * relay's environment and the plugin's config. Mismatches were a recurring
 * failure and were only ever diagnosable by fingerprinting a token. With no
 * relay there is no second service, so there is no secret to agree on: the
 * plugin mints a random token, remembers it, and looks it up. That deletes the
 * entire "the secrets don't match" failure class rather than documenting it.
 *
 * <p>Deliberately free of Bukkit: it is unit-testable with nothing but a temp
 * directory. Storage is a flat {@code uuid: token} YAML map -- flat on purpose,
 * so parsing needs no YAML library and the file stays readable by hand.
 *
 * <p>Thread-safe. Reads happen on WebSocket decoder threads and on every media
 * request; writes happen on the main thread via commands.
 */
final class TokenStore {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int TOKEN_BYTES = 32;

    private final Path file;
    /** uuid -> token */
    private final Map<UUID, String> byPlayer = new ConcurrentHashMap<>();
    /** token -> uuid, so socket and media threads resolve in O(1). */
    private final Map<String, UUID> byToken = new ConcurrentHashMap<>();

    TokenStore(Path file) {
        this.file = file;
    }

    /** Mint a fresh random token. 256 bits, so guessing is not a threat model. */
    static String mint() {
        byte[] b = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    /**
     * The token for a player, minting and persisting one on first use.
     *
     * <p>Re-issues the existing token rather than a new one: a player who runs
     * {@code /pa link} twice should not evict their own running app.
     */
    synchronized String tokenFor(UUID player) throws IOException {
        String existing = byPlayer.get(player);
        if (existing != null) return existing;
        String token = mint();
        byPlayer.put(player, token);
        byToken.put(token, player);
        save();
        return token;
    }

    /** Replace a player's token, invalidating the old one. */
    synchronized String reissue(UUID player) throws IOException {
        String old = byPlayer.remove(player);
        if (old != null) byToken.remove(old);
        return tokenFor(player);
    }

    /** Forget a player's token. Returns true if there was one. */
    synchronized boolean revoke(UUID player) throws IOException {
        String old = byPlayer.remove(player);
        if (old == null) return false;
        byToken.remove(old);
        save();
        return true;
    }

    /** Resolve a token to a player, or null. Hot path: called per frame and per media request. */
    UUID lookup(String token) {
        if (token == null || token.isEmpty()) return null;
        return byToken.get(token);
    }

    int size() {
        return byPlayer.size();
    }

    Path path() {
        return file;
    }

    // ---- persistence --------------------------------------------------------

    synchronized void load() throws IOException {
        byPlayer.clear();
        byToken.clear();
        if (!Files.exists(file)) return;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String s = line.trim();
            if (s.isEmpty() || s.startsWith("#")) continue;
            int colon = s.indexOf(':');
            if (colon <= 0) continue;
            String uuidPart = s.substring(0, colon).trim();
            String token = s.substring(colon + 1).trim();
            if (token.startsWith("\"") && token.endsWith("\"") && token.length() >= 2) {
                token = token.substring(1, token.length() - 1);
            }
            if (token.isEmpty()) continue;
            try {
                UUID id = UUID.fromString(uuidPart);
                byPlayer.put(id, token);
                byToken.put(token, id);
            } catch (IllegalArgumentException ignored) {
                // A hand-mangled line loses one pairing, not the file.
            }
        }
    }

    /**
     * Atomic write: temp file then ATOMIC_MOVE. A crash partway through a plain
     * write would otherwise orphan every player's pairing at once, and the
     * symptom -- everybody unlinked simultaneously -- looks nothing like a
     * truncated file.
     */
    private void save() throws IOException {
        Path parent = file.getParent();
        if (parent != null) Files.createDirectories(parent);

        List<String> lines = new ArrayList<>();
        lines.add("# Pintland Audio pairing tokens. One per player.");
        lines.add("# These authenticate a player's app. Do not share or commit this file.");
        for (Map.Entry<UUID, String> e : byPlayer.entrySet()) {
            lines.add(e.getKey() + ": \"" + e.getValue() + "\"");
        }

        Path tmp = parent == null
            ? Path.of(file.getFileName() + ".tmp")
            : parent.resolve(file.getFileName() + ".tmp");
        Files.write(tmp, lines, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicUnsupported) {
            // Some filesystems (notably a few network mounts) refuse ATOMIC_MOVE.
            // A non-atomic replace is still better than leaving the temp behind.
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
