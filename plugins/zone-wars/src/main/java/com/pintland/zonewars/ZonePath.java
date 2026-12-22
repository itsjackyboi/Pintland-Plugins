package com.pintland.zonewars;

import java.util.List;

/** Everything the zone does in one round, known before it starts. Times are in ticks. */
record ZonePath(List<Zone> stops, Timing timing) {

    /** How long a step takes and how much of that is waiting, then the last stand and the closing. */
    record Timing(int step, int pause, int lastStand, int closing) {}

    enum Phase { WAITING, MOVING, LAST_STAND, CLOSING, CLOSED }

    int steps() {
        return stops.size() - 1;
    }

    /** Which step it is, from 0. Stays on the last one from the last stand on. */
    int step(int tick) {
        return Math.min(steps() - 1, tick / timing.step());
    }

    /** The zone it's going to, or is standing on at the end. */
    Zone next(int tick) {
        return stops.get(step(tick) + 1);
    }

    int end() {
        return steps() * timing.step();
    }

    Phase phase(int tick) {
        if (tick < end()) return tick % timing.step() < timing.pause() ? Phase.WAITING : Phase.MOVING;
        if (tick < end() + timing.lastStand()) return Phase.LAST_STAND;
        return tick < end() + timing.lastStand() + timing.closing() ? Phase.CLOSING : Phase.CLOSED;
    }

    /** Until the waiting or the last stand is over. */
    int ticksLeft(int tick) {
        return tick < end() ? timing.pause() - tick % timing.step() : end() + timing.lastStand() - tick;
    }

    Zone at(int tick) {
        Zone last = stops.getLast(), closed = new Zone(last.x(), last.z(), 0);
        return switch (phase(tick)) {
            case WAITING -> stops.get(step(tick));
            case MOVING -> stops.get(step(tick)).towards(next(tick),
                    (tick % timing.step() - timing.pause()) / (double) (timing.step() - timing.pause()));
            case LAST_STAND -> last;
            case CLOSING -> last.towards(closed, (tick - end() - timing.lastStand()) / (double) timing.closing());
            case CLOSED -> closed;
        };
    }
}
