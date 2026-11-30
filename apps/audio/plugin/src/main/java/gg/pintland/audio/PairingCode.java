package gg.pintland.audio;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * The single string a player copies out of Minecraft chat to link their app.
 *
 * <pre>
 *   pintland1:&lt;percent-encoded ws url&gt;:&lt;token&gt;:&lt;checksum6&gt;
 * </pre>
 *
 * <p><b>Why a URL and not host:port.</b> Three reasons, each of which would
 * otherwise need a format change later: {@code host:port} cannot express TLS, so
 * putting a reverse proxy in front would break every existing code; IPv6
 * literals contain colons and break naive splitting; and a URL can carry a path,
 * so the control socket can live behind an existing proxy at {@code /ctl}.
 *
 * <p><b>Why a checksum.</b> A truncated copy -- easy to do by hand -- otherwise
 * fails as a connection timeout several seconds later, which reads as "the
 * server is down". Six hex characters turn that into an immediate "that code
 * looks incomplete", and drive the app's clipboard matcher to a false-positive
 * rate of effectively zero.
 *
 * <p>v1.0 used a {@code pintland://} URL instead, which needed OS protocol
 * registration the installer never performed -- so the app had to be run once
 * before any link worked. That broke a real player.
 */
final class PairingCode {

    static final String PREFIX = "pintland1:";

    private PairingCode() {}

    /** Build the code a player copies. */
    static String encode(String wsUrl, String token) {
        String enc = URLEncoder.encode(wsUrl, StandardCharsets.UTF_8);
        String body = PREFIX + enc + ":" + token;
        return body + ":" + checksum(enc, token);
    }

    /** Parsed form; null fields never occur on a successful decode. */
    record Parsed(String wsUrl, String token) {}

    /**
     * Decode and verify. Returns null for anything that is not a well-formed,
     * checksum-valid code -- callers report that as "incomplete code" rather
     * than attempting a connection.
     */
    static Parsed decode(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (!s.startsWith(PREFIX)) return null;

        String rest = s.substring(PREFIX.length());
        // Split from the right: the token and checksum never contain ':', but a
        // percent-encoded URL might not have been encoded by us.
        int lastColon = rest.lastIndexOf(':');
        if (lastColon < 0) return null;
        int prevColon = rest.lastIndexOf(':', lastColon - 1);
        if (prevColon < 0) return null;

        String encUrl = rest.substring(0, prevColon);
        String token = rest.substring(prevColon + 1, lastColon);
        String sum = rest.substring(lastColon + 1);

        if (encUrl.isEmpty() || token.isEmpty() || sum.length() != 6) return null;
        if (!sum.equals(checksum(encUrl, token))) return null;

        String url;
        try {
            url = URLDecoder.decode(encUrl, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (!url.startsWith("ws://") && !url.startsWith("wss://")) return null;
        return new Parsed(url, token);
    }

    private static String checksum(String encUrl, String token) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest((encUrl + ":" + token).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(6);
            for (int i = 0; i < 3; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
