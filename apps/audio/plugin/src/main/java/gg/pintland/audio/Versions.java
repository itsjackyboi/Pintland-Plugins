package gg.pintland.audio;

/**
 * Semantic version comparison for the client handshake.
 *
 * <p>v1.0 had no handshake at all, and an installed app sat roughly three days
 * behind source -- missing fixes, while still looking like "the app". Nothing
 * surfaced the mismatch, and it cost a full debugging session. The server now
 * states a minimum and the app says plainly when it is below it.
 */
final class Versions {

    private Versions() {}

    /** True when {@code a} is strictly older than {@code b}. Unparsable parts count as 0. */
    static boolean isOlder(String a, String b) {
        int[] pa = parse(a);
        int[] pb = parse(b);
        for (int i = 0; i < 3; i++) {
            if (pa[i] != pb[i]) return pa[i] < pb[i];
        }
        return false;
    }

    private static int[] parse(String v) {
        int[] out = new int[3];
        if (v == null) return out;
        // Tolerate a pre-release suffix such as 1.2.0-beta.1: compare the
        // numeric core and ignore the rest, which is enough for a minimum check.
        String core = v.trim();
        int dash = core.indexOf('-');
        if (dash >= 0) core = core.substring(0, dash);
        String[] parts = core.split("\\.");
        for (int i = 0; i < 3 && i < parts.length; i++) {
            try {
                out[i] = Integer.parseInt(parts[i].trim());
            } catch (NumberFormatException ignored) {
                out[i] = 0;
            }
        }
        return out;
    }
}
