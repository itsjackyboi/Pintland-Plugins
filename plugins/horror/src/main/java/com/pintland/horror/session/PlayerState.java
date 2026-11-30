package com.pintland.horror.session;

/**
 * Per-player state for one run of effects. Lives in HorrorSession and is thrown away when effects
 * switch off. Modules that need to share a value keep it here; anything private to one module
 * stays in that module.
 */
public final class PlayerState {

    private Threat threat = Threat.NONE;
    private double sanity;

    public PlayerState(double startSanity) {
        this.sanity = startSanity;
    }

    /** The nearest killer as of the last ThreatTracker update. */
    public Threat threat() {
        return threat;
    }

    public void threat(Threat threat) {
        this.threat = threat;
    }

    /** Hidden sanity, 0 to 100. Never shown to the player. */
    public double sanity() {
        return sanity;
    }

    public void sanity(double sanity) {
        this.sanity = sanity;
    }
}
