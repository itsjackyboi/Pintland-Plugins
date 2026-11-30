package com.pintland.horror.effects;

import com.pintland.horror.util.Sounds;
import org.bukkit.entity.Player;

/**
 * Plays the static layers and heartbeat to one player. Shared by the proximity module and
 * /horrortest, so a test sounds exactly like the real thing.
 *
 * <p>A sound that is already playing cannot change volume, so each layer is a short clip retriggered
 * with the current volume every clip-ticks. A layer that goes silent is stopped at once so leaving a
 * tier is heard immediately.
 */
public final class StaticVoice {

    private static final String[] LAYERS = {"static-hiss", "static-crackle", "static-harsh"};

    private final Sounds sounds;
    private final Player player;
    private final long[] lastPlayed = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE};
    private final boolean[] playing = new boolean[3];
    private long now;
    private int sinceBeat = Integer.MAX_VALUE / 2;

    public StaticVoice(Sounds sounds, Player player) {
        this.sounds = sounds;
        this.player = player;
    }

    /**
     * Advances `period` ticks and plays whatever these layers call for.
     *
     * @param heartbeatInterval ticks between beats right now (ignored when the heartbeat is silent)
     */
    public void tick(int period, StaticCurve.Layers layers, int heartbeatInterval, int clipTicks, double heartPitch) {
        now += period;
        double[] vols = {layers.hiss(), layers.crackle(), layers.harsh()};
        for (int i = 0; i < LAYERS.length; i++) {
            if (vols[i] > 0) {
                if (!playing[i] || now - lastPlayed[i] >= clipTicks) {
                    sounds.playSelf(player, LAYERS[i], vols[i], 1.0);
                    lastPlayed[i] = now;
                }
                playing[i] = true;
            } else if (playing[i]) {
                sounds.stop(player, LAYERS[i]);
                playing[i] = false;
            }
        }
        sinceBeat += period;
        if (layers.heartbeat() > 0 && sinceBeat >= heartbeatInterval) {
            beat(layers.heartbeat(), heartPitch);
        }
    }

    /** One heartbeat now, whatever the timer says. */
    public void beat(double volume, double pitch) {
        sounds.playSelf(player, "heartbeat", volume, pitch);
        sinceBeat = 0;
    }

    public void silence() {
        for (String layer : LAYERS) {
            sounds.stop(player, layer);
        }
        sounds.stop(player, "heartbeat");
        java.util.Arrays.fill(playing, false);
    }
}
