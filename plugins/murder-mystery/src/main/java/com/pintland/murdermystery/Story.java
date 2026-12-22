package com.pintland.murdermystery;

import com.pintland.minigameshub.kit.Texts;
import net.kyori.adventure.text.Component;

import java.util.ArrayList;
import java.util.List;

import static com.pintland.minigameshub.kit.Texts.tag;

/** Who died, how and in which order. Only told once the match is over. */
final class Story {

    enum How { KNIFE, THROW, BOW, MISTAKE, ACCIDENT, LEFT }

    private record Event(String victim, String killer, How how) {}

    private final List<Event> events = new ArrayList<>();

    void add(String victim, String killer, How how) {
        events.add(new Event(victim, killer, how));
    }

    List<Component> tell(Texts texts) {
        if (events.isEmpty()) return List.of(texts.get("end-no-kills"));
        List<Component> out = new ArrayList<>(List.of(texts.get("end-kills")));
        for (int i = 0; i < events.size(); i++) {
            Event e = events.get(i);
            out.add(switch (e.how) {
                case MISTAKE -> texts.get("end-mistake", tag("number", i + 1), tag("player", e.victim));
                case ACCIDENT -> texts.get("end-accident", tag("number", i + 1), tag("player", e.victim));
                case LEFT -> texts.get("end-left", tag("number", i + 1), tag("player", e.victim));
                default -> texts.get("end-kill", tag("number", i + 1), tag("player", e.victim), tag("killer", e.killer),
                        tag("how", texts.get("how-" + e.how.name().toLowerCase(java.util.Locale.ROOT))));
            });
        }
        return out;
    }
}
