package gg.pintland.audio;

import java.util.UUID;

/**
 * Pintland Audio for other plugins: one-shot sounds, NPC dialogue and event
 * music, driven by your own code (quests, Citizens NPCs, bosses...).
 *
 * <pre>{@code
 * // plugin.yml of your plugin:  softdepend: [PintlandAudio]
 * PintlandAudioApi.playVoice(player.getUniqueId(), "npc/brewer/greeting.mp3",
 *     "Old Brewer", "Back again? The usual, then.");
 * PintlandAudioApi.startEvent(player.getUniqueId(), "bossfight");
 * PintlandAudioApi.stopEvent(player.getUniqueId());
 * }</pre>
 *
 * <p>Paths are relative to {@code plugins/PintlandAudio/sounds/} (sounds and
 * voice) or name a folder in {@code plugins/PintlandAudio/events/}.
 *
 * <p><b>Call from the main server thread.</b> Every method is a no-op returning
 * false while Pintland Audio is not enabled. Sounds and voice need a player's
 * app to be 1.4 or newer; event music works on every app version.
 */
public final class PintlandAudioApi {

    private static volatile PintlandAudioPlugin plugin;

    private PintlandAudioApi() { }

    static void bind(PintlandAudioPlugin p) {
        plugin = p;
    }

    /** True while the player has the desktop app open and connected. */
    public static boolean isAppConnected(UUID player) {
        PintlandAudioPlugin p = plugin;
        return p != null && p.isAppConnected(player);
    }

    /** Play a file from sounds/ once, at 0-100 volume. */
    public static boolean playSound(UUID player, String soundPath, int volume) {
        PintlandAudioPlugin p = plugin;
        return p != null && p.playSound(player, soundPath, volume, "sfx", null, null);
    }

    /**
     * Play a voice line from sounds/: the music ducks while it plays, and the
     * app shows {@code speaker} and {@code subtitle} (either may be null).
     */
    public static boolean playVoice(UUID player, String soundPath, String speaker, String subtitle) {
        PintlandAudioPlugin p = plugin;
        return p != null && p.playSound(player, soundPath, 100, "voice", speaker, subtitle);
    }

    /** Replace the player's region music with events/&lt;folder&gt;/ until {@link #stopEvent}. */
    public static boolean startEvent(UUID player, String eventFolder) {
        PintlandAudioPlugin p = plugin;
        return p != null && p.startEvent(player, eventFolder);
    }

    /** Return the player to their region's music. */
    public static void stopEvent(UUID player) {
        PintlandAudioPlugin p = plugin;
        if (p != null) p.stopEvent(player);
    }
}
